package com.chd.academicsniper.core

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/**
 * 身份认证与学生档案 —— 对应桌面版 src/auth.js。
 *
 * 与桌面版的一致性: 判定"Token 有效"的唯一标准是
 * getUserAcademic 返回 code==200 且 data.user 存在。
 */
class AuthManager(
    private val context: Context,
    private val api: ActivityApi
) {

    @Volatile
    private var userProfile: UserProfile? = null

    private val prefs = context.getSharedPreferences("sniper_profile", Context.MODE_PRIVATE)

    fun getProfile(): UserProfile? = userProfile

    /** 从本地档案缓存恢复(冷启动时先显示, 随后由网络校验刷新) */
    fun loadCachedProfile(): UserProfile? {
        val raw = prefs.getString("profile", null) ?: return null
        return runCatching { UserProfile(JSONObject(raw)) }.getOrNull().also { userProfile = it }
    }

    private fun cacheProfile(p: UserProfile) {
        userProfile = p
        prefs.edit { putString("profile", p.json.toString()) }
    }

    /**
     * 校验 Token 并拉取学生档案。
     * @param token 传入则先写入(用于"粘贴新 Token"的场景); 不传则用当前已保存的 Token
     */
    suspend fun verifyAndFetchUser(token: String? = null): AuthResult {
        if (!token.isNullOrBlank()) {
            api.setToken(token)
        }
        if (api.token.isEmpty()) {
            return AuthResult(false, null, "尚未绑定 Token，请先在微信中复制活动链接并粘贴到本应用。")
        }

        return try {
            val res = api.getUserAcademic("")
            val code = res.code()
            val userJson = res.json?.optJSONObject("data")?.optJSONObject("user")
            if (code == 200 && userJson != null) {
                val profile = UserProfile(userJson)
                cacheProfile(profile)
                AuthResult(true, profile, null)
            } else {
                AuthResult(
                    false, null,
                    res.msg().ifEmpty { "Token 无效或已过期，请重新在微信中抓取。" }
                )
            }
        } catch (e: Exception) {
            AuthResult(false, null, "请求异常（${e.message}）。请检查网络状态或 Token 是否正确。")
        }
    }

    /** 退出登录: 清空 Token 与本地档案缓存 */
    fun logout() {
        userProfile = null
        prefs.edit { remove("profile") }
        api.setToken("")
    }
}

data class AuthResult(
    val valid: Boolean,
    val profile: UserProfile?,
    val error: String?
)