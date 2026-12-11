package com.chd.academicsniper.core

import java.util.Calendar
import java.util.Locale

/**
 * 校园群聊/公告通知智能解析器（供「手动记录」一键智能粘贴使用）。
 *
 * 针对常见的 QQ/微信学院讲座、博士论坛、科创实践通知文本，自动提取：
 * 活动名称、类别、活动时间（归一化为 yyyy-MM-dd HH:mm）、主办单位、主讲人、学术主题、地点与备注。
 * 纯函数无 Android 依赖，便于单元测试回归。
 */
object NoticeParser {

    data class ParsedNotice(
        val name: String = "",
        val type: String? = null,
        val startTime: String = "",
        val organizer: String = "",
        val lecturer: String = "",
        val theme: String = "",
        val address: String = "",
        val remarks: String = ""
    ) {
        val hasAnyField: Boolean
            get() = name.isNotEmpty() || startTime.isNotEmpty() || organizer.isNotEmpty() ||
                lecturer.isNotEmpty() || theme.isNotEmpty() || address.isNotEmpty() || remarks.isNotEmpty()
    }

    /** 已知字段前缀（兼容键名内插入空格，如「主 讲 人：」），用于切分同一行用空白拼在一起的多字段 */
    private val INLINE_FIELD_SPLIT_REGEX = Regex(
        """(?<=[^\n])\s+(?=(?:活动名称|讲座名称|报告名称|会议名称|活动主题|讲座主题|报告主题|报告题目|讲座题目|主题|题目|主\s*讲\s*人|主讲嘉宾|主讲专家|报\s*告\s*人|汇\s*报\s*人|演\s*讲\s*人|分\s*享\s*人|讲\s*师|主\s*办\s*单\s*位|主\s*办\s*方|主\s*办\s*学\s*院|主\s*办|承\s*办\s*单\s*位|承\s*办|举\s*办\s*单\s*位|讲\s*座\s*时\s*间|活\s*动\s*时\s*间|报\s*告\s*时\s*间|会\s*议\s*时\s*间|时\s*间|讲\s*座\s*地\s*点|活\s*动\s*地\s*点|报\s*告\s*地\s*点|会\s*议\s*地\s*点|地\s*点|地\s*址|备\s*注|注\s*意\s*事\s*项|温\s*馨\s*提\s*示)\s*[：:])"""
    )

    private val KV_LINE_REGEX = Regex("""^([^：:\n]{1,14}?)\s*[：:]\s*(.+)$""")

    private val QUOTED_NOTICE_TITLE_REGEX = Regex(
        """关于(?:举办|开展|召开|举行|举办第[^“"「『《【]*?)?[“"「『《【]([^”"」』》】“\n]{2,40})[”"」』》】“](?:.*?)的通知"""
    )
    private val PLAIN_NOTICE_TITLE_REGEX = Regex(
        """关于(?:举办|开展|召开|举行)?(.{2,36}?)(?:活动|讲座|报告)?的通知"""
    )
    private val BRACKET_TITLE_REGEX = Regex("""^[【\[《「“]([^】\]》」”\n]{2,36})[】\]》」”]$""")

    private val LEADING_DECORATION_REGEX = Regex("""^[\s•·▪▸▶\-—*⚠️⚠❗📌📅📍👤🎤🏛️🕒⏰💡🔔✅]+""")

    private val FULL_DATE_REGEX = Regex("""(20\d{2})\s*[年\-/.]\s*(\d{1,2})\s*[月\-/.]\s*(\d{1,2})\s*[日号]?""")
    private val MD_DATE_CN_REGEX = Regex("""(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?""")
    private val MD_DATE_NUM_REGEX = Regex("""(?<!\d)(\d{1,2})[./](\d{1,2})(?!\d)""")

    private val TIME_COLON_REGEX = Regex("""(上午|早上|清晨|中午|下午|傍晚|晚上|晚|AM|PM|am|pm)?\s*(\d{1,2})\s*[：:]\s*(\d{1,2})""")
    private val TIME_DIAN_REGEX = Regex("""(上午|早上|清晨|中午|下午|傍晚|晚上|晚)?\s*(\d{1,2})\s*[点时](?:(半)|(\d{1,2})\s*分?)?""")

