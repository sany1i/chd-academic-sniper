package com.chd.academicsniper.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Release 检查更新与 APK 下载安装器（零第三方依赖）。
 *
 * 仓库：https://github.com/wxsanyi/chd-academic-sniper
 * - 通过 GitHub Releases API 拉取最新非草稿版本（同时兼容正式版与 -beta 预发布版）；
 * - 优先选取 release APK 资产，支持流式下载进度回调与重定向追踪；
 * - 下载完成后经 FileProvider 唤起系统安装器，同时保留浏览器直达 Release 页兜底。
 */
object AppUpdater {
    const val GITHUB_OWNER = "wxsanyi"
    const val GITHUB_REPO = "chd-academic-sniper"
    const val RELEASES_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases?per_page=10"
    const val RELEASES_PAGE_URL =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"

    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 6

    data class ApkAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long
    )

    data class ReleaseInfo(
        val tagName: String,
        val version: String,
        val title: String,
        val notes: String,
        val htmlUrl: String,
        val prerelease: Boolean,
        val publishedAt: String?,
        val apk: ApkAsset?
    )

    sealed class CheckResult {
        data class UpdateAvailable(val release: ReleaseInfo) : CheckResult()
        data class UpToDate(val latestTag: String?) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    /**
     * 向 GitHub 查询是否有比 [currentVersion] 更新的 Release。
     */
    fun checkLatestRelease(
        currentVersion: String,
        apiUrl: String = RELEASES_API_URL
    ): CheckResult {
        return try {
            val conn = openConnection(apiUrl, accept = "application/vnd.github+json")
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                if (code == 404) {
                    return CheckResult.UpToDate(null)
                }
                if (code == 403 && body.contains("rate limit", ignoreCase = true)) {
                    return CheckResult.Error("GitHub 请求次数受限，请稍后再试")
                }
                if (code !in 200..299) {
                    return CheckResult.Error("GitHub 返回 HTTP $code")
                }
                parseCheckResult(body, currentVersion)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            CheckResult.Error("连接 GitHub 失败：${e.message ?: "网络异常"}")
        }
    }

    /**
     * 纯函数解析 GitHub Releases JSON 数组并与当前版本比对（供单元测试直接调用）。
     */
    internal fun parseCheckResult(jsonText: String, currentVersion: String): CheckResult {
        val arr = JSONArray(jsonText)
        var best: ReleaseInfo? = null
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val tag = obj.optString("tag_name").trim()
            if (tag.isEmpty()) continue
            val apk = obj.optJSONArray("assets")?.let { pickApkAsset(it) }
            val candidate = ReleaseInfo(
                tagName = tag,
                version = normalizeVersion(tag),
                title = obj.optString("name").trim().ifEmpty { tag },
                notes = obj.optString("body").trim(),
                htmlUrl = obj.optString("html_url").trim().ifEmpty { RELEASES_PAGE_URL },
                prerelease = obj.optBoolean("prerelease", false),
                publishedAt = obj.optString("published_at").trim().ifEmpty { null },
                apk = apk
            )
            // 优先选版本号最高且带 APK 资产的 Release；若都不带 APK 则取版本号最高者
            if (best == null) {
                best = candidate
            } else {
                val cmp = compareVersions(candidate.version, best.version)
                if (cmp > 0 || (cmp == 0 && best.apk == null && candidate.apk != null)) {
                    best = candidate
                }
            }
        }
        val latest = best ?: return CheckResult.UpToDate(null)
        return if (isNewer(latest.version, currentVersion)) {
            CheckResult.UpdateAvailable(latest)
        } else {
            CheckResult.UpToDate(latest.tagName)
        }
    }

    /**
     * 从 Release 资产列表中挑出最适合安装的 APK（优先 release 包，避开 debug 包）。
     */
    internal fun pickApkAsset(assets: JSONArray): ApkAsset? {
        val apks = mutableListOf<ApkAsset>()
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").trim()
            val url = a.optString("browser_download_url").trim()
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                apks += ApkAsset(
                    name = name,
                    downloadUrl = url,
                    sizeBytes = a.optLong("size", -1L)
                )
            }
        }
        if (apks.isEmpty()) return null
        return apks.firstOrNull {
            it.name.contains("release", ignoreCase = true) && !it.name.contains("debug", ignoreCase = true)
        } ?: apks.firstOrNull { !it.name.contains("debug", ignoreCase = true) }
            ?: apks.first()
    }

    /**
     * 规范化版本号（去除前缀 v/V 与空格）。
     */
    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    /**
     * 语义版本号比较：返回 >0 表示 a > b，0 表示相等，<0 表示 a < b。
     *
     * 规则：
     * - 逐段比较主数字（`1.4` == `1.4.0`，`1.3.12` > `1.3.9`）；
     * - 主数字相同时，正式版 > 预发布版（`1.4` > `1.4-beta`）；
     * - 同为预发布版时按分段比较（`1.4-beta.2` > `1.4-beta.1`，`1.4-rc` > `1.4-beta` > `1.4-alpha`）。
     */
    fun compareVersions(a: String, b: String): Int {
        val na = normalizeVersion(a)
        val nb = normalizeVersion(b)
        val (coreA, preA) = splitPreRelease(na)
        val (coreB, preB) = splitPreRelease(nb)

        val numsA = coreA.split('.').map { it.toIntOrNull() ?: 0 }
        val numsB = coreB.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(numsA.size, numsB.size)
        for (i in 0 until maxLen) {
            val va = numsA.getOrElse(i) { 0 }
            val vb = numsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }

        if (preA == null && preB == null) return 0
        if (preA == null) return 1   // 正式版 > 预发布版
        if (preB == null) return -1

        val tokensA = preA.lowercase().split('.', '-', '_')
        val tokensB = preB.lowercase().split('.', '-', '_')
        val preLen = maxOf(tokensA.size, tokensB.size)
        for (i in 0 until preLen) {
            val ta = tokensA.getOrNull(i)
            val tb = tokensB.getOrNull(i)
            if (ta == null && tb == null) return 0
            if (ta == null) return -1
            if (tb == null) return 1
            val ia = ta.toIntOrNull()
            val ib = tb.toIntOrNull()
            val cmp = if (ia != null && ib != null) ia.compareTo(ib) else ta.compareTo(tb)
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isNewer(remote: String, local: String): Boolean = compareVersions(remote, local) > 0

    private fun splitPreRelease(v: String): Pair<String, String?> {
        val idx = v.indexOf('-')
        return if (idx < 0) v to null else v.substring(0, idx) to v.substring(idx + 1).ifBlank { null }
    }

    /**
     * 流式下载 APK 到应用缓存目录 `cache/updates/`，并实时回调进度。
     */
    fun downloadApk(
        context: Context,
        asset: ApkAsset,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // 清理旧缓存包，避免占用空间
        dir.listFiles()?.forEach { old ->
            if (old.name != asset.name) old.delete()
        }
        val safeName = asset.name.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        val target = File(dir, safeName)
        val temp = File(dir, "$safeName.part")
        if (temp.exists()) temp.delete()

        val conn = openConnection(asset.downloadUrl, accept = "application/octet-stream")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("下载失败（HTTP $code）")
            }
            val headerLen = conn.contentLengthLong
            val total = if (headerLen > 0L) headerLen else asset.sizeBytes
            var downloaded = 0L
            var lastEmit = 0L
            conn.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 80 || (total > 0 && downloaded >= total)) {
                            lastEmit = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, if (total > 0) total else downloaded)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return target
        } catch (e: Exception) {
            temp.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 经 FileProvider 唤起系统 APK 安装器。
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(settingsIntent)
                }
            }
            false
        }
    }

    /**
     * 用系统浏览器打开 GitHub Release 页面或 APK 链接（兜底方式）。
     */
    fun openInBrowser(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    private fun openConnection(rawUrl: String, accept: String): HttpURLConnection {
        var currentUrl = rawUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "CHD-Academic-Sniper-Android")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("重定向地址为空")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IOException("重定向次数过多")
    }
}
