package com.chd.academicsniper.core

/**
 * 余票标签的展示模型 —— 对应桌面版 `web/index.html` 的余票徽章分支。
 *
 * 桌面版的**每一个**分支都是「标签 + 数字」，形如 `<span>活动已结束</span> 0 / 80 张`；
 * 而手机端此前只渲染标签、**把数字整个丢掉了**，所以已结束的活动整张卡片上
 * 看不到任何票数。这是本次修正的问题。
 *
 * 抽成纯函数的原因与 [CardActions] / [GrabGate] 相同：这类"显示逻辑"已经被改错两次
 * （先是全都显示已抢光，后是只剩标签没有数字），只有纯函数才能用单测把每个分支钉死。
 *
 * ### 数字从哪来（照着桌面版的实测行为对齐，不是猜的）
 *
 * 实测 `activity_cache.json` 的 457 行：456 行已结束，而且**每一行**都带着
 * `remainingVotes` —— 因为桌面版对非活跃(历史)行会把它硬写成 0
 * （`src/activityCache.js`: "历史行(非活跃)与全量同步保持一致: 余票定格为 0"）。
 * 所以桌面端渲染出来是「活动已结束 0 / 总票 100 张」这种形态；那个 0 是
 * **占位符而不是测量值**（历史活动的详情接口压根没被请求过）。
 *
 * 手机端要对齐这个观感，规则见下表：
 *
 * | 情形 | 数字位 |
 * | :--- | :--- |
 * | 已探测到余票 | 真实值 |
 * | **通道已关闭**(活动已结束 / 抢票截止) 且未探测 | `0` —— 与桌面版同形的哨兵值 |
 * | **仍在窗口内**却未探测 | `--` —— **绝不用 0 顶替** |
 *
 * 最后一行是关键的安全边界：窗口内的活动如果拿 0 顶替，就又回到了 v1.2.6 那个
 * "把没探测过的活动谎报成已抢光"的缺陷。所以哨兵值只允许出现在
 * 「通道已关闭」的标签旁边 —— 分支顺序保证了它永远不会和「已抢光」同时出现。
 *
 * 想要真实余票，点卡片上的「查余票」即可（走校方详情接口，两个平台都是同一入口）。
 */
data class VotesLabel(
    /** 状态标签，形如 余票 / 紧张 / 已抢光 / 抢票截止 / 活动已结束 / 未探测 */
    val tag: String,
    /** 余票数字。未探测为 "--"（不是 0） */
    val numerator: String,
    /** 总数部分，形如 "总票 80 张"；总数未知时为 "--" */
    val denominator: String,
    val tone: Tone
) {
    /** 配色语义。具体颜色由界面层决定，核心层不依赖 Compose */
    enum class Tone { Muted, Warn, Ok, Neutral }

    /** 完整文案：「N / 总票 M 张」；总数未知时退化为「N 张」 */
    val text: String
        get() = if (denominator.isEmpty()) "$numerator 张" else "$numerator / $denominator"
}

object VotesLabels {

    /** 与桌面版一致的"紧张"阈值：余票 ≤ 5 张 */
    const val URGENT_THRESHOLD = 5

    /**
     * 分支顺序与桌面版逐条对齐：**先判"通道已关闭"的状态，再判票数**。
     * 顺序不能反 —— 一场已结束且余票为 0 的活动必须显示「活动已结束」，
     * 而不是「已抢光」（这正是 v1.2.6 之前的缺陷形态）。
     */
    fun of(activity: Activity, now: Long = System.currentTimeMillis()): VotesLabel {
        val probed = activity.probedVotes              // null = 从未探测，不等于 0
        val cap = activity.votesCapacity
        val finished = activity.isFinished(now)
        val grabEnded = activity.isGrabEnded(now)

        // 数字位: 探测过就用真实值; 没探测过时, 只有"通道已关闭"才允许用 0 顶替
        // (与桌面版同形); 仍在窗口内的活动一律显示 "--", 不许拿 0 冒充。
        val numerator = probed?.toString()
            ?: if (finished || grabEnded) CLOSED_SENTINEL else UNKNOWN
        val denominator = if (cap > 0) "总票 $cap 张" else "总票 $UNKNOWN"

        return when {
            finished ->
                VotesLabel("活动已结束", numerator, denominator, VotesLabel.Tone.Muted)

            grabEnded ->
                VotesLabel("抢票截止", numerator, denominator, VotesLabel.Tone.Warn)

            probed != null && probed <= 0 ->
                VotesLabel("已抢光", numerator, denominator, VotesLabel.Tone.Muted)

            probed != null && probed <= URGENT_THRESHOLD ->
                VotesLabel("紧张", numerator, denominator, VotesLabel.Tone.Warn)

            probed != null ->
                VotesLabel("余票", numerator, denominator, VotesLabel.Tone.Ok)

            else ->
                VotesLabel("未探测", numerator, denominator, VotesLabel.Tone.Neutral)
        }
    }

    /** 未知值的占位符。与桌面版 fallback 分支里的 `'--'` 保持同一套语汇 */
    const val UNKNOWN = "--"

    /**
     * "通道已关闭且未探测"时使用的数字哨兵值，与桌面版
     * (`activityCache.js` 的 "历史行余票定格为 0") 保持同形。
     */
    const val CLOSED_SENTINEL = "0"
}