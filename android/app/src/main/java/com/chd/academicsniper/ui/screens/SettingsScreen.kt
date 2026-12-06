package com.chd.academicsniper.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.BuildConfig
import com.chd.academicsniper.core.ConfigStore
import com.chd.academicsniper.ui.AppViewModel

@Composable
fun SettingsScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) {
        vm.refreshWatcherState()
    }
    val cfg = vm.config
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showBatteryGuideDialog by remember { mutableStateOf(false) }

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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        // ---------------- 账户凭证 ----------------
        SectionCard("🔑", "账户与凭证") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (cfg.hasToken) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (cfg.hasToken) "🟢 凭证已就绪" else "⚪ 未绑定凭证",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (cfg.hasToken) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                if (cfg.lastLoginId.isNotEmpty()) {
                    Text(
                        text = "学号 ${cfg.lastLoginId}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.startCampusLogin() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (cfg.hasToken) "重新登录（校园统一身份认证）" else "校园登录（学号 + 密码）", fontSize = 13.5.sp)
            }

            if (cfg.hasToken) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.logout() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0x66EF4444)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0x14EF4444),
                        contentColor = Color(0xFFDC2626)
                    )
                ) { Text("退出登录（清除本机凭证）", fontSize = 12.5.sp, fontWeight = FontWeight.Medium) }
            }
        }

        // ---------------- 后台活动监控 ----------------
        SectionCard("🛰️", "后台活动监控") {
            SwitchRow(
                label = "开启后台监控",
                desc = "发现新活动时发送通知提醒（夜间 23:00~08:00 不检测）",
                checked = vm.watcherEnabled,
                onCheckedChange = { enable ->
                    if (enable) {
                        showBatteryGuideDialog = true
                    } else {
                        vm.toggleWatcher(false)
                    }
                }
            )

            if (showBatteryGuideDialog) {
                AlertDialog(
                    onDismissRequest = { showBatteryGuideDialog = false },
                    title = {
                        Text(
                            text = "建议开启「无限制」省电策略",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    },
                    text = {
                        Text(
                            text = "为确保后台活动监控稳定生效，防止系统在息屏或锁屏后因休眠杀后台导致监控无法准时唤醒，建议将本应用的电池优化策略设为【无限制】（不限制后台运行），并开启【自启动】。",
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showBatteryGuideDialog = false
                                vm.toggleWatcher(true)
                                openBatteryOptimizationSettings(context)
                            }
                        ) {
                            Text("去设置", fontSize = 13.sp)
                        }
                    },
                    dismissButton = {
                        OutlinedButton(
                            onClick = {
                                showBatteryGuideDialog = false
                                vm.toggleWatcher(true)
                            }
                        ) {
                            Text("直接开启", fontSize = 13.sp)
                        }
                    }
                )
            }

            if (vm.watcherEnabled) {
                Spacer(Modifier.height(8.dp))
                SliderRow(
                    label = "巡检周期",
                    value = vm.watcherIntervalMinutes.toFloat(),
                    range = 15f..120f,
                    steps = 6,
                    display = "${vm.watcherIntervalMinutes} 分钟",
                    onValueChange = { vm.updateWatcherInterval(it.toInt()) }
                )

                Spacer(Modifier.height(8.dp))
                val timeStr = if (vm.watcherLastCheckTime > 0) {
                    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                    sdf.format(java.util.Date(vm.watcherLastCheckTime))
                } else "尚未执行"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🟢 监控中 · 累计检查 ${vm.watcherCheckCount} 次", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("上次: $timeStr", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.triggerWatcherCheckNow() },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(
                            text = "立即检查",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = { openBatteryOptimizationSettings(context) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(
                            text = "省电策略",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = { vm.resetWatcherBaseline() },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(
                            text = "重置基准",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // ---------------- 抢票冲刺参数 ----------------
        SectionCard("⚡", "抢票冲刺参数") {
            SliderRow(
                label = "提前冲刺量",
                value = advanceMs,
                range = 0f..2000f,
                steps = 19,
                display = "${advanceMs.toInt()} ms",
                onValueChange = { advanceMs = it }
            )
            SliderRow(
                label = "轮次间隔",
                value = intervalMs,
                range = 50f..1000f,
                steps = 18,
                display = "${intervalMs.toInt()} ms",
                onValueChange = { intervalMs = it }
            )
            SliderRow(
                label = "最大轮数",
                value = maxRetries,
                range = 5f..100f,
                steps = 18,
                display = "${maxRetries.toInt()} 轮",
                onValueChange = { maxRetries = it }
            )
            SliderRow(
                label = "并发请求数",
                value = concurrency,
                range = 1f..10f,
                steps = 8,
                display = "${concurrency.toInt()} 并发",
                onValueChange = { concurrency = it }
            )

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    cfg.advanceMs = advanceMs.toInt()
                    cfg.intervalMs = intervalMs.toInt()
                    cfg.maxRetries = maxRetries.toInt()
                    cfg.concurrency = concurrency.toInt()
                    vm.toast = "抢票参数已保存"
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存冲刺参数", fontSize = 13.sp) }
        }

        // ---------------- 缓存与网络 ----------------
        SectionCard("📦", "数据缓存与查询") {
            SliderRow(
                label = "活动缓存有效期",
                value = cacheTtl,
                range = 10f..720f,
                steps = 70,
                display = "${cacheTtl.toInt()} 分钟",
                onValueChange = { cacheTtl = it }
            )
            Spacer(Modifier.height(4.dp))
            SwitchRow(
                label = "自动加载实时余票",
                desc = "为当前活跃讲座自动抓取实时剩余配额（关闭后仅显示初始配额）",
                checked = liveVotes,
                onCheckedChange = { liveVotes = it }
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    cfg.cacheTtlMinutes = cacheTtl.toInt()
                    cfg.liveVotes = liveVotes
                    vm.toast = "缓存设置已保存"
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存缓存设置", fontSize = 13.sp) }
        }

        // ---------------- 通知与常驻 ----------------
        SectionCard("🔔", "通知与保活") {
            SwitchRow(
                label = "抢票时保持屏幕常亮",
                desc = "仅在前台倒计时期间生效，避免熄屏中断",
                checked = keepAwake,
                onCheckedChange = { keepAwake = it }
            )
            SwitchRow(
                label = "挂机任务前台服务通知",
                desc = "发出低优先级常驻通知，显著降低被系统清理概率",
                checked = foreground,
                onCheckedChange = { foreground = it }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = webhook,
                onValueChange = { webhook = it },
                singleLine = true,
                placeholder = { Text("Webhook 推送地址（飞书/钉钉/企业微信机器人）", fontSize = 12.sp) },
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    cfg.keepScreenOnWhileSniping = keepAwake
                    cfg.foregroundService = foreground
                    cfg.webhookUrl = webhook
                    vm.toast = "通知设置已保存"
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存通知设置", fontSize = 13.sp) }
        }

        // ---------------- 测试联调 ----------------
        SectionCard("🧪", "测试与调试") {
            SwitchRow(
                label = "已截止活动联调模式",
                desc = "允许将已截止活动加入抢票队列并支持「立即测试单发」，用于联调验证抢票链路",
                checked = allowGrabAfterDeadline,
                onCheckedChange = {
                    allowGrabAfterDeadline = it
                    vm.updateAllowGrabAfterDeadline(it)
                }
            )
        }

        // ---------------- 接口地址 ----------------
        SectionCard("🌐", "校方接口服务") {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "默认直连无需 VPN；仅当学校更换入口域名时需修改。",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    if (baseUrl.isBlank()) vm.toast = "接口地址不能为空"
                    else {
                        cfg.baseUrl = baseUrl
                        vm.toast = "接口地址已保存"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) { Text("保存接口地址", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }

        // ---------------- 关于 ----------------
        SectionCard("ℹ️", "关于软件") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "学术活动抢票助手",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Android 原生版 v${BuildConfig.APP_VERSION_NAME}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = "by sanyi",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "本应用是桌面版的 Android 原生重写：抢票引擎的判定语义、时钟对齐、重试预算与抢票窗口合规闸门均与桌面版逐条对齐，并通过全套回归测试。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "数据来源说明：校方活动列表接口单次响应即包含完整业务字段（学术主题、专家履历、现场检票要求、内部编号、咨询电话等），系统在本地直接完成解析展示（这些字段在微信活动页前端被隐藏，接口响应里本就一直带着）。除对未完结场次做最小化余票探测外，未引入任何多余采集请求。",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "使用须知：本工具用于在放票时刻自动化协助抢票与考勤管理，能否抢到最终取决于票量与网络响应。请勿将个人凭证分享他人，并请保持合理并发，共同维护校园服务器健康运转。",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 高级质感卡片容器：温润圆角 + 极细微边框 + 精致排版
 */
@Composable
private fun SectionCard(icon: String, title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Text(icon, fontSize = 14.sp)
                Text(
                    text = " $title",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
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
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    display,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                desc,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 引导跳转至系统后台省电策略/电池优化设置界面
 *
 * 优先直接请求忽略电池优化(呼出免杀授权窗口)，若不支持则跳转应用详情页让用户配置自启动与无限制运行。
 */
fun openBatteryOptimizationSettings(context: Context) {
    val pkg = context.packageName
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    // 1. Android 6.0+ 请求忽略电池优化 (直接呼出系统电池优化免杀授权弹窗)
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

    // 2. 备用兜底：跳转到应用详情设置页 (用户可在此设置省电策略为「无限制」并开启「自启动」)
    val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", pkg, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(appDetailsIntent) }.isSuccess) return

    // 3. 终极兜底：跳转系统电池优化全局列表
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(listIntent) }
    }
}