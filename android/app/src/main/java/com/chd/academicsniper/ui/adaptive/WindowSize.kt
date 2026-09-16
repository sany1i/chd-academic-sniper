package com.chd.academicsniper.ui.adaptive

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 自适应断点。
 *
 * 采用 Material3 官方窗口尺寸分级(与 WindowSizeClass 数值一致), 但直接从
 * **实际可用宽度** 推导, 而不是读屏幕宽度 —— 这样分屏/小窗/折叠屏展开时
 * 也能得到正确结果(屏幕宽度在这些场景下是不准的)。
 */
enum class WidthSizeClass {
    /** < 600dp: 手机竖屏 */
    Compact,

    /** 600 ~ 839dp: 手机横屏 / 小折叠展开 / 小平板竖屏 */
    Medium,

    /** >= 840dp: 平板 */
    Expanded
}

enum class HeightSizeClass {
    /** < 480dp: 手机横屏(竖向空间紧张, 布局要改横向排布) */
    Compact,

    /** >= 480dp */
    Regular
}

fun widthSizeClassOf(width: Dp): WidthSizeClass = when {
    width < 600.dp -> WidthSizeClass.Compact
    width < 840.dp -> WidthSizeClass.Medium
    else -> WidthSizeClass.Expanded
}

fun heightSizeClassOf(height: Dp): HeightSizeClass =
    if (height < 480.dp) HeightSizeClass.Compact else HeightSizeClass.Regular

/** 活动卡片网格列数: 窄屏 1 列, 中等 2 列, 平板 3 列 */
fun gridColumnsFor(width: WidthSizeClass): Int = when (width) {
    WidthSizeClass.Compact -> 1
    WidthSizeClass.Medium -> 2
    WidthSizeClass.Expanded -> 3
}

/**
 * 大屏上的正文最大宽度。
 * 平板上若让文字铺满 1280dp, 单行会长到无法阅读; 这里给正文区一个上限并居中。
 */
fun contentMaxWidthFor(width: WidthSizeClass): Dp = when (width) {
    WidthSizeClass.Compact -> Dp.Unspecified
    WidthSizeClass.Medium -> 720.dp
    WidthSizeClass.Expanded -> 960.dp
}

val LocalWidthSizeClass = compositionLocalOf { WidthSizeClass.Compact }
val LocalHeightSizeClass = compositionLocalOf { HeightSizeClass.Regular }

/**
 * 在应用根部测量一次可用尺寸, 通过 CompositionLocal 下发给各页面,
 * 避免每个页面各自 BoxWithConstraints 造成重复测量与断点不一致。
 */
@Composable
fun ProvideAdaptiveScaffolding(content: @Composable () -> Unit) {
    BoxWithConstraints {
        val width = widthSizeClassOf(maxWidth)
        val height = heightSizeClassOf(maxHeight)
        CompositionLocalProvider(
            LocalWidthSizeClass provides width,
            LocalHeightSizeClass provides height,
            content = content
        )
    }
}

/**
 * 给"边缘"容器(导航栏/抽屉)补齐系统栏间距。
 *
 * 之所以要手写: 使用 enableEdgeToEdge() 后, 内容会画到状态栏与手势条下面。
 * Scaffold 只处理主内容区, 侧边的 NavigationRail 必须自己避开刘海/手势条,
 * 否则在横屏或全面屏上会被挖孔或手势条盖住。
 */
@Composable
fun Modifier.railInsets(): Modifier = this.windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
)

/** 顶栏避让状态栏/刘海 */
@Composable
fun Modifier.topBarInsets(): Modifier = this.windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
)

/** 底部内容避开手势条(不用 Scaffold 自带 bottomBar 时) */
@Composable
fun Modifier.bottomInsets(): Modifier = this.windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
)

/** dp 转 px: 供需要与 Canvas/自旋计时打交道的场景使用 */
@Composable
fun dpToPx(dp: Dp): Float = with(LocalDensity.current) { dp.toPx() }

/** 记忆化断点, 供非 Composable 上下文中少量使用 */
@Composable
fun rememberIsCompactWidth(): Boolean {
    // 注意: LocalWidthSizeClass.current 必须在 @Composable 上下文里读,
    // 放进 remember { } 的 lambda 里是非 composable 上下文, 会直接编译报错。
    val w = LocalWidthSizeClass.current
    return remember(w) { w == WidthSizeClass.Compact }
}