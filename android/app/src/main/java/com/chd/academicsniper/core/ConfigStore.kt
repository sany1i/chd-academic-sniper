package com.chd.academicsniper.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * 配置存储 —— 对应桌面版的 config.json。
 *
 * 默认值与出厂便携包保持一致(advanceMs=120 / intervalMs=150 / maxRetries=35 /
 * concurrency=5 / cacheTtlMinutes=120 / liveVotes=true),
 * 这样从桌面版迁移过来的使用习惯不会突然变化。
 *
 * 用 SharedPreferences 而不是自己写 JSON 文件: 配置项少且都是标量,
 * 系统自带实现天然免疫"写一半断电导致配置文件损坏"的问题。
 */
class ConfigStore(context: Context) {

    val prefs: SharedPreferences = context.getSharedPreferences("sniper_config", Context.MODE_PRIVATE)

    companion object {
        const val DEFAULT_BASE_URL = "https://xshd.chd.edu.cn/teunk"
        const val DEFAULT_ADVANCE_MS = 500
        const val DEFAULT_INTERVAL_MS = 150
        const val DEFAULT_MAX_RETRIES = 35
        const val DEFAULT_CONCURRENCY = 5
        const val DEFAULT_CACHE_TTL_MINUTES = 120
        const val DEFAULT_WATCHER_INTERVAL_MINUTES = 60
    }

    /** 登录凭证(JWT)。空串表示尚未绑定 */
    var token: String
        get() = prefs.getString("token", "").orEmpty()
        set(v) = prefs.edit { putString("token", v) }

    val hasToken: Boolean get() = token.isNotEmpty()

    var baseUrl: String
        get() = prefs.getString("baseUrl", DEFAULT_BASE_URL).orEmpty().ifEmpty { DEFAULT_BASE_URL }
        set(v) = prefs.edit { putString("baseUrl", v.trim().trimEnd('/')) }

    /**
     * 提前冲刺量(ms): 在官方放票时刻之前多久开始发请求。
     * 手机端网络延迟较高（通常 100~300ms），默认调高至 500ms 确保新手无需手动调参即可稳妥命中开票瞬间。
     */
    var advanceMs: Int
        get() {
            val v = prefs.getInt("advanceMs", DEFAULT_ADVANCE_MS)
            return if (v == 120 || v == 350) DEFAULT_ADVANCE_MS else v
        }
        set(v) = prefs.edit { putInt("advanceMs", v.coerceIn(0, 5000)) }

    /** 冲刺轮次间隔(ms) */
    var intervalMs: Int
        get() = prefs.getInt("intervalMs", DEFAULT_INTERVAL_MS)
        set(v) = prefs.edit { putInt("intervalMs", v.coerceIn(20, 2000)) }

    /** 最大冲刺轮数。35 轮 × 150ms ≈ 5.2 秒覆盖窗口 */
    var maxRetries: Int
        get() = prefs.getInt("maxRetries", DEFAULT_MAX_RETRIES)
        set(v) = prefs.edit { putInt("maxRetries", v.coerceIn(1, 200)) }

    /** 每轮并发请求数 */
    var concurrency: Int
        get() = prefs.getInt("concurrency", DEFAULT_CONCURRENCY)
        set(v) = prefs.edit { putInt("concurrency", v.coerceIn(1, 20)) }

    /** 活动缓存有效期(分钟) */
    var cacheTtlMinutes: Int
        get() = prefs.getInt("cacheTtlMinutes", DEFAULT_CACHE_TTL_MINUTES)
        set(v) = prefs.edit { putInt("cacheTtlMinutes", v.coerceIn(1, 1440)) }

    /** 是否为活跃活动抓取实时余票 */
    var liveVotes: Boolean
        get() = prefs.getBoolean("liveVotes", true)
        set(v) = prefs.edit { putBoolean("liveVotes", v) }

