package com.chd.academicsniper.ui

import android.app.Application
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chd.academicsniper.BuildConfig
import com.chd.academicsniper.SniperApp
import com.chd.academicsniper.SniperService
import com.chd.academicsniper.ActivityWatcherService
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.AppUpdater
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CustomAttendanceStore
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.SniperEvent
import com.chd.academicsniper.core.SniperResult
import com.chd.academicsniper.core.SniperTask
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.core.UserProfile
import com.chd.academicsniper.core.campusGroup
import com.chd.academicsniper.core.credit
import com.chd.academicsniper.core.displayVotes
import com.chd.academicsniper.core.period
import com.chd.academicsniper.core.republished
import com.chd.academicsniper.core.searchHaystack
import com.chd.academicsniper.core.status
import com.chd.academicsniper.core.votesCapacity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LogLevel {
    INFO, SUCCESS, WARN, ERROR
}

data class EngineLogItem(
    val id: Long,
    val time: String,
    val text: String,
    val level: LogLevel
)

/**
 * 界面状态中枢。
 *
 * 职责边界: 这里只做"把 Application 容器里的状态镜像成 Compose 可观察状态 + 触发动作"。
 * 真正的抢票任务活在 Application 容器的 SniperCoordinator 里, 所以:
 *   · ViewModel 被销毁(切后台/进程内重建界面)不影响倒计时;
 *   · 界面回到前台时重新拉一次快照即可看到最新进度。
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as SniperApp).container
    val config get() = container.config
    val coordinator get() = container.coordinator
    val timeSync get() = container.timeSync

    companion object {
        const val PAGE_SIZE = 20
    }

    // ---------------- 活动大厅 ----------------

    var activities by mutableStateOf<List<Activity>>(emptyList())
        private set
    var totalCount by mutableStateOf(0)
        private set
    var cacheSavedAt by mutableStateOf<Long?>(null)
        private set
    var syncing by mutableStateOf(false)
        private set
    var cacheError by mutableStateOf<String?>(null)
        private set
    /** 是否已全量同步过(false = 只拉到过第一页) */
    var cachePartial by mutableStateOf(true)
        private set
    /** 全量同步进度 */
    var syncProgress by mutableStateOf<com.chd.academicsniper.core.ActivityCache.SyncProgress?>(null)
        private set
    var loading by mutableStateOf(true)
        private set

    // 筛选与分页状态(放在 ViewModel 里, 切页签/旋转屏幕都不会丢)
    var keyword by mutableStateOf("")
    var campusFilter by mutableStateOf("全部")
    var creditFilter by mutableStateOf("全部")
    var periodFilter by mutableStateOf("全部")
    var statusFilter by mutableStateOf("全部")
    var categoryFilter by mutableStateOf("")
    var page by mutableStateOf(1)

    /** 应用全部筛选后的活动列表 */
    val filtered: List<Activity>
        get() {
            val kw = keyword.trim().lowercase()
            return activities.filter { a ->
                if (categoryFilter.isNotEmpty() && a.type != categoryFilter) return@filter false
                if (creditFilter != "全部" && a.credit.key.key != creditFilter) return@filter false
                if (!Classification.campusMatches(campusFilter, a.campusGroup)) return@filter false
                if (periodFilter != "全部" && a.period != periodFilter) return@filter false
                if (statusFilter != "全部" && !Classification.statusMatches(statusFilter, a.status)) return@filter false
                if (kw.isNotEmpty() && !a.searchHaystack.contains(kw)) return@filter false
                true
            }
        }

    val pageCount: Int get() = ((filtered.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)

    val pageItems: List<Activity>
        get() {
            val f = filtered
            val p = page.coerceIn(1, pageCount)
            val from = (p - 1) * PAGE_SIZE
            return f.subList(from, minOf(from + PAGE_SIZE, f.size))
        }

    // ---------------- 学生与票夹 ----------------

    var profile by mutableStateOf<UserProfile?>(null)
        private set
    var authError by mutableStateOf<String?>(null)
        private set
    var tickets by mutableStateOf<List<RegistrationService.Registration>>(emptyList())
        private set
    var ticketsLoading by mutableStateOf(false)
        private set
    var ticketsError by mutableStateOf<String?>(null)
        private set

    // ---------------- 官方出勤归档 (我参加的) 与个人自主登记 ----------------

    val customAttendanceStore = CustomAttendanceStore(application)
    var customAttendanceRecords by mutableStateOf<List<RegistrationService.AttendanceRecord>>(emptyList())
        private set
    var attendanceRecords by mutableStateOf<List<RegistrationService.AttendanceRecord>>(emptyList())
        private set
    var attendanceStats by mutableStateOf<RegistrationService.AttendanceStats?>(null)
        private set
    var attendanceLoading by mutableStateOf(false)
        private set
    var attendanceError by mutableStateOf<String?>(null)
        private set

    /** 已归档活动的名称集合（保留兼容） */
    val archivedNames: Set<String>
        get() = attendanceRecords.map { it.academicName.trim() }.toSet()

    /** 已归档活动的编码集合（保留兼容） */
    val archivedCodes: Set<String>
        get() = attendanceRecords.mapNotNull { it.academicCode?.trim()?.takeIf { c -> c.isNotEmpty() } }.toSet()

    /**
     * 【🎟️ 我的票夹】仅保留未归档的有效/进行中/待审核活动。
     *
     * 彻底消除校方官方微信端两边重复归档的缺陷：
     * 校方报名表接口 (/querysignup) 永久保留历史报名数据，即使活动已核销并计入学分归档，
     * 微信端仍会两边重复上屏。本助手严格互斥解耦：已归档场次仅在【出勤归档】展示，票夹永不重复！
     */
    val activeTickets: List<RegistrationService.Registration>
        get() = tickets.filter { t -> !isTicketArchived(t) }

    /** 判断指定活动是否已完成出勤归档 */
    fun isTicketArchived(ticket: RegistrationService.Registration): Boolean =
        com.chd.academicsniper.ui.isTicketArchived(ticket, attendanceRecords)

    // ---------------- 抢票任务 ----------------

    var tasks by mutableStateOf<List<SniperTask>>(emptyList())
        private set

    /**
     * 测试开关「允许对已截止活动挂机」的界面可见状态。
     *
     * 为什么要在 ViewModel 里再存一份: ConfigStore 是 SharedPreferences 的普通包装,
     * **不是 Compose 可观察状态** —— 直接读 vm.config.xxx 的话, 用户在设置页改了开关
     * 也不会触发活动大厅重组, 卡片按钮仍是旧的禁用态, 看起来就像"开了也没用"。
     */
    var allowGrabAfterDeadline by mutableStateOf(container.config.allowGrabAfterDeadline)
        private set

    fun updateAllowGrabAfterDeadline(enabled: Boolean) {
        container.config.allowGrabAfterDeadline = enabled
        allowGrabAfterDeadline = enabled      // 触发重组, 卡片按钮立即更新
    }

    // ---------------- 后台静默活动巡检状态 ----------------

    var watcherEnabled by mutableStateOf(container.config.activityWatcherEnabled)
        private set
    var watcherIntervalMinutes by mutableStateOf(container.config.activityWatcherIntervalMinutes)
        private set
    var watcherLastCheckTime by mutableStateOf(container.config.watcherLastCheckTime)
        private set
    var watcherCheckCount by mutableStateOf(container.config.watcherCheckCount)
        private set

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "watcherCheckCount", "watcherLastCheckTime", "activityWatcherEnabled", "activityWatcherIntervalMinutes" -> {
                refreshWatcherState()
            }
        }
    }

    /** 强制从本地存储全量同步一次后台巡检状态(供切入设置页面或后台 JobService 更新通知时调用) */
    fun refreshWatcherState() {
        watcherCheckCount = container.config.watcherCheckCount
        watcherLastCheckTime = container.config.watcherLastCheckTime
        watcherEnabled = container.config.activityWatcherEnabled
        watcherIntervalMinutes = container.config.activityWatcherIntervalMinutes
    }

    fun toggleWatcher(enabled: Boolean) {
        container.config.activityWatcherEnabled = enabled
        watcherEnabled = enabled
        val context = getApplication<Application>()
        if (enabled) {
            ActivityWatcherService.start(context)
            toast = "已开启后台监控"
        } else {
            ActivityWatcherService.stop(context)
            toast = "已关闭后台监控"
        }
    }

    fun updateWatcherInterval(minutes: Int) {
        val safe = minutes.coerceIn(15, 120)
        container.config.activityWatcherIntervalMinutes = safe
        watcherIntervalMinutes = safe
        if (watcherEnabled) {
            ActivityWatcherService.start(getApplication())
        }
    }

    fun triggerWatcherCheckNow() {
        val context = getApplication<Application>()
        toast = "正在检查活动上新..."
        viewModelScope.launch(Dispatchers.IO) {
            val newActs = ActivityWatcherService.checkNow(context)
            refreshWatcherState()
            toast = if (newActs.isNotEmpty()) {
                "发现 ${newActs.size} 场新活动"
            } else {
                "暂无新活动"
            }
        }
    }

    fun resetWatcherBaseline() {
        container.config.resetKnownActivityIds()
        refreshWatcherState()
        toast = "已重置活动基准"
    }

    /** 最新一条引擎事件, 供原有兼容保留 */
    var lastEvent by mutableStateOf<com.chd.academicsniper.core.SniperEvent?>(null)
        private set

    // ---------------- 引擎流水日志 ----------------

    private var logIdSeq = 0L

    var engineLogs by mutableStateOf<List<EngineLogItem>>(
        listOf(
            EngineLogItem(
                id = logIdSeq++,
                time = com.chd.academicsniper.core.TimeUtil.formatLogTime(),
                text = "引擎就绪，等待抢票任务启动...",
                level = LogLevel.INFO
            )
        )
    )
        private set

    fun appendEngineLog(text: String, level: LogLevel) {
        val item = EngineLogItem(
            id = logIdSeq++,
            time = com.chd.academicsniper.core.TimeUtil.formatLogTime(),
            text = text,
            level = level
        )
        engineLogs = (engineLogs + item).takeLast(500)
    }

    fun clearEngineLogs() {
        engineLogs = emptyList()
    }

    /** 一次性提示(原生 Snackbar 文案) */
    var toast by mutableStateOf<String?>(null)

    // ---------------- 时钟与连通性 ----------------

    var clockText by mutableStateOf("校准中…")
        private set
    var clockOffsetMs by mutableStateOf(0L)
        private set

    /** 手动「📡 校准」是否正在进行 —— 按钮期间显示"校准中…"并禁用, 避免连点 */
    var calibrating by mutableStateOf(false)
        private set

    init {
        runCatching {
            container.config.prefs.registerOnSharedPreferenceChangeListener(prefListener)
        }
        container.coordinator.onTasksChanged = { refreshTasks() }
        container.coordinator.onEvent = { ev ->
            lastEvent = ev
            when (ev.type) {
                "firing" -> {
                    val name = ev.activityName ?: ("活动#" + (ev.activityId ?: ""))
                    appendEngineLog("🚀 [冲刺触发][$name] 达到预设发射时刻，并发向服务端发送报名请求包！", LogLevel.WARN)
                }
                "log" -> {
                    val name = if (!ev.activityName.isNullOrEmpty()) {
                        val truncated = if (ev.activityName.length > 10) ev.activityName.take(10) else ev.activityName
                        "[$truncated]"
                    } else ""
                    val code = ev.code ?: 0
                    val msg = ev.msg.orEmpty()
                    val cls = if (code == 200 || msg.contains("成功")) {
                        LogLevel.SUCCESS
                    } else if (code == 500) {
                        LogLevel.WARN
                    } else {
                        LogLevel.ERROR
                    }
                    val attempt = ev.attempt ?: 1
                    val maxRetries = ev.maxRetries ?: 1
                    val workerId = ev.workerId ?: 1
                    appendEngineLog("$name[第 $attempt/$maxRetries 轮][线程$workerId] 响应: [$code] $msg", cls)
                }
                "finish" -> {
                    val name = ev.activityName ?: ("活动#" + (ev.activityId ?: ""))
                    if (ev.success == true) {
                        appendEngineLog("🎉🎉🎉 恭喜！【$name】抢票成功！消息: ${ev.message.orEmpty()}", LogLevel.SUCCESS)
                    } else {
                        appendEngineLog("❌ 【$name】抢票结束: ${ev.message.orEmpty()}", LogLevel.ERROR)
                    }
                }
                "stopped" -> {
                    val name = if (!ev.activityName.isNullOrEmpty()) "【${ev.activityName}】" else ""
                    appendEngineLog("🛑 $name ${ev.message.orEmpty()}", LogLevel.WARN)
                }
                "error" -> {
                    val name = if (!ev.activityName.isNullOrEmpty()) "【${ev.activityName}】" else ""
                    appendEngineLog("❌ $name ${ev.message.orEmpty()}", LogLevel.ERROR)
                }
            }
        }
        profile = container.auth.getProfile()

        // 持续观察活动缓存的实时状态流(首帧秒开、后台逐页增量同步、完成存盘均实时驱动 UI 刷新)
        viewModelScope.launch {
            container.activityCache.viewFlow.collect { view ->
                applyView(view)
                if (view.rows.isNotEmpty() || view.error != null) {
                    loading = false
                }
            }
        }

        // 若后台巡检已开启，且距离上次检查已超过设定周期，在进入应用时自动静默补检一次
        if (container.config.activityWatcherEnabled) {
            val elapsed = System.currentTimeMillis() - container.config.watcherLastCheckTime
            val intervalMs = container.config.activityWatcherIntervalMinutes * 60 * 1000L
            if (elapsed >= intervalMs && !ActivityWatcherService.isNightQuietTime()) {
                viewModelScope.launch(Dispatchers.IO) {
                    ActivityWatcherService.performCheck(container)
                    watcherLastCheckTime = container.config.watcherLastCheckTime
                    watcherCheckCount = container.config.watcherCheckCount
                }
            }
        }
    }

    // ---------------- 动作 ----------------

    fun loadActivities(force: Boolean = false) {
        viewModelScope.launch {
            loading = activities.isEmpty()
            val view = container.activityCache.serve(force)
            applyView(view)
            if (view.rows.isNotEmpty() || view.error != null) {
                loading = false
            }
        }
    }

    /** 检查当前活动缓存是否仍在新鲜期（TTL 内） */
    fun isActivitiesFresh(): Boolean = container.activityCache.isFresh()

    private fun applyView(view: com.chd.academicsniper.core.ActivityCache.CacheView) {
        // republished(): 缓存行是**原地修改**的(「查余票」直接把新余票写进同一个 json),
        // 而 Activity 是身份相等 —— 原样发布同一批实例的话, Compose 会判定列表没变化,
        // 新余票就上不了屏。换一层外壳即可让状态真正发生变化, 见 ActivityExt.republished。
        activities = view.rows.republished()
        totalCount = view.total
        cacheSavedAt = view.savedAt
        syncing = view.syncing
        cacheError = view.error
        cachePartial = view.partial
        syncProgress = view.progress
        if (page > pageCount) page = pageCount
    }

    /**
     * 【更新】只同步第一页 —— 与校方活动界面的行为一致(它同样只先给第一页)。
     * 轻量快速, 用来确认"有没有新活动放出来"。
     */
    fun refreshFirstPage() {
        viewModelScope.launch {
            syncing = true
            val view = container.activityCache.refreshFirstPage()
            applyView(view)
            toast = "已同步最新一页（${view.rows.size} 场在本地缓存中）"
        }
    }

    /**
     * 【获取所有活动】全量逐页拉取全校活动 —— 真正"贵"的操作,
     * 单独做成按钮由用户显式触发。期间界面显示进度, 完成后本地分页/搜索覆盖全校。
     */
    fun fetchAllActivities() {
        viewModelScope.launch {
            syncing = true
            syncProgress = com.chd.academicsniper.core.ActivityCache.SyncProgress(1, null, activities.size)
            val view = container.activityCache.sync()
            applyView(view)
            toast = if (view.error != null) {
                "获取失败：${view.error}"
            } else {
                "已获取全校 ${view.rows.size} 场活动"
            }
        }
    }

    fun requestFullSync() {
        container.activityCache.requestFullSync()
        syncing = true
    }

    suspend fun syncTime(): com.chd.academicsniper.core.SyncResult {
        val running = coordinator.hasRunningTasks
        if (!running) {
            // 确保无挂机任务时时钟处于解锁状态，防止历史遗留或异常中断导致的锁残留
            container.timeSync.unlock()
        }
        // 抢票任务运行期间时钟已冻结: 本次只测量不写入(否则开火时刻会被平移)
        val res = container.timeSync.sync(3, applyOverride = if (running) false else null)
        container.lastSync = res
        clockOffsetMs = res.clockOffset
        clockText = if (res.synced) {
            "延迟 ${res.rtt}ms · 偏移 ${if (res.clockOffset >= 0) "+" else ""}${res.clockOffset}ms"
        } else {
            "使用本地时钟" + (res.error?.let { "（$it）" } ?: "")
        }
        return res
    }

    fun testConnection() {
        viewModelScope.launch {
            try {
                val (serverTime, rtt, status) = container.api.ping()
                val offset = serverTime?.let { it - System.currentTimeMillis() } ?: 0L
                clockOffsetMs = offset
                clockText = "延迟 ${rtt}ms · 偏移 ${if (offset >= 0) "+" else ""}${offset}ms · HTTP $status"
                toast = "连接正常：延迟 ${rtt}ms，HTTP $status"
            } catch (e: Exception) {
                clockText = "离线模式"
                toast = e.message ?: "连接失败"
            }
        }
    }

    /**
     * 手动校准时钟 —— 抢票控制台顶栏的「📡 校准」按钮。
     *
     * 与桌面版右上角「📡 测试连接」是同一个入口(都只为了把延迟/偏移刷新到最新),
     * 但这里刻意走**多样本**校准 `TimeSynchronizer.sync()` 而不是 `testConnection()`
     * 的单次 ping: 单次探测的相位误差(HTTP Date 头只有秒精度)正是 v1.2.6 修掉的
     * 那个 500ms 偏小问题, 而校准结果直接影响开火时刻, 不适合用单样本。
     *
     * 抢票任务运行期间时钟已冻结 —— syncTime 会只测量不写入, 不会平移开火时刻;
     * 这一点与桌面版"倒计时期间只刷新延迟、不打乱已对好的时间"完全一致。
     */
    fun calibrateClock() {
        viewModelScope.launch {
            calibrating = true
            val res = syncTime()
            calibrating = false
            toast = if (res.synced) {
                val sign = if (res.clockOffset >= 0) "+" else ""
                if (res.applied) "时钟已校准：偏移 $sign${res.clockOffset}ms（RTT ${res.rtt}ms）"
                // 冻结期间只测量: 明确告诉用户"这次没有改动正在用的偏移", 免得他以为没生效
                else "已重新测量：偏移 $sign${res.clockOffset}ms，但抢票进行中，本次不写入（不影响已对好的开火时刻）"
            } else {
                "校准失败：${res.error ?: "网络不可达"}（仍按本机时间倒计时）"
            }
        }
    }

    fun verifyToken(token: String? = null) {
        viewModelScope.launch {
            authError = null
            val res = container.auth.verifyAndFetchUser(token)
            if (res.valid) {
                profile = res.profile
                toast = "Token 校验通过，欢迎 ${res.profile?.name.orEmpty()}"
                loadActivities(force = true)
            } else {
                authError = res.error
                toast = res.error
            }
        }
    }

    /**
     * 打开校园统一认证登录(WebView 里输学号+密码)。
     * 登录成功后由 LoginBus 通知回来, 这里不需要等待结果。
     */
    fun startCampusLogin() {
        val ctx = getApplication<Application>()
        ctx.startActivity(
            android.content.Intent(ctx, com.chd.academicsniper.TokenLoginActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun logout() {
        container.auth.logout()
        profile = null
        tickets = emptyList()
        toast = "已退出登录（本机 Token 已清除）"
    }

    /** 从剪贴板/分享文本里导入 Token */
    fun importTokenFromText(raw: String) {
        val jwt = container.api.sanitizeToken(raw)
        if (jwt.isEmpty()) {
            toast = "未在内容中识别到 Token"
            return
        }
        verifyToken(jwt)
    }

    fun startTasks(ids: List<String>) {
        val p = profile
        if (p == null) {
            toast = "请先绑定 Token"
            return
        }
        viewModelScope.launch {
            val outcome = coordinator.startTasks(ids, p)
            refreshTasks()
            toast = outcome.error
                ?: outcome.rejected.firstOrNull()?.let { "部分未入队：${it.reason}" }
                ?: "已锁定 ${outcome.started.size} 场活动，倒计时已启动"
        }
    }

    fun stopTask(id: String) {
        coordinator.stop(id)
        refreshTasks()
        toast = "已移出挂机队列"
    }

    fun stopAllTasks() {
        coordinator.stopAll()
        refreshTasks()
        toast = "已终止全部挂机任务"
    }

    /**
     * 立即强发一次 —— 挂机大厅卡片的「立即抢票」与抢票控制台任务卡上的
     * 「⚡ 立即测试单发」共用这一个入口(桌面版两者也都打在 `/api/snipe/instant`)。
     *
     * 桌面版点击后做三件事, 这里逐条对齐:
     *   1. 弹提示(这里用原生 Snackbar 文案);
     *   2. 把结果写进引擎日志 —— 强发是手动触发的, 没有 SSE 事件, 不写日志就查不到痕迹;
     *   3. 刷新该场余票 —— 强发会真实改变余票, 不刷新界面就一直显示旧值。
     * 合规闸门不在这里判断: 闸门在 coordinator 里, 测试开关打开时才放行已截止活动。
     */
    fun instantGrab(id: String, activityName: String) {
        val p = profile
        if (p == null) {
            toast = "请先绑定 Token"
            return
        }
        viewModelScope.launch {
            val r = coordinator.instantGrab(id, p)
            toast = if (r.ok) "$activityName：${r.message}" else "未能抢票：${r.message}"
            val outcomeMsg = (r.message).ifEmpty { if (r.ok) "成功" else "失败" }
            appendEngineLog("[手动强发 #$id] 响应: $outcomeMsg", if (r.ok) LogLevel.SUCCESS else LogLevel.WARN)
            // 写进引擎日志(桌面版是 appendLog, 这里复用日志区的事件槽)
            lastEvent = SniperEvent(
                type = if (r.ok) "instant" else "instant-blocked",
                activityId = id,
                activityName = activityName,
                code = r.code,
                msg = r.message,
                message = if (r.ok) "手动强发(立即测试单发)" else "手动强发被闸门拦下, 未发出请求"
            )
            // 只有真的发出过请求才需要刷新余票; 被拦下时余票不可能变化
            if (r.ok) {
                coordinator.refreshVotes(id)
                loadActivities()
            }
        }
    }

    fun refreshVotes(id: String, activityName: String) {
        viewModelScope.launch {
            val localCap = activities.firstOrNull { it.id == id }?.votesCapacity ?: 0
            val act = coordinator.refreshVotes(id)
            if (act != null) {
                val v = act.displayVotes
                val cap = maxOf(act.votesCapacity, localCap)
                toast = "$activityName：当前余票 $v${if (cap > 0) " / $cap" else ""}"
                loadActivities()
            } else {
                toast = "刷新余票失败，请检查网络"
            }
        }
    }

    private fun refreshTasks() {
        tasks = coordinator.list()
        // 有挂机任务时拉起前台服务保活; 任务清空自动停止
        if (config.foregroundService) {
            runCatching { SniperService.update(getApplication(), tasks.size) }
        }
    }

    /** 任务列表需要高频刷新(倒计时), 界面在可见时调用 */
    fun tick() {
        refreshTasks()
    }

    fun loadTickets() {
        viewModelScope.launch {
            ticketsLoading = true
            ticketsError = null
            // 关键: 先同步拉取官方出勤归档库数据与本地自建记录, 确保最新归档底单已就绪
            try {
                val custom = withContext(Dispatchers.IO) { customAttendanceStore.load() }
                customAttendanceRecords = custom
                val (stats, records) = withContext(Dispatchers.IO) { container.registration.myAttendance() }
                val mergedTotal = stats.totalAttended + custom.size
                attendanceStats = stats.copy(totalAttended = mergedTotal)
                attendanceRecords = custom + records
            } catch (_: Exception) {
                // 出勤库即使偶发网络异常, 也不阻断票夹列表
                try {
                    val custom = withContext(Dispatchers.IO) { customAttendanceStore.load() }
                    customAttendanceRecords = custom
                    if (custom.isNotEmpty() && attendanceRecords.isEmpty()) {
                        attendanceRecords = custom
                        attendanceStats = RegistrationService.AttendanceStats(custom.size, emptyList())
                    }
                } catch (_: Exception) {}
            }
            try {
                tickets = withContext(Dispatchers.IO) { container.registration.myTickets() }
            } catch (e: Exception) {
                ticketsError = e.message
            }
            ticketsLoading = false
        }
    }

    /** 读取官方个人出勤归档库 (我参加的) 并合并本地自建出勤记录 */
    fun loadAttendance() {
        viewModelScope.launch {
            attendanceLoading = true
            attendanceError = null
            try {
                val custom = withContext(Dispatchers.IO) { customAttendanceStore.load() }
                customAttendanceRecords = custom
                val (stats, records) = withContext(Dispatchers.IO) { container.registration.myAttendance() }
                val mergedTotal = stats.totalAttended + custom.size
                attendanceStats = stats.copy(totalAttended = mergedTotal)
                attendanceRecords = custom + records
            } catch (e: Exception) {
                attendanceError = e.message
                val custom = runCatching { withContext(Dispatchers.IO) { customAttendanceStore.load() } }.getOrDefault(emptyList())
                customAttendanceRecords = custom
                if (custom.isNotEmpty()) {
                    attendanceRecords = custom
                    attendanceStats = RegistrationService.AttendanceStats(custom.size, emptyList())
                }
            }
            attendanceLoading = false
        }
    }

    /** 个人自主登记出勤活动（院级讲座、校级讲座、科创实践等） */
    fun addCustomAttendance(
        name: String,
        type: String,
        organizer: String? = null,
        lecturer: String? = null,
        theme: String? = null,
        time: String? = null,
        address: String? = null,
        remarks: String? = null
    ) {
        viewModelScope.launch {
            val record = RegistrationService.AttendanceRecord(
                id = "custom_" + System.currentTimeMillis() + "_" + (1000..9999).random(),
                academicName = name.trim(),
                academicType = type.trim(),
                academicTheme = theme?.trim()?.ifBlank { null } ?: name.trim(),
                academicCode = null,
                startTime = time?.trim()?.ifBlank { null },
                endTime = null,
                remarks = remarks?.trim()?.ifBlank { null } ?: "个人自主登记（活动系统无记录）",
                isCustom = true,
                academicOrganizer = organizer?.trim()?.ifBlank { null },
                academicLecturer = lecturer?.trim()?.ifBlank { null },
                academicAddress = address?.trim()?.ifBlank { null }
            )
            withContext(Dispatchers.IO) {
                customAttendanceStore.add(record)
            }
            toast = "自主登记成功"
            loadAttendance()
        }
    }

    /** 修改个人自主登记的出勤记录 */
    fun updateCustomAttendance(
        id: String,
        name: String,
        type: String,
        organizer: String? = null,
        lecturer: String? = null,
        theme: String? = null,
        time: String? = null,
        address: String? = null,
        remarks: String? = null
    ) {
        viewModelScope.launch {
            val record = RegistrationService.AttendanceRecord(
                id = id,
                academicName = name.trim(),
                academicType = type.trim(),
                academicTheme = theme?.trim()?.ifBlank { null } ?: name.trim(),
                academicCode = null,
                startTime = time?.trim()?.ifBlank { null },
                endTime = null,
                remarks = remarks?.trim()?.ifBlank { null } ?: "个人自主登记（活动系统无记录）",
                isCustom = true,
                academicOrganizer = organizer?.trim()?.ifBlank { null },
                academicLecturer = lecturer?.trim()?.ifBlank { null },
                academicAddress = address?.trim()?.ifBlank { null }
            )
            withContext(Dispatchers.IO) {
                customAttendanceStore.update(record)
            }
            toast = "活动信息已更新"
            loadAttendance()
        }
    }

    /** 删除个人自主登记的出勤记录（仅限自建记录，官方归档不可删除） */
    fun deleteCustomAttendance(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                customAttendanceStore.delete(id)
            }
            toast = "自建记录已删除"
            loadAttendance()
        }
    }

    /** 退选（在线退票） */
    fun refundTicket(registrationId: String, activityName: String, onComplete: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { container.registration.refundTicket(registrationId) }
            toast = if (ok) "已成功退订【$activityName】" else "退票失败：$msg"
            appendEngineLog("【退选】$activityName -> ${if (ok) "成功" else "失败($msg)"}", if (ok) LogLevel.SUCCESS else LogLevel.WARN)
            if (ok) {
                loadTickets()
                loadActivities()
            }
            onComplete?.invoke(ok, msg)
        }
    }

    /** 现场自主检票 */
    fun checkInTicket(md5id: String, academicId: String? = null, onComplete: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { container.registration.checkInTicket(md5id, academicId) }
            toast = if (ok) "检票成功！$msg" else "检票未完成：$msg"
            appendEngineLog("【现场检票】md5id=$md5id -> ${if (ok) "成功" else "失败($msg)"}", if (ok) LogLevel.SUCCESS else LogLevel.WARN)
            if (ok) {
                loadTickets()
                loadAttendance()
            }
            onComplete?.invoke(ok, msg)
        }
    }

    // ---------------- 票夹「详情」(校方报名详情接口) ----------------

    /** 详情弹窗里展示的校方报名详情原始报文(桌面版同一个「检票状态」入口) */
    var ticketStatus by mutableStateOf<RegistrationService.TicketStatus?>(null)
        private set
    var ticketStatusLoading by mutableStateOf(false)
        private set
    var ticketStatusError by mutableStateOf<String?>(null)
        private set

    /**
     * 读取一条报名记录的校方原始详情。
     * 纯只读: 走校方 /project/academicregistration/ybmxq, 不会触发任何代签到行为。
     */
    fun loadTicketStatus(registrationId: String, academicId: String?) {
        viewModelScope.launch {
            ticketStatusLoading = true
            ticketStatusError = null
            ticketStatus = null
            val res = runCatching { container.registration.ticketStatus(registrationId, academicId) }
                .getOrElse { RegistrationService.TicketStatus(null, null, it.message ?: "读取失败") }
            ticketStatus = res
            ticketStatusError = res.error
            ticketStatusLoading = false
        }
    }
    fun profileStats() = container.registration.statsOf(
        tickets = tickets,
        attendanceTotal = attendanceStats?.totalAttended,
        runningTasks = tasks.size
    )

    /** 组合一段可复制的学籍摘要 */
    fun profileSummaryText(): String {
        val u = profile ?: return ""
        return buildString {
            appendLine("【长安大学学生学籍档案】")
            appendLine("姓名: ${u.name}")
            appendLine("学号: ${u.xh.orEmpty()}")
            appendLine("培养学院: ${u.college.orEmpty()}")
            appendLine("专业: ${u.major.orEmpty()}")
            appendLine("年级: ${u.grade.orEmpty()}")
            appendLine("班级: ${u.className ?: "未划分独立班"}")
            appendLine("入学时间: ${u.enrollDate.orEmpty()}")
            appendLine("培养方式: ${u.examMode.orEmpty()}")
            appendLine("联系电话: ${u.phone.orEmpty()}")
        }.trim()
    }

    // ---------------- 应用更新 (GitHub Releases) ----------------

    var updateChecking by mutableStateOf(false)
        private set
    var availableUpdate by mutableStateOf<AppUpdater.ReleaseInfo?>(null)
        private set
    var updateDialogVisible by mutableStateOf(false)
        private set
    var updateDownloading by mutableStateOf(false)
        private set
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    var updateDownloadedBytes by mutableStateOf(0L)
        private set
    var updateTotalBytes by mutableStateOf(0L)
        private set
    var updateDownloadError by mutableStateOf<String?>(null)
        private set

    fun checkForUpdates(silent: Boolean = false) {
        if (updateChecking || updateDownloading) return
        viewModelScope.launch {
            updateChecking = true
            updateDownloadError = null
            val res = withContext(Dispatchers.IO) {
                AppUpdater.checkLatestRelease(BuildConfig.APP_VERSION_NAME)
            }
            updateChecking = false
            when (res) {
                is AppUpdater.CheckResult.UpdateAvailable -> {
                    availableUpdate = res.release
                    if (!silent) updateDialogVisible = true
                }
                is AppUpdater.CheckResult.UpToDate -> {
                    availableUpdate = null
                    if (!silent) toast = "已是最新版本 (v${BuildConfig.APP_VERSION_NAME})"
                }
                is AppUpdater.CheckResult.Error -> {
                    if (!silent) toast = res.message
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (availableUpdate != null) {
            updateDownloadError = null
            updateDialogVisible = true
        } else {
            checkForUpdates(silent = false)
        }
    }

    fun dismissUpdateDialog() {
        if (!updateDownloading) {
            updateDialogVisible = false
            updateDownloadError = null
        }
    }

    fun downloadAndInstallUpdate(context: android.content.Context) {
        val release = availableUpdate ?: return
        val asset = release.apk
        if (asset == null) {
            AppUpdater.openInBrowser(context, release.htmlUrl)
            return
        }
        if (updateDownloading) return
        viewModelScope.launch {
            updateDownloading = true
            updateProgress = null
            updateDownloadedBytes = 0L
            updateTotalBytes = asset.sizeBytes
            updateDownloadError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    AppUpdater.downloadApk(context.applicationContext, asset) { downloaded, total ->
                        viewModelScope.launch(Dispatchers.Main) {
                            updateDownloadedBytes = downloaded
                            updateTotalBytes = total
                            updateProgress = if (total > 0L) {
                                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            } else null
                        }
                    }
                }
            }
            updateDownloading = false
            result.onSuccess { file ->
                val ok = AppUpdater.installApk(context, file)
                if (ok) {
                    updateDialogVisible = false
                } else {
                    updateDownloadError = "无法唤起安装器，请允许安装未知应用后重试"
                }
            }.onFailure { err ->
                updateDownloadError = err.message ?: "下载失败，可尝试浏览器下载"
            }
        }
    }

    override fun onCleared() {
        // 只解绑界面回调, 绝不停掉抢票任务 —— 任务归 Application 容器管
        container.coordinator.onTasksChanged = null
        container.coordinator.onEvent = null
        runCatching {
            container.config.prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        }
        super.onCleared()
    }
}

