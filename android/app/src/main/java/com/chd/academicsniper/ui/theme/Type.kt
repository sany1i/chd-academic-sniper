package com.chd.academicsniper.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 中文排版取向的字体规格。
 *
 * 为什么不直接用 Material3 默认值:
 *   默认行高是为拉丁字母调的, 中文方块字在同样行高下会显得拥挤。
 *   这里整体把 lineHeight 提到字号的约 1.5 倍, 并给正文留出更宽松的行距,
 *   在"系统字体调到最大"时也不会出现字挤在一起的情况。
 *
 * 注意: 所有字号一律用 sp, 绝不写死 dp —— 这样才会跟随系统的
 * 「字体大小」与「显示大小」设置缩放, 这是无障碍适配的基本要求。
 */
private val base = Typography()

val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Default, lineHeight = 44.sp),
    headlineMedium = base.headlineMedium.copy(lineHeight = 36.sp),
    headlineSmall = base.headlineSmall.copy(lineHeight = 32.sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    bodyLarge = base.bodyLarge.copy(lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(lineHeight = 18.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    labelMedium = base.labelMedium.copy(lineHeight = 16.sp),
    labelSmall = base.labelSmall.copy(lineHeight = 15.sp)
)

/** 等宽字体: 用于展示内部编号(#HXJT720)、学号、Token 片段等技术性内容 */
val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 16.sp
)