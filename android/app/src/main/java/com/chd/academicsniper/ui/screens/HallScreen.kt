package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.CardAction
import com.chd.academicsniper.core.CardActions
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.core.campusGroup
import com.chd.academicsniper.core.credit
import com.chd.academicsniper.core.isGrabEnded
import com.chd.academicsniper.core.isGrabNotStarted
import com.chd.academicsniper.core.isGrabWindowOpen
import com.chd.academicsniper.core.isSoldOut
import com.chd.academicsniper.core.status
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.adaptive.gridColumnsFor
import com.chd.academicsniper.ui.components.Badge
import com.chd.academicsniper.ui.components.CreditBadge
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.FilterChipGroup
import com.chd.academicsniper.ui.components.IconMetaRow
import com.chd.academicsniper.ui.components.InfoRow
import com.chd.academicsniper.ui.components.InspectBadge
import com.chd.academicsniper.ui.components.StatusBadge
import com.chd.academicsniper.ui.components.VotesBadge
import kotlinx.coroutines.launch

private val CATEGORY_FILTERS = listOf(
    "" to "全部",
    "校级讲座" to "校级讲座",
    "院级讲座" to "院级讲座",
    "校级实践活动" to "校级实践活动"
)

@Composable
fun HallScreen(vm: AppViewModel) {
    val widthClass = LocalWidthSizeClass.current
    var filtersExpanded by rememberSaveable {
        mutableStateOf(widthClass != WidthSizeClass.Compact)
    }
    var detailOf by remember { mutableStateOf<Activity?>(null) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(
        vm.keyword, vm.categoryFilter, vm.campusFilter, vm.creditFilter,
        vm.periodFilter, vm.statusFilter, vm.page
    ) {
        runCatching { gridState.scrollToItem(0) }
    }

    val activeFilterCount = listOf(
        vm.categoryFilter.isNotEmpty(),
        vm.campusFilter != "全部",
        vm.statusFilter != "全部",
        vm.creditFilter != "全部",
        vm.periodFilter != "全部"
    ).count { it }

    Column(Modifier.fillMaxSize()) {
        // 未登录精简横幅（仅图标 + 短标签 + 登录按钮）
        if (vm.profile == null) {
            LoginBanner(onLogin = { vm.startCampusLogin() })
        }

        // 顶栏搜索 + 同步动作（仿 MyCHU 胶囊搜索框）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = vm.keyword,
                onValueChange = { vm.keyword = it; vm.page = 1 },
                singleLine = true,
                placeholder = { Text("搜索活动", fontSize = 14.sp) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (vm.keyword.isNotEmpty()) {
                        IconButton(onClick = { vm.keyword = ""; vm.page = 1 }) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "清除",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            )
            FilledTonalIconButton(
                onClick = { vm.refreshFirstPage() },
                enabled = !vm.syncing,
                modifier = Modifier.size(42.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", modifier = Modifier.size(20.dp))
            }
            FilledTonalIconButton(
                onClick = { vm.fetchAllActivities() },
                enabled = !vm.syncing,
                modifier = Modifier.size(42.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Outlined.Download, contentDescription = "全量同步", modifier = Modifier.size(20.dp))
            }
        }

        // 仅在同步中显示极简进度，平时静默不占空间
        if (vm.syncing) {
            val pg = vm.syncProgress
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp))
                )
                if (pg != null && pg.page > 0) {
                    Text(
                        text = "同步第 ${pg.page}${pg.pages?.let { "/$it" } ?: ""} 页 · ${pg.rows} 场",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }

        // 筛选触发行 + 精简数量角标
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = {
                    filtersExpanded = !filtersExpanded
                    scope.launch { runCatching { gridState.animateScrollToItem(0) } }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (filtersExpanded || activeFilterCount > 0)
                        MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (filtersExpanded || activeFilterCount > 0)
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (activeFilterCount > 0) "筛选 ($activeFilterCount)" else "筛选",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    if (filtersExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (vm.filtered.size == vm.activities.size && vm.activities.size != vm.totalCount)
                    "${vm.activities.size} / ${vm.totalCount}"
                else "${vm.filtered.size} / ${vm.totalCount}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 活动列表（weight(1f) 为底部分页保留高度）
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumnsFor(widthClass)),
                    state = gridState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (filtersExpanded) {
                        item(key = "filter-panel", span = { GridItemSpan(maxLineSpan) }) {
                            FilterPanel(vm)
                        }
                    }

                    if (vm.filtered.isEmpty()) {
                        item(key = "empty-state", span = { GridItemSpan(maxLineSpan) }) {
                            vm.cacheError?.let {
                                EmptyHint("获取失败：$it")
                            } ?: EmptyHint(
                                if (vm.activities.isEmpty()) "暂无活动"
                                else "无匹配活动"
                            )
                        }
                    } else {
                        items(vm.pageItems, key = { it.id }) { act ->
                            ActivityCard(
                                activity = act,
                                queued = vm.coordinator.isRunning(act.id),
                                allowTestQueue = vm.allowGrabAfterDeadline,
                                onDetail = { detailOf = act },
                                onQueue = { vm.startTasks(listOf(act.id)) },
                                onUnqueue = { vm.stopTask(act.id) },
                                onInstant = { vm.instantGrab(act.id, act.name) },
                                onRefreshVotes = { vm.refreshVotes(act.id, act.name) }
                            )
                        }
                    }
                }
            }
        }

        if (vm.filtered.isNotEmpty() && vm.pageCount > 1) {
            PaginationBar(vm)
        }
    }

    detailOf?.let { act ->
        ActivityDetailDialog(activity = act, onDismiss = { detailOf = null })
    }
}

