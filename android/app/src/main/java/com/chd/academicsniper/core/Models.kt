package com.chd.academicsniper.core

import org.json.JSONArray
import org.json.JSONObject

// ---------------- JSON 取值助手 ----------------
// 校方接口的字段类型并不完全稳定(数字/字符串混用, 空值时给 "" 或 null),
// 因此所有取值都走"宽松 + 兜底"的路径, 与桌面版 JS 的动态取值语义一致。
//
// 注意: 这些是 JSONObject 的扩展函数, 在 Activity/UserProfile 内部必须写成
// json.str(...) —— 显式接收者不能省, 否则会被当成当前类自己的成员而报类型不匹配。

fun JSONObject.str(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key, "")
    return if (v.isEmpty()) null else v
}

/** 必填字符串, 缺失时返回空串(用于展示, 不抛异常) */
fun JSONObject.strOrEmpty(key: String): String = str(key).orEmpty()

fun JSONObject.intOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val raw = optString(key, "")
    if (raw.isEmpty()) return null
    return raw.toDoubleOrNull()?.toInt() ?: optInt(key, 0)
}

fun JSONObject.longOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val raw = optString(key, "")
    if (raw.isEmpty()) return null
    return raw.toDoubleOrNull()?.toLong() ?: optLong(key, 0L)
}

fun JSONObject.boolish(key: String): Boolean =
    str(key)?.let { it == "是" || it.equals("true", true) || it == "1" } ?: false

// ---------------- 活动 ----------------

/**
 * 一场学术活动。
 *
 * 为什么用 JSONObject 包装而不是 26 个字段的 data class:
 *   校方列表接口会整行下发 26 个业务字段, 桌面版是动态读字段的。
 *   包装式实现可以原样保留全部字段(将来校方加字段也不用改模型),
 *   同时 JSON 序列化/反序列化天然可用 —— 持久缓存直接存这个对象即可。
 */
class Activity(val json: JSONObject) {

    constructor(raw: String) : this(JSONObject(raw))

    val id: String
        get() = json.strOrEmpty("id").ifEmpty { json.strOrEmpty("academicId") }

    val name: String get() = json.strOrEmpty("academicName")
    val theme: String? get() = json.str("academicTheme")
    val code: String? get() = json.str("academicCode")
    val type: String? get() = json.str("academicType")
    val lecturer: String? get() = json.str("academicLecturer")
    val organizer: String? get() = json.str("academicOrganizer")
    val introduce: String? get() = json.str("academicIntroduce")
    val photoAddress: String? get() = json.str("academicPhotoaddress")
    val phone: String? get() = json.str("academicPhone")
    val address: String? get() = json.str("academicAddress")
    val area: String? get() = json.str("academicArea")
    val campus: String? get() = json.str("academicCampus")
    val createdTime: String? get() = json.str("createdTime")
    val createdUser: String? get() = json.str("createdUser")

    /** 校方下发的是否需现场扫码检票: "是" / "否" */
    val inspectRaw: String? get() = json.str("academicInspect")
    val needInspect: Boolean get() = inspectRaw == "是"

    val ticketStart: String? get() = json.str("academicTicketStarttime")
    val ticketEnd: String? get() = json.str("academicTicketEndtime")
    val startTime: String? get() = json.str("academicStarttime")
    val endTime: String? get() = json.str("academicEndtime")

    /** 校方下发的配额(初始票量) */
    val votes: Int? get() = json.intOrNull("academicVotes")

    /** 已报名人数 */
    val ybm: Int? get() = json.intOrNull("academicYbm")

    // ---- 本地计算/缓存字段(随缓存一并持久化) ----

    /** 实时余票: null 表示尚未探测过 */
    var remainingVotes: Int?
        get() = json.intOrNull("remainingVotes")
        set(value) {
            if (value == null) json.remove("remainingVotes") else json.put("remainingVotes", value)
        }

    /** 同步时刻的配额快照, 用于拿不到实时余票时兜底 */
    var totalVotes: Int?
        get() = json.intOrNull("totalVotes")
        set(value) {
            if (value == null) json.remove("totalVotes") else json.put("totalVotes", value)
        }

    // ---- 解析后的时间戳(毫秒), 避免各处重复解析 ----
    val ticketStartMs: Long? get() = TimeUtil.parseMs(ticketStart)
    val ticketEndMs: Long? get() = TimeUtil.parseMs(ticketEnd)
    val startMs: Long? get() = TimeUtil.parseMs(startTime)
    val endMs: Long? get() = TimeUtil.parseMs(endTime)

    /**
     * 活动是否已真正结束。
     * 与桌面版 statusOf 一致: 优先看活动结束时间; 缺省时以"开讲后 4 小时"兜底,
     * 避免没有结束时间的活动被永远当作"进行中"。
     */
    fun isFinished(now: Long = System.currentTimeMillis()): Boolean {
        val e = endMs
        if (e != null) return now >= e
        val s = startMs ?: return false
        return now >= s + 4 * 3600_000L
    }

    fun toJson(): JSONObject = json

    override fun toString(): String = "Activity($id, $name)"

    // ️ 刻意**不**重写 equals / hashCode —— 这里用的是"身份相等"。
    //
    // 原先按 id 重写过 equals, 结果踩了一个很隐蔽的坑:
    //   ActivityCache 是**原地修改**行对象的(`updateRowFromDetail` 直接改 json),
    //   而 ViewModel 把缓存视图赋给 `mutableStateOf<List<Activity>>`。Compose 用
    //   structural equality 判断"状态有没有变", 于是「查余票」拿到新余票后重新赋值的
    //   列表与旧列表**相等** → 判定为无变化 → 不重组 → 卡片上的余票永远停在旧值
    //   (用户实测反馈: 点了查余票, 前面的余票/总票纹丝不动)。
    //   实测确认: 连"内容相同但身份不同的新实例"也通知不到 Compose。
    //
    // 改用身份相等后, 只要发布的是新实例(见 ActivityExt.republished), Compose 就一定
    // 看得到变化。需要按 id 查找的地方一律显式写 `it.id == id`
    // (ActivityCache / RegistrationService / HallScreen 都是这么写的)。

    companion object {
        fun listOf(array: JSONArray): List<Activity> =
            (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { Activity(it) }
            }
    }
}

// ---------------- 学生档案 ----------------

/**
 * 学生学籍档案(校方 getUserAcademic 返回的 user 对象)。
 * 字段较多且校方可能增减, 因此同样用 JSONObject 包装。
 */
class UserProfile(val json: JSONObject) {

    val xh: String? get() = json.str("xh") ?: json.str("id")
    val id: String get() = json.strOrEmpty("id").ifEmpty { json.strOrEmpty("xh") }
    val name: String get() = json.strOrEmpty("xm")
    val college: String? get() = json.str("szxy")
    val major: String? get() = json.str("zymc")
    val grade: String? get() = json.str("sznj")
    val className: String? get() = json.str("szbj")
    val enrollDate: String? get() = json.str("rxsj")
    val examMode: String? get() = json.str("ksfs")
    val phone: String? get() = json.str("lxdh")
    val gender: String? get() = json.str("xb")
    val birthDate: String? get() = json.str("csrq")
    val photo: String? get() = json.str("zp")

    override fun toString(): String = "UserProfile($name, $college)"
}