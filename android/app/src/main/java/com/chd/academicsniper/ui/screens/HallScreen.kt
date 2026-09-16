package com.chd.academicsniper.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        // 宽屏有空间, 默认展开筛选; 手机窄屏默认收起, 把首屏留给活动列表
        mutableStateOf(widthClass != WidthSizeClass.Compact)
    }
    var detailOf by remember { mutableStateOf<Activity?>(null) }
    /** 活动列表的滚动状态: 展开筛选面板后要把内容滚回顶部(见下面的折叠按钮) */
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        // ---------------- 未登录引导横幅 ----------------
        if (vm.profile == null) {
            LoginBanner(onLogin = { vm.startCampusLogin() }, onPaste = { vm.toast = "可到【参数设置】粘贴微信链接" })
        }

        // ---------------- 搜索与刷新 ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = vm.keyword,
                onValueChange = { vm.keyword = it; vm.page = 1 },
                singleLine = true,
                placeholder = { Text("搜索讲座 / 主题 / 专家 / 编号 / 电话", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.weight(1f)
            )
        }

        // 两个刷新动作的代价完全不同, 因此分开成两个按钮由用户自己选:
        //   【更新】       只拉第一页 —— 与校方活动界面一致, 轻量快速
        //   【获取所有活动】全量逐页拉取 —— 较慢, 但本地分页/搜索才能覆盖全校
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { vm.refreshFirstPage() },
                enabled = !vm.syncing,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("更新", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = { vm.fetchAllActivities() },
                enabled = !vm.syncing,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("获取所有活动", fontSize = 13.sp)
            }
        }

        // ---------------- 缓存状态条 ----------------
        CacheStatusBar(vm)

        // ---------------- 筛选折叠头 ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                filtersExpanded = !filtersExpanded
                // 筛选面板是插进列表顶部的一项: 展开时若停在下方, 面板出现在"视口上方",
                // 用户会以为按钮没反应 —— 所以顺手把列表滚回顶部。
                // 加载中列表尚未挂载, animateScrollToItem 会抛异常, 忽略即可。
                scope.launch { runCatching { gridState.animateScrollToItem(0) } }
            }) {
                Icon(
                    if (filtersExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null
                )
                Spacer(Modifier.width(4.dp))
                Text("筛选与分类", fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            // 分子是本地缓存里实际有多少行, 分母是校方接口声明的总数 —— 来源不同, 偶尔会差 1~2
            // (同步期间列表被改动会错位)。没有筛选却对不上时, 直接写成"本地/校方声明",
            // 免得看起来像是被筛掉了一场。
            Text(
                text = if (vm.filtered.size == vm.activities.size && vm.activities.size != vm.totalCount)
                    "本地 ${vm.activities.size} / 校方声明 ${vm.totalCount} 场"
                else "筛选后 ${vm.filtered.size} 场 / 全校 ${vm.totalCount} 场",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider(Modifier.padding(top = 8.dp))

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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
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
        FilterChipGroup(
            label = "状态",
            options = Classification.STATUS_FILTERS,
            selected = vm.statusFilter,
            onSelect = { vm.statusFilter = it; vm.page = 1 }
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
        FilterChipGroup(
            label = "活动时段",
            options = Classification.PERIOD_FILTERS,
            selected = vm.periodFilter,
            onSelect = { vm.periodFilter = it; vm.page = 1 }
        )

    }
}

@Composable
private fun LoginBanner(onLogin: () -> Unit, onPaste: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = "还没有登录",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "用学校统一身份认证登录（学号 + 密码），登录后自动获取凭证，" +
                    "不需要再从微信复制链接。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLogin) { Text("校园登录", fontSize = 13.sp) }
                OutlinedButton(onClick = onPaste) { Text("改用粘贴链接", fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun CacheStatusBar(vm: AppViewModel) {
    val savedAt = vm.cacheSavedAt
    val text = when {
        vm.syncing -> {
            val pg = vm.syncProgress
            val detail = if (pg != null && pg.page > 0) {
                "（第 ${pg.page}${pg.pages?.let { "/$it" } ?: ""} 页，已获取 ${pg.rows} 场）"
            } else ""
            "正在获取全校活动$detail…"
        }
        vm.cachePartial -> "⚠️ 仅同步了最新一页，点【获取所有活动】可拉取全校活动用于分页与搜索"
        savedAt != null -> "全校活动已完整缓存（${relativeTime(savedAt)}更新，本地秒开，零校园请求）"
        else -> "尚无本地缓存"
    }
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = if (vm.cachePartial && !vm.syncing) MaterialTheme.colorScheme.tertiary
        else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    )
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        OutlinedButton(
            onClick = { vm.page = (vm.page - 1).coerceAtLeast(1) },
            enabled = vm.page > 1
        ) { Text("上一页", fontSize = 13.sp) }

        Text(
            text = "第 ${vm.page} / ${vm.pageCount} 页",
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        OutlinedButton(
            onClick = { vm.page = (vm.page + 1).coerceAtMost(vm.pageCount) },
            enabled = vm.page < vm.pageCount
        ) { Text("下一页", fontSize = 13.sp) }
    }
}

/**
 * 活动卡片。
 *
 * 适配要点: 卡片内部用 Column 自然堆叠, 不设固定高度;
 * 标题允许最多 2 行并省略 —— 中文讲座名普遍较长, 单行截断会丢失关键信息。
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
    val grabEnded = activity.isGrabEnded()
    val grabNotStarted = activity.isGrabNotStarted()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            // 已结束的活动视觉淡化; 仅抢票截止但活动未结束的保持全对比度
            containerColor = if (finished) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface
        )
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

            // 学术主题(与讲座名不同才显示 —— 主题往往比"虹学讲堂(720讲)"这类名称更有信息量)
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

            // 徽章行(自动换行, 窄屏不溢出)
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
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            InfoRow("抢票时间", TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd))
            InfoRow("活动时间", TimeUtil.formatRange(activity.startTime, activity.endTime))
            InfoRow("地点", activity.address)
            InfoRow("主讲", activity.lecturer)

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            // 底栏排版: 两行两列 —— 左列是「数据与次要入口」, 右列是「两个动作按钮」。
            //
            //   [状态标签 + 余票/总票]          [查余票]
            //   [专家与活动详情]               [抢票动作]
            //
            // ★ 为什么必须是 Row + verticalAlignment = CenterVertically, 不能用 FlowRow:
            //   Material3 的可点击组件(Chip / Button)渲染时会经由 Surface 套一层
            //   MinimumInteractiveModifier(见 material3 的 InteractiveComponentSizeKt):
            //   它在**布局**上给足 48dp 的最小触摸热区, 而看得见的外框
            //   (芯片 32dp / 按钮 40dp)是居中放在这个热区里的。
            //   于是芯片的布局盒是 48dp, 而徽章只有 32dp(它不可点击, 没有热区补高);
            //   偏偏 FlowRow **只能顶部对齐**(该版本没有 itemVerticalAlignment 参数),
            //   徽章就贴在 48dp 热区的顶部, 比芯片的外框高出约 8dp ——
            //   这正是"余票显示和查询余票两个框对不齐"的真实原因。
            //   换成垂直居中后, 两个可见外框必然落在同一条中线上。
            //   (上一版按"芯片 32dp"去给徽章设 minHeight=32dp 是治错了方向 —— 对齐的不是
            //    外框高度, 而是热区盒子的中线。)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左槽: weight(1f) 吃掉剩余宽度并把徽章靠左放 → 右侧芯片始终贴住右边缘。
                // 宽度不够时徽章在槽内自然折行, 既不会被裁掉, 也不会把芯片挤出去。
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    VotesBadge(activity)
                }
                Spacer(Modifier.width(8.dp))
                AssistChip(
                    onClick = onRefreshVotes,
                    label = { Text("\uD83D\uDD04 查余票", fontSize = 12.sp) }
                )
            }

            Spacer(Modifier.height(4.dp))

            // 操作行: 左 = 专家与活动详情, 右 = 抢票动作。构造与上一行完全一致。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    TextButton(
                        onClick = onDetail,
                        // 默认左右各 12dp 内边距会把文字推进去, 左列左边缘就与徽章对不齐;
                        // 去掉起始内边距, 让两者左边缘齐平。
                        contentPadding = PaddingValues(
                            start = 0.dp, end = 12.dp, top = 8.dp, bottom = 8.dp
                        )
                    ) {
                        Text("\uD83D\uDCD6 专家与活动详情", fontSize = 12.sp)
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

/**
 * 操作按钮按活动的时间生命周期自适应 —— 与桌面版 v1.2.3 的六态逻辑对齐。
 *
 * ⚠️ 判定顺序很关键: 测试模式的放行必须在 isActFinished **之前**。
 *    踩过的坑: 原先只在 grabEnded 分支里放行, 但历史活动**同时**满足 finished,
 *    会被 finished 分支先拦下并置灰 —— 于是开关看起来完全无效。
 *    凡是"通道已关闭"的禁用态, 都要在测试模式下越过。
 */
@Composable
private fun ActionButton(
    activity: Activity,
    queued: Boolean,
    allowTestQueue: Boolean,
    onQueue: () -> Unit,
    onUnqueue: () -> Unit,
    onInstant: () -> Unit
) {
    // 判定逻辑放在 core/CardActions.of() 这个纯函数里 —— 它有单测把分支顺序钉死。
    // 之所以要抽出来: 这里曾出过"开关开了却毫无作用"的缺陷, 根因就是分支顺序
    // (测试模式的放行被排在了 finished 之后, 而历史活动同时满足两者)。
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

    when (action) {
        CardAction.Unqueue -> Button(onClick = onUnqueue) { Text("移出挂机", fontSize = 12.sp) }
        CardAction.TestQueue -> OutlinedButton(onClick = onQueue) { Text("🧪 加入测试队列", fontSize = 12.sp) }
        CardAction.Finished -> OutlinedButton(onClick = {}, enabled = false) { Text("活动已结束", fontSize = 12.sp) }
        CardAction.GrabEnded -> OutlinedButton(onClick = {}, enabled = false) { Text("抢票已截止", fontSize = 12.sp) }
        CardAction.Ongoing -> OutlinedButton(onClick = {}, enabled = false) { Text("活动进行中", fontSize = 12.sp) }
        CardAction.ScheduleGrab -> Button(onClick = onQueue) { Text("预约抢票", fontSize = 12.sp) }
        CardAction.InstantGrab -> Button(onClick = onInstant) { Text("立即抢票", fontSize = 12.sp) }
        CardAction.LeakGrab -> Button(onClick = onQueue) { Text("挂机捡漏", fontSize = 12.sp) }
        CardAction.None -> Unit
    }
}

/** 专家与活动详情弹窗(对应桌面版的「专家详情」) */
@Composable
private fun ActivityDetailDialog(activity: Activity, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = activity.lecturer?.let { "👨‍ $it" } ?: "📖 活动详情",
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CreditBadge(activity.credit)
                    InspectBadge(activity.inspectRaw?.let { it == "是" })
                }
                Spacer(Modifier.height(8.dp))

                InfoRow("活动名称", activity.name)
                InfoRow("学术主题", activity.theme)
                InfoRow("内部编号", activity.code, mono = true)
                InfoRow("举办单位", activity.organizer)
                InfoRow("校区", activity.campusGroup)
                InfoRow("地点", activity.address)
                InfoRow("抢票时间", TimeUtil.formatRange(activity.ticketStart, activity.ticketEnd))
                InfoRow("活动时间", TimeUtil.formatRange(activity.startTime, activity.endTime))
                // 余票/总票: 与卡片上那个徽章同一套口径(都来自 VotesLabels 纯函数),
                // 免得两处对同一场活动给出不一样的数字。
                // 未探测过且通道仍未关闭时写"未探测"—— 不拿配额冒充余票。
                val votes = VotesLabels.of(activity)
                InfoRow(
                    "余票",
                    if (votes.numerator == VotesLabels.UNKNOWN) "未探测（点卡片上的「查余票」获取）"
                    else "${votes.numerator} 张"
                )
                InfoRow("总票", activity.votesCapacity.takeIf { it > 0 }?.let { "$it 张" } ?: "未知")
                InfoRow("咨询电话", activity.phone, mono = true)
                InfoRow("录入信息", activity.createdUser?.let { u -> activity.createdTime?.let { t -> "$t · $u" } })

                activity.introduce?.let {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "专家背景与讲座介绍",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = it,
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "学分认定说明：${activity.credit.desc}",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
