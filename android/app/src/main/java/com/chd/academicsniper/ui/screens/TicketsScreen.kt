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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.components.CreditBadge
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.InfoRow
import com.chd.academicsniper.ui.components.InspectBadge

/**
 * 我的票夹。
 *
 * 一条必须如实呈现的业务事实(桌面版 v1.2.3 专门纠正过):
 *   校方 `useState: 1` 只代表【报名记录有效】。活动结束后, 无论学生是否到场检票,
 *   该字段都保持为 1。因此这里绝不写成"已出勤", 而是如实标注"出勤待核定"。
 *   提前虚报出勤会误导同学以为学分已经到手。
 */
@Composable
fun TicketsScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadTickets() }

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
                    TicketCard(t)
                }
            }
        }
    }
}

@Composable
private fun TicketCard(t: com.chd.academicsniper.core.RegistrationService.Registration) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = t.name.ifEmpty { "（活动名称缺失）" },
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            t.theme?.takeIf { it != t.name }?.let {
                Text(
                    text = "🎙️ $it",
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
                CreditBadge(t.credit)
                InspectBadge(t.inspect?.let { it == "是" })
                StateBadge(t.useState)
            }

            Spacer(Modifier.height(6.dp))
            InfoRow("活动时间", TimeUtil.formatRange(t.startTime, t.endTime))
            InfoRow("地点", t.address)
            InfoRow("报名时刻", t.registrationTime, mono = true)
            t.code?.let { InfoRow("内部编号", "#$it", mono = true) }

            StateExplanation(t.useState)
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