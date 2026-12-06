package com.chd.academicsniper.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * 我的票夹与检票查询 —— 对应桌面版 /api/my-tickets 与 /api/ticket-status 两个路由。
 *
 * 两条重要的业务事实:
 *   1. 出勤与学分**一律以官方出勤归档库(QueryPersonalRecords)为准**, 校方未向学生端
 *      开放实时检票流水 —— 因此**绝不能**因为"活动结束了"就把票显示成"已出勤",
 *      提前虚报出勤是误导;
 *   2. 报名状态位 `useState` 的 0 / 1 **含义校方从未公开**, 本模块按原样展示数值、
 *      不做任何解释。实测「刚抢到票」的记录读出来是 0、几天后同一张票又变成 1,
 *      所以任何"0=已退选 / 1=报名有效"的附会都会误导使用者。
 */
class RegistrationService(
    private val api: ActivityApi,
    private val auth: AuthManager,
    private val cache: ActivityCache
) {

    /** 一条报名记录(校方字段较多, 用 JSONObject 包装以便原样呈现) */
    class Registration(val json: JSONObject, val activity: Activity?) {
        val id: String get() = json.strOrEmpty("id")
        val academicId: String get() = json.strOrEmpty("academicId")
        val registrationTime: String? get() = json.str("registrationTime")
        val useState: String? get() = json.str("useState")
        val registrationId: String? get() = json.str("registrationId")

        val name: String get() = activity?.name ?: json.strOrEmpty("academicName")
        val address: String? get() = activity?.address
        val startTime: String? get() = activity?.startTime ?: json.str("academicStarttime")
        val endTime: String? get() = activity?.endTime ?: json.str("academicEndtime")
        val ticketStart: String? get() = activity?.ticketStart
        val ticketEnd: String? get() = activity?.ticketEnd
        val code: String? get() = activity?.code ?: json.str("academicCode")
        val theme: String? get() = activity?.theme
        val inspect: String? get() = activity?.inspectRaw

        val credit: CreditType
            get() = activity?.credit
                ?: Classification.creditOf(name, json.str("academicType"), code)

        fun toJson(): JSONObject = json
    }

    /**
     * 拉取我的报名记录, 并并发回填每条的报名详情
     * (拿到真实底层 useState / registrationTime; 单场失败不影响主列表)。
     */
    suspend fun myTickets(): List<Registration> {
        val res = api.queryMyRegistrations()
        val rowsArr = res.json?.optJSONObject("data")?.optJSONArray("rows")
            ?: res.json?.optJSONArray("rows")
            ?: return emptyList()

        val rawRows = (0 until rowsArr.length()).mapNotNull { rowsArr.optJSONObject(it) }
        val cachedActivities = cache.load()?.activities.orEmpty()

        return coroutineScope {
            rawRows.map { row ->
                async(Dispatchers.IO) {
                    // 并发轻量回填各场报名详情
                    runCatching {
                        val detail = api.queryRegistrationDetail(row.strOrEmpty("id"))
                        if (detail != null) {
                            if (detail.has("useState")) row.put("useState", detail.opt("useState"))
                            if (detail.has("id")) row.put("registrationId", detail.opt("id"))
                            if (detail.has("registrationTime")) {
                                row.put("registrationTime", detail.opt("registrationTime"))
                            }
                            if (detail.has("academicId")) row.put("academicId", detail.opt("academicId"))
                        }
                    }
                    val academicId = row.strOrEmpty("academicId")
                    val act = cachedActivities.firstOrNull { it.id == academicId }
                    Registration(row, act)
                }
            }.awaitAll()
        }
    }

    /**
     * 检票状态查询(只读)。
     * @param registrationId querysignup 返回行的 id(报名记录 ID, **非活动 ID**)
     * @param academicId 可选活动 ID, 用于补查详情
     */
    suspend fun ticketStatus(registrationId: String, academicId: String? = null): TicketStatus {
        var detail: JSONObject? = null
        var detailError: String? = null
        try {
            detail = api.queryRegistrationDetail(registrationId)
            if (detail != null && detail.opt("ChdAcademicRegistration") == null &&
                detail.has("ChdAcademicRegistration")
            ) {
                detail = null
            }
            if (detail == null && !academicId.isNullOrBlank() && academicId != registrationId) {
                detail = api.queryRegistrationDetail(academicId)
            }
            if (detail == null) detailError = "未查询到报名详情"
        } catch (e: Exception) {
            detailError = e.message
        }

        // 是否需要现场检票: 由活动详情的 academicInspect 决定(官方前端同款判据: 值为"是")
        var needInspect: Boolean? = null
        val targetAcademicId = detail?.str("academicId")?.takeIf { it.isNotEmpty() }
            ?: academicId?.takeIf { it.isNotBlank() }
        if (targetAcademicId != null) {
            runCatching {
                val actRes = api.getActivityDetail(targetAcademicId)
                actRes.json?.optJSONObject("data")?.let { d ->
                    needInspect = d.str("academicInspect")?.let { it == "是" }
                }
            }
        }

        return TicketStatus(detail, needInspect, detailError)
    }

    class TicketStatus(
        val detail: JSONObject?,
        val needInspect: Boolean?,
        val error: String?
    ) {
        val useState: String? get() = detail?.str("useState")
        val registrationTime: String? get() = detail?.str("registrationTime")

        /**
         * 报名状态位**按原样展示数值, 不做解释**。
         *
         * 校方从未公开 0 / 1 的含义, 而实测「刚抢到票」的记录读出来是 0、几天后同一张票
         * 又变成 1 —— 附会成「已退选 / 报名记录有效」只会误导(详见 TicketRows.useStateDisplay)。
         * 只有 2 与官方出勤归档库相互印证, 故保留释义。
         *
         * 注: 这里刻意写成属性而不是 `getUseStateLabel()` 函数 —— 函数名会与属性自身的
         * JVM getter 同名而编译冲突(踩过一次)。
         */
        val useStateLabel: String get() = when (useState?.trim()) {
            "0" -> "0 (已报名 · 待检票 / 未检票)"
            "1" -> "1 (已检票 · 现场已签到)"
            "2" -> "2 (已出勤 · 官方已归档)"
            null, "" -> "未知"
            else -> useState.orEmpty()
        }
    }

    data class AttendanceRecord(
        val id: String,
        val academicName: String,
        val academicTheme: String? = null,
        val academicType: String? = null,
        val academicCode: String? = null,
        val startTime: String? = null,
        val endTime: String? = null,
        val remarks: String? = null,
        val isCustom: Boolean = false,
        val academicOrganizer: String? = null,
        val academicLecturer: String? = null,
        val academicAddress: String? = null
    )

    data class AttendanceTypeCount(
        val type: String,
        val count: Int
    )

    data class AttendanceStats(
        val totalAttended: Int,
        val typeCounts: List<AttendanceTypeCount>
    )

    /**
     * 读取校方官方出勤归档库 (QueryPersonalRecords)。
     */
    suspend fun myAttendance(): Pair<AttendanceStats, List<AttendanceRecord>> {
        val res = api.queryPersonalRecords()
        val dataObj = res.json?.optJSONObject("data") ?: return AttendanceStats(0, emptyList()) to emptyList()

        val statArr = dataObj.optJSONArray("STATISTICS")
        val typeCounts = mutableListOf<AttendanceTypeCount>()
        var statTotal = 0
        if (statArr != null) {
            for (i in 0 until statArr.length()) {
                val item = statArr.optJSONObject(i) ?: continue
                val t = item.optString("ACADEMIC_TYPE")
                val c = item.optInt("PERSONTIME", item.optInt("ACADEMIC", 0))
                typeCounts.add(AttendanceTypeCount(t, c))
                statTotal += c
            }
        }

        val rowsArr = dataObj.optJSONObject("DETAILED")?.optJSONArray("rows")
        val records = mutableListOf<AttendanceRecord>()
        if (rowsArr != null) {
            for (i in 0 until rowsArr.length()) {
                val row = rowsArr.optJSONObject(i) ?: continue
                records.add(
                    AttendanceRecord(
                        id = row.optString("id"),
                        academicName = row.optString("academicName"),
                        academicTheme = row.optString("academicTheme").takeIf { it.isNotBlank() },
                        academicType = row.optString("academicType").takeIf { it.isNotBlank() },
                        academicCode = row.optString("academicCode").takeIf { it.isNotBlank() },
                        startTime = row.optString("academicStarttime").takeIf { it.isNotBlank() },
                        endTime = row.optString("academicEndtime").takeIf { it.isNotBlank() },
                        remarks = row.optString("remarks").takeIf { it.isNotBlank() }
                    )
                )
            }
        }

        val total = if (statTotal > 0) statTotal else records.size
        return AttendanceStats(total, typeCounts) to records
    }

    /**
     * 退票申请。
     */
    suspend fun refundTicket(registrationId: String): Pair<Boolean, String> {
        return try {
            val res = api.refundRegistration(registrationId)
            val ok = res.status == 200 && (res.code() == 200 || res.msg().contains("成功"))
            val msg = res.msg().ifEmpty { if (ok) "退票成功" else "退票失败" }
            ok to msg
        } catch (e: Exception) {
            false to (e.message ?: "网络请求失败")
        }
    }

    /**
     * 现场自主打卡核销。
     */
    suspend fun checkInTicket(md5id: String, academicId: String? = null): Pair<Boolean, String> {
        return try {
            val res = api.checkInTicket(md5id, academicId)
            val rawMsg = res.msg()
            val dataObj = res.json?.optJSONObject("data")
            val dataMsg = dataObj?.optString("msg") ?: res.json?.optString("data").orEmpty()
            val combined = if (dataMsg.isNotEmpty() && dataMsg != "null") dataMsg else rawMsg
            val alreadyChecked = combined.contains("已检票")
            val isSuccess = combined.contains("成功") || rawMsg.contains("成功")
            val ok = res.status == 200 && (res.code() == 200 || isSuccess || alreadyChecked)
            val msg = when {
                alreadyChecked -> "您已完成检票（此前已打卡）"
                combined.isNotEmpty() && combined != "null" -> combined
                ok -> "检票成功"
                else -> "检票失败"
            }
            ok to msg
        } catch (e: Exception) {
            false to (e.message ?: "网络请求失败")
        }
    }

    /** 学籍档案页的五维统计(与桌面版逐条对齐) */
    data class ProfileStats(
        val totalTickets: Int,
        val attendedTickets: Int,
        val endedPendingTickets: Int,
        val upcomingTickets: Int,
        val runningTasks: Int
    )

    fun statsOf(
        tickets: List<Registration>,
        attendanceTotal: Int? = null,
        runningTasks: Int = 0
    ): ProfileStats {
        val now = System.currentTimeMillis()
        val total = tickets.size
        // 官方已归档出勤: 优先取自官方归档库 QueryPersonalRecords
        val attended = attendanceTotal ?: tickets.count { it.useState == "2" }

        val endedPending = tickets.count { t ->
            val e = TimeUtil.parseMs(t.endTime)
            val s = TimeUtil.parseMs(t.startTime)
            (e != null && now >= e) || (e == null && s != null && now >= s + 4 * 3600_000L)
        }.coerceAtLeast(0)

        // 统计一律按**活动时间**判定, 不再拿状态位 0/1 当闸门(其含义校方未公开)
        val upcoming = tickets.count { t ->
            val s = TimeUtil.parseMs(t.startTime) ?: return@count false
            s > now
        }

        return ProfileStats(total, attended, endedPending, upcoming, runningTasks)
    }
}