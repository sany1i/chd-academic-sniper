package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.TicketRows
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.components.Badge
import com.chd.academicsniper.ui.components.CreditBadge
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.FilterChipGroup
import com.chd.academicsniper.ui.components.InfoRow
import com.chd.academicsniper.ui.components.InspectBadge
import com.chd.academicsniper.ui.components.ParsedCheckInQr
import com.chd.academicsniper.ui.components.QrScannerDialog

/**
 * 我的票夹与出勤归档
 *
 * 核心架构与校方业务口径对齐：
 * 1. 【🎟️ 我的票夹 (我报名的)】：源自 /project/academicregistration/querysignup
 *    - 票夹状态只由**可验证的事实**驱动：官方出勤归档库是否命中 + 活动是否已结束。
 *      报名状态位 useState 的 0/1 含义校方未公开（实测刚抢到票时是 0、几天后变 1），
 *      因此**界面不解释它**，退选按钮与打卡入口也与它彻底解绑。
 *    - 退票窗口期：自报名成功起至活动开讲时刻（academicStarttime）前允许在线退票；开讲后接口硬性拦截。
 *    - 布局约束：退票按钮必须**绝对居左**（物理阻断与右侧操作误触）。
 * 2. 【🎓 出勤归档 (我参加的)】：源自 /Statisticscontroller/QueryPersonalRecords
 *    - 校方现场核销并经主办方审核归档后的真正学分库，包含分类统计与 DETAILED 明细。
 * 3. 【⚡ 1:1 微信检票凭证】：像素级复刻校方微信端 Vant + #AE1C1C 风格凭据界面，供现场工作人员查验。
 * 4. 【📷 现场扫码打卡】：CameraX + ML Kit 原生相机快速扫码，解析 md5id 并自动核销弹出凭证。
 */
