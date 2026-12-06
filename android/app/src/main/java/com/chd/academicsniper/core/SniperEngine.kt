package com.chd.academicsniper.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * 毫秒级抢票冲刺引擎 —— 对应桌面版 src/sniper.js。
 *
 * 移植时逐条对齐的关键语义(这些是桌面版反复踩坑后定下来的, 不能"顺手优化"):
 *
 *  1. **判定结果不能只看 HTTP 状态码**: 校方在业务失败时同样返回 HTTP 200,
 *     业务码放在响应体 code 字段(如 HTTP 200 + {"code":500,"msg":"尚未到抢票时间!"})。
 *     早期实现用 `code == 200 ||` 直接判成功, 会把"名额已满"误报成"抢票成功"
 *     并立即跳出重试循环, 从而彻底错失该场抢票。
 *  2. **"未到时间"必须继续重试**而不是终局失败 —— 这正是手机网络抖动能被吸收的原因:
 *     开火偏早只是多浪费一轮, 5.2 秒的覆盖窗口把抖动吃掉了。
 *  3. **抢票窗口合规**: 放票截止后校方通道已关闭, 无论是否还有退票回流余票都不能提交。
 *     启动时校验一次, 每一轮冲刺前再校验一次(覆盖"启动时未截止、冲刺中途截止")。
 */
/**
 * 引擎运行参数。
 *
 * 之所以从 ConfigStore 里独立出来: 引擎是纯算法, 不该依赖 Android 的
 * SharedPreferences。解耦之后单测可以直接 new 一份参数跑, 不需要 Context,
 * 也就跑得动"终局失败要停止重试""窗口截止要收手"这类关键行为断言。
 */
data class SniperSettings(
    val advanceMs: Int,
    val intervalMs: Int,
    val maxRetries: Int,
    val concurrency: Int,
    /** 测试开关: 允许对已截止活动冲刺(见 ConfigStore.allowGrabAfterDeadline) */
    val allowGrabAfterDeadline: Boolean = false
) {
    companion object {
        fun from(config: ConfigStore) = SniperSettings(
            advanceMs = config.advanceMs,
            intervalMs = config.intervalMs,
            maxRetries = config.maxRetries,
            concurrency = config.concurrency,
            allowGrabAfterDeadline = config.allowGrabAfterDeadline
        )
    }
}