@Composable
private fun FilterPanel(vm: AppViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChipGroup(
                label = "分类",
                options = CATEGORY_FILTERS.map { it.first },
                selected = vm.categoryFilter,
                onSelect = { vm.categoryFilter = it; vm.page = 1 },
                displayName = { v -> CATEGORY_FILTERS.first { it.first == v }.second }
            )
            FilterChipGroup(
                label = "校区",
                options = Classification.CAMPUS_FILTERS,
                selected = vm.campusFilter,
                onSelect = { vm.campusFilter = it; vm.page = 1 },
                displayName = { v ->
                    when (v) {
                        Classification.CAMPUS_SOUTH -> "南校全部"
                        Classification.CAMPUS_UNKNOWN -> "线上/其他"
                        Classification.CAMPUS_WEISHUI -> "渭水"
                        Classification.CAMPUS_EAST -> "东院"
                        Classification.CAMPUS_WEST -> "西院"
                        Classification.CAMPUS_NORTH -> "北院"
                        else -> v
                    }
                }
            )
            FilterChipGroup(
                label = "状态",
                options = Classification.STATUS_FILTERS,
                selected = vm.statusFilter,
                onSelect = { vm.statusFilter = it; vm.page = 1 }
            )
            FilterChipGroup(
                label = "学分",
                options = listOf("全部", CreditKey.Academic.key, CreditKey.Practice.key),
                selected = vm.creditFilter,
                onSelect = { vm.creditFilter = it; vm.page = 1 },
                displayName = { v ->
                    when (v) {
                        CreditKey.Academic.key -> CreditKey.Academic.shortName
                        CreditKey.Practice.key -> CreditKey.Practice.shortName
                        else -> v
                    }
                }
            )
            FilterChipGroup(
                label = "时段",
                options = Classification.PERIOD_FILTERS,
                selected = vm.periodFilter,
                onSelect = { vm.periodFilter = it; vm.page = 1 }
            )
        }
    }
}

