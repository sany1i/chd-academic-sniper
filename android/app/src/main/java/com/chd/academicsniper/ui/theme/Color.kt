package com.chd.academicsniper.ui.theme

import androidx.compose.ui.graphics.Color

// MyCHU / 长安大学品牌色系 (M3 HCT 蓝灰体系)
val BrandBlue = Color(0xFF0A5CAD)            // 长安大学品牌深蓝
val BrandBlueDark = Color(0xFF001E3B)        // 亮色主色容器深海军蓝
val BrandBlueContainer = Color(0xFFE5EEFF)   // 品牌浅蓝容器
val BrandBlueGradientEnd = Color(0xFF245FA6)

// 深色模式品牌锚点
val BrandDarkPrimary = Color(0xFFA9C7F2)
val BrandDarkOnPrimary = Color(0xFF00315F)

// 语义色彩（克制柔和，不刺眼）
val CreditAcademic = Color(0xFF0A5CAD)       // 学术学分
val CreditPractice = Color(0xFF0F766E)       // 科创实践学分
val WarnAmber = Color(0xFFB45309)            // 抢票截止 / 现场检票
val OkGreen = Color(0xFF15803D)              // 免检票 / 成功
val DangerRed = Color(0xFFBA1A1A)            // 失败 / 移出挂机 / 退选

// 轻量徽章色（M3 Tonal 容器，无硬边框）
val BadgeAcademicBg = Color(0xFFE5EEFF)
val BadgeAcademicFg = Color(0xFF0A5CAD)
val BadgePracticeBg = Color(0xFFE0F2FE)
val BadgePracticeFg = Color(0xFF0F766E)
val BadgeAmberBg = Color(0xFFFEF3C7)
val BadgeAmberFg = Color(0xFF92400E)
val BadgeNeutralBg = Color(0xFFE9E7EB)
val BadgeNeutralFg = Color(0xFF43474E)
val BadgeRedBg = Color(0xFFFFDAD6)
val BadgeRedFg = Color(0xFF93000A)

// ---- 浅色表面色阶（MyCHU 冷白背景 + 表面色阶分层，替代杂乱边框） ----
val LightBackground = Color(0xFFF7F6FA)          // neutral[97]
val LightSurface = Color(0xFFF7F6FA)             // neutral[97]
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF4F3F7) // neutral[96]
val LightSurfaceContainer = Color(0xFFEEEDF1)    // neutral[94] — 卡片容器底色
val LightSurfaceContainerHigh = Color(0xFFE9E7EB)// neutral[92] — 输入框/芯片底色
val LightSurfaceContainerHighest = Color(0xFFE3E2E6)
val LightSurfaceVariant = Color(0xFFEEEDF1)
val LightOnSurface = Color(0xFF1A1C1E)           // neutral[10]
val LightOnSurfaceVariant = Color(0xFF43474E)    // neutralVariant[30]
val LightOutline = Color(0xFF74777F)             // neutralVariant[50]
val LightOutlineVariant = Color(0xFFC4C6CF)      // neutralVariant[80]

// ---- 深色表面色阶（MyCHU 柔和炭灰，不死黑） ----
val DarkBackground = Color(0xFF181A1C)           // neutral[9]
val DarkSurface = Color(0xFF181A1C)
val DarkSurfaceContainerLowest = Color(0xFF0D0E11)
val DarkSurfaceContainerLow = Color(0xFF1E2023)  // neutral[12]
val DarkSurfaceContainer = Color(0xFF27282B)     // neutral[16] — 卡片容器底色
val DarkSurfaceContainerHigh = Color(0xFF2F3033) // neutral[20]
val DarkSurfaceContainerHighest = Color(0xFF38393C)
val DarkSurfaceVariant = Color(0xFF27282B)
val DarkOnSurface = Color(0xFFE3E2E6)            // neutral[90]
val DarkOnSurfaceVariant = Color(0xFFC4C6CF)     // neutralVariant[80]
val DarkOutline = Color(0xFF8E9199)              // neutralVariant[60]
val DarkOutlineVariant = Color(0xFF43474E)       // neutralVariant[30]
