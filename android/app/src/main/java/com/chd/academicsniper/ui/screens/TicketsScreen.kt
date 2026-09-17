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
import com.chd.academicsniper.core.RawFields
import com.chd.academicsniper.core.RegistrationService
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
 * 「详情」里给的是**校方端口返回的全部字段**: 报名记录 + 活动记录 + 报名详情接口
 * (`/project/academicregistration/ybmxq`) 的原始报文, 而不是我们挑出来的那几个 ——
 * 将来校方加字段也会自动出现。该查询是纯只读的, 不会触发任何代签到行为。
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
 * 「详情」弹窗: 结构化信息 + **校方接口下发的全部字段**。
 * 打开时顺带向校方读一次报名详情原始报文(桌面版那个「检票状态」按钮就是它)。
 */
@Composable
private fun TicketDetailDialog(
    ticket: RegistrationService.Registration,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    LaunchedEffect(ticket.id) { vm.loadTicketStatus(ticket.id, ticket.academicId) }
    val status = vm.ticketStatus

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
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InfoRow("学分认定归属", "${ticket.credit.key.icon} ${ticket.credit.key.label}")
                InfoRow(
                    "报名状态位",
                    ticket.useState?.let { "$it · ${RawFields.useStateLabel(it)}" }
                )
                InfoRow(
                    "现场检票要求",
                    when {
                        ticket.inspect == "是" -> "需要现场检票核销"
                        ticket.inspect == "否" -> "免检票"
                        else -> null
                    }
                )
                InfoRow("报名提交时间", status?.registrationTime ?: ticket.registrationTime, mono = true)
                InfoRow("报名记录 ID", ticket.id.ifEmpty { ticket.registrationId.orEmpty() }, mono = true)
                InfoRow("活动 ID", ticket.academicId, mono = true)
                InfoRow("内部编号", ticket.code, mono = true)
                InfoRow("活动时间", TimeUtil.formatRange(ticket.startTime, ticket.endTime))
                InfoRow("抢票时间", TimeUtil.formatRange(ticket.ticketStart, ticket.ticketEnd))
                InfoRow("地点", ticket.address)

                StateExplanation(ticket.useState)

                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                Text("校方接口下发的全部字段", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "以下为原始报文里的字段, 未做删减; 未收录的键名直接显示原样。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (vm.ticketStatusLoading) {
                    Spacer(Modifier.height(6.dp))
                    Text("正在向校方读取报名详情…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                vm.ticketStatusError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("报名详情读取失败：$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                RawSection(
                    title = "报名记录",
                    fields = RawFields.of(ticket.toJson(), skip = setOf("academic"))
                )
                RawSection(title = "活动记录", fields = RawFields.of(ticket.activity?.json))
                status?.detail?.let {
                    RawSection(
                        title = "报名详情接口原始报文",
                        fields = RawFields.of(it, skip = setOf("academic", "ChdAcademicRegistration"))
                    )
                }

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

/** 一组原始字段: 有内容才渲染, 避免出现空标题 */
@Composable
private fun RawSection(title: String, fields: List<RawFields.Field>) {
    if (fields.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    fields.forEach { f ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
            Text(
                text = f.label,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 10.dp)
            )
            Text(
                text = f.value,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontFamily = if (f.value.length <= 24) FontFamily.Monospace else FontFamily.Default
            )
        }
    }
}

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