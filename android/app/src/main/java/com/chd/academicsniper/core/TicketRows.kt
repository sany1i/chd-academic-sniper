package com.chd.academicsniper.core

import org.json.JSONObject

/**
 * 票夹「详情」要展示的行 —— 与桌面版 web/index.html 的【检票状态】弹窗**同一份清单**。
 *
 * 曾经这里把校方接口下发的一百多个原始字段全摊平上屏(报名记录 + 活动记录 + ybmxq 原始报文),
 * 结论是信息量过剩: 真正要看的只有下面这 10 项。桌面版一直只给这 10 项, 手机端现在对齐。
 *
 * 取值口径也照抄桌面版:
 *   · 学籍字段(姓名 / 学号 / 所属学院 / 所在年级)**只有校方 ybmxq 详情接口才下发**,
 *     报名列表接口没有这些键 —— 读不到就整行不显示, 绝不拿本地记录编一个填上;
 *   · `useState` 的措辞带上"活动是否已结束"的上下文: 已结束时写明"出勤待校方核实归档",
 *     否则只写"报名记录有效"。**绝不写成"已出勤"** —— 校方未向学生端开放实时检票流水,
 *     提前虚报出勤会让人以为学分已经到手。
 */
object TicketRows {

    data class Row(val label: String, val value: String)

    // 字段清单与顺序: 与桌面版逐条对齐
    const val CREDIT = "学分认定归属"
    const val REGISTRATION_ID = "报名记录 ID"
    const val ACTIVITY_ID = "活动 ID"
    const val STUDENT_NAME = "学生姓名"
    const val STUDENT_NO = "学号"
    const val COLLEGE = "所属学院"
    const val GRADE = "所在年级"
    const val SUBMIT_TIME = "报名提交时间"
    const val USE_STATE = "报名状态位 (useState)"
    const val INSPECT = "现场检票要求"

    /** 全部 10 项, 顺序即上屏顺序 */
    val LABELS = listOf(
        CREDIT, REGISTRATION_ID, ACTIVITY_ID, STUDENT_NAME, STUDENT_NO,
        COLLEGE, GRADE, SUBMIT_TIME, USE_STATE, INSPECT
    )

    const val UNRECORDED = "未记录"

    /** 一条票据的全部输入。**刻意只收基本类型 + 两个 JSON**, 便于在 JVM 单测里直接钉死 */
    class Input(
        val credit: CreditType,
        val registrationId: String? = null,
        val activityId: String? = null,
        val registrationTime: String? = null,
        val useState: String? = null,
        /** 活动是否已结束 —— 只影响 useState=1 的措辞 */
        val ended: Boolean = false,
        /** 活动列表里的 academicInspect 原值 */
        val inspectRaw: String? = null,
        /** 活动详情接口补查到的现场检票要求 */
        val needInspect: Boolean? = null,
        /** 校方 ybmxq 报名详情报文 */
        val detail: JSONObject? = null,
        /** 报名列表接口的那条记录(兜底) */
        val row: JSONObject? = null
    )

    fun of(input: Input): List<Row> = listOf(
        Row(CREDIT, creditDisplay(input.credit)),
        Row(
            REGISTRATION_ID,
            pick(input.detail, input.row, "id") ?: input.registrationId.orEmpty()
        ),
        Row(
            ACTIVITY_ID,
            pick(input.detail, input.row, "academicId") ?: input.activityId.orEmpty()
        ),
        Row(STUDENT_NAME, pick(input.detail, input.row, "userName").orEmpty()),
        Row(STUDENT_NO, pick(input.detail, input.row, "userId").orEmpty()),
        Row(COLLEGE, pick(input.detail, input.row, "userCollege").orEmpty()),
        Row(GRADE, pick(input.detail, input.row, "userGrade").orEmpty()),
        Row(
            SUBMIT_TIME,
            (input.registrationTime ?: pick(input.detail, input.row, "registrationTime")).orEmpty()
        ),
        Row(
            USE_STATE,
            useStateDisplay(
                input.useState ?: pick(input.detail, input.row, "useState"),
                input.ended
            )
        ),
        Row(INSPECT, inspectDisplay(input.inspectRaw, input.needInspect))
        // 空值整行不显示(桌面版同款 filter): 宁可少一行, 也不要一排"未记录"占满屏幕
    ).filter { it.value.isNotBlank() }

    fun creditDisplay(credit: CreditType): String =
        "${credit.key.icon} ${credit.key.label}（${credit.desc}）"

    /** 报名状态位的中文口径(与桌面版逐字一致) */
    fun useStateDisplay(useState: String?, ended: Boolean): String = when (useState) {
        "0" -> "0 (已退选)"
        "2" -> "2 (已出勤 · 官方已归档)"
        "1" -> if (ended) "1 (报名记录有效 · 出勤待校方核实归档)" else "1 (报名记录有效)"
        null, "" -> UNRECORDED
        else -> useState
    }

    fun inspectDisplay(inspectRaw: String?, needInspect: Boolean?): String = when {
        needInspect == true || inspectRaw == "是" -> "\u26A1 需要现场检票核销"
        needInspect == false || inspectRaw == "否" -> "\u2705 免检票"
        else -> "以主办方要求为准"
    }

    /** 活动是否已结束: 优先看结束时间, 缺失时以开讲后 4 小时兜底(与票夹统计同一口径) */
    fun isEnded(
        startTime: String?,
        endTime: String?,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val s = TimeUtil.parseMs(startTime)
        val e = TimeUtil.parseMs(endTime)
        return (e != null && now >= e) || (e == null && s != null && now >= s + 4 * 3600_000L)
    }

    /** 详情接口优先、报名列表兜底: 取第一个非空白值 */
    private fun pick(detail: JSONObject?, row: JSONObject?, key: String): String? =
        detail?.str(key)?.takeIf { it.isNotBlank() } ?: row?.str(key)?.takeIf { it.isNotBlank() }
}