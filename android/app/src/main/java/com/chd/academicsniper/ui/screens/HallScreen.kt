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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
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
import com.chd.academicsniper.core.isGrabWindowOpen
import com.chd.academicsniper.core.isSoldOut
import com.chd.academicsniper.core.isGrabNotStarted
import com.chd.academicsniper.core.votesCapacity
import com.chd.academicsniper.core.VotesLabels
import com.chd.academicsniper.core.status
import com.chd.academicsniper.ui.AppViewModel
import com.chd.academicsniper.ui.adaptive.LocalWidthSizeClass
import com.chd.academicsniper.ui.adaptive.WidthSizeClass
import com.chd.academicsniper.ui.adaptive.gridColumnsFor
import com.chd.academicsniper.ui.components.Badge
import com.chd.academicsniper.ui.components.CreditBadge
import com.chd.academicsniper.ui.components.EmptyHint
import com.chd.academicsniper.ui.components.FilterChipGroup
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

    Column(Modifier.fillMaxSize()) {
        // ---------------- 未登录引导横幅 ----------------
        if (vm.profile == null) {
            LoginBanner(onLogin = { vm.startCampusLogin() }, onPaste = { vm.toast = "可到【参数设置】粘贴微信链接" })
        }

        // ---------------- 搜索 + 刷新(高质感一体化胶囊行) ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = vm.keyword,
                onValueChange = { vm.keyword = it; vm.page = 1 },
                singleLine = true,
                placeholder = { Text("搜索讲座、专家或主题…", fontSize = 13.sp) },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (vm.keyword.isNotEmpty()) {
                        IconButton(onClick = { vm.keyword = ""; vm.page = 1 }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "清除搜索",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary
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
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "更新首页", modifier = Modifier.size(20.dp))
            }
            FilledTonalIconButton(
                onClick = { vm.fetchAllActivities() },
                enabled = !vm.syncing,
                modifier = Modifier.size(42.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
            ) {
                Icon(Icons.Filled.Download, contentDescription = "全量拉取", modifier = Modifier.size(20.dp))
            }
        }

        // ---------------- 缓存状态条 ----------------
        CacheStatusBar(vm)

        // ---------------- 筛选折叠头 ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    filtersExpanded = !filtersExpanded
                    scope.launch { runCatching { gridState.animateScrollToItem(0) } }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (filtersExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (filtersExpanded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    tint = if (filtersExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (filtersExpanded) "收起筛选" else "分类与筛选",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (filtersExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (filtersExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = if (filtersExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (vm.filtered.size == vm.activities.size && vm.activities.size != vm.totalCount)
                        "本地 ${vm.activities.size} · 校方 ${vm.totalCount}"
                    else "展示 ${vm.filtered.size} · 全校 ${vm.totalCount}",
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // ---------------- 活动列表 ----------------
        //
        // ★ 结构要点: 筛选面板**不在**这个滚动容器之外, 而是作为"整行表头"进入同一个
        //   滚动容器(见下面 item(span = maxLineSpan) 那一段)。
        //
        //   原因: 手机屏幕根本放不下 5 组筛选 —— 光"校区"那 7 个按钮在一行里就要折 3 行,
        //   五组合计约 500~600dp。之前它挂在列表上方的固定区域里, 超出部分会被**直接裁掉、
        //   且无法滑动**, 小屏用户就"看不到全部筛选按钮"。
        //   放进列表后: 一路下滑即可看全, 任何屏幕尺寸都不会被裁, 也不需要嵌套滚动。
        // ★ 必须用 weight(1f) 而不是 fillMaxSize():
        //   Column 里 fillMaxSize() 会把剩余高度**全部吃掉**, 排在它后面的分页条只能拿到
        //   0 高度 → 分页条实际不可见, 用户永远翻不到第 2 页, 表现就是"滑一会就滑不下去了,
        //   明明后面还有活动"。weight(1f) 让分页条先按自身高度占位, 列表再吃剩下的空间。
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumnsFor(widthClass)),
                    state = gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (filtersExpanded) {
                        item(key = "filter-panel", span = { GridItemSpan(maxLineSpan) }) {
                            FilterPanel(vm)
                        }
                    }

                    if (vm.filtered.isEmpty()) {
                        // 空态也留在同一个滚动容器里 —— 否则"筛过头"之后就再也看不到筛选面板,
                        // 条件再也调不回来。
                        item(key = "empty-state", span = { GridItemSpan(maxLineSpan) }) {
                            // 缓存错误要如实说明原因, 而不是显示误导性的"暂无活动"
                            vm.cacheError?.let {
                                EmptyHint("活动数据获取失败：$it")
                            } ?: EmptyHint(
                                if (vm.activities.isEmpty()) "暂无活动数据，点击上方「更新」试试"
                                else "没有符合当前筛选条件的活动"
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
        // ---------------- 分页 ----------------
        if (vm.filtered.isNotEmpty()) {
            PaginationBar(vm)
        }
    }

    detailOf?.let { act ->
        ActivityDetailDialog(activity = act, onDismiss = { detailOf = null })
    }
}
/**
 * 五组筛选芯片(分类 / 校区 / 状态 / 认定学分 / 活动时段)。
 *
 * 为什么单独抽成一个 composable: 它现在挂在活动列表的滚动容器里(见 HallScreen 里那段注释),
 * 留在主流程里会让 HallScreen 难以阅读。
 *
 * 加了个浅色底板: 面板在列表里与其他活动卡片同处一个滚动流, 没有边界会分不清
 * "这是筛选面板"还是"这是某张卡片的附属内容"。
 *
 * 学分那组用 [CreditKey] 里的图标而不是写死 emoji —— 写死的那次图标丢过
 * (源码里只剩一个前导空格), 现在图标只有一处来源。
 */
@Composable
private fun FilterPanel(vm: AppViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            FilterChipGroup(
                label = "分类",
                options = CATEGORY_FILTERS.map { it.first },
                selected = vm.categoryFilter,
                onSelect = { vm.categoryFilter = it; vm.page = 1 },
                displayName = { v -> CATEGORY_FILTERS.first { it.first == v }.second }
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            FilterChipGroup(
                label = "校区",
                options = Classification.CAMPUS_FILTERS,
                selected = vm.campusFilter,
                onSelect = { vm.campusFilter = it; vm.page = 1 },
                displayName = { v ->
                    when (v) {
                        Classification.CAMPUS_SOUTH -> "南校区全部"
                        Classification.CAMPUS_UNKNOWN -> "未标注/线上"
                        Classification.CAMPUS_WEISHUI -> "北区·渭水"
                        Classification.CAMPUS_EAST -> "南区·东院"
                        Classification.CAMPUS_WEST -> "南区·西院"
                        Classification.CAMPUS_NORTH -> "南区·北院(本部)"
                        else -> v
                    }
                }
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            FilterChipGroup(
                label = "状态",
                options = Classification.STATUS_FILTERS,
                selected = vm.statusFilter,
                onSelect = { vm.statusFilter = it; vm.page = 1 }
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            FilterChipGroup(
                label = "认定学分",
                options = listOf("全部", CreditKey.Academic.key, CreditKey.Practice.key),
                selected = vm.creditFilter,
                onSelect = { vm.creditFilter = it; vm.page = 1 },
                displayName = { v ->
                    when (v) {
                        CreditKey.Academic.key -> "${CreditKey.Academic.icon} ${CreditKey.Academic.label}"
                        CreditKey.Practice.key -> "${CreditKey.Practice.icon} ${CreditKey.Practice.label}"
                        else -> v
                    }
                }
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            FilterChipGroup(
                label = "活动时段",
                options = Classification.PERIOD_FILTERS,
                selected = vm.periodFilter,
                onSelect = { vm.periodFilter = it; vm.page = 1 }
            )
        }
    }
}

@Composable
private fun LoginBanner(onLogin: () -> Unit, onPaste: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🎓", fontSize = 15.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "尚未登录校园统一身份认证",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "用学号与密码登录后自动同步活动凭证，畅享一键抢票与出勤归档。",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onLogin,
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) { Text("校园登录", fontSize = 12.5.sp) }
                OutlinedButton(
                    onClick = onPaste,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) { Text("粘贴外部链接", fontSize = 12.5.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
private fun CacheStatusBar(vm: AppViewModel) {
    val savedAt = vm.cacheSavedAt
    val (icon, text, isWarn) = when {
        vm.syncing -> {
            val pg = vm.syncProgress
            val detail = if (pg != null && pg.page > 0) {
                "（第 ${pg.page}${pg.pages?.let { "/$it" } ?: ""} 页 · 已拉取 ${pg.rows} 场）"
            } else ""
            Triple("🔄", "正在同步全校活动$detail…", false)
        }
        vm.cachePartial -> Triple("📍", "当前仅呈现首页 · 点右侧下载按钮可拉取全校活动", true)
        savedAt != null -> Triple("✨", "全校活动已就绪 · ${relativeTime(savedAt)}更新", false)
        else -> Triple("ℹ️", "点击右上角按钮拉取全校活动", false)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(icon, fontSize = 11.sp)
        Text(
            text = text,
            fontSize = 11.5.sp,
            color = if (isWarn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
    }
}

private fun relativeTime(ms: Long): String {
    val diff = System.currentTimeMillis() - ms
    val min = diff / 60000
    return when {
        min < 1 -> "刚刚"
        min < 60 -> "$min 分钟前"
        min < 1440 -> "${min / 60} 小时前"
        else -> "${min / 1440} 天前"
    }
}

@Composable
private fun PaginationBar(vm: AppViewModel) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = { vm.page = (vm.page - 1).coerceAtLeast(1) },
                enabled = vm.page > 1,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (vm.page > 1) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) { Text("上一页", fontSize = 12.5.sp) }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "第 ${vm.page} / ${vm.pageCount} 页",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            OutlinedButton(
                onClick = { vm.page = (vm.page + 1).coerceAtMost(vm.pageCount) },
                enabled = vm.page < vm.pageCount,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (vm.page < vm.pageCount) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) { Text("下一页", fontSize = 12.5.sp) }
        }
    }
}

/**
 * 活动卡片：精致圆角与层次结构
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
    val finished = activity.isFinished()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            // 标题
            Text(
                text = activity.name,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // 学术主题
            activity.theme?.takeIf { it != activity.name }?.let {
                Text(
                    text = "🎙️ $it",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }

            // 徽章行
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

            Spacer(Modifier.height(6.dp))

            activity.code?.let {
                Text(
                    text = "#$it",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }

            InfoRow("抢票时间", TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd))
            InfoRow("活动时间", TimeUtil.formatRange(activity.startTime, activity.endTime))
            InfoRow("地点", activity.address)
            InfoRow("主讲", activity.lecturer)

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(Modifier.height(8.dp))

            // 底栏排版: 两行两列 —— 左列是「数据与次要入口」, 右列是「两个动作按钮」。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    VotesBadge(activity)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onRefreshVotes,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text("🔄 查余票", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            Spacer(Modifier.height(6.dp))

            // 底栏第二行: 详情入口 + 抢票操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    OutlinedButton(
                        onClick = onDetail,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("📖 详情与说明", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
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

    val buttonShape = RoundedCornerShape(18.dp)
    val buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
    val disabledButtonColors = ButtonDefaults.outlinedButtonColors(
        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    )
    val disabledBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    when (action) {
        CardAction.Unqueue -> OutlinedButton(
            onClick = onUnqueue,
            shape = buttonShape,
            border = BorderStroke(1.dp, Color(0x66EF4444)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0x14EF4444),
                contentColor = Color(0xFFDC2626)
            ),
            contentPadding = buttonPadding
        ) { Text("移出挂机", fontSize = 12.sp, fontWeight = FontWeight.Medium) }
        CardAction.TestQueue -> OutlinedButton(
            onClick = onQueue,
            shape = buttonShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            contentPadding = buttonPadding
        ) { Text("🧪 测试队列", fontSize = 12.sp, fontWeight = FontWeight.Medium) }
        CardAction.Finished -> OutlinedButton(
            onClick = {},
            enabled = false,
            shape = buttonShape,
            border = disabledBorder,
            colors = disabledButtonColors,
            contentPadding = buttonPadding
        ) { Text("活动已结束", fontSize = 12.sp) }
        CardAction.GrabEnded -> OutlinedButton(
            onClick = {},
            enabled = false,
            shape = buttonShape,
            border = disabledBorder,
            colors = disabledButtonColors,
            contentPadding = buttonPadding
        ) { Text("抢票已截止", fontSize = 12.sp) }
        CardAction.Ongoing -> OutlinedButton(
            onClick = {},
            enabled = false,
            shape = buttonShape,
            border = disabledBorder,
            colors = disabledButtonColors,
            contentPadding = buttonPadding
        ) { Text("活动进行中", fontSize = 12.sp) }
        CardAction.ScheduleGrab -> Button(
            onClick = onQueue,
            shape = buttonShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            contentPadding = buttonPadding
        ) { Text("预约抢票", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        CardAction.InstantGrab -> Button(
            onClick = onInstant,
            shape = buttonShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            contentPadding = buttonPadding
        ) { Text("立即抢票", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        CardAction.LeakGrab -> Button(
            onClick = onQueue,
            shape = buttonShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            contentPadding = buttonPadding
        ) { Text("挂机捡漏", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        CardAction.None -> Unit
    }
}

/** 专家与活动详情弹窗(对应桌面版的「专家详情」) - 现代卡片化排版 */
@Composable
private fun ActivityDetailDialog(activity: Activity, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activity.lecturer?.let { "👨‍💼 $it" } ?: "📖 活动详情",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(8.dp))

                // 核心认定徽章行
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CreditBadge(activity.credit)
                    InspectBadge(activity.inspectRaw?.let { it == "是" })
                    activity.campusGroup?.let { campus ->
                        Badge(
                            text = "🏫 $campus",
                            fg = MaterialTheme.colorScheme.primary,
                            bg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. 活动名称与主题卡片
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            text = activity.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 21.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        activity.theme?.takeIf { it.isNotBlank() && it != activity.name }?.let { theme ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "🎤 主题：$theme",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 2. 时间与地点安排卡片
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        DetailItemRow("🕒 活动时段", TimeUtil.formatRange(activity.startTime, activity.endTime))
                        DetailItemRow("🎟️ 抢票窗口", TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd))
                        DetailItemRow("📍 举办校区", activity.campusGroup ?: "校本部")
                        DetailItemRow("🏛️ 具体地点", activity.address ?: "待校方通知")
                        activity.organizer?.let {
                            DetailItemRow("🏢 举办单位", it)
                        }
                    }
                }

                // 3. 专家背景与讲座介绍
                activity.introduce?.takeIf { it.isNotBlank() }?.let { intro ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("🎓", fontSize = 14.sp)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "专家背景与讲座介绍",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = intro,
                                fontSize = 12.5.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 4. 学分认定说明与核验信息卡片 (带浅绿色边框)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x1410B981), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0x3310B981), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "📜 学分认定说明",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF047857)
                        )
                        Text(
                            text = activity.credit.desc,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFF065F46)
                        )
                        if (!activity.phone.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "📞 咨询电话：${activity.phone}",
                                fontSize = 11.5.sp,
                                color = Color(0xFF065F46),
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        activity.code?.let { code ->
                            Text(
                                text = "🏷️ 内部编号：$code",
                                fontSize = 11.sp,
                                color = Color(0xFF047857).copy(alpha = 0.8f),
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        activity.createdTime?.let { t ->
                            Text(
                                text = "📝 录入信息：$t ${activity.createdUser.orEmpty()}",
                                fontSize = 10.5.sp,
                                color = Color(0xFF047857).copy(alpha = 0.7f)
                            )
                        }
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

@Composable
private fun DetailItemRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}
