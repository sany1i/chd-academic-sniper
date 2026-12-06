package com.chd.academicsniper.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import com.chd.academicsniper.BuildConfig
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File

/**
 * 应用分享工具（仿 MyCHU 极简分享体验）：
 * 1. 生成 GitHub Releases 最新下载页的离线高清二维码（面对面扫码）；
 * 2. 系统分享纯文本 + 下载链接（微信 / QQ 转发）；
 * 3. 直接分享本机已安装的 APK 安装包（无需同学访问 GitHub 即可直接安装）。
 */
object AppSharer {
    const val SHARE_URL =
        "https://github.com/${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}/releases/latest"

    fun shareText(versionName: String = BuildConfig.APP_VERSION_NAME): String =
        "学术活动抢票助手 v$versionName\n长安大学学术讲座抢票、票夹与出勤管理\n下载地址：$SHARE_URL"

    /**
     * 生成指定文本的黑白二维码位图（用于面对面扫码分享）。
     */
    fun createQrBitmap(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()

    /**
     * 呼出系统分享面板分享应用下载链接。
     */
    fun shareLink(context: Context): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "学术活动抢票助手")
            putExtra(Intent.EXTRA_TEXT, shareText())
        }
        val chooser = Intent.createChooser(intent, "分享下载链接").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    /**
     * 直接把当前已安装的 APK 拷贝到 FileProvider 缓存目录并通过系统分享发出（微信/QQ/蓝牙等）。
     */
    fun shareInstalledApk(context: Context): Boolean = runCatching {
        val sourceApk = File(context.applicationInfo.sourceDir)
        if (!sourceApk.exists()) return false

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVer = BuildConfig.APP_VERSION_NAME.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        val outApk = File(dir, "CHD_Academic_Sniper_v$safeVer.apk")
        sourceApk.copyTo(outApk, overwrite = true)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outApk
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, outApk.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "分享安装包").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}
