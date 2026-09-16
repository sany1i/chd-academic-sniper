package com.chd.academicsniper.core

/**
 * 抢票窗口合规闸门(纯函数)。
 *
 * 对应桌面版 `src/webServer.js` 里的 `grabWindowError(activity, allowOverride)`。
 *
 * 为什么抽成纯函数:
 *   闸门相关的问题已经出过两次, 而且两次的表现都不是报错, 而是"开关看起来没用":
 *     1) v1.2.3 只在界面把按钮置灰, 绕过界面直接调接口仍能提交 —— 闸门做在了错误的层;
 *     2) 测试开关的放行被写在 `grabEnded` 分支里, 被排在更前面的 `finished` 分支抢先拦截。
 *   纯函数才能被单测钉死语义, 也才能让「立即测试单发」这类新入口复用同一个闸门,
 *   而不是各自写一份判断(那正是缺陷的来源)。
 *
 * 语义(与桌面版逐条对齐):
 *   · 校方未提供截止时间 → 不限制。绝不能误伤正常抢票。
 *   · 已过截止时间 → 拒绝, 理由可直接展示给用户。
 *   · 拿不到活动详情(activity == null) → 放行(fail-open), 由校方接口给出最终判定。
 *     这一点与桌面版一致: 详情抓取失败属于网络问题, 不该被当成"通道已关闭"。
 *   · allowAfterDeadline(测试开关)为 true 时越过截止限制, 用于联调抢票链路。
 */
object GrabGate {

    /** 拒绝理由的固定前缀。测试与界面文案都依赖它, 改文案时要同步。 */
    const val REASON_PREFIX = "抢票已截止"

    /**
     * @param activity          目标活动; null 表示详情不可得 → 放行
     * @param allowAfterDeadline 测试开关(config.allowGrabAfterDeadline)
     * @return 通过返回 null; 否则返回可直接展示给用户的中文原因
     */
    fun error(activity: Activity?, allowAfterDeadline: Boolean): String? {
        if (activity == null) return null
        // 测试开关: 放行已截止活动, 用于联调抢票链路
        if (allowAfterDeadline) return null
        val end = activity.ticketEndMs ?: return null   // 校方未给截止时间 → 不做限制
        if (System.currentTimeMillis() >= end) {
            return "$REASON_PREFIX（校方截止时间 ${activity.ticketEnd.orEmpty()}），" +
                "校方通道已关闭，无法抢票或捡漏"
        }
        return null
    }
}