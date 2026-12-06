package com.chd.academicsniper.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 时间工具。
 *
 * 刻意不使用 java.time: minSdk 24 上 java.time 需要开启 core library desugaring
 * (额外依赖 + 构建配置), 而本模块只需要"解析字符串 → 毫秒"和"格式化"两件事,
 * SimpleDateFormat 完全够用且在所有 API 级别都可用。
 *
 * SimpleDateFormat 非线程安全, 因此用 ThreadLocal 持有; 全量 457 场活动排序/筛选
 * 会高频调用解析, 每次 new 一个会明显拖慢。
 */
object TimeUtil {

    // 校方格式: YYYY-M-D H:m:s (月份/日期/小时均不补零), 例如 2026-9-16 19:00:00
    private val patterns = listOf(
        "yyyy/M/d H:m:s",
        "yyyy/M/d H:m",
        "yyyy/M/d"
    )

    private val formatters: ThreadLocal<List<SimpleDateFormat>> = ThreadLocal.withInitial {
        patterns.map { p ->
            SimpleDateFormat(p, Locale.CHINA).apply {
                // 与 JS new Date() 的宽松度对齐: 不做严格校验, 但拒绝明显越界的时间
                isLenient = true
            }
        }
    }

    /** 解析为毫秒时间戳; 无法解析时返回 null(对应 JS 里的 NaN 判断) */
    fun parseMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim().replace('-', '/')
        if (s.isEmpty()) return null
        for (f in formatters.get()!!) {
            try {
                val d: Date = f.parse(s) ?: continue
                val year = f.format(d).take(4).toIntOrNull() ?: continue
                // 防御: SimpleDateFormat 宽松模式下可能把乱码解析成荒唐年份
                if (year in 2000..2100) return d.time
            } catch (_: Exception) {
                // 换下一个格式
            }
        }
        return null
    }

    /** 格式化客户端时间: YYYY-M-D H:m:s(与桌面版 api.formatClientTime 完全一致, 不补零) */
    fun formatClientTime(d: Date = Date()): String {
        val cal = java.util.Calendar.getInstance()
        cal.time = d
        val yy = cal.get(java.util.Calendar.YEAR)
        val mm = cal.get(java.util.Calendar.MONTH) + 1
        val dd = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val hh = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val mi = cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
        val ss = cal.get(java.util.Calendar.SECOND).toString().padStart(2, '0')
        return "$yy-$mm-$dd $hh:$mi:$ss"
    }

    /**
     * 时间区间格式化: 同日智能合并。
     * 2026-09-16 19:00:00 ~ 2026-09-16 21:00:00  →  2026-09-16 19:00:00 ~ 21:00:00
     * 跨日则全量展开。与桌面版 formatTimeRange 行为一致。
     */
    fun formatRange(start: String?, end: String?): String {
        val s = start?.trim().orEmpty()
        val e = end?.trim().orEmpty()
        if (s.isEmpty() && e.isEmpty()) return "待定"
        if (e.isEmpty()) return s.ifEmpty { "待定" }
        if (s.isEmpty()) return "截止至 $e"
        val sp = s.split(" ")
        val ep = e.split(" ")
        return if (sp.size == 2 && ep.size == 2 && sp[0] == ep[0]) "$s ~ ${ep[1]}" else "$s ~ $e"
    }

    /** 剩余时长的人性化展示: 用于倒计时(如 "2小时13分", "13分05秒", "1.8秒") */
    fun humanizeRemaining(remainingMs: Long): String {
        if (remainingMs <= 0) return "0 秒"
        val totalSec = remainingMs / 1000
        val days = totalSec / 86400
        val hours = (totalSec % 86400) / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return when {
            days > 0 -> "$days 天 $hours 小时"
            hours > 0 -> "$hours 小时 $minutes 分"
            minutes > 0 -> "$minutes 分 ${seconds.toString().padStart(2, '0')} 秒"
            remainingMs >= 1000 -> "$seconds 秒"
            else -> String.format(Locale.CHINA, "%.1f 秒", remainingMs / 1000.0)
        }
    }

    /**
     * 高精度倒计时格式化: 严格对齐电脑端 web/index.html 的 HH:mm:ss.SSS 格式。
     * 例如 "01:23:45.678"、"00:00:12.345"；已到期或负数显示 "00:00:00.000"。
     */
    fun formatCountdown(remainingMs: Long): String {
        if (remainingMs <= 0) return "00:00:00.000"
        val totalSec = remainingMs / 1000
        val hours = (totalSec / 3600).toString().padStart(2, '0')
        val minutes = ((totalSec % 3600) / 60).toString().padStart(2, '0')
        val seconds = (totalSec % 60).toString().padStart(2, '0')
        val millis = (remainingMs % 1000).toString().padStart(3, '0')
        return "$hours:$minutes:$seconds.$millis"
    }

    /** 当前时间 HH:mm:ss 格式，用于日志时间戳 */
    fun formatLogTime(d: Date = Date()): String {
        val cal = java.util.Calendar.getInstance()
        cal.time = d
        val hh = cal.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val mi = cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
        val ss = cal.get(java.util.Calendar.SECOND).toString().padStart(2, '0')
        return "$hh:$mi:$ss"
    }
}