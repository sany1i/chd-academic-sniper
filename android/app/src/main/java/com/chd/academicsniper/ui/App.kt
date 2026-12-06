package com.chd.academicsniper.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import com.chd.academicsniper.ui.screens.HallScreen
import com.chd.academicsniper.ui.screens.ProfileScreen
import com.chd.academicsniper.ui.screens.SettingsScreen
import com.chd.academicsniper.ui.screens.SniperScreen
import com.chd.academicsniper.ui.screens.TicketsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Destination(
    val label: String,
    val compactLabel: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    Hall("活动大厅", "大厅", Icons.Outlined.EventNote, Icons.Filled.EventNote),
    Sniper("抢票控制台", "抢票", Icons.Outlined.MyLocation, Icons.Filled.MyLocation),
    Tickets("我的票夹", "票夹", Icons.Outlined.ConfirmationNumber, Icons.Filled.ConfirmationNumber),
    Profile("学籍档案", "档案", Icons.Outlined.Person, Icons.Filled.Person),
    Settings("设置", "设置", Icons.Outlined.Settings, Icons.Filled.Settings)
}

@Composable
fun SniperRoot(vm: AppViewModel = viewModel()) {
    ProvideAdaptiveScaffolding {
        var current by rememberSaveable { mutableStateOf(Destination.Hall) }
        val widthClass = LocalWidthSizeClass.current
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(Unit) {
            com.chd.academicsniper.MainActivity.pendingSharedToken?.let { jwt ->
                com.chd.academicsniper.MainActivity.consumeSharedToken()
                vm.importTokenFromText(jwt)
            }
            launch { vm.syncTime() }
            launch { vm.checkForUpdates(silent = true) }
            vm.loadActivities()
        }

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

        LaunchedEffect(LoginBus.loginSignal) {
            if (LoginBus.loginSignal > 0) {
                vm.verifyToken()
                vm.loadActivities(force = true)
            }
        }
        LaunchedEffect(LoginBus.lastError) {
            LoginBus.lastError?.takeIf { it.isNotEmpty() }?.let {
                vm.toast = it
                LoginBus.clearError()
            }
        }

        LaunchedEffect(vm.toast) {
            vm.toast?.let { msg ->
                if (current == Destination.Sniper) {
                    vm.appendEngineLog(msg, LogLevel.INFO)
                } else {
                    snackbarHostState.showSnackbar(msg)
                }
                vm.toast = null
            }
        }

        LaunchedEffect(current) {
            while (current == Destination.Sniper) {
                vm.tick()
                delay(60)
            }
        }

        val view = LocalView.current
        val hasRunning = vm.tasks.isNotEmpty()
        DisposableEffect(hasRunning, vm.config.keepScreenOnWhileSniping) {
            view.keepScreenOn = hasRunning && vm.config.keepScreenOnWhileSniping
            onDispose { view.keepScreenOn = false }
        }

        when (widthClass) {
            WidthSizeClass.Compact -> Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                snackbarHost = { if (current != Destination.Sniper) SnackbarHost(snackbarHostState) },
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 0.dp
                    ) {
                        Destination.entries.forEach { dest ->
                            val selected = current == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { current = dest },
                                icon = {
                                    val showDot = dest == Destination.Settings && vm.availableUpdate != null
                                    BadgedBox(
                                        badge = { if (showDot) Badge() }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.icon,
                                            contentDescription = dest.label
                                        )
                                    }
                                },
                                label = { Text(dest.compactLabel) },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            ) { inner ->
                DestinationContent(current, vm, inner, widthClass)
            }

            WidthSizeClass.Medium, WidthSizeClass.Expanded -> Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { inner ->
                Row(Modifier.fillMaxSize().padding(inner)) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.railInsets()
                    ) {
                        Destination.entries.forEach { dest ->
                            val selected = current == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { current = dest },
                                icon = {
                                    val showDot = dest == Destination.Settings && vm.availableUpdate != null
                                    BadgedBox(
                                        badge = { if (showDot) Badge() }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.icon,
                                            contentDescription = dest.label
                                        )
                                    }
                                },
                                label = { Text(dest.compactLabel) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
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