    fun parse(
        raw: String,
        refYear: Int = Calendar.getInstance().get(Calendar.YEAR),
        refMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1
    ): ParsedNotice {
        val cleaned = raw.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (cleaned.isEmpty()) return ParsedNotice()

        // 把同一行用多个空格拼接的多个「键：值」拆成独立行
        val expanded = cleaned.replace(INLINE_FIELD_SPLIT_REGEX, "\n")
        val lines = expanded.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        var explicitName = ""
        var headerName = ""
        var theme = ""
        var lecturer = ""
        var organizer = ""
        var rawTime = ""
        var address = ""
        val remarksList = mutableListOf<String>()

        for (rawLine in lines) {
            // 优先检测「关于“xxx”的通知」类标题行
            val quotedTitle = QUOTED_NOTICE_TITLE_REGEX.find(rawLine)?.groupValues?.get(1)?.trim()
            if (!quotedTitle.isNullOrEmpty()) {
                if (headerName.isEmpty()) headerName = quotedTitle
                continue
            }
            if (rawLine.startsWith("关于") && rawLine.contains("通知")) {
                val plainTitle = PLAIN_NOTICE_TITLE_REGEX.find(rawLine)?.groupValues?.get(1)
                    ?.trim()?.trim('“', '”', '"', '「', '」', '《', '》', '【', '】')
                if (!plainTitle.isNullOrEmpty() && headerName.isEmpty()) {
                    headerName = plainTitle
                }
                continue
            }

            // 识别警告/签到等备注行（如 ⚠️现场会有签到签退…）
            if (rawLine.startsWith("⚠") || rawLine.startsWith("❗") || rawLine.startsWith("💡")) {
                val note = rawLine.replace(LEADING_DECORATION_REGEX, "").trim()
                if (note.isNotEmpty()) remarksList += note
                continue
            }

            val stripped = rawLine.replace(LEADING_DECORATION_REGEX, "").trim()
            if (stripped.isEmpty()) continue

            val kv = KV_LINE_REGEX.matchEntire(stripped)
            if (kv != null) {
                val key = kv.groupValues[1].replace(Regex("""\s+"""), "")
                val value = kv.groupValues[2].trim()
                if (value.isNotEmpty()) {
                    when (key) {
                        "活动名称", "讲座名称", "报告名称", "会议名称", "名称" ->
                            if (explicitName.isEmpty()) explicitName = value
                        "报告主题", "讲座主题", "活动主题", "报告题目", "讲座题目", "题目", "主题" ->
                            if (theme.isEmpty()) theme = value
                        "主讲人", "主讲嘉宾", "主讲专家", "报告人", "汇报人", "演讲人", "分享人", "讲师", "主讲" ->
                            if (lecturer.isEmpty()) lecturer = value
                        "主办单位", "主办方", "主办学院", "主办", "承办单位", "承办", "举办单位", "学院" ->
                            if (organizer.isEmpty()) organizer = value
                        "讲座时间", "活动时间", "报告时间", "会议时间", "时间" ->
                            if (rawTime.isEmpty()) rawTime = value
                        "讲座地点", "活动地点", "报告地点", "会议地点", "地点", "地址" ->
                            if (address.isEmpty()) address = value
                        "腾讯会议", "会议号" ->
                            if (address.isEmpty()) address = "$key $value"
                        "备注", "注意事项", "温馨提示", "提示", "说明" ->
                            remarksList += value
                        else -> {
                            // 未识别键名但可能是带冒号的通知标题
                            if (key.contains("通知") && headerName.isEmpty()) {
                                headerName = value
                            }
                        }
                    }
                    continue
                }
            }

            // 方括号/书名号独占行标题，如【机械学院学术讲座】
            val bracketTitle = BRACKET_TITLE_REGEX.matchEntire(stripped)?.groupValues?.get(1)?.trim()
            if (!bracketTitle.isNullOrEmpty() && headerName.isEmpty()) {
                headerName = bracketTitle
                continue
            }

            // 签到/注意类非键值行自动归入备注
            if (stripped.startsWith("注意") || stripped.startsWith("提示") ||
                stripped.contains("签到") || stripped.contains("签退")
            ) {
                remarksList += stripped
            } else if (headerName.isEmpty() && stripped.length in 2..36 && !stripped.endsWith("：") && !stripped.endsWith(":")) {
                headerName = stripped
            }
        }

        val finalName = when {
            explicitName.isNotEmpty() -> explicitName
            headerName.isNotEmpty() -> headerName
            theme.isNotEmpty() -> theme
            else -> ""
        }
        val finalTheme = if (theme.isNotEmpty() && theme != finalName) theme else ""
        val parsedTime = parseDateTime(rawTime.ifEmpty { cleaned }, refYear, refMonth)
        val inferredType = inferCategory(cleaned)

        return ParsedNotice(
            name = finalName,
            type = inferredType,
            startTime = parsedTime,
            organizer = organizer,
            lecturer = lecturer,
            theme = finalTheme,
            address = address,
            remarks = remarksList.distinct().joinToString("；")
        )
    }

