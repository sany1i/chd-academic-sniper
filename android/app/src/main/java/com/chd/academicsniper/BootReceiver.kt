package com.chd.academicsniper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 手机开机自启广播接收器。
 * 仅当用户在应用内开启了"后台静默监控"时，才会在手机重启后自动恢复服务。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as? SniperApp ?: return
            if (app.container.config.activityWatcherEnabled) {
                ActivityWatcherService.start(context)
            }
        }
    }
}
