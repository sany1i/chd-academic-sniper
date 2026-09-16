package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.SniperTask
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.adaptive.HeightSizeClass
import com.chd.academicsniper.ui.adaptive.LocalHeightSizeClass
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.components.EmptyHint

/**
 * 抢票控制台。
 *
 * 适配重点: 手机横屏时竖向空间只有 ~400dp, 若仍按竖屏的"上下堆叠"排版,
 * 日志区会被挤成一条缝。因此横屏(HeightSizeClass.Compact)与宽屏改为
 * **左右分栏**: 左边任务卡, 右边引擎日志。
 */
@Composable
fun SniperScreen(vm: AppViewModel) {
    val heightClass = LocalHeightSizeClass.current
    val widthClass = LocalWidthSizeClass.current
    val sideBySide = heightClass == HeightSizeClass.Compact || widthClass != WidthSizeClass.Compact

    Column(Modifier.fillMaxSize()) {
        // 顶栏: 时钟状态 + 全局操作
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("时钟校准", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(vm.clockText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            if (vm.tasks.isNotEmpty()) {
                OutlinedButton(onClick = { vm.stopAllTasks() }) {
                    Text("全部终止", fontSize = 13.sp)
                }
            }
        }

        HorizontalDivider()

        if (sideBySide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxSize()) { TaskList(vm) }
                Spacer(Modifier.width(1.dp))
                HorizontalDivider(
                    modifier = Modifier.fillMaxSize().width(1.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Column(Modifier.weight(1f).fillMaxSize()) { EngineLog(vm) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) { TaskList(vm) }
                HorizontalDivider()
                Column(Modifier.weight(0.7f)) { EngineLog(vm) }
            }
        }
    }
}

@Composable
private fun TaskList(vm: AppViewModel) {
    if (vm.tasks.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EmptyHint("暂无挂机任务")
            Text(
                text = "到【活动大厅】选择讲座后点「预约抢票」或「挂机捡漏」，\n任务会在这里倒计时并在放票瞬间自动开火。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(vm.tasks, key = { it.activityId }) { task ->
            TaskCard(task = task, onStop = { vm.stopTask(task.activityId) })
        }
    }
}

@Composable
private fun TaskCard(task: SniperTask, onStop: () -> Unit) {
    val phaseText = when (task.phase) {
        SniperTask.Phase.Countdown -> "倒计时中"
        SniperTask.Phase.Firing -> "正在开火"
        SniperTask.Phase.Retrying -> "冲刺重试中（第 ${task.attempts} 轮）"
        SniperTask.Phase.Success -> "抢票成功"
        SniperTask.Phase.Failed -> "未能抢到"
        SniperTask.Phase.Stopped -> "已停止"
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = task.activityName,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "放票 ${task.ticketStart.orEmpty()}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))

            // 倒计时大字: 用等宽字体避免数字跳动时宽度抖动
            if (task.phase == SniperTask.Phase.Countdown || task.phase == SniperTask.Phase.Firing) {
                Text(
                    text = TimeUtil.humanizeRemaining(task.remainingMs),
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    progress = { progressOf(task.remainingMs) }
                )
            } else {
                Text(
                    text = phaseText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when (task.phase) {
                        SniperTask.Phase.Success -> MaterialTheme.colorScheme.secondary
                        SniperTask.Phase.Failed, SniperTask.Phase.Stopped ->
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.primary
                    }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = phaseText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onStop) { Text("移出挂机", fontSize = 12.sp) }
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
    val ev = vm.lastEvent
    Column(Modifier.fillMaxSize()) {
        Text(
            text = "引擎日志",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        HorizontalDivider()
        if (ev == null) {
            EmptyHint("等待任务事件…")
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            LogLine("事件", ev.type)
            ev.activityName?.let { LogLine("活动", it) }
            ev.attempt?.let { LogLine("轮次", "$it / ${ev.maxRetries ?: "-"}") }
            ev.workerId?.let { LogLine("线程", it.toString()) }
            ev.code?.let { LogLine("业务码", it.toString()) }
            ev.timeNow?.let { LogLine("时刻", it) }
            ev.remainingMs?.let { LogLine("剩余", TimeUtil.humanizeRemaining(it)) }
            ev.message?.let { LogLine("说明", it) }
            ev.msg?.let { LogLine("响应", it) }
        }
    }
}

@Composable
private fun LogLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}