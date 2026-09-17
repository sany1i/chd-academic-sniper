package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.BuildConfig
import com.chd.academicsniper.core.ConfigStore
import com.chd.academicsniper.ui.AppViewModel

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val cfg = vm.config
    val clipboard = LocalClipboardManager.current

    var tokenInput by remember { mutableStateOf("") }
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        // ---------------- 登录凭证 ----------------
        SectionCard("🔑 登录凭证") {
            Text(
                text = if (cfg.hasToken) "已绑定凭证（出于安全不回显，留空即保持不变）"
                else "尚未登录。推荐直接用学校统一身份认证登录（学号 + 密码），登录后自动获取凭证。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            // 主路径: 校园统一认证登录(与"长大课表"同一条路)
            Button(
                onClick = { vm.startCampusLogin() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (cfg.hasToken) "重新登录（校园统一认证）" else "校园登录（学号 + 密码）") }

            Spacer(Modifier.height(6.dp))
            if (cfg.lastLoginId.isNotEmpty()) {
                Text(
                    text = "上次登录学号：${cfg.lastLoginId}（登录页会自动填上，密码不保存）",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "登录在应用内的学校官方页面上完成，本应用不接触也不保存你的密码。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            Text(
                text = "备选：粘贴微信链接",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                singleLine = false,
                maxLines = 3,
                label = { Text("粘贴 Token 或完整微信链接", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val text = clipboard.getText()?.text
                        if (text.isNullOrBlank()) vm.toast = "剪贴板为空"
                        else {
                            tokenInput = text
                            vm.importTokenFromText(text)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("从剪贴板导入", fontSize = 13.sp) }

                OutlinedButton(
                    onClick = {
                        if (tokenInput.isBlank()) vm.verifyToken() else vm.importTokenFromText(tokenInput)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("校验并绑定", fontSize = 13.sp) }
            }
            vm.authError?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.logout() }) { Text("退出登录（清除本机凭证）", fontSize = 13.sp) }
        }

        // ---------------- 抢票参数 ----------------
        SectionCard(" 抢票冲刺参数") {
            Text(
                text = "手机网络抖动比桌面大，建议把「提前冲刺量」调大一些。" +
                    "开火偏早不会失败 —— 校方返回「尚未到抢票时间」时引擎会自动继续重试，",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            SliderRow(
                label = "提前冲刺量",
                value = advanceMs,
                range = 0f..1000f,
                steps = 19,
                display = "${advanceMs.toInt()} ms",
                onValueChange = { advanceMs = it }
            )
            SliderRow(
                label = "冲刺轮次间隔",
                value = intervalMs,
                range = 20f..1000f,
                steps = 48,
                display = "${intervalMs.toInt()} ms",
                onValueChange = { intervalMs = it }
            )
            SliderRow(
                label = "最大冲刺轮数",
                value = maxRetries,
                range = 1f..120f,
                steps = 118,
                display = "${maxRetries.toInt()} 轮",
                onValueChange = { maxRetries = it }
            )
            SliderRow(
                label = "每轮并发请求",
                value = concurrency,
                range = 1f..20f,
                steps = 18,
                display = "${concurrency.toInt()} 并发",
                onValueChange = { concurrency = it }
            )

            val coverage = (maxRetries.toInt() * intervalMs.toInt() / 1000.0)
            Text(
                text = "当前覆盖窗口约 ${String.format("%.1f", coverage)} 秒 —— " +
                    "只要请求落在这个区间内就还有机会，网络抖动会被它吸收。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "提示：并发与轮数越大，对校方服务器压力越大。请勿设置得过于激进。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    cfg.advanceMs = advanceMs.toInt()
                    cfg.intervalMs = intervalMs.toInt()
                    cfg.maxRetries = maxRetries.toInt()
                    cfg.concurrency = concurrency.toInt()
                    vm.toast = "抢票参数已保存"
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存抢票参数") }
        }

        // ---------------- 缓存与流量 ----------------
        SectionCard("📦 活动缓存与流量") {
            SliderRow(
                label = "缓存有效期",
                value = cacheTtl,
                range = 10f..720f,
                steps = 70,
                display = "${cacheTtl.toInt()} 分钟",
                onValueChange = { cacheTtl = it }
            )
            Text(
                text = "有效期内打开活动大厅 / 翻页 / 搜索 / 筛选全部零校园请求。" +
                    "过期后后台静默同步全校全量列表，实时余票只对活跃活动抓取。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "自动加载实时余票",
                desc = "关闭后只显示初始配额，同步仅发列表请求，流量最小",
                checked = liveVotes,
                onCheckedChange = { liveVotes = it }
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    cfg.cacheTtlMinutes = cacheTtl.toInt()
                    cfg.liveVotes = liveVotes
                    vm.toast = "缓存设置已保存（立即生效）"
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存缓存设置") }
        }

        // ---------------- 测试开关 ----------------
        SectionCard("🧪 测试开关") {
            SwitchRow(
                label = "允许对已截止活动挂机",
                desc = "关闭时：抢票仅允许在合法放票窗口期内进行，截止后校方通道已关闭，" +
                    "无论是否有退票回流余票都无法提交，继续冲刺只会产生无效请求。" +
                    "开启后：活动大厅里「活动已结束 / 抢票截止 / 活动进行中」的活动都会变成" +
                    "「🧪 加入测试队列」可点击，用来联调抢票链路（开火 → 判定结果 → 重试 → 收尾）。" +
                    "加入队列后，到【抢票控制台】点任务卡上的「\u26A1 立即测试单发」，" +
                    "还能不等倒计时立刻强发一次。测完请关掉。",
                checked = allowGrabAfterDeadline,
                onCheckedChange = {
                    allowGrabAfterDeadline = it
                    // 立即写入并让活动大厅重组, 否则卡片按钮不会更新
                    vm.updateAllowGrabAfterDeadline(it)
                }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (vm.allowGrabAfterDeadline) {
                    "✅ 当前已开启：回到【活动大厅】即可看到已截止活动的按钮变成「🧪 加入测试队列」。\n回到【抢票控制台】点任务卡上的「立即测试单发」可立刻强发一次。"
                } else {
                    "当前关闭：已截止活动仍显示为禁用状态（合规口径）。"
                },
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = if (vm.allowGrabAfterDeadline) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ---------------- 通知与保活 ----------------
        SectionCard("🔔 通知与保活") {
            SwitchRow(
                label = "抢票时保持屏幕常亮",
                desc = "仅在本应用处于前台时生效，避免倒计时期间息屏",
                checked = keepAwake,
                onCheckedChange = { keepAwake = it }
            )
            SwitchRow(
                label = "挂机时显示常驻通知",
                desc = "以前台服务方式运行，显著降低被系统回收的概率",
                checked = foreground,
                onCheckedChange = { foreground = it }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = webhook,
                onValueChange = { webhook = it },
                singleLine = true,
                label = { Text("Webhook 推送地址（可留空）", fontSize = 12.sp) },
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
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存通知设置") }
        }

        // ---------------- 接口地址 ----------------
        SectionCard(" 校方接口地址") {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                singleLine = true,
                label = { Text("baseUrl", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "默认 ${ConfigStore.DEFAULT_BASE_URL}，校内外均可直连，无需校园网 / WebVPN。" +
                    "仅当学校更换入口地址时才需修改。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    if (baseUrl.isBlank()) {
                        vm.toast = "接口地址不能为空"
                    } else {
                        cfg.baseUrl = baseUrl
                        vm.toast = "接口地址已保存"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存接口地址") }
        }

        // ---------------- 关于 ----------------
        SectionCard("ℹ️ 关于") {
            Text(
                text = "学术活动抢票助手 · Android 版 v${BuildConfig.APP_VERSION_NAME}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "本应用是桌面版的 Android 原生重写：抢票引擎的判定语义、时钟对齐、" +
                    "重试预算与抢票窗口合规闸门均与桌面版逐条对齐，并已通过移植过来的回归测试。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "本版不含应用内自动更新（桌面版该功能默认隐藏）。Android 商店不接受此类工具，" +
                    "如需升级请直接安装新的 APK。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "数据来源：校方活动列表接口单次响应即包含完整业务字段（学术主题、专家履历、" +
                    "现场检票要求、内部编号、咨询电话等），系统在本地完成解析与展示（这些字段在微信活动页前端被隐藏，接口响应里本就一直带着）。" +
                    "除对未完结场次做最小化余票探测外，未引入任何附加采集请求。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Text(
                text = "使用须知：本工具只是帮你在放票瞬间自动点按钮，能否抢到最终取决于票量与运气。" +
                    "请勿将自己的 Token 分享给他人；也请合理设置并发，不要恶意高频请求学校服务器。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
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
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(
                display,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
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
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp)
            Text(
                desc,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}