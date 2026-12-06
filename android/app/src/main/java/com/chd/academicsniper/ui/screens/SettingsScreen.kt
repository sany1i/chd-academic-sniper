package com.chd.academicsniper.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.BuildConfig
import com.chd.academicsniper.core.AppSharer
import com.chd.academicsniper.core.AppUpdater
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.components.Badge
import com.chd.academicsniper.ui.components.SectionHeading

/**
 * 设置页（仿 MyCHU AdaptiveSettingsSection：外部标题 + Tonal 分组卡 + 实时生效 + 极简文案）
 */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) {
        vm.refreshWatcherState()
    }
    val cfg = vm.config
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showBatteryGuideDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }

    var advanceMs by remember { mutableStateOf(cfg.advanceMs.toFloat()) }
    var intervalMs by remember { mutableStateOf(cfg.intervalMs.toFloat()) }
    var maxRetries by remember { mutableStateOf(cfg.maxRetries.toFloat()) }
    var concurrency by remember { mutableStateOf(cfg.concurrency.toFloat()) }
    var cacheTtl by remember { mutableStateOf(cfg.cacheTtlMinutes.toFloat()) }
    var liveVotes by remember { mutableStateOf(cfg.liveVotes) }
    var webhook by remember { mutableStateOf(cfg.webhookUrl) }
    var baseUrl by remember { mutableStateOf(cfg.baseUrl) }
    var keepAwake by remember { mutableStateOf(cfg.keepScreenOnWhileSniping) }
    var foreground by remember { mutableStateOf(cfg.foregroundService) }
    var allowGrabAfterDeadline by remember { mutableStateOf(vm.allowGrabAfterDeadline) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        // ---------------- 账号 ----------------
        SettingsSection("账号") {
            SettingsActionRow(
                icon = Icons.Outlined.AccountCircle,
                title = if (cfg.hasToken) "已登录" else "未登录",
                trailingText = cfg.lastLoginId.ifEmpty { null },
                showChevron = false,
                onClick = null
            )
            SettingsDivider()
            SettingsActionRow(
                icon = Icons.Outlined.Login,
                title = if (cfg.hasToken) "重新登录" else "校园登录",
                onClick = { vm.startCampusLogin() }
            )
            if (cfg.hasToken) {
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Outlined.Logout,
                    title = "退出登录",
                    tint = MaterialTheme.colorScheme.error,
                    showChevron = false,
                    onClick = { vm.logout() }
                )
            }
        }

        // ---------------- 后台监控 ----------------
        SettingsSection("后台监控") {
            SwitchRow(
                label = "新活动提醒",
                desc = "23:00–08:00 静默",
                checked = vm.watcherEnabled,
                onCheckedChange = { enable ->
                    if (enable) {
                        showBatteryGuideDialog = true
                    } else {
                        vm.toggleWatcher(false)
                    }
                }
            )

            if (vm.watcherEnabled) {
                SettingsDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    SliderRow(
                        label = "巡检周期",
                        value = vm.watcherIntervalMinutes.toFloat(),
                        range = 15f..120f,
                        steps = 6,
                        display = "${vm.watcherIntervalMinutes} 分钟",
                        onValueChange = { vm.updateWatcherInterval(it.toInt()) }
                    )

                    val timeStr = if (vm.watcherLastCheckTime > 0) {
                        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(vm.watcherLastCheckTime))
                    } else "未执行"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "累计 ${vm.watcherCheckCount} 次",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "上次 $timeStr",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { vm.triggerWatcherCheckNow() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Text("立即检查", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        FilledTonalButton(
                            onClick = { openBatteryOptimizationSettings(context) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Text("省电策略", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        FilledTonalButton(
                            onClick = { vm.resetWatcherBaseline() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Text("重置基准", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // ---------------- 抢票参数（实时生效） ----------------
        SettingsSection("抢票参数") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                SliderRow(
                    label = "提前冲刺",
                    value = advanceMs,
                    range = 0f..2000f,
                    steps = 19,
                    display = "${advanceMs.toInt()} ms",
                    onValueChange = { advanceMs = it; cfg.advanceMs = it.toInt() }
                )
                SliderRow(
                    label = "轮次间隔",
                    value = intervalMs,
                    range = 50f..1000f,
                    steps = 18,
                    display = "${intervalMs.toInt()} ms",
                    onValueChange = { intervalMs = it; cfg.intervalMs = it.toInt() }
                )
                SliderRow(
                    label = "最大轮数",
                    value = maxRetries,
                    range = 5f..100f,
                    steps = 18,
                    display = "${maxRetries.toInt()} 轮",
                    onValueChange = { maxRetries = it; cfg.maxRetries = it.toInt() }
                )
                SliderRow(
                    label = "并发数",
                    value = concurrency,
                    range = 1f..10f,
                    steps = 8,
                    display = "${concurrency.toInt()}",
                    onValueChange = { concurrency = it; cfg.concurrency = it.toInt() }
                )
            }
        }

        // ---------------- 通用与保活 ----------------
        SettingsSection("通用") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                SliderRow(
                    label = "缓存有效期",
                    value = cacheTtl,
                    range = 10f..720f,
                    steps = 70,
                    display = "${cacheTtl.toInt()} 分钟",
                    onValueChange = { cacheTtl = it; cfg.cacheTtlMinutes = it.toInt() }
                )
            }
            SettingsDivider()
            SwitchRow(
                label = "自动查余票",
                checked = liveVotes,
                onCheckedChange = { liveVotes = it; cfg.liveVotes = it }
            )
            SettingsDivider()
            SwitchRow(
                label = "倒计时屏幕常亮",
                checked = keepAwake,
                onCheckedChange = { keepAwake = it; cfg.keepScreenOnWhileSniping = it }
            )
            SettingsDivider()
            SwitchRow(
                label = "挂机前台通知",
                checked = foreground,
                onCheckedChange = { foreground = it; cfg.foregroundService = it }
            )
            SettingsDivider()
            SwitchRow(
                label = "联调模式",
                desc = "允许挂机已截止活动",
                checked = allowGrabAfterDeadline,
                onCheckedChange = {
                    allowGrabAfterDeadline = it
                    vm.updateAllowGrabAfterDeadline(it)
                }
            )
        }

        // ---------------- 高级 ----------------
        SettingsSection("高级") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = webhook,
                    onValueChange = { webhook = it },
                    label = { Text("Webhook 推送") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        IconButton(onClick = {
                            cfg.webhookUrl = webhook
                            vm.toast = "已保存"
                        }) {
                            Icon(Icons.Outlined.Check, contentDescription = "保存")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("接口地址") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        IconButton(onClick = {
                            if (baseUrl.isBlank()) vm.toast = "地址不能为空"
                            else {
                                cfg.baseUrl = baseUrl
                                vm.toast = "已保存"
                            }
                        }) {
                            Icon(Icons.Outlined.Check, contentDescription = "保存")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ---------------- 关于（仿 MyCHU 极简落款 + GitHub 检查更新） ----------------
        SettingsSection("关于") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "学术活动抢票助手",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "v${BuildConfig.APP_VERSION_NAME}",
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "by sanyi",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SettingsDivider()
            val updateTrailing = when {
                vm.updateChecking -> "检查中…"
                vm.availableUpdate != null -> "发现 ${vm.availableUpdate!!.tagName}"
                else -> "GitHub"
            }
            SettingsActionRow(
                icon = Icons.Outlined.SystemUpdate,
                title = "检查更新",
                trailingText = updateTrailing,
                trailingHighlight = vm.availableUpdate != null,
                onClick = { vm.openUpdateDialog() }
            )
            SettingsDivider()
            SettingsActionRow(
                icon = Icons.Outlined.Share,
                title = "分享应用",
                onClick = { showShareDialog = true }
            )
            SettingsDivider()
            SettingsActionRow(
                icon = Icons.Outlined.OpenInBrowser,
                title = "开源仓库",
                trailingText = "${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}",
                onClick = { AppUpdater.openInBrowser(context, "https://github.com/${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}") }
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showShareDialog) {
        val qrBitmap = remember { AppSharer.createQrBitmap(AppSharer.SHARE_URL, 520) }
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("分享应用", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "下载二维码",
                                modifier = Modifier.size(180.dp)
                            )
                        }
                    }
                    Text(
                        text = "扫码下载最新版 · v${BuildConfig.APP_VERSION_NAME}",
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                showShareDialog = false
                                if (!AppSharer.shareLink(context)) {
                                    vm.toast = "无法调起系统分享"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("分享链接", fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                        }
                        FilledTonalButton(
                            onClick = {
                                showShareDialog = false
                                if (!AppSharer.shareInstalledApk(context)) {
                                    vm.toast = "导出安装包失败"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("发安装包", fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(AppSharer.SHARE_URL))
                            vm.toast = "已复制下载链接"
                            showShareDialog = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制下载链接", fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }

    if (vm.updateDialogVisible && vm.availableUpdate != null) {
        val rel = vm.availableUpdate!!
        val sizeStr = rel.apk?.let { AppUpdater.formatSize(it.sizeBytes) }.orEmpty()
        AlertDialog(
            onDismissRequest = { vm.dismissUpdateDialog() },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("发现新版本", fontWeight = FontWeight.Bold)
                    Badge(
                        text = rel.tagName,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        mono = true
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "v${BuildConfig.APP_VERSION_NAME} → ${rel.tagName}",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (rel.notes.isNotBlank()) {
                        Text(
                            text = rel.notes,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (vm.updateDownloading) {
                        val p = vm.updateProgress
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (p != null) {
                                LinearProgressIndicator(
                                    progress = { p },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "下载中 ${(p * 100).toInt()}% (${AppUpdater.formatSize(vm.updateDownloadedBytes)} / ${AppUpdater.formatSize(vm.updateTotalBytes)})",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "正在连接 GitHub 下载…",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    vm.updateDownloadError?.let { err ->
                        Text(
                            text = err,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.downloadAndInstallUpdate(context) },
                    enabled = !vm.updateDownloading,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    val label = when {
                        vm.updateDownloading -> "下载中…"
                        rel.apk != null && sizeStr.isNotEmpty() -> "下载更新 ($sizeStr)"
                        rel.apk != null -> "下载更新"
                        else -> "前往 GitHub"
                    }
                    Text(label)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { AppUpdater.openInBrowser(context, rel.htmlUrl) },
                        enabled = !vm.updateDownloading
                    ) {
                        Text("浏览器打开")
                    }
                    TextButton(
                        onClick = { vm.dismissUpdateDialog() },
                        enabled = !vm.updateDownloading
                    ) {
                        Text("稍后")
                    }
                }
            }
        )
    }

    if (showBatteryGuideDialog) {
        AlertDialog(
            onDismissRequest = { showBatteryGuideDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("后台省电策略", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "建议将电池策略设为「无限制」并开启自启动，防止息屏断连。",
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatteryGuideDialog = false
                        vm.toggleWatcher(true)
                        openBatteryOptimizationSettings(context)
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("去设置")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBatteryGuideDialog = false
                        vm.toggleWatcher(true)
                    }
                ) {
                    Text("直接开启")
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeading(title)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    trailingText: String? = null,
    trailingHighlight: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    showChevron: Boolean = true,
    onClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else tint,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (trailingHighlight) FontWeight.SemiBold else FontWeight.Normal,
                color = if (trailingHighlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: String,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontSize = 13.5.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = display,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    desc: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = label,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!desc.isNullOrBlank()) {
                Text(
                    text = desc,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

fun openBatteryOptimizationSettings(context: Context) {
    val pkg = context.packageName
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val isIgnoring = powerManager?.isIgnoringBatteryOptimizations(pkg) == true
        if (!isIgnoring) {
            val reqIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (reqIntent.resolveActivity(context.packageManager) != null) {
                if (runCatching { context.startActivity(reqIntent) }.isSuccess) return
            }
        }
    }

    val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", pkg, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(appDetailsIntent) }.isSuccess) return

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(listIntent) }
    }
}
