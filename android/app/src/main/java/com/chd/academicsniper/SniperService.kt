package com.chd.academicsniper

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chd.academicsniper.core.Notifier

/**
 * 挂机任务的前台服务。
 *
 * 存在的意义: 安卓在息屏一段时间后会把普通后台进程冻结甚至回收。
 * 抢票倒计时可能长达几小时, 一旦进程被杀, 倒计时与开火就都没了。
 * 前台服务 + 常驻通知能让系统知道"用户正在等一个有时效的结果", 从而显著降低被回收的概率。
 *
 * 边界说明(必须诚实告知使用者):
 *   前台服务不是万能的。部分厂商 ROM(小米/华为/OPPO/vivo)的省电策略仍可能清理后台,
 *   因此**最可靠的做法仍是放票前后把应用保持在前台、屏幕常亮**。
 *   服务只是第二道保险, 不是免死金牌。
 */
class SniperService : Service() {

    companion object {
        const val EXTRA_TASK_COUNT = "task_count"
        private const val NOTIFICATION_ID = 2001

        /** 开始/更新常驻通知(任务数为 0 时自动停止) */
        fun update(context: Context, taskCount: Int) {
            val intent = Intent(context, SniperService::class.java).apply {
                putExtra(EXTRA_TASK_COUNT, taskCount)
            }
            if (taskCount <= 0) {
                runCatching { context.stopService(intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
        }
    }

    private lateinit var notifier: Notifier

    override fun onCreate() {
        super.onCreate()
        notifier = (application as SniperApp).container.notifier
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val count = intent?.getIntExtra(EXTRA_TASK_COUNT, 0) ?: 0

        if (count <= 0) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = notifier.buildTaskNotification(
            title = "抢票挂机进行中",
            text = "$count 个活动正在倒计时，放票瞬间自动开火"
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        return START_STICKY
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}