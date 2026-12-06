package com.chd.academicsniper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.ProvideAdaptiveScaffolding
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.adaptive.contentMaxWidthFor
import com.chd.academicsniper.ui.adaptive.railInsets
import com.chd.academicsniper.ui.adaptive.topBarInsets
import com.chd.academicsniper.ui.screens.HallScreen
import com.chd.academicsniper.ui.screens.ProfileScreen
import com.chd.academicsniper.ui.screens.SettingsScreen
import com.chd.academicsniper.ui.screens.SniperScreen
import com.chd.academicsniper.ui.screens.TicketsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 五个导航目的地。
 *
 * 同时提供长/短两个标签: 底部导航栏每格只有约 70dp 宽,
 * "抢票控制台"这种长标签在窄屏 + 大字体下必然被截断或换行,
 * 因此紧凑宽度用短标签, 侧边导航栏才用完整标签。
 */
enum class Destination(
    val label: String,
    val compactLabel: String,
    val icon: ImageVector
) {
    Hall("活动大厅", "大厅", Icons.Filled.EventNote),
    Sniper("抢票控制台", "抢票", Icons.Filled.MyLocation),
    Tickets("我的票夹", "票夹", Icons.Filled.ConfirmationNumber),
    Profile("学籍档案", "档案", Icons.Filled.Person),
    Settings("参数设置", "设置", Icons.Filled.Settings)
}

@Composable
fun SniperRoot(vm: AppViewModel = viewModel()) {
    ProvideAdaptiveScaffolding {
        var current by rememberSaveable { mutableStateOf(Destination.Hall) }
        val widthClass = LocalWidthSizeClass.current
        val snackbarHostState = remember { SnackbarHostState() }

        // 启动时并发拉取活动与校准时钟(时钟校准在后台异步运行，绝不阻塞活动列表呈现)
        LaunchedEffect(Unit) {
            // 从微信"分享"进来的活动链接 → 自动提取 Token 并绑定
            com.chd.academicsniper.MainActivity.pendingSharedToken?.let { jwt ->
                com.chd.academicsniper.MainActivity.consumeSharedToken()
                vm.importTokenFromText(jwt)
            }
            launch { vm.syncTime() }
            vm.loadActivities()
        }

        // 手机端后台恢复感知：当应用在后台停留较久切回前台时，若活动缓存已过期，自动轻量刷新第一页
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (!vm.isActivitiesFresh()) {
                        vm.loadActivities()
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        // 校园登录成功后: 校验 Token 并强制刷新活动列表
        LaunchedEffect(LoginBus.loginSignal) {
            if (LoginBus.loginSignal > 0) {
                vm.verifyToken()
                vm.loadActivities(force = true)
            }
        }
        // 校园登录失败提示
        LaunchedEffect(LoginBus.lastError) {
            LoginBus.lastError?.takeIf { it.isNotEmpty() }?.let {
                vm.toast = it
                LoginBus.clearError()
            }
        }

        // 一次性提示
        LaunchedEffect(vm.toast) {
            vm.toast?.let { msg ->
                if (current == Destination.Sniper) {
                    // 在抢票控制台：将提示作为 INFO 直接追加到冲刺流水日志中，避免底部黑色弹窗遮挡冲刺流
                    vm.appendEngineLog("ℹ️ $msg", LogLevel.INFO)
                } else {
                    snackbarHostState.showSnackbar(msg)
                }
                vm.toast = null
            }
        }

        // 抢票控制台可见时高频刷新倒计时(毫秒跳动约 16fps); 其它页签无需空转
        LaunchedEffect(current) {
            while (current == Destination.Sniper) {
                vm.tick()
                delay(60)
            }
        }

        // 倒计时期间保持屏幕常亮(仅本应用在前台时生效), 离开界面自动释放
        val view = LocalView.current
        val hasRunning = vm.tasks.isNotEmpty()
        DisposableEffect(hasRunning, vm.config.keepScreenOnWhileSniping) {
            view.keepScreenOn = hasRunning && vm.config.keepScreenOnWhileSniping
            onDispose { view.keepScreenOn = false }
        }

        when (widthClass) {
            // 窄屏: 底部导航
            WidthSizeClass.Compact -> Scaffold(
                snackbarHost = { if (current != Destination.Sniper) SnackbarHost(snackbarHostState) },
                bottomBar = {
                    Column {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            thickness = 1.dp
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp
                        ) {
                            Destination.entries.forEach { dest ->
                                NavigationBarItem(
                                    selected = current == dest,
                                    onClick = { current = dest },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.compactLabel) },
                                    alwaysShowLabel = true
                                )
                            }
                        }
                    }
                }
            ) { inner ->
                DestinationContent(current, vm, inner, widthClass)
            }

            // 中等/宽屏: 侧边导航栏 + 内容限宽居中, 避免平板上单行过长
            WidthSizeClass.Medium, WidthSizeClass.Expanded -> Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { inner ->
                Row(Modifier.fillMaxSize().padding(inner)) {
                    NavigationRail(modifier = Modifier.railInsets()) {
                        Destination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = current == dest,
                                onClick = { current = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.compactLabel) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                    DestinationContent(current, vm, PaddingValues(0.dp), widthClass)
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    dest: Destination,
    vm: AppViewModel,
    inner: PaddingValues,
    widthClass: WidthSizeClass
) {
    val maxWidth: Dp = contentMaxWidthFor(widthClass)
    Box(Modifier.fillMaxSize().padding(inner)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (maxWidth != Dp.Unspecified) Modifier.widthIn(max = maxWidth)
                    else Modifier
                )
                .align(Alignment.TopCenter)
        ) {
            when (dest) {
                Destination.Hall -> HallScreen(vm)
                Destination.Sniper -> SniperScreen(vm)
                Destination.Tickets -> TicketsScreen(vm)
                Destination.Profile -> ProfileScreen(vm)
                Destination.Settings -> SettingsScreen(vm)
            }
        }
    }
}