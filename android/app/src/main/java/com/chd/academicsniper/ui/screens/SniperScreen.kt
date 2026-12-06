package com.chd.academicsniper.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import com.chd.academicsniper.ui.theme.BadgeAcademicBg
import com.chd.academicsniper.ui.theme.BadgeAcademicFg
import com.chd.academicsniper.ui.theme.BadgePracticeBg
import com.chd.academicsniper.ui.theme.BadgePracticeFg
import com.chd.academicsniper.ui.theme.BadgeRedBg
import com.chd.academicsniper.ui.theme.BadgeRedFg

/**
 * 抢票控制台：极简校时栏 + 倒计时任务 + 实时日志
 */
@Composable
fun SniperScreen(vm: AppViewModel) {
    val heightClass = LocalHeightSizeClass.current
    val widthClass = LocalWidthSizeClass.current
    val sideBySide = heightClass == HeightSizeClass.Compact || widthClass != WidthSizeClass.Compact

    Column(Modifier.fillMaxSize()) {
        // 顶栏：紧凑 Tonal 校时条
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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
                        .background(
                            if (vm.clockText.contains("NTP") || vm.clockText.contains("校准"))
                                Color(0xFF15803D)
                            else Color(0xFFD97706)
                        )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = vm.clockText,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(
                    onClick = { vm.calibrateClock() },
                    enabled = !vm.calibrating,
                    modifier = Modifier.size(36.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = if (vm.calibrating) "校准中" else "校准时钟",
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (vm.tasks.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(
                        onClick = { vm.stopAllTasks() },
                        modifier = Modifier.size(36.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.StopCircle,
                            contentDescription = "全部终止",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (sideBySide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxSize()) { TaskList(vm) }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Column(Modifier.weight(1f).fillMaxSize()) { EngineLog(vm) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) { TaskList(vm) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Column(Modifier.weight(0.65f)) { EngineLog(vm) }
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
                message = "暂无抢票任务",
                icon = Icons.Outlined.MyLocation
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
        SniperTask.Phase.Countdown -> "倒计时"
        SniperTask.Phase.Firing -> "冲刺中"
        SniperTask.Phase.Retrying -> "重试 #${task.attempts}"
        SniperTask.Phase.Success -> "已抢到"
        SniperTask.Phase.Failed -> "未抢到"
        SniperTask.Phase.Stopped -> "已停止"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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
                        SniperTask.Phase.Success -> BadgePracticeFg
                        SniperTask.Phase.Failed, SniperTask.Phase.Stopped -> MaterialTheme.colorScheme.onSurfaceVariant
                        SniperTask.Phase.Firing, SniperTask.Phase.Retrying -> BadgeRedFg
                        else -> BadgeAcademicFg
                    },
                    bg = when (task.phase) {
                        SniperTask.Phase.Success -> BadgePracticeBg
                        SniperTask.Phase.Failed, SniperTask.Phase.Stopped -> MaterialTheme.colorScheme.surfaceContainerHigh
                        SniperTask.Phase.Firing, SniperTask.Phase.Retrying -> BadgeRedBg
                        else -> BadgeAcademicBg
                    }
                )
            }

            if (!task.ticketStart.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = task.ticketStart,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (task.phase == SniperTask.Phase.Countdown || task.phase == SniperTask.Phase.Firing) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = TimeUtil.formatCountdown(task.remainingMs),
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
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
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onInstant,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("立即测试单发", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                FilledTonalButton(
                    onClick = onStop,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("移出挂机", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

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
            .background(Color(0xFF121417))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1C1F24))
                .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "日志",
                color = Color(0xFF9CA3AF),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            IconButton(
                onClick = { vm.clearEngineLogs() },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "清空日志",
                    tint = Color(0xFF9CA3AF),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无日志",
                    color = Color(0xFF6B7280),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(logs, key = { it.id }) { item ->
                    val textColor = when (item.level) {
                        LogLevel.SUCCESS -> Color(0xFF4ADE80)
                        LogLevel.WARN -> Color(0xFFFACC15)
                        LogLevel.ERROR -> Color(0xFFF87171)
                        LogLevel.INFO -> Color(0xFF93C5FD)
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "[${item.time}] ",
                            color = Color(0xFF6B7280),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = item.text,
                            color = textColor,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (item.level == LogLevel.SUCCESS) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}
