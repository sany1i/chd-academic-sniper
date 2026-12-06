package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.SniperTask
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.LogLevel
import com.chd.academicsniper.ui.adaptive.HeightSizeClass
import com.chd.academicsniper.ui.adaptive.LocalHeightSizeClass
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.components.Badge
import com.chd.academicsniper.ui.components.EmptyHint

/**
 * 抢票控制台：极简高品质 HUD 仪表盘与实时冲刺流
 */
@Composable
fun SniperScreen(vm: AppViewModel) {
    val heightClass = LocalHeightSizeClass.current
    val widthClass = LocalWidthSizeClass.current
    val sideBySide = heightClass == HeightSizeClass.Compact || widthClass != WidthSizeClass.Compact

    Column(Modifier.fillMaxSize()) {
        // ---------------- 顶栏: 现代 HUD 仪器条 ----------------
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (vm.clockText.contains("NTP") || vm.clockText.contains("校准")) Color(0xFF10B981) else Color(0xFFF59E0B))
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "基准校时",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = vm.clockText,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                OutlinedButton(
                    onClick = { vm.calibrateClock() },
                    enabled = !vm.calibrating,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (vm.calibrating) "校准中…" else "📡 校准", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                if (vm.tasks.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(
                        onClick = { vm.stopAllTasks() },
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color(0x66EF4444)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0x14EF4444),
                            contentColor = Color(0xFFDC2626)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("全部终止", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

        if (sideBySide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxSize()) { TaskList(vm) }
                Spacer(Modifier.width(1.dp))
                HorizontalDivider(
                    modifier = Modifier.fillMaxSize().width(1.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
                Column(Modifier.weight(1f).fillMaxSize()) { EngineLog(vm) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) { TaskList(vm) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Column(Modifier.weight(0.7f)) { EngineLog(vm) }
            }
        }
    }
}

@Composable
private fun TaskList(vm: AppViewModel) {
    if (vm.tasks.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EmptyHint(
                message = "暂无挂机抢票任务",
                secondaryMessage = "在【活动大厅】选择讲座后点击「预约抢票」或「挂机捡漏」，\n任务将在此自动倒计时并在放票时刻毫秒级开火。"
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(vm.tasks, key = { it.activityId }) { task ->
            TaskCard(
                task = task,
                onInstant = { vm.instantGrab(task.activityId, task.activityName) },
                onStop = { vm.stopTask(task.activityId) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(task: SniperTask, onInstant: () -> Unit, onStop: () -> Unit) {
    val phaseText = when (task.phase) {
        SniperTask.Phase.Countdown -> "倒计时中"
        SniperTask.Phase.Firing -> "正在开火"
        SniperTask.Phase.Retrying -> "冲刺重试中（第 ${task.attempts} 轮）"
        SniperTask.Phase.Success -> "抢票成功"
        SniperTask.Phase.Failed -> "未能抢到"
        SniperTask.Phase.Stopped -> "已停止"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = task.activityName,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Badge(
                    text = phaseText,
                    fg = when (task.phase) {
                        SniperTask.Phase.Success -> Color(0xFF059669)
                        SniperTask.Phase.Failed, SniperTask.Phase.Stopped -> Color(0xFF64748B)
                        SniperTask.Phase.Firing, SniperTask.Phase.Retrying -> Color(0xFFDC2626)
                        else -> MaterialTheme.colorScheme.primary
                    },
                    bg = when (task.phase) {
                        SniperTask.Phase.Success -> Color(0x1810B981)
                        SniperTask.Phase.Failed, SniperTask.Phase.Stopped -> Color(0x1864748B)
                        SniperTask.Phase.Firing, SniperTask.Phase.Retrying -> Color(0x18EF4444)
                        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    }
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = "放票时刻 ${task.ticketStart.orEmpty()}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))

            // 倒计时大字
            if (task.phase == SniperTask.Phase.Countdown || task.phase == SniperTask.Phase.Firing) {
                Text(
                    text = TimeUtil.formatCountdown(task.remainingMs),
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp)),
                    progress = { progressOf(task.remainingMs) }
                )
            }

            if (task.lastMessage.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = task.lastMessage,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            // 操作按钮
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onInstant,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("\u26A1 立即测试单发", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(
                    onClick = onStop,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color(0x66EF4444)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0x14EF4444),
                        contentColor = Color(0xFFDC2626)
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("移出挂机", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** 用一个 5 分钟上限把剩余时间映射成进度条比例(仅作视觉参考) */
private fun progressOf(remainingMs: Long): Float {
    val window = 5 * 60 * 1000f
    return (1f - (remainingMs.coerceIn(0, window.toLong()).toFloat() / window)).coerceIn(0f, 1f)
}

@Composable
private fun EngineLog(vm: AppViewModel) {
    val logs = vm.engineLogs
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
    ) {
        // 终端顶栏: 红黄绿指示灯 + 标题 + 清空按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                )
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF59E0B))
                )
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981))
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "实时冲刺流 / Live Console",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            OutlinedButton(
                onClick = { vm.clearEngineLogs() },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFF475569)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF1E293B)),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "清空",
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 终端主体日志流
        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无日志，等待任务触发…",
                    color = Color(0xFF64748B),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(logs, key = { it.id }) { item ->
                    val textColor = when (item.level) {
                        LogLevel.SUCCESS -> Color(0xFF4ADE80)
                        LogLevel.WARN -> Color(0xFFFACC15)
                        LogLevel.ERROR -> Color(0xFFF87171)
                        LogLevel.INFO -> Color(0xFF93C5FD)
                    }
                    val isBold = item.level == LogLevel.SUCCESS

                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "[${item.time}] ",
                            color = Color(0xFF64748B),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = item.text,
                            color = textColor,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}