@Composable
private fun LoginBanner(onLogin: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.AccountCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "未登录校园认证",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = onLogin,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Text("登录", fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun PaginationBar(vm: AppViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        TextButton(
            onClick = { vm.page = (vm.page - 1).coerceAtLeast(1) },
            enabled = vm.page > 1,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("上一页", fontSize = 12.5.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = "${vm.page} / ${vm.pageCount}",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        TextButton(
            onClick = { vm.page = (vm.page + 1).coerceAtMost(vm.pageCount) },
            enabled = vm.page < vm.pageCount,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text("下一页", fontSize = 12.5.sp)
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * 活动卡片：仿 MyCHU 零阴影 Tonal 容器，点击卡片直接看详情，底栏精简为单行
 */
@Composable
private fun ActivityCard(
    activity: Activity,
    queued: Boolean,
    allowTestQueue: Boolean,
    onDetail: () -> Unit,
    onQueue: () -> Unit,
    onUnqueue: () -> Unit,
    onInstant: () -> Unit,
    onRefreshVotes: () -> Unit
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
            Text(
                text = activity.name,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            activity.theme?.takeIf { it.isNotBlank() && it != activity.name }?.let {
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
                CreditBadge(activity.credit)
                StatusBadge(activity.status)
                InspectBadge(activity.inspectRaw?.let { it == "是" })
            }

            Spacer(Modifier.height(8.dp))

            IconMetaRow(
                Icons.Outlined.ConfirmationNumber,
                TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd),
                mono = true
            )
            IconMetaRow(
                Icons.Outlined.AccessTime,
                TimeUtil.formatRange(activity.startTime, activity.endTime),
                mono = true
            )
            IconMetaRow(Icons.Outlined.LocationOn, activity.address)
            IconMetaRow(Icons.Outlined.Person, activity.lecturer)

            Spacer(Modifier.height(10.dp))

            // 底栏排版：单行两列 — 左列为可点击刷新余票徽章，右列为主操作按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    VotesBadge(activity = activity, onRefresh = onRefreshVotes)
                }
                Spacer(Modifier.width(8.dp))
                ActionButton(
                    activity = activity,
                    queued = queued,
                    allowTestQueue = allowTestQueue,
                    onQueue = onQueue,
                    onUnqueue = onUnqueue,
                    onInstant = onInstant
                )
            }
        }
    }
}

@Composable
private fun ActionButton(
    activity: Activity,
    queued: Boolean,
    allowTestQueue: Boolean,
    onQueue: () -> Unit,
    onUnqueue: () -> Unit,
    onInstant: () -> Unit
) {
    val finished = activity.isFinished()
    val grabEnded = activity.isGrabEnded()
    val grabNotStarted = activity.isGrabNotStarted()
    val inWindow = activity.isGrabWindowOpen()
    val ongoing = !finished && !grabNotStarted && !grabEnded

    val action = CardActions.of(
        queued = queued,
        finished = finished,
        grabEnded = grabEnded,
        ongoing = ongoing,
        grabNotStarted = grabNotStarted,
        inWindow = inWindow,
        soldOut = activity.isSoldOut,
        allowTestQueue = allowTestQueue
    )

    val buttonShape = RoundedCornerShape(12.dp)
    val buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)

    when (action) {
        CardAction.Unqueue -> FilledTonalButton(
            onClick = onUnqueue,
            shape = buttonShape,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            contentPadding = buttonPadding
        ) { Text("移出挂机", fontSize = 12.5.sp, fontWeight = FontWeight.Medium) }

        CardAction.TestQueue -> FilledTonalButton(
            onClick = onQueue,
            shape = buttonShape,
            contentPadding = buttonPadding
        ) { Text("测试队列", fontSize = 12.5.sp, fontWeight = FontWeight.Medium) }

        CardAction.Finished -> Text(
            text = "已结束",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 6.dp)
        )

        CardAction.GrabEnded -> Text(
            text = "已截止",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 6.dp)
        )

        CardAction.Ongoing -> Text(
            text = "进行中",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp)
        )

        CardAction.ScheduleGrab -> Button(
            onClick = onQueue,
            shape = buttonShape,
            contentPadding = buttonPadding
        ) { Text("预约抢票", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }

        CardAction.InstantGrab -> Button(
            onClick = onInstant,
            shape = buttonShape,
            contentPadding = buttonPadding
        ) { Text("立即抢票", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }

        CardAction.LeakGrab -> Button(
            onClick = onQueue,
            shape = buttonShape,
            contentPadding = buttonPadding
        ) { Text("挂机捡漏", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }

        CardAction.None -> Unit
    }
}

@Composable
private fun ActivityDetailDialog(activity: Activity, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = activity.name,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CreditBadge(activity.credit)
                    InspectBadge(activity.inspectRaw?.let { it == "是" })
                    activity.campusGroup?.let { campus ->
                        Badge(
                            text = campus,
                            fg = MaterialTheme.colorScheme.onSecondaryContainer,
                            bg = MaterialTheme.colorScheme.secondaryContainer
                        )
                    }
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
                activity.theme?.takeIf { it.isNotBlank() && it != activity.name }?.let {
                    InfoRow("主题", it)
                }
                InfoRow("活动时间", TimeUtil.formatRange(activity.startTime, activity.endTime), mono = true)
                InfoRow("抢票时间", TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd), mono = true)
                InfoRow("地点", activity.address)
                InfoRow("主讲", activity.lecturer)
                InfoRow("主办单位", activity.organizer)
                InfoRow("咨询电话", activity.phone, mono = true)

                activity.introduce?.takeIf { it.isNotBlank() }?.let { intro ->
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    Text(
                        text = intro,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
