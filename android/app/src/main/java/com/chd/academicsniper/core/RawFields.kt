package com.chd.academicsniper.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 把校方接口下发的原始 JSON 摊平成「标签 → 值」列表, 供界面原样展示。
 *
 * 用途: 票夹的「详情」要给出**校方端口获得的全部数据**, 而不是我们自己挑出来的那几个字段。
 * 常见字段译成中文标签, 没收录的键直接显示原始键名 —— 将来校方加字段也会自动出现。
 *
 * 刻意剔除本地派生字段([LOCAL_ONLY]): `remainingVotes` / `totalVotes` 是本机探测到的余票与
 * 配额快照, **不是校方接口下发的**。混进来会让"数据来自校方接口"这句话变得不准确。
 */
object RawFields {

    /** 本地派生字段: 出现在活动 JSON 里, 但并非校方下发, 展示时必须剔除 */
    private val LOCAL_ONLY = setOf("remainingVotes", "totalVotes")

    /** 嵌套层级上限: 只摊平两层, 再深就整体按 JSON 文本显示 */
    private const val MAX_DEPTH = 2

    private val LABELS = mapOf(
        // ---- 活动字段(校方活动列表接口下发) ----
        "id" to "活动 ID",
        "academicName" to "活动名称",
        "academicTheme" to "学术主题",
        "academicCode" to "内部编号",
        "academicType" to "活动类别",
        "academicLecturer" to "主讲专家",
        "academicOrganizer" to "举办单位",
        "academicPhone" to "咨询电话",
        "academicAddress" to "活动地点",
        "academicArea" to "校区",
        "academicCampus" to "校区(原始)",
        "academicInspect" to "现场检票要求",
        "academicVotes" to "票数(校方字段)",
        "academicYbm" to "已报名人数",
        "academicTicketStarttime" to "抢票开始时间",
        "academicTicketEndtime" to "抢票截止时间",
        "academicStarttime" to "活动开始时间",
        "academicEndtime" to "活动结束时间",
        "academicIntroduce" to "讲座介绍",
        "academicPhotoaddress" to "海报地址",
        "createdTime" to "录入时间",
        "createdUser" to "录入人",
        // ---- 报名记录字段(校方报名接口下发) ----
        "academicId" to "活动 ID",
        "registrationTime" to "报名提交时间",
        "registrationId" to "报名记录 ID",
        "useState" to "报名状态位",
        "userId" to "学号",
        "userName" to "学生姓名",
        "userCollege" to "所属学院",
        "userGrade" to "所在年级",
        "userPhone" to "联系电话",
        "userEmail" to "电子邮箱"
    )

    data class Field(val label: String, val key: String, val value: String)

    fun of(json: JSONObject?, skip: Set<String> = emptySet()): List<Field> =
        flatten(json, skip, depth = 0)

    private fun flatten(json: JSONObject?, skip: Set<String>, depth: Int): List<Field> {
        if (json == null) return emptyList()
        val out = ArrayList<Field>()
        for (key in json.keys()) {
            if (key in LOCAL_ONLY || key in skip) continue
            val raw = json.opt(key) ?: continue
            if (raw === JSONObject.NULL) continue

            when (raw) {
                is JSONObject -> {
                    // 嵌套对象: 能认出来的键就地摊平; 认不出来且还有层级的, 整体按 JSON 文本显示
                    val nested = flatten(raw, emptySet(), depth + 1)
                    if (nested.isEmpty()) continue
                    val known = LABELS.containsKey(key)
                    if (!known && depth + 1 < MAX_DEPTH) {
                        // 父键本身没收录 → 用"父键"做分组标签也无意义, 直接把子字段平铺出来
                        out.addAll(nested)
                    } else {
                        out.add(Field(label = LABELS[key] ?: key, key = key, value = nested.joinToString("；") { "${it.label}=${it.value}" }))
                    }
                }

                is JSONArray -> {
                    if (raw.length() == 0) continue
                    out.add(Field(label = LABELS[key] ?: key, key = key, value = raw.toString()))
                }

                else -> {
                    val text = raw.toString().trim()
                    if (text.isEmpty()) continue          // 空值不展示, 免得一堆空行
                    out.add(Field(label = LABELS[key] ?: key, key = key, value = text))
                }
            }
        }
        // 收录过的字段排前面, 未收录的键名排后面
        return out.sortedBy { if (LABELS.containsKey(it.key)) 0 else 1 }
    }

    /** 报名状态位的中文口径(与桌面版一致) */
    fun useStateLabel(useState: String?): String = when (useState) {
        "2" -> "官方已归档出勤"
        "1" -> "报名有效 · 出勤待核定"
        "0" -> "已退选 / 初始状态"
        else -> "未知"
    }
}