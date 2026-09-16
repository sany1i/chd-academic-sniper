package com.chd.academicsniper.core

import android.content.Context

/**
 * 应用级依赖容器(对应桌面版 index.js 里手工组装的那一组对象)。
 *
 * 刻意保持"手工装配 + 可注入"的风格: 不用任何 DI 框架,
 * 既少一套依赖与注解处理, 也让单元测试可以直接 new 出裸对象来跑
 * —— 桌面版那 41 个回归测试正是靠这种可注入性才写得出来的。
 *
 * 持有者是 SniperApp(Application), 因此 Activity 反复重建也不会打断抢票任务。
 */
class AppContainer(val appContext: Context) {

    val config = ConfigStore(appContext)
    val api = ChdApi(config)
    val auth = AuthManager(appContext, api)
    val timeSync = TimeSynchronizer(api)
    val activityCache = ActivityCache(appContext, api, config)
    val notifier = Notifier(appContext, config)
    val registration = RegistrationService(api, auth, activityCache)
    val coordinator = SniperCoordinator(api, timeSync, notifier, config, activityCache)

    /** 最近一次时钟校准结果, 供界面顶栏展示 */
    @Volatile
    var lastSync: SyncResult? = null
}