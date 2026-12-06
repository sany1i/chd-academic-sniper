package com.chd.academicsniper

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 后台低功耗活动上新监控系统 (基于 Android 原生 JobScheduler 定期巡检)。
 *
 * 核心设计标准:
 *   1. 纯静默运行，绝不常驻系统通知栏，零通知骚扰；
 *   2. 定时巡检模式：按照用户设定的巡检周期 (默认 60 分钟，最低 15 分钟) 定期执行，
 *      不依赖其他软件推送唤醒，时间一到即自动检查校方是否有新发布的学术讲座；
 *   3. 仅当比对发现校方发布了新讲座时，才向系统通知栏触发高优先级新活动弹窗提醒；
 *   4. 巡检次数等统计指标仅在「设置」界面内静默记录，不再以通知栏形式频繁扰动用户；
 *   5. 低电量时绝不罢工（无电池限制门禁），夜间时段 (23:00~08:00) 自动免打扰静默；
 *   6. 用户关闭开关时即刻完全注销 Job，不驻留任何后台进程资源。
 */
class ActivityWatcherService : JobService() {

    companion object {
        const val JOB_ID = 2002
        private const val OLD_NOTIFICATION_ID = 2002

        /**
         * 判断当前时刻是否处于夜间免打扰静默时段 (23:00 ~ 次日 08:00)。
         * 校方教务与主办方深夜绝不发布新讲座，此区间停止唤醒手机与网络请求，待机耗电趋近于 0。
         */
        fun isNightQuietTime(nowMs: Long = System.currentTimeMillis()): Boolean {
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
            val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            return hour >= 23 || hour < 8
        }

        /** 开启后台巡检 (通过原生 JobScheduler 定期调度，定时执行，无需等待外部推送) */
        fun start(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val app = context.applicationContext as? SniperApp ?: return
            val config = app.container.config
            if (!config.activityWatcherEnabled) return

            // 彻底清除旧版本遗留在系统通知栏中的常驻状态通知
            runCatching {
                NotificationManagerCompat.from(context).cancel(OLD_NOTIFICATION_ID)
            }

            // Android JobScheduler 系统最小周期为 15 分钟 (JobInfo.getMinPeriodMillis())
            val intervalMinutes = config.activityWatcherIntervalMinutes.coerceAtLeast(15)
            val intervalMs = intervalMinutes * 60 * 1000L
            // 网络协同唤醒 (Flex Window): 在弹性窗口内等待并搭乘其他 App 的网络活跃/推送顺风车
            val minFlexMs = 5 * 60 * 1000L // 官方最小弹性窗口 5 分钟
            val flexMs = (intervalMs / 3).coerceAtLeast(minFlexMs)

            val component = ComponentName(context, ActivityWatcherService::class.java)
            val builder = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(intervalMs, flexMs) // Flex Window 模式：协同其他应用推送唤醒
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY) // 离线/飞行模式抑制唤醒
                .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL) // 瞬态失败指数退避
                .setPersisted(true)

            scheduler.schedule(builder.build())
        }

        /** 停止后台巡检 */
        fun stop(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            scheduler.cancel(JOB_ID)
            runCatching {
                NotificationManagerCompat.from(context).cancel(OLD_NOTIFICATION_ID)
            }
        }

        /** 立即触发一次手动检查（用户显式主动触发，不受夜间静默时段限制） */
        suspend fun checkNow(context: Context): List<Activity> {
            val app = context.applicationContext as? SniperApp ?: return emptyList()
            return runCatching { performCheck(app.container, isManual = true) }.getOrDefault(emptyList())
        }

        /** 核心检查方法: 纯静默比对，有新活动才发通知 */
        suspend fun performCheck(container: AppContainer, isManual: Boolean = false): List<Activity> {
            if (!isManual && isNightQuietTime()) {
                return emptyList()
            }
            val api = container.api
            val config = container.config
            val notifier = container.notifier

            // 仅拉取第一页最新 20 条，微小开销 (~3KB)
            val res = try {
                api.getActivityList(lx = "", pageNum = 1, pageSize = 20)
            } catch (e: Exception) {
                return emptyList()
            }

            if (res.status != 200) return emptyList()

            // 只要与校方通信成功 (HTTP 200)，即代表完成了一次真实有效的巡检：立即累加计数并更新时间戳
            // 绝不受列表是否有活动、以及后续是否为空的影响
            config.watcherCheckCount = config.watcherCheckCount + 1
            config.watcherLastCheckTime = System.currentTimeMillis()

            val dataObj = res.json?.optJSONObject("data")
            val rowsArr = dataObj?.optJSONArray("rows") ?: dataObj?.optJSONArray("list")
            if (rowsArr == null || rowsArr.length() == 0) return emptyList()

            val currentActivities = Activity.listOf(rowsArr)
            val currentIds = currentActivities.map { it.id }.filter { it.isNotEmpty() }.toSet()
            val known = config.knownActivityIds.toMutableSet()
            val newActivities = mutableListOf<Activity>()

            if (known.isEmpty()) {
                // 首次启用: 建立现有活动基准线，避免将几十场存量活动全量推送
                known.addAll(currentIds)
                config.knownActivityIds = known
            } else {
                for (act in currentActivities) {
                    if (act.id.isNotEmpty() && !known.contains(act.id)) {
                        newActivities.add(act)
                        known.add(act.id)
                    }
                }

                // 核心: 仅当确有新发布的活动时，才在系统通知栏发出提醒！
                if (newActivities.isNotEmpty()) {
                    config.knownActivityIds = known
                    notifier.notifyNewActivities(newActivities)

                    val titles = newActivities.joinToString("\n") {
                        val time = it.ticketStart?.ifEmpty { "待定" } ?: "待定"
                        "• ${it.name} (放票: $time)"
                    }
                    notifier.pushWebhook(
                        "【长安大学学术活动上新】",
                        "发现 ${newActivities.size} 场新发布的学术讲座：\n$titles"
                    )
                }
            }

            return newActivities
        }
    }

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext as? SniperApp ?: return false
        val config = app.container.config
        if (!config.activityWatcherEnabled) {
            stop(this)
            return false
        }

        // 夜间免打扰时段 (23:00 ~ 次日 08:00) 彻底停止唤醒与网络请求，完全不占用 CPU 与基带
        if (isNightQuietTime()) {
            jobFinished(params, false)
            return false
        }

        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }

        scope.launch {
            runCatching { performCheck(app.container) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        scope.cancel()
        return true // 系统因网络或资源打断时，下个周期重试
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