class SniperEngine(
    private val api: ActivityApi,
    private val timeSync: TimeSynchronizer,
    private val notifier: Notifier?,
    private val settings: SniperSettings
) {

    companion object {
        private val FAILURE_WORDS = listOf("不足", "已满", "抢完", "无票", "已报名", "重复", "冲突", "失败", "错误", "异常")
        private val SUCCESS_WORDS = listOf("报名成功", "抢票成功", "已成功", "操作成功")
        private val FINAL_WORDS = listOf("票数不足", "已抢完", "名额已满", "无票", "已报名", "重复报名", "时间冲突", "资格")

        /**
         * 判定单次提交结果的语义(纯函数, 便于单测)。
         * @return Success=确认报名成功; Final=明确的终局失败(重试无意义); Retry=值得继续重试
         */
        fun classifyResult(code: Int, msg: String?): Verdict {
            val text = msg.orEmpty()

            // 1. 失败语义优先于状态码: 防止 "code 200 + 名额已满" 被误判成功
            val hasFailureWord = FAILURE_WORDS.any { text.contains(it) }

            // 2. 成功: 业务码 200 且文本不含失败语义; 或文本明确含成功语义且业务码非 5xx
            val explicitSuccess = SUCCESS_WORDS.any { text.contains(it) }
            if (code == 200 && !hasFailureWord) return Verdict.Success
            if (explicitSuccess && !hasFailureWord && code < 500) return Verdict.Success

            // 3. 终局失败: 票空 / 已报名 / 时间冲突等, 继续重试无意义
            if (FINAL_WORDS.any { text.contains(it) }) return Verdict.Final

            // 4. 其余(未到抢票时间 / 服务繁忙 / 未知响应)一律继续重试
            return Verdict.Retry
        }
    }

    enum class Verdict { Success, Final, Retry }

    @Volatile
    var isRunning: Boolean = false
        private set

    /** 校方抢票截止时刻(ms); null = 校方未提供, 不做截止限制(向后兼容) */
    @Volatile
    private var ticketEndMs: Long? = null

    @Volatile
    private var activityName: String = ""

    @Volatile
    private var activityId: String = ""

    var eventListener: ((SniperEvent) -> Unit)? = null

    private fun emit(e: SniperEvent) {
        runCatching { eventListener?.invoke(e) }
    }

    /** 抢票窗口是否已关闭 */
    fun isTicketWindowClosed(): Boolean {
        // 测试开关: 开启「允许对已截止活动挂机」时不再按截止时刻收手。
        // 用途是联调抢票链路 —— 平时几乎没有活动处于放票窗口内, 不开就没法测。
        if (settings.allowGrabAfterDeadline) return false
        val end = ticketEndMs ?: return false
        return timeSync.getRemainingMs(end) <= 0
    }

    fun stop() {
        isRunning = false
        emit(SniperEvent(type = "stopped", activityId = activityId, message = "抢票任务已手动终止"))
    }

    suspend fun start(activity: Activity, profile: UserProfile): SniperResult {
        val advanceMs = settings.advanceMs.toLong()
        val intervalMs = settings.intervalMs.toLong()
        val maxRetries = settings.maxRetries
        val concurrency = settings.concurrency

        activityId = activity.id
        activityName = activity.name

        val startTimeStr = activity.ticketStart
        if (startTimeStr.isNullOrBlank()) {
            throw ApiException("该活动没有设置放票时间 (academicTicketStarttime)")
        }
        val targetMs = activity.ticketStartMs
            ?: throw ApiException("无法解析的放票时间格式: $startTimeStr")

        // ---- 抢票窗口合规校验(第一道闸门): 截止后直接拒绝启动, 不发出任何请求 ----
        // 先用本机时间快速拦截"明显已过期"的活动; 时钟校准后的判断由重试循环兜底。
        val endTimeStr = activity.ticketEnd
        ticketEndMs = activity.ticketEndMs
        ticketEndMs?.let {
            if (System.currentTimeMillis() >= it) {
                if (!settings.allowGrabAfterDeadline) {
                    throw ApiException("抢票已截止（校方截止时间 $endTimeStr），校方通道已关闭，无法抢票或捡漏")
                }
                // 测试模式: 放行, 但如实记录
                emit(
                    SniperEvent(
                        type = "log", activityId = activity.id, activityName = activity.name,
                        message = "该活动抢票已截止，但已开启「允许对已截止活动挂机（测试）」，继续执行。"
                    )
                )
            }
        }

        val fireMs = targetMs - advanceMs

        // 起飞前强制校准时钟并立即冻结, 避免运行期间被重新写入而平移开火时刻
        timeSync.lock("活动「${activity.name}」抢票任务运行中")
        try {
            var syncNote: String? = null
            try {
                // 采样 8 次: Date 头只有秒精度, 单次采样的相位误差有 ±289ms 抖动,
                // 多样本均值实测能把组间标准差压到 ~18ms —— 直接决定开火时刻的准确度。
                // 只在起飞前做一次, 8 个最轻量的列表请求(每次 1 条), 代价可忽略。
                val ts = timeSync.sync(8)
                syncNote = if (ts.synced) {
                    "时钟已校准: 服务器-本机偏差 ${if (ts.clockOffset >= 0) "+" else ""}${ts.clockOffset}ms (RTT ${ts.rtt}ms)"
                } else {
                    "时钟校准失败, 退回本机系统时间倒计时（建议先点「测试连接」确认网络与时钟偏移）"
                }
            } catch (e: Exception) {
                syncNote = "时钟校准异常(${e.message}), 退回本机系统时间倒计时"
            }

            isRunning = true
            emit(
                SniperEvent(
                    type = "start",
                    activityId = activity.id,
                    activityName = activity.name,
                    remainingMs = timeSync.getRemainingMs(fireMs),
                    maxRetries = maxRetries,
                    message = syncNote
                )
            )

            // ---- 1. 倒计时等待阶段 ----
            while (isRunning) {
                val remaining = timeSync.getRemainingMs(fireMs)
                emit(
                    SniperEvent(
                        type = "countdown",
                        activityId = activity.id,
                        activityName = activity.name,
                        remainingMs = remaining
                    )
                )
                if (remaining <= 0) break

                when {
                    // 远处慢速轮询: 每秒醒一次即可, 避免长时间空耗电量
                    remaining > 5000 -> {
                        val sleep = minOf(remaining - 4500, 1000L).coerceAtLeast(1L)
                        kotlinx.coroutines.delay(sleep)
                    }
                    // 最后 5 秒高频刷新
                    remaining > 300 -> kotlinx.coroutines.delay(100)
                    // 最后 300ms: 自旋等待(Spin-lock), 不受调度器定时精度影响
                    else -> {
                        while (isRunning && timeSync.getRemainingMs(fireMs) > 0) {
                            // busy wait —— 与桌面版一致, 用 CPU 换毫秒级准时
                        }
                        break
                    }
                }
            }

            if (!isRunning) {
                emit(SniperEvent(type = "stopped", activityId = activity.id, activityName = activity.name, message = "用户取消"))
                return SniperResult(false, "用户取消", windowClosed = false)
            }

            emit(SniperEvent(type = "firing", activityId = activity.id, activityName = activity.name))

            // ---- 2. 并发冲刺与快速重试阶段 ----
            var attempt = 0
            var isSuccess = false
            var finalMessage = ""
            var terminalFailure = false
            var windowClosed = false

            while (isRunning && attempt < maxRetries && !isSuccess && !terminalFailure) {
                // 抢票窗口合规校验(第二道闸门): 每一轮冲刺前检查截止时刻
                if (isTicketWindowClosed()) {
                    windowClosed = true
                    break
                }
                attempt++

                val results = coroutineScope {
                    (1..concurrency).map { workerId ->
                        async(Dispatchers.IO) {
                            val submitStart = System.currentTimeMillis()
                            val outcome = try {
                                val res = api.submitRegistration(
                                    academicId = activity.id,
                                    userId = profile.id,
                                    userName = profile.name,
                                    userCollege = profile.college.orEmpty(),
                                    userGrade = profile.grade.orEmpty(),
                                    registrationTime = TimeUtil.formatClientTime(
                                        java.util.Date(timeSync.getNow())
                                    )
                                )
                                SubmitOutcome(
                                    ok = true,
                                    status = res.status,
                                    code = res.code() ?: res.status,
                                    msg = res.msg(),
                                    workerId = workerId
                                )
                            } catch (e: Exception) {
                                SubmitOutcome(
                                    ok = false,
                                    status = 0,
                                    code = 0,
                                    msg = e.message ?: "请求失败",
                                    workerId = workerId
                                )
                            }
                            outcome
                        }
                    }.map { it.await() }
                }

                val timeNow = TimeUtil.formatClientTime(java.util.Date(timeSync.getNow()))

                for (res in results) {
                    val code = res.code
                    val msg = res.msg.orEmpty()

                    emit(
                        SniperEvent(
                            type = "log", activityId = activity.id, activityName = activity.name,
                            attempt = attempt, maxRetries = maxRetries, workerId = res.workerId,
                            code = code, msg = msg, timeNow = timeNow
                        )
                    )

                    when (classifyResult(code, msg)) {
                        Verdict.Success -> {
                            isSuccess = true
                            finalMessage = msg.ifEmpty { "报名成功" }
                        }
                        Verdict.Final -> {
                            terminalFailure = true
                            if (finalMessage.isEmpty()) finalMessage = msg.ifEmpty { "业务失败 (code $code)" }
                        }
                        Verdict.Retry -> Unit // 继续下一轮
                    }
                    if (isSuccess) break
                }

                if (isSuccess) break
                if (terminalFailure) break

                if (attempt < maxRetries && isRunning) {
                    kotlinx.coroutines.delay(intervalMs)
                }
            }

            return if (isSuccess) {
                emit(
                    SniperEvent(
                        type = "finish", activityId = activity.id, activityName = activity.name,
                        success = true, message = finalMessage
                    )
                )
                runCatching {
                    notifier?.notifySnipeSuccess(activity.name, activity.ticketStart.orEmpty(), finalMessage)
                }
                SniperResult(true, finalMessage, windowClosed = false)
            } else {
                val msg = when {
                    windowClosed && finalMessage.isEmpty() ->
                        "抢票窗口已于 ${activity.ticketEnd.orEmpty()} 截止，已自动停止冲刺"
                    finalMessage.isNotEmpty() -> finalMessage
                    else -> "已达最大重试次数"
                }
                emit(
                    SniperEvent(
                        type = "finish", activityId = activity.id, activityName = activity.name,
                        success = false, message = msg, windowClosed = windowClosed
                    )
                )
                SniperResult(false, msg, windowClosed = windowClosed)
            }
        } finally {
            isRunning = false
            timeSync.unlock()
        }
    }

    private data class SubmitOutcome(
        val ok: Boolean,
        val status: Int,
        val code: Int,
        val msg: String?,
        val workerId: Int
    )
}

data class SniperResult(
    val success: Boolean,
    val message: String,
    val windowClosed: Boolean
)