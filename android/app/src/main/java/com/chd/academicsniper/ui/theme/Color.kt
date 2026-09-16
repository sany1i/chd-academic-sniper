package com.chd.academicsniper.ui.theme

import androidx.compose.ui.graphics.Color

// 与桌面版 web/index.html 的配色保持一致, 保证两端观感统一
val BrandBlue = Color(0xFF2563EB)
val BrandBlueDark = Color(0xFF1D4ED8)
val BrandBlueContainer = Color(0xFFDBEAFE)

val CreditAcademic = Color(0xFF1D4ED8)   // 🎓 学术学分
val CreditPractice = Color(0xFF047857)   // 💡 科创实践学分
val WarnAmber = Color(0xFFB45309)        // 抢票截止 / 现场检票
val OkGreen = Color(0xFF059669)          // 免检票 / 成功
val DangerRed = Color(0xFFDC2626)        // 失败 / 移出挂机

// ---- 浅色 ----
val LightBackground = Color(0xFFF7FAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF1F5F9)
val LightOnSurface = Color(0xFF0F172A)
val LightOnSurfaceVariant = Color(0xFF64748B)
val LightOutline = Color(0xFFCBD5E1)

// ---- 深色 ----
// 桌面版没有深色模式, 这里按 Material3 规范补齐, 并刻意压低饱和度避免大面积蓝得刺眼
val DarkBackground = Color(0xFF0F172A)
val DarkSurface = Color(0xFF1E293B)
val DarkSurfaceVariant = Color(0xFF273449)
val DarkOnSurface = Color(0xFFE2E8F0)
val DarkOnSurfaceVariant = Color(0xFF94A3B8)
val DarkOutline = Color(0xFF475569)