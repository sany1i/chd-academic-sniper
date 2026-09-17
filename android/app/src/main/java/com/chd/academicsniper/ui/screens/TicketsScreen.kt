package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.TicketRows
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.components.CreditBadge
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.InfoRow
import com.chd.academicsniper.ui.components.InspectBadge

/**
 * 我的票夹 —— 版式对齐桌面版: 卡片表面只放关键信息, 完整数据收进「详情」弹窗。
 *
 * 一条必须如实呈现的业务事实(桌面版 v1.2.3 专门纠正过):
 *   校方 `useState: 1` 只代表【报名记录有效】。活动结束后, 无论学生是否到场检票,
 *   该字段都保持为 1。因此这里绝不写成"已出勤", 而是如实标注"出勤待核定"。
 *   提前虚报出勤会误导同学以为学分已经到手。
 *
 * 「详情」里给的是与桌面版【检票状态】完全一致的 10 项字段(清单与口径见 core/TicketRows.kt) ——
 * 其中姓名 / 学号 / 所属学院 / 所在年级只有校方报名详情接口
 * (`/project/academicregistration/ybmxq`) 才下发, 打开弹窗时读一次。该查询是纯只读的,
 * 不会触发任何代签到行为。
 */
@Composable
fun TicketsScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadTickets() }
    var detailOf by remember { mutableStateOf<RegistrationService.Registration?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("我的票夹", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "共 ${vm.tickets.size} 条报名记录（由校方接口实时读取）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = { vm.loadTickets() }) { Text("刷新", fontSize = 13.sp) }
        }

        HorizontalDivider()

        when {
            vm.ticketsLoading && vm.tickets.isEmpty() ->
                Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                }

            vm.ticketsError != null && vm.tickets.isEmpty() ->
                EmptyHint("读取报名记录失败：${vm.ticketsError}")

            vm.tickets.isEmpty() ->
                EmptyHint("暂无报名记录。可在【活动大厅】参与抢票或挂机捡漏。")

            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(vm.tickets, key = { it.id.ifEmpty { it.academicId } }) { t ->
                    TicketCard(ticket = t, onDetail = { detailOf = t })
                }
            }
        }
    }

    detailOf?.let { t ->
        TicketDetailDialog(ticket = t, vm = vm, onDismiss = { detailOf = null })
    }
}

/**
 * 卡片表面只留"一眼要看的": 活动名 / 主题 / 三个徽章 / 活动时间 / 地点 + 「详情」入口。
 * 报名时刻、内部编号、状态位释义、以及校方原始字段全部收进弹窗。
 */
@Composable
private fun TicketCard(ticket: RegistrationService.Registration, onDetail: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = ticket.name.ifEmpty { "（活动名称缺失）" },
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            ticket.theme?.takeIf { it != ticket.name }?.let {
                Text(
                    text = "\uD83C\uDF99 $it",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CreditBadge(ticket.credit)
                InspectBadge(ticket.inspect?.let { it == "是" })
                StateBadge(ticket.useState)
            }

            Spacer(Modifier.height(6.dp))
            InfoRow("活动时间", TimeUtil.formatRange(ticket.startTime, ticket.endTime))
            InfoRow("地点", ticket.address)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDetail) {
                    Text("\uD83D\uDCC4 详情", fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * 「详情」弹窗 —— 字段清单与桌面版【检票状态】弹窗**逐条对齐**的那 10 项(见 core/TicketRows.kt)。
 * 打开时向校方读一次报名详情(ybmxq), 因为姓名/学号/学院/年级只有那个接口才下发。
 */
@Composable
private fun TicketDetailDialog(
    ticket: RegistrationService.Registration,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    LaunchedEffect(ticket.id) { vm.loadTicketStatus(ticket.id, ticket.academicId) }
    val status = vm.ticketStatus

    val useState = status?.useState ?: ticket.useState
    val rows = TicketRows.of(
        TicketRows.Input(
            credit = ticket.credit,
            registrationId = ticket.id.ifEmpty { ticket.registrationId.orEmpty() },
            activityId = ticket.academicId,
            registrationTime = status?.registrationTime ?: ticket.registrationTime,
            useState = useState,
            ended = TicketRows.isEnded(ticket.startTime, ticket.endTime),
            inspectRaw = ticket.inspect,
            needInspect = status?.needInspect,
            detail = status?.detail,
            row = ticket.toJson()
        )
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = ticket.name.ifEmpty { "报名详情" },
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            // 标签压在值上方而不是左右排: 「学分认定归属」的值有 60 多字,
            // 「报名状态位 (useState)」这个标签本身也够长, 窄屏并排会把两边都挤烂。
            Column(Modifier.verticalScroll(rememberScrollState())) {
                rows.forEach { TicketField(it) }

                if (vm.ticketStatusLoading) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "正在向校方读取报名详情…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                vm.ticketStatusError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("报名详情读取失败：$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                StateExplanation(useState)

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "\uD83D\uDEE1 只读与真实性说明：以上数据直接读取自校方官方接口原始报文，" +
                        "本查询为纯只读操作，不会执行任何代签到行为；数据仅在本机解析与展示，" +
                        "应用不会向任何第三方上传个人信息。",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

/** 一行字段: 上标签下值, 值不截断(长文本换行显示) */
@Composable
private fun TicketField(row: TicketRows.Row) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(
            text = row.label,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = row.value,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = if (LABEL_IS_MONO.contains(row.label)) FontFamily.Monospace else FontFamily.Default,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

/** 纯编号类字段用等宽字体, 便于核对位数 */
private val LABEL_IS_MONO = setOf(
    TicketRows.REGISTRATION_ID, TicketRows.ACTIVITY_ID, TicketRows.STUDENT_NO
)

@Composable
private fun StateBadge(useState: String?) {
    val (text, fg, bg) = when (useState) {
        "2" -> Triple("2 已出勤 · 官方已归档", androidx.compose.ui.graphics.Color(0xFF047857), androidx.compose.ui.graphics.Color(0x1F10B981))
        "1" -> Triple("1 报名有效 · 出勤待核定", androidx.compose.ui.graphics.Color(0xFF475569), androidx.compose.ui.graphics.Color(0xFFF1F5F9))
        "0" -> Triple("0 已退选 / 初始", androidx.compose.ui.graphics.Color(0xFF94A3B8), androidx.compose.ui.graphics.Color(0xFFF1F5F9))
        else -> return
    }
    com.chd.academicsniper.ui.components.Badge(text = text, fg = fg, bg = bg)
}

/**
 * 状态位释义。
 * 刻意不做推测性解释 —— 校方未向学生端开放实时检票流水,
 * 仅凭 useState=1 无法区分"已检票待归档"与"未到场缺勤"。
 */
@Composable
private fun StateExplanation(useState: String?) {
    if (useState != "1") return
    Spacer(Modifier.height(8.dp))
    Text(
        text = "说明：校方底层 useState=1 仅表示报名记录有效。活动结束后，无论是否到场检票，" +
            "该状态都保持为 1；待主办方核对签到名单并归档后，出勤有效者才会变更为 2。最终以校方官方归档为准。",
        fontSize = 11.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}