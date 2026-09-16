package com.chd.academicsniper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.CreditType
import com.chd.academicsniper.core.isGrabEnded
import com.chd.academicsniper.core.probedVotes
import com.chd.academicsniper.core.votesCapacity

/**
 * 小徽章: 学分归属 / 现场检票 / 内部编号 / 余票。
 *
 * 适配要点:
 *   · 徽章一律用 sp 字号 + 自适应内边距, 不写死高度 —— 系统字体放大时不会把文字裁掉;
 *   · 长文本用 ellipsis 而不是硬截断, 保证在窄屏单列布局下也不溢出。
 */
@Composable
fun Badge(
    text: String,
    fg: Color,
    bg: Color,
    border: Color? = null,
    mono: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(bg, RoundedCornerShape(6.dp))
            .then(if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(6.dp)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CreditBadge(credit: CreditType, modifier: Modifier = Modifier) {
    val (fg, bg) = when (credit.key) {
        CreditKey.Academic -> Color(0xFF1D4ED8) to Color(0x1F2563EB)
        CreditKey.Practice -> Color(0xFF047857) to Color(0x1F10B981)
        CreditKey.Other -> Color(0xFF475569) to Color(0xFFF1F5F9)
    }
    Badge(
        text = "${credit.key.icon} ${credit.key.shortName}",
        fg = fg, bg = bg, border = fg.copy(alpha = 0.28f),
        modifier = modifier
    )
}

@Composable
fun InspectBadge(needInspect: Boolean?, modifier: Modifier = Modifier) {
    when (needInspect) {
        true -> Badge("现场检票", Color(0xFFB45309), Color(0x1FF59E0B), Color(0x4DF59E0B).copy(alpha = 0.3f), modifier = modifier)
        false -> Badge("免检票", Color(0xFF059669), Color(0x1F10B981), modifier = modifier)
        null -> Unit
    }
}

/**
 * 余票徽章 —— 按活动状态分支显示, 与桌面版 web/index.html 的徽章逻辑保持一致。
 *
 * 修正的问题: 之前这里只有一条"数值 <= 0 → 已抢光"的判断, 而历史活动的余票从未探测
 * (被当成 0), 于是**每一场已结束的活动都被显示成"已抢光"** —— 既误导又刺眼。
 * 现在:
 *   · 活动已结束 → "活动已结束"(灰), 不再谎报抢光
 *   · 抢票截止   → "抢票截止"(琥珀), 与"已结束"区分开
 *   · 确实探测到 0 → 才显示"已抢光"
 *   · 未探测      → 显示"配额 N", 明示这只是配额而不是实时余票
 */
@Composable
fun VotesBadge(activity: Activity, modifier: Modifier = Modifier) {
    val probed = activity.probedVotes
    val cap = activity.votesCapacity
    val quota = cap.takeIf { it > 0 }

    val finished = activity.isFinished()
    val grabEnded = activity.isGrabEnded()

    val label: String
    val fg: Color
    val bg: Color

    when {
        finished -> {
            label = "活动已结束"
            fg = Color(0xFF94A3B8); bg = Color(0xFFF1F5F9)
        }
        grabEnded -> {
            label = "抢票截止"
            fg = Color(0xFFB45309); bg = Color(0x1FF59E0B)
        }
        probed != null && probed <= 0 -> {
            label = "已抢光"
            fg = Color(0xFF94A3B8); bg = Color(0xFFF1F5F9)
        }
        probed == null -> {
            // 未探测: 只说配额, 不说余票
            label = quota?.let { "配额 $it 张" } ?: "余票未探测"
            fg = Color(0xFF64748B); bg = Color(0xFFF1F5F9)
        }
        probed <= 5 -> {
            label = "紧张 · 余票 $probed" + (quota?.let { " / $it" } ?: "")
            fg = Color(0xFFB45309); bg = Color(0x1FF59E0B)
        }
        else -> {
            label = "余票 $probed" + (quota?.let { " / $it" } ?: "")
            fg = Color(0xFF047857); bg = Color(0x1F10B981)
        }
    }
    Badge(text = label, fg = fg, bg = bg, modifier = modifier)
}

@Composable
fun StatusBadge(status: Classification.Status, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        Classification.Status.Grabbing -> Color(0xFF1D4ED8) to Color(0x1F2563EB)
        Classification.Status.GrabNotStarted -> Color(0xFF7C3AED) to Color(0x1F8B5CF6)
        Classification.Status.NotStarted -> Color(0xFF0F766E) to Color(0x1F14B8A6)
        Classification.Status.Expired -> Color(0xFF94A3B8) to Color(0xFFF1F5F9)
        Classification.Status.Unknown -> Color(0xFF94A3B8) to Color(0xFFF1F5F9)
    }
    Badge(text = status.label, fg = fg, bg = bg, modifier = modifier)
}

/** 键值展示行: 左侧标签固定宽, 右侧内容自动换行(不截断) */
@Composable
fun InfoRow(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    labelWidth: androidx.compose.ui.unit.Dp = 96.dp
) {
    if (value.isNullOrBlank()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = labelWidth)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default
        )
    }
}

/**
 * 筛选芯片组。
 *
 * 用 FlowRow 自动换行: 这是本页最关键的适配点 ——
 * 校区有 7 个选项、加上状态/学分/时段共 20 多个按钮,
 * 在手机窄屏 + 大字体下必须能自动折行, 绝不能横向溢出或被压扁。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterChipGroup(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    displayName: (String) -> String = { it }
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { opt ->
                FilterChip(
                    selected = opt == selected,
                    onClick = { onSelect(opt) },
                    label = {
                        Text(
                            text = displayName(opt),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
        }
    }
}

/** 空态/提示占位 */
@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}