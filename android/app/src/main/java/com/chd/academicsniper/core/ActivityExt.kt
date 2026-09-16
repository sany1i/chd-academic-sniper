package com.chd.academicsniper.core

/**
 * Activity 到业务分类的桥接。
 *
 * 分类规则本身是纯函数(见 Classification), 这里只负责把 Activity 的字段喂进去,
 * 这样界面层可以直接写 `activity.credit` / `activity.campusGroup`, 不必到处拼参数。
 */

/** 学分归属 */
val Activity.credit: CreditType
    get() = Classification.creditOf(name, type, code)

/** 校区归类。注意不能叫 campus —— 那个名字已被"校方原始 campus 字段"占用 */
val Activity.campusGroup: String
    get() = Classification.campusOf(address, campus, area)

/** 活动时段(上午/下午/晚上) */
val Activity.period: String
    get() = Classification.periodOf(startTime)

/** 活动状态 */
val Activity.status: Classification.Status
    get() = Classification.statusOf(ticketStartMs, ticketEndMs, startMs, endMs)

/**
 * 已探测到的实时余票。
 * **null 表示"未探测", 不等于 0** —— 历史活动不抓详情(省流量),
 * 若把它当 0 处理, 界面就会把每一场已结束的活动都谎报成"已抢光"。
 */
val Activity.probedVotes: Int?
    get() = remainingVotes

/** 有效配额(分母): 取配额快照与校方配额的较大者, 避免分母出现 0 */
val Activity.votesCapacity: Int
    get() = maxOf(totalVotes ?: 0, votes ?: 0)

/**
 * 余票展示用数值。
 * 只有**确实探测过**才算数; 未探测时退回首屏配额快照仅用于展示"配额 N",
 * 不参与"是否抢光"的判断。
 */
val Activity.displayVotes: Int
    get() = remainingVotes ?: totalVotes ?: votes ?: 0

/** 票是否已抢光: 必须是「已探测到 0」, 未探测一律不算抢光 */
val Activity.isSoldOut: Boolean
    get() = remainingVotes?.let { it <= 0 } ?: false

/**
 * 抢票窗口是否已开启且未截止。
 * 与桌面版 v1.2.3 的合规口径一致: 抢票只允许在
 * [academicTicketStarttime, academicTicketEndtime) 区间内进行。
 */
fun Activity.isGrabWindowOpen(now: Long = System.currentTimeMillis()): Boolean {
    val s = ticketStartMs ?: return false
    val e = ticketEndMs
    return now >= s && (e == null || now < e)
}

/** 抢票是否已截止(无论是否还有余票) */
fun Activity.isGrabEnded(now: Long = System.currentTimeMillis()): Boolean {
    val e = ticketEndMs ?: return false
    return now >= e
}

/** 抢票是否尚未开始 */
fun Activity.isGrabNotStarted(now: Long = System.currentTimeMillis()): Boolean {
    val s = ticketStartMs ?: return false
    return now < s
}

/** 全文检索用的大写/小写归一化串(含学术主题、主讲人、内部代号、地址、电话) */
val Activity.searchHaystack: String
    get() = listOf(
        name, theme, lecturer, organizer, code, address, area, phone
    ).joinToString(" ") { it.orEmpty() }.lowercase()

/**
 * 把一批缓存行发布成**新的包装实例**(共享同一个 JSONObject, 零拷贝、零解析开销)。
 *
 * 为什么必须有这一步:
 *   `Activity` 是身份相等(见 Models.kt 的说明), 而 `ActivityCache` 是**原地修改**行对象的
 *   (`updateRowFromDetail` 直接把新余票写进 json)。若把同一批实例原样发布给
 *   `mutableStateOf`, Compose 判定"列表没变化" → 不重组 → 界面上的余票永远停在旧值。
 *   换一层外壳成本极低(只是分配 450 个小对象), 却能让状态真正发生变化。
 */
fun List<Activity>.republished(): List<Activity> = map { Activity(it.json) }