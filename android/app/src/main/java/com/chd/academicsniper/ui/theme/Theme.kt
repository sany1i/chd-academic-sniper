package com.chd.academicsniper.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = BrandBlueContainer,
    onPrimaryContainer = BrandBlueDark,
    secondary = CreditPractice,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    tertiary = CreditAcademic,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFE2E8F0),
    error = DangerRed
)

private val DarkScheme = darkColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF93B4FF),
    onPrimary = androidx.compose.ui.graphics.Color(0xFF0B1B3A),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF1E3A8A),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFDBEAFE),
    secondary = androidx.compose.ui.graphics.Color(0xFF6EE7B7),
    onSecondary = androidx.compose.ui.graphics.Color(0xFF06281F),
    tertiary = androidx.compose.ui.graphics.Color(0xFF93B4FF),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFF1E293B),
    error = androidx.compose.ui.graphics.Color(0xFFFCA5A5)
)

/**
 * @param darkTheme 跟随系统深色模式(默认)。桌面版没有深色模式, 这里补齐。
 * @param dynamicColor 是否使用 Android 12+ 的壁纸取色。默认关闭 ——
 *        本应用有明确的品牌蓝与"学分归属"语义色(学术学分蓝 / 科创实践绿),
 *        跟随壁纸会让这两类语义色失去区分度, 因此以品牌色为准。
 */
@Composable
fun SniperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkScheme
        else -> LightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}