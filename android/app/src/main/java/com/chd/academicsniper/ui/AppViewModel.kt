package com.chd.academicsniper.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chd.academicsniper.SniperApp
import com.chd.academicsniper.SniperService
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.SniperEvent
import com.chd.academicsniper.core.SniperResult
import com.chd.academicsniper.core.SniperTask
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

    /** 最新一条引擎事件, 供控制台日志区展示 */
    var lastEvent by mutableStateOf<com.chd.academicsniper.core.SniperEvent?>(null)
        private set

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
        container.coordinator.onTasksChanged = { refreshTasks() }
        container.coordinator.onEvent = { lastEvent = it }
        profile = container.auth.getProfile()
    }

    // ---------------- 动作 ----------------

    fun loadActivities(force: Boolean = false) {
        viewModelScope.launch {
            loading = activities.isEmpty()
            val view = container.activityCache.serve(force)
            applyView(view)
            loading = false
        }
    }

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
            val act = coordinator.refreshVotes(id)
            if (act != null) {
                val v = act.displayVotes
                val cap = act.votesCapacity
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
            try {
                tickets = withContext(Dispatchers.IO) { container.registration.myTickets() }
            } catch (e: Exception) {
                ticketsError = e.message
            }
            ticketsLoading = false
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
    fun profileStats() = container.registration.statsOf(tickets, tasks.size)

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

    override fun onCleared() {
        // 只解绑界面回调, 绝不停掉抢票任务 —— 任务归 Application 容器管
        container.coordinator.onTasksChanged = null
        container.coordinator.onEvent = null
        super.onCleared()
    }
}