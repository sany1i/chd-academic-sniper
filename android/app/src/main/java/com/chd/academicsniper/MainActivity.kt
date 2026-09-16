package com.chd.academicsniper

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.chd.academicsniper.ui.SniperRoot
import com.chd.academicsniper.ui.theme.SniperTheme

class MainActivity : ComponentActivity() {

    /**
     * 从微信"分享"过来的文本(通常是活动页面链接, 内含 JWT)。
     * 这是移动端最接近"一键登录"的可行方式 —— 微信网页授权只在微信内置浏览器里
     * 能完成, 桌面版那套 CDP 驱动 Chrome 抓 Token 的做法在安卓上不存在。
     */
    private var sharedText: String? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 拒绝也能用, 只是收不到提醒 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        sharedText = extractSharedText(intent)
        requestNotificationPermissionIfNeeded()

        setContent {
            SniperTheme {
                SniperRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 应用已在前台时再从微信分享进来: 把文本交给界面处理
        extractSharedText(intent)?.let { handleSharedText(it) }
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_SEND) return null
        return intent.getStringExtra(Intent.EXTRA_TEXT)
    }

    private fun handleSharedText(text: String) {
        val container = (application as SniperApp).container
        val jwt = container.api.sanitizeToken(text)
        // 只暂存, 由界面层在就绪后取用并触发校验(避免在 Activity 生命周期里直接发网络请求)
        if (jwt.isNotEmpty()) pendingSharedToken = jwt
    }

    companion object {
        /** 由分享进入的待绑定 Token(由界面在就绪后取用) */
        @Volatile
        var pendingSharedToken: String? = null
            private set

        /** 取走并清空, 保证同一个 Token 只被自动绑定一次 */
        fun consumeSharedToken(): String? {
            val t = pendingSharedToken
            pendingSharedToken = null
            return t
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}