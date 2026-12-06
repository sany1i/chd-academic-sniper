package com.chd.academicsniper.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 通知器 —— 对应桌面版 src/notifier.js, 并补充了移动端才有的本地通知。
 *
 * 抢票是"人不在屏幕前也要有结果"的场景, 所以两条腿都要:
 *   · 本地通知: 手机端的即时反馈(桌面版靠浏览器页面, 手机上一旦切走就看不到)
 *   · Webhook: 与桌面版共用同一份配置, 可推到微信/钉钉/飞书机器人
 */
class Notifier(
    private val context: Context,
    private val config: ConfigStore
) {

    companion object {
        const val CHANNEL_SNIPE = "snipe_result"
        const val CHANNEL_TASK = "snipe_task"
        const val CHANNEL_NEW_ACTIVITY = "new_activity_alert"
        const val CHANNEL_WATCHER = "activity_watcher"
        private const val NOTIFY_ID_RESULT = 1001
        private const val NOTIFY_ID_WATCHER = 1002
    }

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return

        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SNIPE,
                "抢票结果",
                // 结果通知必须是 HIGH: 抢票成功需要立刻引起注意
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "抢票成功 / 失败的即时提醒" }
        )

        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TASK,
                "挂机任务状态",
                // 常驻任务通知用 LOW: 不响不震, 只在通知栏静静待着
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "挂机倒计时进行中的常驻提示" }
        )

        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NEW_ACTIVITY,
                "活动上新提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "发现校方发布新讲座/活动时的弹窗与响铃提醒"
                enableVibration(true)
            }
        )

        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WATCHER,
                "后台活动巡检状态",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "后台低功耗静默巡检进行中的常驻提示"
            }
        )
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 抢票成功: 本地通知 + Webhook */
    suspend fun notifySnipeSuccess(activityName: String, ticketStart: String, resultMessage: String) {
        showResultNotification(
            title = "抢票成功",
            body = "$activityName\n$resultMessage",
            highPriority = true
        )
        pushWebhook(
            "【长安大学抢票成功】",
            "恭喜！成功抢到学术活动门票！\n\n- 活动名称: $activityName\n- 放票时间: $ticketStart\n- 结果: $resultMessage"
        )
    }

    /** 抢票失败/截止: 只做本地通知, 不推 Webhook(避免刷屏) */
    suspend fun notifySnipeFailure(activityName: String, reason: String) {
        showResultNotification(
            title = "抢票未成功",
            body = "$activityName\n$reason",
            highPriority = false
        )
    }

    private fun showResultNotification(title: String, body: String, highPriority: Boolean) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SNIPE)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFY_ID_RESULT, notification)
        }
    }

    /** 推送 Webhook(与桌面版 config.webhookUrl 同一套配置) */
    suspend fun pushWebhook(title: String, body: String) = withContext(Dispatchers.IO) {
        val url = config.webhookUrl
        if (url.isBlank()) return@withContext
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val payload = org.json.JSONObject().apply {
                put("msgtype", "text")
                put("text", org.json.JSONObject().put("content", "$title\n$body"))
                put("title", title)
                put("content", body)
            }.toString()
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            conn.disconnect()
        }
        Unit
    }

    /** 挂机任务常驻通知(前台服务用) */
    fun buildTaskNotification(title: String, text: String): android.app.Notification =
        NotificationCompat.Builder(context, CHANNEL_TASK)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /** 新活动上新通知(高优先级、带声音振动与点击跳转) */
    fun notifyNewActivities(activities: List<Activity>) {
        if (!canNotify() || activities.isEmpty()) return
        val count = activities.size
        val first = activities[0]
        val title = if (count == 1) "发现新学术活动" else "发现 $count 场新学术活动"

        val summaryLines = activities.joinToString("\n") { act ->
            val credit = if (act.type?.contains("实践") == true || act.name.contains("青咖沙龙") || act.code?.startsWith("qksl") == true) {
                "【科创实践学分】"
            } else {
                "【学术学分】"
            }
            val start = act.ticketStart?.ifEmpty { "待定" } ?: "待定"
            "• $credit ${act.name} (抢票: $start)"
        }

        // 点击通知直接打开本 App
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            )
        } else null

        val builder = NotificationCompat.Builder(context, CHANNEL_NEW_ACTIVITY)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(if (count == 1) first.name else "${first.name} 等 $count 场新活动")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaryLines))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)

        if (pendingIntent != null) {
            builder.setContentIntent(pendingIntent)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(System.currentTimeMillis().toInt(), builder.build())
        }
    }

    /** 巡检服务常驻静默通知 */
    fun buildWatcherNotification(title: String, text: String): android.app.Notification {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            )
        } else null

        val builder = NotificationCompat.Builder(context, CHANNEL_WATCHER)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (pendingIntent != null) {
            builder.setContentIntent(pendingIntent)
        }

        return builder.build()
    }
}