@Composable
fun TicketsScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) {
        vm.loadTickets()
    }

    var selectedTab by remember { mutableStateOf(0) }
    // 出勤归档的学分类别筛选。用 rememberSaveable: 切页签/转屏后不该把用户刚选的类别丢掉
    var attendanceCreditFilter by rememberSaveable { mutableStateOf(Classification.CREDIT_FILTER_ALL) }
    var detailOf by remember { mutableStateOf<RegistrationService.Registration?>(null) }
    var refundTarget by remember { mutableStateOf<RegistrationService.Registration?>(null) }
    var checkInTarget by remember { mutableStateOf<RegistrationService.Registration?>(null) }
    var qrScannerTarget by remember { mutableStateOf<RegistrationService.Registration?>(null) }
    var isGlobalQrScannerOpen by remember { mutableStateOf(false) }
    var isAddCustomAttendanceOpen by remember { mutableStateOf(false) }
    var deleteCustomTarget by remember { mutableStateOf<RegistrationService.AttendanceRecord?>(null) }
    var editCustomTarget by remember { mutableStateOf<RegistrationService.AttendanceRecord?>(null) }
    var customDetailTarget by remember { mutableStateOf<RegistrationService.AttendanceRecord?>(null) }
    var weChatVoucherTicket by remember { mutableStateOf<RegistrationService.Registration?>(null) }
    var weChatVoucherTime by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        // 顶部功能栏与刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (selectedTab == 0) "我的票夹 (我报名的)" else "出勤归档 (我参加的)",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (selectedTab == 0) {
                        "共 ${vm.activeTickets.size} 场待出勤/待归档 · 实时联网"
                    } else {
                        val customCount = vm.customAttendanceRecords.size
                        val customSuffix = if (customCount > 0) "（含自主登记 $customCount 场）" else ""
                        "出勤归档共 ${vm.attendanceStats?.totalAttended ?: vm.attendanceRecords.size} 场$customSuffix"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedTab == 0) {
                    Button(
                        onClick = { isGlobalQrScannerOpen = true },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("📷 现场扫码", fontSize = 13.sp)
                    }
                } else {
                    Button(
                        onClick = { isAddCustomAttendanceOpen = true },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("➕ 登记活动", fontSize = 13.sp)
                    }
                }
                OutlinedButton(
                    onClick = { vm.loadTickets() },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("刷新", fontSize = 13.sp)
                }
            }
        }

        // 双页签切换
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("🎟️ 我的票夹 (${vm.activeTickets.size})", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = {
                    Text(
                        text = "🎓 出勤归档 (${vm.attendanceStats?.totalAttended ?: vm.attendanceRecords.size})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            )
        }

        HorizontalDivider()

        if (selectedTab == 0) {
            // 页签 0: 我的票夹 (仅展示未归档的待出勤/待审核场次，已归档场次完全移入出勤归档)
            when {
                vm.ticketsLoading && vm.tickets.isEmpty() ->
                    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                    }

                vm.ticketsError != null && vm.tickets.isEmpty() ->
                    EmptyHint("读取报名记录失败：${vm.ticketsError}")

                vm.activeTickets.isEmpty() -> {
                    if (vm.tickets.isNotEmpty()) {
                        EmptyHint("🎉 您的所有已报名活动均已通过审核并计入出勤归档（共 ${vm.tickets.size} 场）。\n请切换至右侧【出勤归档】页签查看学分认定结果。")
                    } else {
                        EmptyHint("暂无报名记录。可在【活动大厅】参与抢票或挂机捡漏。")
                    }
                }

                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(vm.activeTickets, key = { it.id.ifEmpty { it.academicId } }) { t ->
                        TicketCard(
                            ticket = t,
                            isArchived = vm.isTicketArchived(t),
                            onDetail = { detailOf = t },
                            onRefund = { refundTarget = t },
                            onCheckIn = { checkInTarget = t }
                        )
                    }
                }
            }
        } else {
            // 页签 1: 官方出勤归档
            when {
                vm.attendanceLoading && vm.attendanceRecords.isEmpty() ->
                    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                    }

                vm.attendanceError != null && vm.attendanceRecords.isEmpty() ->
                    EmptyHint("读取官方出勤归档失败：${vm.attendanceError}")

                else -> {
                    // 学分类别归并: 看板 / 筛选按钮 / 列表三者**同源**
                    // (三桶之和恒等于明细条数, 否则会出现"全部 12 场, 可学术 5 + 科创 4")
                    val creditBuckets = remember(vm.attendanceRecords, vm.attendanceStats) {
                        Classification.bucketByCredit(
                            records = vm.attendanceRecords,
                            keyOf = { Classification.creditOf(it.academicName, it.academicType, it.academicCode).key },
                            declared = vm.attendanceStats?.typeCounts?.map { it.type to it.count }.orEmpty()
                        )
                    }

                    // 「其他」桶可能不再存在(如校方补标了类型), 此时该筛选按钮会消失。
                    // 不把筛选态一起复位的话, 用户会卡在一个再也点不回去的空列表上。
                    LaunchedEffect(creditBuckets.otherCount) {
                        if (attendanceCreditFilter == CreditKey.Other.key && creditBuckets.otherCount == 0) {
                            attendanceCreditFilter = Classification.CREDIT_FILTER_ALL
                        }
                    }

                    val shownRecords = creditBuckets.rowsFor(attendanceCreditFilter)

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            AttendanceSummaryCard(
                                stats = vm.attendanceStats,
                                totalRecords = vm.attendanceRecords.size,
                                customCount = vm.customAttendanceRecords.size,
                                buckets = creditBuckets
                            )
                        }

                        // 分类筛选栏: 仅在确有明细可筛时出现, 不给"点了没反应"的按钮
                        if (vm.attendanceRecords.isNotEmpty()) {
                            item {
                                AttendanceCreditFilterBar(
                                    selected = attendanceCreditFilter,
                                    buckets = creditBuckets,
                                    onSelect = { attendanceCreditFilter = it }
                                )
                            }
                        }

                        if (vm.attendanceRecords.isEmpty()) {
                            item {
                                EmptyHint("暂无官方归档出勤记录。主办方核对签到名单并完成归档后，学分记录将实时更新到此。")
                            }
                        } else if (shownRecords.isEmpty()) {
                            item {
                                EmptyHint("暂无【$attendanceCreditFilter】归档记录。可在上方切换查看全部。")
                            }
                        } else {
                            items(shownRecords, key = { it.id }) { record ->
                                AttendanceCard(
                                    record = record,
                                    onDetail = {
                                        if (record.isCustom) {
                                            customDetailTarget = record
                                        } else {
                                            val matched = vm.tickets.firstOrNull { t ->
                                                (t.academicId.isNotBlank() && (t.academicId == record.id || t.academicId == record.academicCode)) ||
                                                (t.code?.isNotBlank() == true && record.academicCode?.isNotBlank() == true && t.code == record.academicCode) ||
                                                (t.name.isNotBlank() && record.academicName.isNotBlank() && (t.name == record.academicName || com.chd.academicsniper.ui.isTicketArchived(t, listOf(record))))
                                            }
                                            if (matched != null) {
                                                detailOf = matched
                                            } else {
                                                val json = org.json.JSONObject().apply {
                                                    put("id", record.id)
                                                    put("academicId", record.id)
                                                    put("academicName", record.academicName)
                                                    record.academicTheme?.let { put("academicTheme", it) }
                                                    record.academicType?.let { put("academicType", it) }
                                                    record.academicCode?.let { put("academicCode", it) }
                                                    record.startTime?.let { put("academicStarttime", it) }
                                                    record.endTime?.let { put("academicEndtime", it) }
                                                    record.academicOrganizer?.let { put("academicOrganizer", it) }
                                                    record.academicLecturer?.let { put("academicLecturer", it) }
                                                    record.academicAddress?.let { put("academicAddress", it) }
                                                    put("useState", "2")
                                                    vm.profile?.let { prof ->
                                                        put("userName", prof.name)
                                                        put("userId", prof.xh)
                                                        put("userCollege", prof.college)
                                                        put("userGrade", prof.grade)
                                                    }
                                                }
                                                detailOf = RegistrationService.Registration(json, null)
                                            }
                                        }
                                    },
                                    onDelete = if (record.isCustom) {
                                        { deleteCustomTarget = record }
                                    } else null,
                                    onEdit = if (record.isCustom) {
                                        { editCustomTarget = record }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 详情弹窗
    detailOf?.let { t ->
        TicketDetailDialog(
            ticket = t,
            isArchived = if (selectedTab == 1) true else vm.isTicketArchived(t),
            vm = vm,
            onDismiss = { detailOf = null }
        )
    }

    // 退票确认弹窗
    refundTarget?.let { t ->
        RefundConfirmDialog(
            ticket = t,
            onConfirm = {
                vm.refundTicket(t.id, t.name)
                refundTarget = null
            },
            onDismiss = { refundTarget = null }
        )
    }

    // 现场自主检票弹窗 (仅保留相机扫码与出示 1:1 凭证)
    checkInTarget?.let { t ->
        CheckInPromptDialog(
            ticket = t,
            onLaunchScanner = {
                checkInTarget = null
                qrScannerTarget = t
            },
            onDirectVoucher = {
                weChatVoucherTicket = t
                weChatVoucherTime = formatWeChatTime()
                checkInTarget = null
            },
            onDismiss = { checkInTarget = null }
        )
    }

    // 单场活动专属相机扫码核销
    qrScannerTarget?.let { t ->
        QrScannerDialog(
            activityNameHint = t.name,
            onScanned = { parsed ->
                qrScannerTarget = null
                if (parsed.isTest) {
                    vm.toast = "【仿真测试】模拟核销完成，已调出 1:1 微信检票凭证"
                    weChatVoucherTicket = t
                    weChatVoucherTime = formatWeChatTime()
                } else {
                    vm.checkInTicket(parsed.md5id, t.academicId) { ok, _ ->
                        if (ok) {
                            // 向校方接口请求核销成功后，自动调出 1:1 微信检票凭证供工作人员查验
                            weChatVoucherTicket = t
                            weChatVoucherTime = formatWeChatTime()
                        }
                    }
                }
            },
            onDismiss = { qrScannerTarget = null }
        )
    }

    // 全局相机扫码核销 (由顶栏「📷 现场扫码」触发)
    if (isGlobalQrScannerOpen) {
        QrScannerDialog(
            activityNameHint = "对准活动签到二维码，自动匹配票夹核销",
            onScanned = { parsed ->
                isGlobalQrScannerOpen = false
                val matched = if (!parsed.academicId.isNullOrEmpty()) {
                    vm.activeTickets.firstOrNull { it.academicId == parsed.academicId }
                        ?: vm.tickets.firstOrNull { it.academicId == parsed.academicId }
                } else {
                    // 现场纯 MD5 码不带讲座 ID 时，优先智能匹配当前进行中/今日待检票活动
                    val pendingTickets = vm.activeTickets.filter { it.useState != "1" && it.useState != "2" }
                    val now = System.currentTimeMillis()
                    val ongoing = pendingTickets.firstOrNull { ticket ->
                        val s = com.chd.academicsniper.core.TimeUtil.parseMs(ticket.startTime) ?: 0L
                        val e = com.chd.academicsniper.core.TimeUtil.parseMs(ticket.endTime) ?: Long.MAX_VALUE
                        now in (s - 7200_000L)..(e + 7200_000L)
                    }
                    ongoing ?: pendingTickets.firstOrNull() ?: vm.activeTickets.firstOrNull() ?: vm.tickets.firstOrNull()
                }

                if (matched != null) {
                    if (parsed.isTest) {
                        vm.toast = "【仿真测试】已匹配【${matched.name}】，调出检票凭证"
                        weChatVoucherTicket = matched
                        weChatVoucherTime = formatWeChatTime()
                    } else {
                        vm.checkInTicket(parsed.md5id, matched.academicId) { ok, _ ->
                            if (ok) {
                                weChatVoucherTicket = matched
                                weChatVoucherTime = formatWeChatTime()
                            }
                        }
                    }
                } else {
                    vm.toast = "已扫出签到码，但票夹中未找到待核销活动"
                }
            },
            onDismiss = { isGlobalQrScannerOpen = false }
        )
    }

    // 1:1 像素级复刻微信端检票凭证全屏弹窗
    weChatVoucherTicket?.let { t ->
        WeChatTicketDialog(
            ticket = t,
            entranceTime = weChatVoucherTime.ifEmpty { formatWeChatTime() },
            profile = vm.profile,
            status = vm.ticketStatus,
            onDismiss = { weChatVoucherTicket = null }
        )
    }

    // 自主登记活动弹窗
    if (isAddCustomAttendanceOpen) {
        AddCustomAttendanceDialog(
            onDismiss = { isAddCustomAttendanceOpen = false },
            onConfirm = { name, type, org, lec, thm, time, addr, rem ->
                vm.addCustomAttendance(
                    name = name,
                    type = type,
                    organizer = org,
                    lecturer = lec,
                    theme = thm,
                    time = time,
                    address = addr,
                    remarks = rem
                )
                isAddCustomAttendanceOpen = false
            }
        )
    }

    // 删除自主登记记录二次确认弹窗
    deleteCustomTarget?.let { rec ->
        DeleteCustomAttendanceDialog(
            record = rec,
            onDismiss = { deleteCustomTarget = null },
            onConfirm = {
                vm.deleteCustomAttendance(rec.id)
                deleteCustomTarget = null
            }
        )
    }

    // 自主登记活动详情弹窗
    customDetailTarget?.let { rec ->
        CustomAttendanceDetailDialog(
            record = rec,
            onDismiss = { customDetailTarget = null },
            onDelete = {
                deleteCustomTarget = rec
            }
        )
    }

    // 修改自主登记活动弹窗
    editCustomTarget?.let { rec ->
        EditCustomAttendanceDialog(
            record = rec,
            onDismiss = { editCustomTarget = null },
            onConfirm = { name, type, org, lec, thm, time, addr, rem ->
                vm.updateCustomAttendance(
                    id = rec.id,
                    name = name,
                    type = type,
                    organizer = org,
                    lecturer = lec,
                    theme = thm,
                    time = time,
                    address = addr,
                    remarks = rem
                )
                editCustomTarget = null
            }
        )
    }
}

/**
 * 门票卡片：
 * 1. 顶部标题与主题；
 * 2. 徽章栏（学分认定、免检/现场检票、双轨出勤状态）；
 * 3. 活动时间与地点；
 * 4. 底栏两极布局：极左侧退票（物理隔离），极右侧打卡与详情。
 */
@Composable
private fun TicketCard(
    ticket: RegistrationService.Registration,
    isArchived: Boolean,
    onDetail: () -> Unit,
    onRefund: () -> Unit,
    onCheckIn: () -> Unit
) {
    val now = System.currentTimeMillis()
    val startMs = TimeUtil.parseMs(ticket.startTime)
    val isPastStart = startMs != null && now >= startMs
    val isEnded = TicketRows.isEnded(ticket.startTime, ticket.endTime, now)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CreditBadge(ticket.credit)
                InspectBadge(ticket.inspect?.let { it == "是" })
                StateBadge(useState = ticket.useState, isArchived = isArchived, isEnded = isEnded)
            }

            Spacer(Modifier.height(6.dp))
            InfoRow("活动时间", TimeUtil.formatRange(ticket.startTime, ticket.endTime))
            InfoRow("地点", ticket.address)

            Spacer(Modifier.height(8.dp))

            // 底栏操作栏：两极排布（退票居左，打卡/详情居右）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isPastStart) {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("已过退票期", fontSize = 12.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = onRefund,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color(0x66EF4444)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0x14EF4444),
                            contentColor = Color(0xFFDC2626)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("⚠️ 退选", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // 极右端：现场打卡 + 详情
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onCheckIn,
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("⚡ 现场打卡", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onDetail,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("📄 详情", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * 官方出勤归档总览看板卡片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendanceSummaryCard(
    stats: RegistrationService.AttendanceStats?,
    totalRecords: Int,
    customCount: Int = 0,
    buckets: Classification.CreditBuckets<RegistrationService.AttendanceRecord>
) {
    val count = stats?.totalAttended ?: totalRecords
    // 校方汇总场次与本地归并总数不等时**如实标注口径**, 绝不静默取一个数字糊过去
    // (与活动大厅「本地 456 / 校方声明 457 场」同一个原则)
    val gap = count - buckets.totalCount

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0x4010B981)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "🎓 学分出勤总计",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF047857)
                    )
                    if (customCount > 0) {
                        Text(
                            text = "(含自主登记 $customCount 场)",
                            fontSize = 11.sp,
                            color = Color(0xFFB45309),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Text(
                    text = "$count 场",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF047857)
                )
            }

            Spacer(Modifier.height(12.dp))

            // 计算学术学分中校级与院级的细分场次 (a+b场: a=校级, b=院级)
            val schoolCount = if (buckets.byRows) {
                buckets.academic.count { Classification.isSchoolLevel(it.academicName, it.academicType, it.academicCode) }
            } else {
                stats?.typeCounts
                    ?.filter { it.type.contains("校") && (it.type.contains("讲座") || it.type.contains("学术")) }
                    ?.sumOf { it.count } ?: 0
            }
            val collegeCount = if (buckets.byRows) {
                (buckets.academicCount - schoolCount).coerceAtLeast(0)
            } else {
                val declaredCol = stats?.typeCounts
                    ?.filter { it.type.contains("院") && (it.type.contains("讲座") || it.type.contains("学术")) }
                    ?.sumOf { it.count } ?: 0
                if (declaredCol > 0) declaredCol else (buckets.academicCount - schoolCount).coerceAtLeast(0)
            }

            // 两大学分核心分栏: 明确区分【学术学分】与【科创实践学分】
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CreditTally(
                    modifier = Modifier.weight(1f),
                    icon = CreditKey.Academic.icon,
                    title = CreditKey.Academic.label,
                    countText = "${schoolCount}+${collegeCount}场",
                    fg = Color(0xFF1D4ED8),
                    bg = Color(0x0F2563EB),
                    border = Color(0x402563EB),
                    hint = "校级+院级讲座（专硕需3+3场，学硕需5+5场，博士需8+8场）"
                )
                CreditTally(
                    modifier = Modifier.weight(1f),
                    icon = CreditKey.Practice.icon,
                    title = Classification.PRACTICE_TALLY_TITLE,
                    countText = "${buckets.practiceCount} 场",
                    fg = Color(0xFF047857),
                    bg = Color(0x1410B981),
                    border = Color(0x4010B981),
                    hint = "青咖沙龙、至臻讲堂等科研创新实践活动（硕博均需满5次）"
                )
            }

            // 未归类的单独成列(中性灰, 不抢学术蓝/科创绿), 且仍计入总场次 —— 不再被静默丢掉
            if (buckets.otherCount > 0) {
                Spacer(Modifier.height(8.dp))
                CreditTally(
                    icon = CreditKey.Other.icon,
                    title = "其他 / 未归类",
                    countText = "${buckets.otherCount} 场",
                    fg = Color(0xFF475569),
                    bg = Color(0x0F64748B),
                    border = Color(0x4064748B),
                    hint = "校方未标注活动类型或类型不在两类之内，暂无法认定学分（仍计入归档总场次）"
                )
            }

            // 校方原始分类单独一行如实展示, 作为双栏归并的凭证 ——
            // 两套口径并列才能解释"数字为什么是这个"
            if (stats?.typeCounts?.isNotEmpty() == true) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "校方原始分类",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    stats.typeCounts.forEach { item ->
                        Badge(
                            text = "${item.type}: ${item.count}场",
                            fg = Color(0xFF065F46),
                            bg = Color(0x2610B981)
                        )
                    }
                }
            }

            if (gap > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (buckets.byRows) {
                        "⚠️ 校方汇总 $count 场，其中 $gap 场未提供明细，暂无法在此逐条列出。"
                    } else {
                        "⚠️ 校方汇总 $count 场，其中 $gap 场分类未标注，未计入两类学分。"
                    },
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = Color(0xFFB45309),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x14F59E0B), RoundedCornerShape(6.dp))
                        .border(1.dp, Color(0x40F59E0B), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * 单个学分口径的计数块（学术 / 科创实践 / 其他共用同一套排版）。
 *
 * 抽出来是为了让三处**必然**排版一致 —— 抄三遍迟早会漂移成三种样子。
 */
@Composable
private fun CreditTally(
    icon: String,
    title: String,
    countText: String,
    fg: Color,
    bg: Color,
    border: Color,
    hint: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$icon $title",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = countText,
                fontSize = if (countText.length >= 6) 13.sp else if (countText.length >= 5) 14.sp else 15.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = hint,
            fontSize = 10.5.sp,
            lineHeight = 14.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CreditTally(
    icon: String,
    title: String,
    count: Int,
    fg: Color,
    bg: Color,
    border: Color,
    hint: String,
    modifier: Modifier = Modifier
) {
    CreditTally(
        icon = icon,
        title = title,
        countText = "$count 场",
        fg = fg,
        bg = bg,
        border = border,
        hint = hint,
        modifier = modifier
    )
}

/**
 * 出勤归档的分类筛选栏。
 *
 * 按钮上的数字与上方看板、下方列表**同源**（都取自同一份 [Classification.CreditBuckets]）,
 * 所以"按钮写几场、点进去就看到几条"必然成立。
 * 「其他」只在确有未归类记录时才出现 —— 不给一个点了必然是空列表的按钮。
 */
@Composable
private fun AttendanceCreditFilterBar(
    selected: String,
    buckets: Classification.CreditBuckets<RegistrationService.AttendanceRecord>,
    onSelect: (String) -> Unit
) {
    val options = buildList {
        add(Classification.CREDIT_FILTER_ALL)
        add(CreditKey.Academic.key)
        add(CreditKey.Practice.key)
        if (buckets.otherCount > 0) add(CreditKey.Other.key)
    }

    FilterChipGroup(
        label = "分类查看",
        options = options,
        selected = selected,
        onSelect = onSelect,
        displayName = { key ->
            when (key) {
                CreditKey.Academic.key -> "${CreditKey.Academic.icon} 学术学分 (${buckets.academicCount})"
                CreditKey.Practice.key -> "${CreditKey.Practice.icon} ${Classification.PRACTICE_TALLY_TITLE} (${buckets.practiceCount})"
                CreditKey.Other.key -> "${CreditKey.Other.icon} 其他 (${buckets.otherCount})"
                else -> "全部 (${buckets.totalCount})"
            }
        }
    )
}

/**
 * 单条出勤归档卡片
 */
@Composable
private fun AttendanceCard(
    record: RegistrationService.AttendanceRecord,
    onDetail: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = record.academicName.ifEmpty { "（活动名称未记录）" },
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            record.academicTheme?.takeIf { it != record.academicName }?.let {
                Text(
                    text = "🎤 $it",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }

            // 学分归属必须排在第一位 —— 归档卡片上"这场算哪种学分"是最要紧的信息。
            // 用 FlowRow 而不是 Row: 三枚徽章在窄屏 + 大字体下必须能换行, 不能横向溢出。
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (record.isCustom) {
                    Badge(
                        text = "📌 自主登记",
                        fg = Color(0xFFB45309),
                        bg = Color(0x1FF59E0B)
                    )
                }
                CreditBadge(Classification.creditOf(record.academicName, record.academicType, record.academicCode))
                record.academicType?.let {
                    // 用中性灰而不是蓝色: 蓝=学术学分、绿=科创实践学分是固定语义色,
                    // 活动类型徽章借用蓝色会让科创活动看起来"像是学术学分"
                    Badge(text = it, fg = Color(0xFF475569), bg = Color(0xFFF1F5F9))
                }
                if (!record.isCustom) {
                    Badge(
                        text = record.remarks ?: "已审核归档",
                        fg = Color(0xFF047857),
                        bg = Color(0x1F10B981)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            InfoRow("活动时间", TimeUtil.formatRange(record.startTime, record.endTime))
            if (record.academicOrganizer != null) {
                InfoRow("主办单位", record.academicOrganizer)
            }
            if (record.academicLecturer != null) {
                InfoRow("主讲人", record.academicLecturer)
            }
            if (record.academicAddress != null) {
                InfoRow("活动地点", record.academicAddress)
            }
            if (record.academicCode != null) {
                InfoRow("学术编号", record.academicCode)
            }
            record.remarks?.let { InfoRow("审核备注", it) }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color(0x66EF4444)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0x14EF4444),
                            contentColor = Color(0xFFDC2626)
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("🗑️ 删除", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onEdit != null) {
                        OutlinedButton(
                            onClick = onEdit,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("✏️ 修改信息", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    OutlinedButton(
                        onClick = onDetail,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("📄 详情", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * 票夹状态徽章。
 *
 * 只由**可验证的事实**驱动: 官方出勤归档库是否命中 + 活动本身是否已结束。
 * 报名状态位 0 / 1 不再参与判定 —— 其含义校方从未公开, 拿它当闸门会把刚抢到的票
 * 显示成「已退选」(见 TicketRows.useStateDisplay 的注释)。
 */
@Composable
private fun StateBadge(useState: String?, isArchived: Boolean, isEnded: Boolean) {
    val uState = useState?.trim()
    val (text, fg, bg) = when {
        isArchived -> Triple("官方已归档出勤", Color(0xFF047857), Color(0x1F10B981))
        uState == "2" -> Triple("2 已出勤 · 官方已归档", Color(0xFF047857), Color(0x1F10B981))
        isEnded -> {
            if (uState == "1") {
                Triple("已结束 · 已签到待归档", Color(0xFF047857), Color(0x1F10B981))
            } else {
                Triple("活动已结束 · 待归档", Color(0xFF475569), Color(0xFFF1F5F9))
            }
        }
        uState == "1" -> Triple("1 已签到", Color(0xFF047857), Color(0x1F10B981))
        uState == "0" -> Triple("0 待检票", Color(0xFF0284C7), Color(0x1F0284C7))
        else -> Triple("报名成功", Color(0xFF0284C7), Color(0x1F0284C7))
    }
    Badge(text = text, fg = fg, bg = bg)
}

/**
 * 「详情」弹窗
 */
@Composable
private fun TicketDetailDialog(
    ticket: RegistrationService.Registration,
    isArchived: Boolean,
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
            isArchived = isArchived,
            inspectRaw = ticket.inspect,
            needInspect = status?.needInspect,
            detail = status?.detail,
            row = ticket.toJson()
        )
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = ticket.name.ifEmpty { "报名详情" },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ticket.theme?.takeIf { it.isNotBlank() && it != ticket.name }?.let { theme ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "🎤 主题：$theme",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(12.dp)) {
                        rows.forEach { TicketField(it) }
                    }
                }

                if (vm.ticketStatusLoading) {
                    Text(
                        text = "正在向校方读取报名详情…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                vm.ticketStatusError?.let {
                    Text("报名详情读取失败：$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                // 绿色说明与免责声明卡片
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x1410B981), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0x3310B981), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isArchived) "📜 出勤说明：该活动已在校方官方学分出勤库中完成出勤归档与学分核定。"
                            else "📜 出勤说明：出勤结果与学分一律以校方【出勤归档】官方数据库为准。",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFF047857),
                            fontWeight = FontWeight.SemiBold
                        )
                        HorizontalDivider(color = Color(0x2E10B981), thickness = 0.5.dp)
                        Text(
                            text = "\uD83D\uDEE1 只读与真实性说明：以上数据直接读取自校方官方接口原始报文，" +
                                "本查询为纯只读操作，不会执行任何代签到行为；数据仅在本机解析与展示，" +
                                "应用不会向任何第三方上传个人信息。",
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFF065F46),
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text("关闭", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

/** 一行字段: 上标签下值 */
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

private val LABEL_IS_MONO = setOf(
    TicketRows.REGISTRATION_ID, TicketRows.ACTIVITY_ID, TicketRows.STUDENT_NO
)

/**
 * 详情弹窗底部的说明。
 *
 * 刻意**不再解释报名状态位 0 / 1** —— 校方从未公开其含义, 给它安一个说法就是误导。
 */
@Composable
private fun StateExplanation(isArchived: Boolean) {
    Spacer(Modifier.height(8.dp))
    val tip = if (isArchived) {
        "说明：该活动已在校方官方学分出勤库（QueryPersonalRecords）中完成出勤归档与学分核定。"
    } else {
        "说明：出勤结果与学分一律以【出勤归档（我参加的）】官方数据库为准。"
    }
    Text(
        text = tip,
        fontSize = 11.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * 退票二次确认弹窗（防误触）
 */
@Composable
private fun RefundConfirmDialog(
    ticket: RegistrationService.Registration,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⚠️ 确认退选？", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = ticket.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "退选后该名额将立即释放回全校余票池，其他同学可立即报名。\n\n" +
                        "⚠️ 规则说明：仅在活动正式开讲（${ticket.startTime ?: "开讲前"}）之前允许退选；活动开讲后校方将关闭退票通道。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("确认退选", fontSize = 13.sp)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Text("取消", fontSize = 13.sp)
            }
        }
    )
}

/**
 * 现场自主检票弹窗 (仅保留相机扫码与出示 1:1 凭证)
 */
@Composable
private fun CheckInPromptDialog(
    ticket: RegistrationService.Registration,
    onLaunchScanner: () -> Unit,
    onDirectVoucher: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⚡ 现场自主检票", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = ticket.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(14.dp))

                // 首选主推入口: 原生相机扫码
                Button(
                    onClick = onLaunchScanner,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📷 开启相机现场扫码核销", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(10.dp))

                // 次选入口: 直接出示 1:1 凭据
                OutlinedButton(
                    onClick = onDirectVoucher,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🎟️ 出示 1:1 微信检票凭证", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                Text(
                    text = "说明：若现场设有签到二维码，请使用【开启相机现场扫码】；若现场由工作人员查验小程序入场凭证，请点击【出示 1:1 微信检票凭证】供现场工作人员核验。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("关闭", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

/**
 * 1:1 像素级复刻校方微信端检票凭证全屏界面
 *
 * 样式标准严格依照校方前端 home.94a06a72.css 模块 2474470a：
 * 1. 顶部白底 Vant 导航栏：返回箭标 ‹ + 居中加粗「检票」；
 * 2. 页面底色：#F7F8FA；
 * 3. 顶部深红横幅：背景色 #AE1C1C，圆角 8dp，白字居左加粗活动名称；
 * 4. 信息白卡：上接横幅，6 行紧凑学籍与活动参数（学号、姓名、学院、年级、学术主题、学术时间），
 *    黑字标签加粗，右侧字段值统一使用 #B1B1B1；
 * 5. 底部居中凭据：深红居中大字「入场时间：YYYY-M-D H:m:s」，字号加粗。
 */
@Composable
private fun WeChatTicketDialog(
    ticket: RegistrationService.Registration,
    entranceTime: String,
    profile: com.chd.academicsniper.core.UserProfile?,
    status: RegistrationService.TicketStatus?,
    onDismiss: () -> Unit
) {
    val studentNo = status?.detail?.optString("userId")?.takeIf { it.isNotBlank() }
        ?: profile?.xh.orEmpty()
    val studentName = status?.detail?.optString("userName")?.takeIf { it.isNotBlank() }
        ?: profile?.name.orEmpty()
    val studentCollege = status?.detail?.optString("userCollege")?.takeIf { it.isNotBlank() }
        ?: profile?.college.orEmpty()
    val studentGrade = status?.detail?.optString("userGrade")?.takeIf { it.isNotBlank() }
        ?: profile?.grade.orEmpty()
    val activityTheme = ticket.theme ?: ticket.name
    val activityTime = TimeUtil.formatRange(ticket.startTime, ticket.endTime)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF7F8FA))
        ) {
            // 1. 顶部 Vant 风格白底导航条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Color.White)
                    .border(width = 0.5.dp, color = Color(0xFFEBEDF0))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                // 左侧返回箭头
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "‹",
                        fontSize = 26.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Light,
                        color = Color(0xFF323233)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "返回",
                        fontSize = 14.sp,
                        color = Color(0xFF323233)
                    )
                }

                // 居中标题
                Text(
                    text = "检票",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF323233)
                )
            }

            // 主体内容区（滚动）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // 2. 顶部深红横幅 (1:1 #AE1C1C)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = Color(0xFFAE1C1C),
                            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = ticket.name,
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 3. 信息白卡 (6 行 1:1 学籍与活动清单)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        WeChatInfoRow("学号：", studentNo)
                        HorizontalDivider(color = Color(0xFFF2F3F5), thickness = 0.5.dp)
                        WeChatInfoRow("姓名：", studentName)
                        HorizontalDivider(color = Color(0xFFF2F3F5), thickness = 0.5.dp)
                        WeChatInfoRow("学院：", studentCollege)
                        HorizontalDivider(color = Color(0xFFF2F3F5), thickness = 0.5.dp)
                        WeChatInfoRow("年级：", studentGrade)
                        HorizontalDivider(color = Color(0xFFF2F3F5), thickness = 0.5.dp)
                        WeChatInfoRow("活动学术主题：", activityTheme)
                        HorizontalDivider(color = Color(0xFFF2F3F5), thickness = 0.5.dp)
                        WeChatInfoRow("活动学术时间：", activityTime)

                        Spacer(Modifier.height(24.dp))

                        // 4. 底部入场时间 (1:1 微信居中大字深红)
                        Text(
                            text = "入场时间：$entranceTime",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFAE1C1C),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                        )

                        Spacer(Modifier.height(16.dp))
                    }
                }

                Spacer(Modifier.height(20.dp))

                // 微信端底部操作按钮
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C)),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text("返回", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

/**
 * 微信检票行：标签左对齐深黑加粗，内容灰字 #B1B1B1
 */
@Composable
private fun WeChatInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF323233)
        )
        Text(
            text = value.ifEmpty { "—" },
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            color = Color(0xFFB1B1B1),
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

/**
 * 微信官方端时间格式化：YYYY-M-D H:m:s
 */
private fun formatWeChatTime(nowMs: Long = System.currentTimeMillis()): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
    val y = cal.get(java.util.Calendar.YEAR)
    val m = cal.get(java.util.Calendar.MONTH) + 1
    val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
    val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
    val min = cal.get(java.util.Calendar.MINUTE).let { if (it < 10) "0$it" else "$it" }
    val s = cal.get(java.util.Calendar.SECOND).let { if (it < 10) "0$it" else "$it" }
    return "$y-$m-$d $h:$min:$s"
}