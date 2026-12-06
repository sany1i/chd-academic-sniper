package com.chd.academicsniper.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 抢票任务协调器 —— 对应桌面版 src/webServer.js 里 /api/snipe 那一组路由的逻辑。
 *
 * 承担两件事:
 *   1. **抢票窗口合规闸门**: 桌面版 v1.2.3 曾声称"彻底禁用抢票与捡漏提交",
 *      但当时只在界面把按钮置灰 —— 绕过界面直接调接口仍能提交。
 *      这里把闸门真正做在业务层: 入队与即抢都要过这一关。
 *   2. 任务表管理: activityId -> 运行中的任务快照, 供界面展示挂机队列。
 */
class SniperCoordinator(
    private val api: ActivityApi,
    private val timeSync: TimeSynchronizer,
    private val notifier: Notifier,
    private val config: ConfigStore,
    private val cache: ActivityCache
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    class RunningTask(
        val snapshot: SniperTask,
        val engine: SniperEngine,
        val job: Job
    )

    private val tasks = ConcurrentHashMap<String, RunningTask>()

    /** 最近一次事件(供界面在无 SSE 的情况下增量刷新) */
    @Volatile
    var lastEvent: SniperEvent? = null
        private set

    var onEvent: ((SniperEvent) -> Unit)? = null
    var onTasksChanged: (() -> Unit)? = null

    val hasRunningTasks: Boolean get() = tasks.isNotEmpty()

    fun list(): List<SniperTask> {
        val advanceMs = config.advanceMs.toLong()
        return tasks.values.map { running ->
            val snap = running.snapshot
            if (snap.phase == SniperTask.Phase.Countdown) {
                val targetMs = snap.ticketStart?.let { s -> TimeUtil.parseMs(s) }
                if (targetMs != null) {
                    snap.remainingMs = maxOf(0L, timeSync.getRemainingMs(targetMs - advanceMs))
                }
            }
            snap.copy()
        }.sortedBy { it.startedAt }
    }

    fun isRunning(activityId: String): Boolean = tasks.containsKey(activityId)

    /**
     * 抢票窗口合规校验(闸门)。
     *
     * 判定本身在 [GrabGate] 这个纯函数里(可单测); 这里只负责把 config 里的
     * 测试开关喂进去。入队([startTasks])与立即强发([instantGrab])走的都是这一个闸门 ——
     * 曾经因为界面与业务层各写一份判断, 出现过"界面置灰但接口能提交"的缺陷。
     *
     * @return 通过返回 null; 否则返回可直接展示给用户的中文原因
     */
    fun grabWindowError(activity: Activity?): String? =
        GrabGate.error(activity, config.allowGrabAfterDeadline)

    data class Rejected(val id: String, val name: String, val reason: String)
    data class StartOutcome(val started: List<String>, val rejected: List<Rejected>, val error: String?)

    /**
     * 加入挂机队列(可多场并发)。
     * 已在队列中的会被跳过; 抢票已截止的会被拒绝并给出原因。
     */
    suspend fun startTasks(activityIds: List<String>, profile: UserProfile): StartOutcome {
        if (activityIds.isEmpty()) return StartOutcome(emptyList(), emptyList(), "缺少目标活动 ID")

        val started = ArrayList<String>()
        val rejected = ArrayList<Rejected>()

        for (rawId in activityIds) {
            val id = rawId.trim()
            if (id.isEmpty()) continue
            if (tasks[id]?.engine?.isRunning == true) continue   // 已在挂机中

            val detail = try {
                cache.getDetail(id)
            } catch (e: Exception) {
                null
            }
            if (detail == null) {
                rejected.add(Rejected(id, id, "无法获取该活动详情，请检查网络后重试"))
                continue
            }

            // 合规闸门: 截止后拒绝入队, 不创建引擎(也就不会有任何请求)
            val windowErr = grabWindowError(detail)
            if (windowErr != null) {
                rejected.add(Rejected(id, detail.name, windowErr))
                continue
            }

            val engine = SniperEngine(api, timeSync, notifier, SniperSettings.from(config))
            val advanceMs = config.advanceMs.toLong()
            val initialRemaining = detail.ticketStartMs?.let {
                maxOf(0L, timeSync.getRemainingMs(it - advanceMs))
            } ?: 0L
            val snapshot = SniperTask(
                activityId = id,
                activityName = detail.name,
                ticketStart = detail.ticketStart,
                ticketEnd = detail.ticketEnd,
                startedAt = System.currentTimeMillis(),
                remainingMs = initialRemaining
            )

            engine.eventListener = { ev ->
                lastEvent = ev
                when (ev.type) {
                    "countdown" -> {
                        snapshot.remainingMs = ev.remainingMs ?: 0L
                        snapshot.phase = SniperTask.Phase.Countdown
                    }
                    "firing" -> snapshot.phase = SniperTask.Phase.Firing
                    "log" -> {
                        snapshot.attempts = ev.attempt ?: snapshot.attempts
                        snapshot.lastMessage = ev.msg.orEmpty()
                        snapshot.phase = SniperTask.Phase.Retrying
                    }
                    "finish" -> {
                        snapshot.success = ev.success == true
                        snapshot.lastMessage = ev.message.orEmpty()
                        snapshot.phase = if (ev.success == true) SniperTask.Phase.Success else SniperTask.Phase.Failed
                        if (ev.success == true) cache.invalidateDetail(id)
                    }
                    "stopped" -> {
                        snapshot.phase = SniperTask.Phase.Stopped
                        snapshot.lastMessage = ev.message.orEmpty()
                    }
                }
                onEvent?.invoke(ev)
            }

            val job = scope.launch {
                try {
                    engine.start(detail, profile)
                } catch (e: Exception) {
                    snapshot.phase = SniperTask.Phase.Failed
                    snapshot.lastMessage = e.message.orEmpty()
                    onEvent?.invoke(
                        SniperEvent(
                            type = "error", activityId = id, activityName = detail.name,
                            message = e.message
                        )
                    )
                } finally {
                    tasks.remove(id)
                    if (tasks.isEmpty()) {
                        timeSync.unlock()
                    }
                    onTasksChanged?.invoke()
                }
            }

            tasks[id] = RunningTask(snapshot, engine, job)
            started.add(detail.name)
        }

        onTasksChanged?.invoke()

        // 一场都没能入队且全部被拒 → 明确报错, 而不是回一句"成功锁定 0 场"
        if (started.isEmpty() && rejected.isNotEmpty()) {
            val err = if (rejected.size == 1) rejected[0].reason
            else "${rejected.size} 场活动均无法挂机：${rejected[0].reason}"
            return StartOutcome(emptyList(), rejected, err)
        }
        return StartOutcome(started, rejected, null)
    }

    fun stop(activityId: String) {
        tasks[activityId]?.let {
            it.engine.stop()
            it.job.cancel()
            tasks.remove(activityId)
        }
        if (tasks.isEmpty()) {
            timeSync.unlock()
        }
        onTasksChanged?.invoke()
    }

    fun stopAll() {
        tasks.values.forEach {
            it.engine.stop()
            it.job.cancel()
        }
        tasks.clear()
        timeSync.unlock()
        onTasksChanged?.invoke()
    }

    /**
     * 立即强行提交单次抢票 —— 对应桌面版抢票控制台任务卡上的「⚡ 立即测试单发」
     * 与挂机大厅的「立即抢票」(桌面版 `/api/snipe/instant`)。
     *
     * 同样要过合规闸门 —— 否则"界面置灰"可被绕过, 发出注定失败的无效请求。
     * 闸门由 [GrabGate] 统一实现, 因此:
     *   · 测试开关关闭 → 已截止活动在这里被拦下, 且**一个请求都不会发出**;
     *   · 测试开关开启 → 放行, 可以拿历史活动联调整条抢票链路。
     * 拿不到活动详情时放行(fail-open), 与桌面版一致: 那是网络问题, 不等于通道关闭。
     */
    suspend fun instantGrab(activityId: String, profile: UserProfile): InstantResult {
        if (activityId.isBlank()) return InstantResult(false, "缺少目标活动 ID", null)

        // getDetail 自带 45 秒短缓存, 命中时不产生额外校方请求
        val act = runCatching { cache.getDetail(activityId) }.getOrNull()
        grabWindowError(act)?.let { return InstantResult(false, it, null) }

        return try {
            val res = api.submitRegistration(
                academicId = activityId,
                userId = profile.id,
                userName = profile.name,
                userCollege = profile.college.orEmpty(),
                userGrade = profile.grade.orEmpty()
            )
            // 强发会改变真实余票, 使该活动详情/余票缓存失效
            cache.invalidateDetail(activityId)
            val code = res.code()
            val msg = res.msg()
            val verdict = SniperEngine.classifyResult(code ?: res.status, msg)
            InstantResult(
                ok = true,
                message = msg.ifEmpty { if (verdict == SniperEngine.Verdict.Success) "报名成功" else "已提交" },
                verdict = verdict,
                code = code ?: res.status
            )
        } catch (e: Exception) {
            InstantResult(false, e.message ?: "请求失败", null)
        }
    }

    data class InstantResult(
        val ok: Boolean,
        val message: String,
        val verdict: SniperEngine.Verdict?,
        val code: Int? = null
    )

    /** 单场余票即时刷新(界面「查余票」按钮) */
    suspend fun refreshVotes(activityId: String): Activity? =
        runCatching { cache.refreshOneVotes(activityId) }.getOrNull()
}