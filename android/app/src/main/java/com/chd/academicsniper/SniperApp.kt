package com.chd.academicsniper

import android.app.Application
import com.chd.academicsniper.core.AppContainer

/**
 * 应用入口, 持有全局依赖容器。
 *
 * 为什么抢票状态挂在 Application 而不是 Activity/ViewModel:
 *   桌面版引擎跑在独立于浏览器的 Node 进程里, 关掉网页不影响倒计时。
 *   安卓上若把它放进 Activity 作用域, 旋转屏幕/分屏/切后台导致 Activity 重建时
 *   倒计时会被连根拔掉 —— 那等于把"挂机抢票"做废。
 *   挂在 Application 上可保证 Activity 怎么重建都行, 只要进程活着任务就在跑。
 */
class SniperApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 冷启动先用本地档案缓存把界面填上, 随后由网络校验刷新
        container.auth.loadCachedProfile()

        // 若用户开启了后台静默巡检，恢复服务运行
        if (container.config.activityWatcherEnabled) {
            ActivityWatcherService.start(this)
        }
    }
}