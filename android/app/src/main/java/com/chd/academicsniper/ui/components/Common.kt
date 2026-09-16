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
import androidx.compose.foundation.layout.heightIn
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
import com.chd.academicsniper.core.VotesLabel
import com.chd.academicsniper.core.VotesLabels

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
 * 余票徽章 —— 「状态标签 + 余票/总票数字」，与桌面版 web/index.html 的余票徽章同构。
 *
 * 这个位置上已经改错过两次，两轮的教训都写在这里：
 *   1. (v1.2.6 之前) 只有一条"数值 <= 0 → 已抢光"的判断，而历史活动的余票从未探测
 *      (被当成 0)，于是**每一场已结束的活动都被显示成"已抢光"** —— 误导又刺眼；
 *   2. (v1.0.3 之前) 改成分状态标签后**把数字整个丢掉了**，已结束的卡片上再也看不到
 *      任何票数，而桌面版每个分支都是「标签 + N / M 张」。
 *
 * 现在的口径：标签照旧分状态，数字**始终显示**；未探测到的余票显示 `--`，
 * 而不是桌面版那个被硬写成 0 的占位值（理由见 core/VotesLabel.kt 的注释）。
 * 分支判定在 [VotesLabels.of] 里 —— 纯函数，单测把每个分支都钉死了。
 */
@Composable
fun VotesBadge(activity: Activity, modifier: Modifier = Modifier) {
    val v = VotesLabels.of(activity)

    val (fg, bg, tagBg) = when (v.tone) {
        VotesLabel.Tone.Muted -> Triple(Color(0xFF64748B), Color(0xFFF1F5F9), Color(0xFF94A3B8))
        VotesLabel.Tone.Warn -> Triple(Color(0xFFB45309), Color(0x1FF59E0B), Color(0xFFF59E0B))
        VotesLabel.Tone.Ok -> Triple(Color(0xFF047857), Color(0x1F10B981), Color(0xFF10B981))
        VotesLabel.Tone.Neutral -> Triple(Color(0xFF475569), Color(0xFFF1F5F9), Color(0xFF94A3B8))
    }

    Row(
        modifier = modifier
            // 与 AssistChip 同高(32dp): 徽章和「查余票」按钮在同一行左右相对,
            // 高度不一致就会显得"又扁又对不齐" —— 之前正是这个问题。
            .heightIn(min = 32.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, fg.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 状态标签: 实心小色块, 对应桌面版的 .badge-tag
        Box(
            modifier = Modifier
                .background(tagBg, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp)
        ) {
            Text(
                text = v.tag,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // 数字: 余票 / 总票。刻意不设 maxLines —— 大字体下宁可折行也不截断数字
        Text(
            text = v.text,
            color = fg,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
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