package com.chd.academicsniper.core

/**
 * 活动卡片右下角操作按钮的状态。
 *
 * 为什么把这个判定从 Composable 里抽成纯函数:
 *   这里曾经出过一个"开关开了却毫无作用"的缺陷 —— 测试模式的放行写在了
 *   `grabEnded` 分支里, 但历史活动**同时**满足 `finished`, 会被排在更前面的
 *   `finished` 分支先拦下并置灰。这类"分支顺序"缺陷靠肉眼看代码很难发现,
 *   抽成纯函数后就能用单测把顺序钉死(`CardActionTest`)。
 */
enum class CardAction {
    /** 已在挂机队列 → 移出挂机 */
    Unqueue,

    /** 测试模式: 越过所有"通道已关闭"的禁用态 */
    TestQueue,

    /** 活动已结束(禁用) */
    Finished,

    /** 抢票已截止(禁用) */
    GrabEnded,

    /** 活动进行中(禁用) */
    Ongoing,

    /** 抢票尚未开始 → 预约抢票 */
    ScheduleGrab,

    /** 放票窗口内且有票 → 立即抢票 */
    InstantGrab,

    /** 放票窗口内但已售罄 → 挂机捡漏 */
    LeakGrab,

    /** 数据缺少抢票时间, 无法判断 → 不显示按钮(与桌面版一致) */
    None
}

object CardActions {

    /**
     * 判定顺序至关重要, 尤其是 `allowTestQueue` 必须排在 finished/grabEnded/ongoing **之前**。
     * 顺序错了的表现是"开关看起来完全无效", 而不是报错。
     */
    fun of(
        queued: Boolean,
        finished: Boolean,
        grabEnded: Boolean,
        ongoing: Boolean,
        grabNotStarted: Boolean,
        inWindow: Boolean,
        soldOut: Boolean,
        allowTestQueue: Boolean
    ): CardAction = when {
        queued -> CardAction.Unqueue

        // ★ 测试模式必须最先判断: 历史活动往往同时满足 finished 与 grabEnded,
        //   若把它塞进 grabEnded 分支里, 会被 finished 分支抢先拦截。
        allowTestQueue && (finished || grabEnded || ongoing) -> CardAction.TestQueue

        finished -> CardAction.Finished
        grabEnded -> CardAction.GrabEnded
        ongoing -> CardAction.Ongoing
        grabNotStarted -> CardAction.ScheduleGrab
        inWindow && soldOut -> CardAction.LeakGrab
        inWindow -> CardAction.InstantGrab
        else -> CardAction.None
    }

    /** 该状态下按钮是否可点击 */
    fun isEnabled(action: CardAction): Boolean = action !in setOf(
        CardAction.Finished, CardAction.GrabEnded, CardAction.Ongoing, CardAction.None
    )
}