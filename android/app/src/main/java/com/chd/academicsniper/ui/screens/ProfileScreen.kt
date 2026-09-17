package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.InfoRow

/**
 * 学籍档案。
 *
 * 设计取向(与桌面版一致): 公共活动大厅里绝不掺杂个人敏感字段;
 * 而在**只在本机运行**的档案页里完整呈现由校方接口读取到的个人档案,
 * 方便核对校方数据库记录、一键复制学籍摘要用于填报材料。
 *
 * 适配重点: 统计卡片在窄屏排成 2 列(而不是硬挤 5 列把文字压扁),
 * 宽屏才一字排开 —— 这正是桌面版 `.profile-stats-grid` 想解决却被窄屏破坏的问题。
 */
@Composable
fun ProfileScreen(vm: AppViewModel) {
    val widthClass = LocalWidthSizeClass.current
    val statsColumns = if (widthClass == WidthSizeClass.Compact) 2 else 5

    LaunchedEffect(Unit) {
        if (vm.profile == null) vm.loadActivities()
    }

    val u = vm.profile
    if (u == null) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EmptyHint("尚未登录，无法读取学籍档案")
            Button(
                onClick = { vm.startCampusLogin() },
                modifier = Modifier.padding(horizontal = 32.dp)
            ) { Text("校园登录（学号 + 密码）") }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "登录后自动获取凭证并读取你的学籍档案。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val stats = vm.profileStats()
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------------- 身份抬头 ----------------
        Card(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(52.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = u.name.takeLast(1).ifEmpty { "学" },
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(u.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = listOfNotNull(u.college, u.major).joinToString(" · ").ifEmpty { "院系信息未记录" },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "学号 ${u.xh.orEmpty()}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ---------------- 隐私承诺 ----------------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0x1F10B981), RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            Text(
                text = "\uD83D\uDD12 校方在活动列表为用户发送的信息中就已包含个人档案信息，只是在微信活动页前端隐藏，本页只做解析与展示，应用不会向任何第三方上传个人信息。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFF065F46)
            )
        }

        // ---------------- 五维统计 ----------------
        Text("学术出勤与抢票指标", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        // 按行分块, 每块内用 weight 均分 —— 窄屏 2 列, 宽屏 5 列, 不会把文字压扁
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("已获学术门票", stats.totalTickets.toString(), "场"),
                Triple("官方已归档出勤", stats.attendedTickets.toString(), "场"),
                Triple("活动结束待核定", stats.endedPendingTickets.toString(), "场待归档"),
                Triple("待开讲讲座", stats.upcomingTickets.toString(), "场未开讲"),
                Triple("运行中挂机任务", stats.runningTasks.toString(), "个")
            ).chunked(statsColumns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { (label, value, unit) ->
                        StatCard(
                            label = label,
                            value = value,
                            unit = unit,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // 补齐空位, 避免最后一行把卡片拉宽
                    repeat(statsColumns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // ---------------- 学业培养与个人档案 ----------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("️ 学业培养、院系归属与个人档案", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                InfoRow("学号 (xh)", u.xh, mono = true)
                InfoRow("培养学院 (szxy)", u.college)
                InfoRow("所修专业 (zymc)", u.major)
                InfoRow("所在年级 (sznj)", u.grade)
                InfoRow("行政班级 (szbj)", u.className ?: "未设独立班（按专业统一培养）")
                InfoRow("入学时间 (rxsj)", u.enrollDate?.let { formatDate(it) })
                InfoRow("培养方式 (ksfs)", u.examMode ?: "统招全日制")

                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                InfoRow("姓名 (xm)", u.name)
                InfoRow("生理性别 (xb)", u.gender)
                InfoRow("出生日期 (csrq)", u.birthDate?.let { formatDate(it) })
                InfoRow("联系电话 (lxdh)", u.phone, mono = true)
            }
        }

        // ---------------- 操作 ----------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(vm.profileSummaryText()))
                    vm.toast = "已复制学籍摘要到剪贴板"
                },
                modifier = Modifier.weight(1f)
            ) { Text("复制学籍摘要", fontSize = 13.sp) }

            OutlinedButton(
                onClick = { vm.verifyToken() },
                modifier = Modifier.weight(1f)
            ) { Text("向校方刷新档案", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = unit,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** 校方日期字段形如 2026-09-01 00:00:00, 这里只保留日期部分 */
private fun formatDate(raw: String): String {
    val ms = TimeUtil.parseMs(raw) ?: return raw
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
    return sdf.format(java.util.Date(ms))
}