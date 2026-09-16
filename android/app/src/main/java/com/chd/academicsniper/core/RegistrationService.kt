package com.chd.academicsniper.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * 我的票夹与检票查询 —— 对应桌面版 /api/my-tickets 与 /api/ticket-status 两个路由。
 *
 * 一条重要的业务事实(桌面版 v1.2.3 专门纠正过, 这里原样保留):
 *   校方底层 `useState: 1` 仅代表【报名记录有效】。活动结束后, 无论学生是否到场检票,
 *   该字段都保持为 1。因此**绝不能**因为"活动结束了"就把它显示成"已出勤"——
 *   出勤有效者要等主办方核对签到名单归档后才变更为 2。提前虚报出勤是误导。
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

        /** useState 的业务释义。刻意不做推测性解释: 1 不代表已出勤 */
        val useStateLabel: String
            get() = when (useState) {
                "2" -> "2 (已出勤 · 官方已归档)"
                "1" -> "1 (报名记录有效 · 待主办方核对归档)"
                "0" -> "0 (已退选 / 初始)"
                null -> "未知"
                else -> useState.orEmpty()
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

    fun statsOf(tickets: List<Registration>, runningTasks: Int): ProfileStats {
        val now = System.currentTimeMillis()
        val total = tickets.size
        val attended = tickets.count { it.useState == "2" }

        val endedPending = tickets.count { t ->
            if (t.useState != "1") return@count false
            val e = TimeUtil.parseMs(t.endTime)
            val s = TimeUtil.parseMs(t.startTime)
            (e != null && now >= e) || (e == null && s != null && now >= s + 4 * 3600_000L)
        }

        val upcoming = tickets.count { t ->
            if (t.useState != "1") return@count false
            val s = TimeUtil.parseMs(t.startTime) ?: return@count false
            s > now
        }

        return ProfileStats(total, attended, endedPending, upcoming, runningTasks)
    }
}