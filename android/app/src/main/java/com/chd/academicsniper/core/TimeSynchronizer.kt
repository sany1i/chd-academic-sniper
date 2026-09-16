package com.chd.academicsniper.core

import kotlinx.coroutines.delay

/**
 * 网络时间对齐 —— 对应桌面版 src/timeSync.js。
 *
 * 为什么必须做这件事:
 *   抢票是"在官方放票那一毫秒发请求"的游戏, 而手机系统时钟与校方服务器
 *   普遍存在几百毫秒到几秒的偏差。若按本机时间倒计时, 请求会在放票窗口
 *   之外发出而"全军覆没"。
 *
 * 算法与桌面版一致: 多次采样, **选取 RTT 最小的一次**作为最精确的偏移估计
 * (RTT 越小, "服务器时间戳到达本机的时刻"误差越小)。
 */
class TimeSynchronizer(private val api: ActivityApi) {

    /** serverTime - localTime, 单位毫秒 */
    @Volatile
    var clockOffset: Long = 0L
        private set

    @Volatile
    var synced: Boolean = false
        private set

    @Volatile
    var rtt: Long = 0L
        private set

    /**
     * 冻结标记: 抢票任务运行期间禁止任何写入。
     * 倒计时与开火时刻全程读取 clockOffset, 运行中被改写会平移开火时刻,
     * 探测失败时更会被归零而彻底失去校准 —— 这是桌面版踩过的坑, 原样保留该保护。
     */
    @Volatile
    var locked: Boolean = false
        private set

    @Volatile
    var lockReason: String = ""
        private set

    fun lock(reason: String = "抢票任务运行中"): Long {
        locked = true
        lockReason = reason
        return clockOffset
    }

    fun unlock() {
        locked = false
        lockReason = ""
    }

    /**
     * 与服务器多次采样对时。
     *
     * @param samples  采样次数
     * @param probe    自定义探测(如 ping); 为空则用活动列表最小请求(getServerDate)
     * @param applyOverride null=按规则决定; false=只测量不写入; true=强制写入(仍受 locked 限制)
     */
    suspend fun sync(
        samples: Int = 8,
        probe: (suspend () -> ProbeResult)? = null,
        applyOverride: Boolean? = null
    ): SyncResult {
        val apply = (applyOverride ?: true) && !locked
        val doProbe: suspend () -> ProbeResult = probe ?: {
            val (serverTime, rttMs) = api.getServerDate()
            ProbeResult(serverTime, rttMs)
        }

        val results = ArrayList<Sample>(samples)
        var probedOk = false
        var lastError: String? = null

        for (i in 0 until samples) {
            try {
                val localBefore = System.currentTimeMillis()
                val r = doProbe()
                val localAfter = System.currentTimeMillis()
                probedOk = true
                val serverTime = r.serverTime
                if (serverTime != null) {
                    // 用请求中点估算本机在"服务器发时间戳那一刻"的读数
                    val localCenter = (localBefore + localAfter) / 2
                    results.add(Sample(serverTime - localCenter, r.rtt))
                }
            } catch (e: Exception) {
                lastError = e.message
            }
            if (i < samples - 1) delay(100)
        }

        if (results.isNotEmpty()) {
            // 取「所有样本 offset 的均值」, 而不是「RTT 最小那一次的单样本」。
            //
            // 为什么改: 既然 Date 头被截断到整秒(见 ChdApi.DATE_TRUNCATION_COMPENSATION_MS),
            // 每次采样的 offset 都带一个 [0,1000) 的相位误差, 它是**独立同分布**的、
            // 与 RTT 大小无关 —— 所以"挑 RTT 最小的那一次"并不能把它挑掉。
            // 实测(4 组独立分组, 每组 8 次)组间标准差:
            //     最小 RTT 单样本 259ms   →   多样本均值 18ms
            // 均值把相位误差平均掉了, 精度提升一个数量级。
            //
            // 注: 实测过"先剔除 RTT 离群值再平均", 反而更差(σ=41ms) ——
            // 离群样本的相位误差并不比别的样本大, 剔除只会白丢样本数。
            val avgOffset = results.map { it.offset }.average().toLong()
            val minRtt = results.minOf { it.rtt }

            if (apply) {
                clockOffset = avgOffset
                rtt = minRtt
                synced = true
            }
            return SyncResult(
                synced = true,
                applied = apply,
                locked = locked,
                lockReason = lockReason.ifEmpty { null },
                reached = probedOk,
                clockOffset = if (apply) clockOffset else avgOffset,
                rtt = minRtt,
                error = lastError
            )
        }

        // 本次一个采样都没成功: 仅在允许写入时才重置偏移
        // (否则"探测失败"会把辛苦校准好的偏移归零, 反而更糟)
        if (apply) {
            clockOffset = 0L
            synced = false
        }

        return SyncResult(
            synced = false,
            applied = apply,
            locked = locked,
            lockReason = lockReason.ifEmpty { null },
            reached = probedOk,
            clockOffset = clockOffset,
            rtt = rtt,
            error = lastError
        )
    }

    /** 当前校准后的服务器时间(毫秒) */
    fun getNow(): Long = System.currentTimeMillis() + clockOffset

    /** 距离目标时刻还剩多少毫秒(可能为负, 表示已过) */
    fun getRemainingMs(targetTimeMs: Long): Long = targetTimeMs - getNow()

    private data class Sample(val offset: Long, val rtt: Long)
}

data class ProbeResult(val serverTime: Long?, val rtt: Long)

data class SyncResult(
    val synced: Boolean,
    val applied: Boolean,
    val locked: Boolean,
    val lockReason: String?,
    val reached: Boolean,
    val clockOffset: Long,
    val rtt: Long,
    val error: String?
)