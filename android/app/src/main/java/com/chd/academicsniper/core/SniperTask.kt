package com.chd.academicsniper.core

/**
 * 单场活动的抢票任务快照(供界面展示挂机队列)。
 */
data class SniperTask(
    val activityId: String,
    val activityName: String,
    val ticketStart: String?,
    val ticketEnd: String?,
    val startedAt: Long,
    @Volatile var phase: Phase = Phase.Countdown,
    @Volatile var lastMessage: String = "",
    @Volatile var attempts: Int = 0,
    @Volatile var remainingMs: Long = 0L,
    @Volatile var success: Boolean = false
) {
    enum class Phase { Countdown, Firing, Retrying, Success, Failed, Stopped }
}

/**
 * 抢票事件。对应桌面版经 SSE 推给前端的那一组事件。
 */
data class SniperEvent(
    val type: String,
    val activityId: String? = null,
    val activityName: String? = null,
    val remainingMs: Long? = null,
    val attempt: Int? = null,
    val maxRetries: Int? = null,
    val workerId: Int? = null,
    val code: Int? = null,
    val msg: String? = null,
    val timeNow: String? = null,
    val success: Boolean? = null,
    val message: String? = null,
    val windowClosed: Boolean = false
)