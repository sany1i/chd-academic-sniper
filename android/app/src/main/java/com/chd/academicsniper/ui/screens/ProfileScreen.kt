package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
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
 * 学籍档案：个人学术信息、出勤指标与学籍培养
 */
@Composable
fun ProfileScreen(vm: AppViewModel) {
    val widthClass = LocalWidthSizeClass.current
    val statsColumns = if (widthClass == WidthSizeClass.Compact) 2 else 4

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
            EmptyHint(
                message = "尚未登录校园统一身份认证",
                secondaryMessage = "登录后自动获取凭证并同步你的完整学籍档案。"
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.startCampusLogin() },
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
            ) { Text("校园登录（学号 + 密码）") }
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
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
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
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ---------------- 隐私承诺 ----------------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x1F10B981))
                .border(1.dp, Color(0x4010B981), RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            Text(
                text = "\uD83D\uDD12 校方在活动列表为用户发送的信息中就已包含个人档案信息，只是在微信活动页前端隐藏，本页只做解析与展示，应用不会向任何第三方上传个人信息。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFF065F46)
            )
        }

        // ---------------- 统计指标 ----------------
        Text("学术出勤与抢票指标", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("已获学术门票", stats.totalTickets.toString(), "场"),
                Triple("官方已归档出勤", stats.attendedTickets.toString(), "场"),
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
                    repeat(statsColumns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // ---------------- 学业培养与个人档案 ----------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("学业培养、院系归属与个人档案", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(Modifier.height(8.dp))

                InfoRow("学号", u.xh, mono = true)
                InfoRow("培养学院", u.college)
                InfoRow("所修专业", u.major)
                InfoRow("所在年级", u.grade)
                InfoRow("行政班级", u.className ?: "未设独立班（按专业统一培养）")
                InfoRow("入学时间", u.enrollDate?.let { formatDate(it) })
                InfoRow("培养方式", u.examMode ?: "统招全日制")

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(Modifier.height(8.dp))

                InfoRow("姓名", u.name)
                InfoRow("生理性别", u.gender)
                InfoRow("出生日期", u.birthDate?.let { formatDate(it) })
                InfoRow("联系电话", u.phone, mono = true)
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
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f)
            ) { Text("复制学籍摘要", fontSize = 13.sp, fontWeight = FontWeight.Medium) }

            OutlinedButton(
                onClick = { vm.verifyToken() },
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f)
            ) { Text("刷新档案", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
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
                fontSize = 11.5.sp,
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