    /** 抢票成功/失败时推送的 Webhook 地址(可空) */
    var webhookUrl: String
        get() = prefs.getString("webhookUrl", "").orEmpty()
        set(v) = prefs.edit { putString("webhookUrl", v.trim()) }

    /** 抢票任务运行期间保持屏幕常亮(仅在前台界面生效) */
    var keepScreenOnWhileSniping: Boolean
        get() = prefs.getBoolean("keepScreenOnWhileSniping", true)
        set(v) = prefs.edit { putBoolean("keepScreenOnWhileSniping", v) }

    /** 抢票任务运行期间发出常驻通知(前台服务) */
    var foregroundService: Boolean
        get() = prefs.getBoolean("foregroundService", true)
        set(v) = prefs.edit { putBoolean("foregroundService", v) }

    /**
     * 测试开关: 允许对「抢票已截止」的活动挂机。
     *
     * 默认关闭 —— 抢票仅允许在合法放票窗口期内进行, 截止后校方通道已关闭,
     * 无论是否有退票回流余票都无法提交, 继续冲刺只会产生无效请求。
     *
     * 开启后活动大厅里「抢票已截止」的活动会变成可点击的「加入测试队列」,
     * 用来联调抢票链路(开火 → 判定结果 → 重试 → 收尾) ——
     * 平时几乎没有活动处于放票窗口内, 不开这个开关就没法测。**测完请关掉。**
     */
    var allowGrabAfterDeadline: Boolean
        get() = prefs.getBoolean("allowGrabAfterDeadline", false)
        set(v) = prefs.edit { putBoolean("allowGrabAfterDeadline", v) }

    /** 一次性清空(用于"退出登录") */
    fun clearAll() = prefs.edit { clear() }

    /**
     * 上次校园登录用过的学号。
     * 只记住学号, **绝不保存密码** —— 密码多打一次的成本,
     * 远小于把学校账号密码长期留在手机上的风险。
     */
    var lastLoginId: String
        get() = prefs.getString("lastLoginId", "").orEmpty()
        set(v) = prefs.edit { putString("lastLoginId", v.trim()) }

    // ================= 后台低功耗活动巡检配置 =================

    /** 是否开启后台静默活动巡检 */
    var activityWatcherEnabled: Boolean
        get() = prefs.getBoolean("activityWatcherEnabled", false)
        set(v) = prefs.edit { putBoolean("activityWatcherEnabled", v) }

    /** 后台活动巡检间隔(分钟)，默认 60 分钟，最低 15 分钟 (Android JobScheduler 系统底线) */
    var activityWatcherIntervalMinutes: Int
        get() {
            val v = prefs.getInt("activityWatcherIntervalMinutes", DEFAULT_WATCHER_INTERVAL_MINUTES)
            return if (v == 15 && !prefs.getBoolean("user_customized_watcher_interval", false)) {
                DEFAULT_WATCHER_INTERVAL_MINUTES
            } else v
        }
        set(v) {
            prefs.edit {
                putInt("activityWatcherIntervalMinutes", v.coerceIn(15, 120))
                putBoolean("user_customized_watcher_interval", true)
            }
        }

    /** 已知的活动 ID 集合(用于对比是否有新发布的活动) */
    var knownActivityIds: Set<String>
        get() = prefs.getStringSet("knownActivityIds", emptySet()) ?: emptySet()
        set(v) = prefs.edit { putStringSet("knownActivityIds", v) }

    /** 上次巡检时间戳 */
    var watcherLastCheckTime: Long
        get() = prefs.getLong("watcherLastCheckTime", 0L)
        set(v) = prefs.edit { putLong("watcherLastCheckTime", v) }

    /** 累计巡检次数 */
    var watcherCheckCount: Int
        get() = prefs.getInt("watcherCheckCount", 0)
        set(v) = prefs.edit { putInt("watcherCheckCount", v) }

    /** 重置已知活动基线 */
    fun resetKnownActivityIds() = prefs.edit {
        remove("knownActivityIds")
        remove("watcherCheckCount")
        remove("watcherLastCheckTime")
    }
}