private val BRACKET_REGEX = Regex("""(\[(?!\d).*?\]|【(?!\d).*?】|\((?!\d).*?\)|（(?!\d).*?）)""")
private val NO_REGEX = Regex("""(?:第\s*)?(\d+)\s*(?:讲|期|次|场)""")

/**
 * 智能多维判定票据是否已归档出勤（消除校方两边重复显示的缺陷）
 *
 * 【绝对安全准则】：
 * 1. 物理时钟铁律：任何未结束的活动（正在开讲、尚未开始、或刚报名的场次）绝对保留在票夹中，
 *    100% 绝不进行出勤库匹配过滤！坚决杜绝“新报名活动因名称相似而在票夹不显示”的事故。
 * 2. 只有当活动已结束（时间已过去）且出勤库已确认归档，或校方底层明确 useState == "2" 时，才从票夹收敛剔除。
 */
internal fun isTicketArchived(
    ticket: RegistrationService.Registration,
    attendanceRecords: List<RegistrationService.AttendanceRecord>
): Boolean {
    // 1. 状态位直通: useState == "2" 代表【已出勤·官方已归档】
    if (ticket.useState == "2") return true

    // 2. 【核心安全防线】：判定活动是否已结束
    // 只要活动在物理时钟上尚未结束（未来活动/开讲中），必须 100% 保留在票夹，绝对不进行归档剔除！
    val now = System.currentTimeMillis()
    val sMs = TimeUtil.parseMs(ticket.startTime)
    val eMs = TimeUtil.parseMs(ticket.endTime)

    // 若有结束时间则以结束时间为准；若无结束时间但有开始时间，默认按 4 小时讲座时长推算；
    // 若开始和结束时间均缺失，为避免误杀新报名的异常数据，默认保守判定为未结束（false）
    val isActFinished = when {
        eMs != null -> now >= eMs
        sMs != null -> now >= sMs + 4 * 3600 * 1000L
        else -> false
    }

    // 只要活动还没结束，无论如何都必须留在票夹供学生查看或现场检票，绝对不剔除！
    if (!isActFinished) {
        return false
    }

    if (attendanceRecords.isEmpty()) return false

    val tName: String = ticket.name.trim()
    val tCode: String = ticket.code?.trim().orEmpty()
    val tAid: String = ticket.academicId.trim()

    fun clean(s: String): String {
        return s.replace(BRACKET_REGEX, "")
            .filter { c -> !c.isWhitespace() && c !in "-_:：,，·、/\\" }
            .lowercase()
    }

    val tClean = clean(tName)
    val tNo = NO_REGEX.find(tName)?.groupValues?.get(1)

    for (att in attendanceRecords) {
        val aName: String = att.academicName.trim()
        val aCode: String = att.academicCode?.trim().orEmpty()
        val aId: String = att.id.trim()

        // 规则 1: academicId 精确比对
        if (tAid.isNotEmpty() && (tAid == aId || tAid == aCode)) {
            return true
        }

        // 规则 2: academicCode (讲座编号) 精确比对
        if (tCode.isNotEmpty() && aCode.isNotEmpty() && tCode == aCode) {
            return true
        }

        // 规则 3: 原始名称全等
        if (tName.isNotEmpty() && aName.isNotEmpty() && tName == aName) {
            return true
        }

        // ★核心隔离防线: 讲号判定。两边若讲号不同、或一边有讲号另一边无讲号，坚决不得视为同一讲座！
        val aNo = NO_REGEX.find(aName)?.groupValues?.get(1)
        if (!tNo.isNullOrEmpty() && !aNo.isNullOrEmpty() && tNo != aNo) {
            continue
        }
        if ((!tNo.isNullOrEmpty() && aNo.isNullOrEmpty()) || (tNo.isNullOrEmpty() && !aNo.isNullOrEmpty())) {
            continue
        }

        // 规则 4: 归一化名称全等 (消除校区标签/空格/标点差异)
        val aClean = clean(aName)
        if (tClean.isNotEmpty() && aClean.isNotEmpty() && tClean == aClean) {
            return true
        }

        // 规则 5: 讲号期数相同且属于同类讲座 (如均为第 720 讲)
        if (!tNo.isNullOrEmpty() && !aNo.isNullOrEmpty() && tNo == aNo) {
            if (tClean.contains("长大") || tClean.contains("长安") ||
                (tClean.length >= 4 && aClean.length >= 4 && tClean.take(4) == aClean.take(4))
            ) {
                return true
            }
        }
    }

    return false
}