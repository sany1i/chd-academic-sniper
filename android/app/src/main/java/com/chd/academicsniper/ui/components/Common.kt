package com.chd.academicsniper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.CreditType
import com.chd.academicsniper.core.VotesLabel
import com.chd.academicsniper.core.VotesLabels
import com.chd.academicsniper.ui.theme.BadgeAcademicBg
import com.chd.academicsniper.ui.theme.BadgeAcademicFg
import com.chd.academicsniper.ui.theme.BadgeAmberBg
import com.chd.academicsniper.ui.theme.BadgeAmberFg
import com.chd.academicsniper.ui.theme.BadgeNeutralBg
import com.chd.academicsniper.ui.theme.BadgeNeutralFg
import com.chd.academicsniper.ui.theme.BadgePracticeBg
import com.chd.academicsniper.ui.theme.BadgePracticeFg

/**
 * MyCHU 风格分组外部标题：位于卡片上方，克制清晰
 */
@Composable
fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

/**
 * 轻量内联徽章（仿 MyCHU CompactBadge：无硬边框，柔和圆角容器）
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
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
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
        CreditKey.Academic -> BadgeAcademicFg to BadgeAcademicBg
        CreditKey.Practice -> BadgePracticeFg to BadgePracticeBg
        CreditKey.Other -> BadgeNeutralFg to BadgeNeutralBg
    }
    Badge(
        text = credit.key.shortName,
        fg = fg,
        bg = bg,
        modifier = modifier
    )
}

@Composable
fun InspectBadge(needInspect: Boolean?, modifier: Modifier = Modifier) {
    when (needInspect) {
        true -> Badge("现场检票", BadgeAmberFg, BadgeAmberBg, modifier = modifier)
        false -> Badge("免检票", BadgePracticeFg, BadgePracticeBg, modifier = modifier)
        null -> Unit
    }
}

/**
 * 余票徽章：支持点击直接刷新余票（减少冗余的「查余票」独立按钮）
 */
@Composable
fun VotesBadge(
    activity: Activity,
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null
) {
    val v = VotesLabels.of(activity)

    val (fg, bg, dotColor) = when (v.tone) {
        VotesLabel.Tone.Muted -> Triple(
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.outline
        )
        VotesLabel.Tone.Warn -> Triple(BadgeAmberFg, BadgeAmberBg, Color(0xFFD97706))
        VotesLabel.Tone.Ok -> Triple(BadgePracticeFg, BadgePracticeBg, Color(0xFF0F766E))
        VotesLabel.Tone.Neutral -> Triple(
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.outline
        )
    }

    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .then(if (onRefresh != null) Modifier.clickable(onClick = onRefresh) else Modifier)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = v.tag,
            color = dotColor,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = v.text,
            color = fg,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
        if (onRefresh != null) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = "查余票",
                tint = fg.copy(alpha = 0.75f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun StatusBadge(status: Classification.Status, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        Classification.Status.Grabbing -> BadgeAcademicFg to BadgeAcademicBg
        Classification.Status.GrabNotStarted -> Color(0xFF6D28D9) to Color(0xFFEDE9FE)
        Classification.Status.NotStarted -> BadgePracticeFg to BadgePracticeBg
        Classification.Status.Expired -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHigh
        Classification.Status.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Badge(text = status.label, fg = fg, bg = bg, modifier = modifier)
}

/**
 * 图标元信息行：用直觉图标替代文字前缀标签（如时间、地点、人物）
 */
@Composable
fun IconMetaRow(
    icon: ImageVector,
    value: String?,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    maxLines: Int = 1
) {
    if (value.isNullOrBlank()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 键值展示行：用于档案与详情页 */
@Composable
fun InfoRow(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    labelWidth: Dp = 76.dp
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
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = labelWidth, max = labelWidth)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 筛选 Chip 组（仿 MyCHU：无勾选图标、柔和 Tonal 选中态）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterChipGroup(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = selected == value
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(value) },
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
}

@Composable
fun FilterChipGroup(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    displayName: (String) -> String = { it }
) {
    FilterChipGroup(
        title = label,
        options = options.map { it to displayName(it) },
        selected = selected,
        onSelect = onSelect
    )
}

/**
 * 极简空状态（仿 MyCHU AdaptiveStatusState：仅图标 + 短文案）
 */
@Composable
fun EmptyHint(
    message: String,
    secondaryMessage: String? = null,
    icon: ImageVector = Icons.Outlined.Inbox,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 44.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(36.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!secondaryMessage.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = secondaryMessage,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