    /** 推断活动类别预设（对齐 CUSTOM_TYPE_PRESETS） */
    internal fun inferCategory(fullText: String): String {
        val text = fullText.lowercase(Locale.ROOT)
        return when {
            listOf("科创", "实践活动", "青咖", "沙龙", "创新创业", "竞赛", "社会实践").any { text.contains(it) } ->
                "科创实践活动"
            listOf("校级讲座", "长安大讲堂", "虹学讲堂", "“虹”学讲堂", "校级").any { text.contains(it) } ->
                "校级讲座"
            listOf("院级", "博士论坛", "讲坛", "讲座", "学术报告", "报告主题", "论坛").any { text.contains(it) } ->
                "院级讲座"
            else -> "院级讲座"
        }
    }

    /** 解析常见中文日期时间并归一化为 yyyy-MM-dd HH:mm（仅有日期时返回 yyyy-MM-dd） */
    internal fun parseDateTime(
        text: String,
        refYear: Int = Calendar.getInstance().get(Calendar.YEAR),
        refMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1
    ): String {
        if (text.isBlank()) return ""

        var year: Int? = null
        var month: Int? = null
        var day: Int? = null

        val fullMatch = FULL_DATE_REGEX.find(text)
        if (fullMatch != null) {
            year = fullMatch.groupValues[1].toIntOrNull()
            month = fullMatch.groupValues[2].toIntOrNull()
            day = fullMatch.groupValues[3].toIntOrNull()
        } else {
            val mdMatch = MD_DATE_CN_REGEX.find(text) ?: MD_DATE_NUM_REGEX.find(text)
            if (mdMatch != null) {
                val m = mdMatch.groupValues[1].toIntOrNull()
                val d = mdMatch.groupValues[2].toIntOrNull()
                if (m != null && m in 1..12 && d != null && d in 1..31) {
                    month = m
                    day = d
                    // 跨年智能推算：12月看到1月通知 → 下一年；1月看到12月通知 → 上一年
                    year = when {
                        refMonth == 12 && m == 1 -> refYear + 1
                        refMonth == 1 && m == 12 -> refYear - 1
                        else -> refYear
                    }
                }
            }
        }

        if (year == null || month == null || day == null || month !in 1..12 || day !in 1..31) {
            return ""
        }

        // 解析时刻（兼容「下午19：00」「晚上7点半」「14:30-16:30」「上午9点15分」等）
        var hour: Int? = null
        var minute: Int? = null

        val colonMatch = TIME_COLON_REGEX.find(text)
        if (colonMatch != null) {
            val period = colonMatch.groupValues[1]
            val h = colonMatch.groupValues[2].toIntOrNull()
            val min = colonMatch.groupValues[3].toIntOrNull()
            if (h != null && h in 0..23 && min != null && min in 0..59) {
                hour = adjustHourForPeriod(h, period)
                minute = min
            }
        } else {
            val dianMatch = TIME_DIAN_REGEX.find(text)
            if (dianMatch != null) {
                val period = dianMatch.groupValues[1]
                val h = dianMatch.groupValues[2].toIntOrNull()
                val isHalf = dianMatch.groupValues[3] == "半"
                val min = if (isHalf) 30 else (dianMatch.groupValues[4].toIntOrNull() ?: 0)
                if (h != null && h in 0..23 && min in 0..59) {
                    hour = adjustHourForPeriod(h, period)
                    minute = min
                }
            }
        }

        val datePart = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        return if (hour != null && minute != null) {
            String.format(Locale.US, "%s %02d:%02d", datePart, hour, minute)
        } else {
            datePart
        }
    }

    private fun adjustHourForPeriod(hour: Int, period: String): Int {
        val p = period.trim().lowercase(Locale.ROOT)
        // 若本身已采用 24 小时制（如「下午19：00」），直接保留原值绝不重复 +12
        if (hour >= 12) return hour
        return when (p) {
            "下午", "傍晚", "晚上", "晚", "pm" -> if (hour in 1..11) hour + 12 else hour
            else -> hour
        }
    }
}
