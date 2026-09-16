package com.chd.academicsniper.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 校园登录事件的界面级总线。
 *
 * 为什么需要它: 统一认证登录必须在一个独立的 WebView Activity 里完成
 * (要在 WebView 里输学号密码、可能还要拖滑块), 而登录结果需要通知回主界面。
 * WebView Activity 直接把 Token 写进 ConfigStore, 这里只广播一个"已登录"信号,
 * 主界面收到后去校验 Token 并拉取档案。
 *
 * 不传 Token 本身是为了让凭据只有一条写入路径(ConfigStore), 避免在多处流转。
 */
object LoginBus {

    /** 自增计数: 每次校园登录成功 +1, 界面据此触发一次校验 */
    var loginSignal by mutableStateOf(0)
        private set

    /** 上一次登录失败的原因(供界面提示) */
    var lastError by mutableStateOf<String?>(null)

    fun onLoggedIn() {
        lastError = null
        loginSignal++
    }

    fun onFailed(reason: String) {
        lastError = reason
    }

    /** 提示已展示, 清掉避免重复弹 */
    fun clearError() {
        lastError = null
    }
}