package com.chd.academicsniper.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.chd.academicsniper.ui.components.IconMetaRow
import com.chd.academicsniper.ui.components.InspectBadge
import com.chd.academicsniper.ui.components.ParsedCheckInQr
import com.chd.academicsniper.ui.components.QrScannerDialog
import com.chd.academicsniper.ui.theme.BadgeAcademicBg
import com.chd.academicsniper.ui.theme.BadgeAcademicFg
import com.chd.academicsniper.ui.theme.BadgeAmberBg
import com.chd.academicsniper.ui.theme.BadgeAmberFg
import com.chd.academicsniper.ui.theme.BadgePracticeBg
import com.chd.academicsniper.ui.theme.BadgePracticeFg

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketsScreen(vm: AppViewModel) {
    LaunchedEffect(vm.profile?.id, vm.profile?.xh) {
        vm.loadTickets()
    }

    var selectedTab by remember { mutableStateOf(0) }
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
        // 顶部紧凑动作栏（去掉与下方 Tab 重复的标题与副标题）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selectedTab == 0) "我的票夹" else "出勤归档",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedTab == 0) {
                    Button(
                        onClick = { isGlobalQrScannerOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("扫码", fontSize = 13.sp)
                    }
                } else {
                    Button(
                        onClick = { isAddCustomAttendanceOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("手动记录", fontSize = 13.sp)
                    }
                }
                FilledTonalIconButton(
                    onClick = { vm.loadTickets() },
                    modifier = Modifier.size(38.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", modifier = Modifier.size(19.dp))
                }
            }
        }

        // 双页签
        SecondaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("待参加 (${vm.activeTickets.size})", fontSize = 13.5.sp, fontWeight = FontWeight.Medium) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = {
                    Text(
                        text = "已归档 (${vm.attendanceStats?.totalAttended ?: vm.attendanceRecords.size})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            )
        }

        if (selectedTab == 0) {
            when {
                vm.ticketsLoading && vm.tickets.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                vm.ticketsError != null && vm.tickets.isEmpty() ->
                    EmptyHint("读取失败：${vm.ticketsError}")

                vm.activeTickets.isEmpty() -> {
                    EmptyHint(
                        message = if (vm.tickets.isNotEmpty()) "全部已归档 (${vm.tickets.size} 场)" else "暂无报名记录",
                        icon = Icons.Outlined.ConfirmationNumber
                    )
                }

                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
            when {
                vm.attendanceLoading && vm.attendanceRecords.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                vm.attendanceError != null && vm.attendanceRecords.isEmpty() ->
                    EmptyHint("读取失败：${vm.attendanceError}")

                else -> {
                    val creditBuckets = remember(vm.attendanceRecords, vm.attendanceStats) {
                        Classification.bucketByCredit(
                            records = vm.attendanceRecords,
                            keyOf = { Classification.creditOf(it.academicName, it.academicType, it.academicCode).key },
                            declared = vm.attendanceStats?.typeCounts?.map { it.type to it.count }.orEmpty()
                        )
                    }

                    LaunchedEffect(creditBuckets.otherCount) {
                        if (attendanceCreditFilter == CreditKey.Other.key && creditBuckets.otherCount == 0) {
                            attendanceCreditFilter = Classification.CREDIT_FILTER_ALL
                        }
                    }

                    val shownRecords = creditBuckets.rowsFor(attendanceCreditFilter)

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                EmptyHint("暂无出勤记录", icon = Icons.Outlined.School)
                            }
                        } else if (shownRecords.isEmpty()) {
                            item {
                                EmptyHint("暂无该类别记录")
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

    detailOf?.let { t ->
        TicketDetailDialog(
            ticket = t,
            isArchived = if (selectedTab == 1) true else vm.isTicketArchived(t),
            vm = vm,
            onDismiss = { detailOf = null }
        )
    }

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

    qrScannerTarget?.let { t ->
        QrScannerDialog(
            activityNameHint = t.name,
            onScanned = { parsed ->
                qrScannerTarget = null
                if (parsed.isTest) {
                    vm.toast = "仿真核销完成"
                    weChatVoucherTicket = t
                    weChatVoucherTime = formatWeChatTime()
                } else {
                    vm.checkInTicket(parsed.md5id, t.academicId) { ok, _ ->
                        if (ok) {
                            weChatVoucherTicket = t
                            weChatVoucherTime = formatWeChatTime()
                        }
                    }
                }
            },
            onDismiss = { qrScannerTarget = null }
        )
    }

    if (isGlobalQrScannerOpen) {
        QrScannerDialog(
            activityNameHint = "对准活动签到二维码",
            onScanned = { parsed ->
                isGlobalQrScannerOpen = false
                val matched = if (!parsed.academicId.isNullOrEmpty()) {
                    vm.activeTickets.firstOrNull { it.academicId == parsed.academicId }
                        ?: vm.tickets.firstOrNull { it.academicId == parsed.academicId }
                } else {
                    val pendingTickets = vm.activeTickets.filter { it.useState != "1" && it.useState != "2" }
                    val now = System.currentTimeMillis()
                    val ongoing = pendingTickets.firstOrNull { ticket ->
                        val s = TimeUtil.parseMs(ticket.startTime) ?: 0L
                        val e = TimeUtil.parseMs(ticket.endTime) ?: Long.MAX_VALUE
                        now in (s - 7200_000L)..(e + 7200_000L)
                    }
                    ongoing ?: pendingTickets.firstOrNull() ?: vm.activeTickets.firstOrNull() ?: vm.tickets.firstOrNull()
                }

                if (matched != null) {
                    if (parsed.isTest) {
                        vm.toast = "已匹配 ${matched.name}"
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
                    vm.toast = "未找到待核销活动"
                }
            },
            onDismiss = { isGlobalQrScannerOpen = false }
        )
    }

    weChatVoucherTicket?.let { t ->
        WeChatTicketDialog(
            ticket = t,
            entranceTime = weChatVoucherTime.ifEmpty { formatWeChatTime() },
            profile = vm.profile,
            status = vm.ticketStatus,
            onDismiss = { weChatVoucherTicket = null }
        )
    }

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

    customDetailTarget?.let { rec ->
        CustomAttendanceDetailDialog(
            record = rec,
            onDismiss = { customDetailTarget = null },
            onDelete = { deleteCustomTarget = rec }
        )
    }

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
 * 门票卡片：整卡可点击看详情，底栏左退选（物理隔离）、右打卡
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onDetail),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = ticket.name.ifEmpty { "未命名活动" },
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            ticket.theme?.takeIf { it.isNotBlank() && it != ticket.name }?.let {
                Text(
                    text = it,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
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

            Spacer(Modifier.height(8.dp))
            IconMetaRow(Icons.Outlined.AccessTime, TimeUtil.formatRange(ticket.startTime, ticket.endTime), mono = true)
            IconMetaRow(Icons.Outlined.LocationOn, ticket.address)

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isPastStart) {
                    Text(
                        text = "已过退票期",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                } else {
                    FilledTonalButton(
                        onClick = onRefund,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("退选", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Button(
                    onClick = onCheckIn,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("打卡", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/**
 * 出勤归档总览卡片（紧凑数字看板，去掉冗长政策大段文字）
 */
@Composable
private fun AttendanceSummaryCard(
    stats: RegistrationService.AttendanceStats?,
    totalRecords: Int,
    customCount: Int = 0,
    buckets: Classification.CreditBuckets<RegistrationService.AttendanceRecord>
) {
    val count = stats?.totalAttended ?: totalRecords
    val gap = count - buckets.totalCount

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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "出勤统计",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (customCount > 0) {
                        Badge(
                            text = "本地 $customCount",
                            fg = BadgeAmberFg,
                            bg = BadgeAmberBg
                        )
                    }
                }
                Text(
                    text = "$count 场",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CreditTally(
                    modifier = Modifier.weight(1f),
                    title = "学术 · 校+院",
                    countText = "${schoolCount}+${collegeCount}场",
                    fg = BadgeAcademicFg,
                    bg = BadgeAcademicBg,
                    hint = "需专3+3 · 学5+5 · 博8+8"
                )
                CreditTally(
                    modifier = Modifier.weight(1f),
                    title = Classification.PRACTICE_TALLY_TITLE,
                    countText = "${buckets.practiceCount} 场",
                    fg = BadgePracticeFg,
                    bg = BadgePracticeBg,
                    hint = "硕博需满 5 场"
                )
            }

            if (buckets.otherCount > 0) {
                Spacer(Modifier.height(8.dp))
                CreditTally(
                    title = "其他",
                    countText = "${buckets.otherCount} 场",
                    fg = MaterialTheme.colorScheme.onSurfaceVariant,
                    bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                    hint = "未计入学分"
                )
            }

            if (gap > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "校方汇总 $count 场，另有 $gap 场未下发明细",
                    fontSize = 11.5.sp,
                    color = BadgeAmberFg
                )
            }
        }
    }
}

@Composable
private fun CreditTally(
    title: String,
    countText: String,
    fg: Color,
    bg: Color,
    hint: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 11.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = countText,
                fontSize = if (countText.length >= 6) 13.5.sp else if (countText.length >= 5) 14.5.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = hint,
            fontSize = 10.5.sp,
            color = fg.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendanceCreditFilterBar(
    selected: String,
    buckets: Classification.CreditBuckets<RegistrationService.AttendanceRecord>,
    onSelect: (String) -> Unit
) {
    val options = buildList {
        add(Classification.CREDIT_FILTER_ALL to "全部 (${buckets.totalCount})")
        add(CreditKey.Academic.key to "学术 (${buckets.academicCount})")
        add(CreditKey.Practice.key to "科创 (${buckets.practiceCount})")
        if (buckets.otherCount > 0) add(CreditKey.Other.key to "其他 (${buckets.otherCount})")
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { (key, label) ->
            val isSelected = selected == key
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(key) },
                label = {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurface
                ),
                border = null
            )
        }
    }
}

/**
 * 出勤归档卡片：点击整卡查看详情，自主登记提供简洁图标编辑/删除入口
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendanceCard(
    record: RegistrationService.AttendanceRecord,
    onDetail: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onDetail),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = record.academicName.ifEmpty { "未命名活动" },
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onEdit != null || onDelete != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onEdit != null) {
                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "编辑",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (onDelete != null) {
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            record.academicTheme?.takeIf { it.isNotBlank() && it != record.academicName }?.let {
                Text(
                    text = it,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (record.isCustom) {
                    Badge(text = "本地记录", fg = BadgeAmberFg, bg = BadgeAmberBg)
                }
                CreditBadge(Classification.creditOf(record.academicName, record.academicType, record.academicCode))
                record.academicType?.let {
                    Badge(
                        text = it,
                        fg = MaterialTheme.colorScheme.onSurfaceVariant,
                        bg = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
                if (!record.isCustom) {
                    Badge(
                        text = record.remarks ?: "已归档",
                        fg = BadgePracticeFg,
                        bg = BadgePracticeBg
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            IconMetaRow(Icons.Outlined.AccessTime, TimeUtil.formatRange(record.startTime, record.endTime), mono = true)
            IconMetaRow(Icons.Outlined.LocationOn, record.academicAddress)
            IconMetaRow(Icons.Outlined.Person, record.academicLecturer ?: record.academicOrganizer)
        }
    }
}

@Composable
private fun StateBadge(useState: String?, isArchived: Boolean, isEnded: Boolean) {
    val uState = useState?.trim()
    val (text, fg, bg) = when {
        isArchived -> Triple("已归档", BadgePracticeFg, BadgePracticeBg)
        uState == "2" -> Triple("已出勤", BadgePracticeFg, BadgePracticeBg)
        isEnded -> {
            if (uState == "1") Triple("已签到 · 待归档", BadgePracticeFg, BadgePracticeBg)
            else Triple("已结束 · 待归档", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerHigh)
        }
        uState == "1" -> Triple("已签到", BadgePracticeFg, BadgePracticeBg)
        uState == "0" -> Triple("待检票", BadgeAcademicFg, BadgeAcademicBg)
        else -> Triple("已报名", BadgeAcademicFg, BadgeAcademicBg)
    }
    Badge(text = text, fg = fg, bg = bg)
}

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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = ticket.name.ifEmpty { "报名详情" },
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ticket.theme?.takeIf { it.isNotBlank() && it != ticket.name }?.let { theme ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = theme,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { TicketField(it) }

                if (vm.ticketStatusLoading) {
                    Text(
                        text = "同步详情中…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                vm.ticketStatusError?.let {
                    Text("读取失败：$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun TicketField(row: TicketRows.Row) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = row.label,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = row.value,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = if (LABEL_IS_MONO.contains(row.label)) FontFamily.Monospace else FontFamily.Default
        )
    }
}

private val LABEL_IS_MONO = setOf(
    TicketRows.REGISTRATION_ID, TicketRows.ACTIVITY_ID, TicketRows.STUDENT_NO
)

@Composable
private fun RefundConfirmDialog(
    ticket: RegistrationService.Registration,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text("确认退选", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = ticket.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "退选后名额将立即释放，开讲后不可退选。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("退选")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun CheckInPromptDialog(
    ticket: RegistrationService.Registration,
    onLaunchScanner: () -> Unit,
    onDirectVoucher: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Text(
                text = ticket.name,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onLaunchScanner,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("扫码核销", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                FilledTonalButton(
                    onClick = onDirectVoucher,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("检票凭证", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Text(
                    text = "校方活动大量使用外部签到小程序登记，扫码前请确认是否是学术活动系统签到码。",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

/**
 * 1:1 像素级复刻校方微信端检票凭证全屏界面（保持与微信端原样一致）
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Color.White)
                    .border(width = 0.5.dp, color = Color(0xFFEBEDF0))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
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

                Text(
                    text = "检票",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF323233)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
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
