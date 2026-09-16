package com.chd.academicsniper

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.setPadding
import com.chd.academicsniper.ui.LoginBus
import org.json.JSONObject

/**
 * 校园统一认证登录 —— 用来替代"从微信复制链接再粘贴"的取 Token 流程。
 *
 * 为什么这套能成立(已实测确认):
 *   活动系统的登录入口 `GET https://xshd.chd.edu.cn/teunk/index/login`
 *   会 302 到 `http://ids.chd.edu.cn/authserver/login?service=...`,
 *   也就是说**活动系统本身就是一个注册过的统一认证(CAS)服务**,
 *   并不强制走微信 —— 用学号+密码登录即可, 与"长大课表"App 完全同一条路。
 *
 * 登录链路:
 *   1. WebView 打开 `/teunk/index/login` → 自动跳统一身份认证平台
 *   2. 用户在页面里输学号 + 密码(如需滑块则拖动), 点登录
 *   3. CAS 带 ticket 回调 `/teunk/index/login`
 *   4. 该页面把 JWT 写入 localStorage 的 `token_info`
 *      (活动系统前端 bundle 里确认: 先读 localStorage, 再兜底读 URL 的 ?token=)
 *   5. 这里注入脚本把 Token 取出来, 经 JS 桥回传 → 写入 ConfigStore
 *
 * 与桌面版的关系: 桌面版靠 CDP 驱动 Chrome 从页面里扒 Token, 安卓上没有 CDP,
 * 但"在真实页面登录后读取 localStorage"这个思路是一致的, 只是换成了 WebView 注入。
 */
class TokenLoginActivity : ComponentActivity() {

    companion object {
        private const val TAG = "TokenLogin"

        /** 活动系统入口: 会 302 到统一认证 */
        private const val ACTIVITY_LOGIN = "https://xshd.chd.edu.cn/teunk/index/login"
        private const val HOST_ACTIVITY = "xshd.chd.edu.cn"
        private const val HOST_IDP = "ids.chd.edu.cn"

        /**
         * 抓取 Token 的注入脚本。
         *
         * 之所以要"轮询 + 多次重试": 回调到 /teunk/index/login 后, 该页是 Vue SPA,
         * Token 是在前端 JS 跑起来之后才写进 localStorage 的, onPageFinished 那一刻
         * 往往还没写。固定延时 1 次容易漏, 因此这里持续轮询最多约 9 秒。
         */
        private fun grabScript(lastId: String): String = """
            (function () {
              var tries = 0, max = 30;
              function jwtOf(s) {
                if (!s) return null;
                var m = String(s).match(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/);
                return m ? m[0] : null;
              }
              function tryGet() {
                try {
                  var t = null;
                  try { t = localStorage.getItem('token_info'); } catch (e) {}
                  if (!t) { try { t = sessionStorage.getItem('token_info'); } catch (e) {} }
                  if (!t) {
                    var m = location.href.match(/[?&]token=([^&#]+)/);
                    if (m) t = decodeURIComponent(m[1]);
                  }
                  if (!t) {
                    var c = document.cookie.match(/token_info=([^;]+)/);
                    if (c) t = c[1];
                  }
                  var jwt = jwtOf(t) || jwtOf(location.href);
                  if (jwt) { window.CHDBridge.onToken(jwt); return; }
                  // 顺手把上次用过的学号填进统一认证页, 少打一遍字
                  var u = document.getElementById('username');
                  if (u && !u.value && '${lastId}') { u.value = '${lastId}'; }
                } catch (e) { /* 继续重试 */ }
                if (++tries < max) setTimeout(tryGet, 300);
                else window.CHDBridge.onNoToken();
              }
              tryGet();
            })();
        """.trimIndent()
    }

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var hint: TextView

    private var done = false
    private var injected = false
    private var savedId: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val container = (application as SniperApp).container
        savedId = container.config.lastLoginId

        webView = WebView(this)
        with(webView.settings) {
            javaScriptEnabled = true
            // localStorage 必须开 —— Token 就存在那里
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            // 统一认证页面的滑块验证码对缓存敏感, 关掉缓存更稳
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = com.chd.academicsniper.core.ChdApi.WECHAT_UA
        }
        webView.setBackgroundColor(Color.WHITE)
        webView.addJavascriptInterface(Bridge(), "CHDBridge")
        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // 全部在本 WebView 内导航(统一认证 → 回调 → 活动系统)
                return false
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                if (done || url == null) return
                when {
                    url.contains(HOST_IDP) -> {
                        hint.text = "请用学号 + 密码登录（如出现滑块请拖动）"
                        // 只填学号, 绝不代填密码
                        if (savedId.isNotEmpty()) {
                            view.evaluateJavascript(
                                "(function(){var u=document.getElementById('username');" +
                                    "if(u&&!u.value){u.value='$savedId';}})();", null
                            )
                        }
                    }
                    url.contains(HOST_ACTIVITY) -> {
                        hint.text = "登录成功，正在获取凭证…"
                        injected = true
                        view.evaluateJavascript(grabScript(savedId), null)
                    }
                }
            }
        }

        // 简单纵向布局: 顶部提示条 + 进度条 + WebView
        val root = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        hint = TextView(this).apply {
            text = "正在打开学校统一身份认证…"
            setPadding(28, 22, 28, 22)
            setBackgroundColor(Color.parseColor("#EFF6FF"))
            setTextColor(Color.parseColor("#1E3A8A"))
            textSize = 13f
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        root.addView(hint, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(progress, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        // WebView 占满剩余空间: weight=1 才能让它在键盘弹出时正确收缩
        root.addView(
            webView,
            android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        setContentView(FrameLayout(this).apply { addView(root) })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack()
                else {
                    if (!done) LoginBus.onFailed("已取消校园登录")
                    finish()
                }
            }
        })

        if (savedId.isNotEmpty()) {
            hint.text = "已自动填入学号 $savedId，请输入密码完成登录"
        }
        webView.loadUrl(ACTIVITY_LOGIN)
    }

    private inner class Bridge {

        @JavascriptInterface
        fun onToken(token: String) {
            runOnUiThread {
                if (done) return@runOnUiThread
                done = true
                try {
                    val container = (application as SniperApp).container
                    container.api.setToken(token)   // 写入 ConfigStore(唯一凭据写入路径)

                    // 从 JWT 载荷里取出学号, 下次登录自动填上, 少打一遍字
                    runCatching {
                        val payload = String(
                            android.util.Base64.decode(
                                token.split('.')[1],
                                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
                            )
                        )
                        JSONObject(payload).optString("userName").takeIf { it.isNotEmpty() }?.let {
                            container.config.lastLoginId = it
                        }
                    }

                    LoginBus.onLoggedIn()
                    Toast.makeText(this@TokenLoginActivity, "登录成功，已获取凭证", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Log.e(TAG, "保存 token 失败", e)
                    LoginBus.onFailed("保存凭证失败：${e.message}")
                    Toast.makeText(this@TokenLoginActivity, "保存凭证失败", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }

        @JavascriptInterface
        fun onNoToken() {
            runOnUiThread {
                // 页面已回到活动系统但仍没有 Token: 大概率没登录成功, 或登录后又跳走了
                if (done) return@runOnUiThread
                hint.text = "还没拿到凭证 —— 请确认已完成登录；若已登录请稍候或返回重试"
            }
        }
    }
}