package com.chd.academicsniper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
 * 高级质感胶囊徽章：学分归属 / 现场检票 / 状态标签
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
            .padding(horizontal = 8.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.Center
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
        CreditKey.Academic -> BadgeAcademicFg to BadgeAcademicBg
        CreditKey.Practice -> BadgePracticeFg to BadgePracticeBg
        CreditKey.Other -> BadgeNeutralFg to BadgeNeutralBg
    }
    Badge(
        text = "${credit.key.icon} ${credit.key.shortName}",
        fg = fg,
        bg = bg,
        border = fg.copy(alpha = 0.25f),
        modifier = modifier
    )
}

@Composable
fun InspectBadge(needInspect: Boolean?, modifier: Modifier = Modifier) {
    when (needInspect) {
        true -> Badge("现场检票", BadgeAmberFg, BadgeAmberBg, BadgeAmberFg.copy(alpha = 0.3f), modifier = modifier)
        false -> Badge("免检票", BadgePracticeFg, BadgePracticeBg, BadgePracticeFg.copy(alpha = 0.25f), modifier = modifier)
        null -> Unit
    }
}

/**
 * 高级质感余票徽章：规整胶囊结构 + 醒目标签，充足内边距确保文字舒展不被边框遮挡
 */
@Composable
fun VotesBadge(activity: Activity, modifier: Modifier = Modifier) {
    val v = VotesLabels.of(activity)

    val (fg, bg, tagBg) = when (v.tone) {
        VotesLabel.Tone.Muted -> Triple(Color(0xFF64748B), Color(0xFFF1F5F9), Color(0xFF94A3B8))
        VotesLabel.Tone.Warn -> Triple(BadgeAmberFg, BadgeAmberBg, Color(0xFFF59E0B))
        VotesLabel.Tone.Ok -> Triple(BadgePracticeFg, BadgePracticeBg, Color(0xFF10B981))
        VotesLabel.Tone.Neutral -> Triple(BadgeNeutralFg, BadgeNeutralBg, Color(0xFF94A3B8))
    }

    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, fg.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .background(tagBg, RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = v.tag,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Text(
            text = v.text,
            color = fg,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun StatusBadge(status: Classification.Status, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        Classification.Status.Grabbing -> Color(0xFF1D4ED8) to Color(0x1F2563EB)
        Classification.Status.GrabNotStarted -> Color(0xFF6D28D9) to Color(0x187C3AED)
        Classification.Status.NotStarted -> Color(0xFF0F766E) to Color(0x1814B8A6)
        Classification.Status.Expired -> Color(0xFF64748B) to Color(0xFFF1F5F9)
        Classification.Status.Unknown -> Color(0xFF64748B) to Color(0xFFF1F5F9)
    }
    Badge(text = status.label, fg = fg, bg = bg, border = fg.copy(alpha = 0.2f), modifier = modifier)
}

/** 键值展示行：清晰精致，左侧定宽，右侧自适应 */
@Composable
fun InfoRow(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    labelWidth: androidx.compose.ui.unit.Dp = 86.dp
) {
    if (value.isNullOrBlank()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            modifier = Modifier.widthIn(min = labelWidth, max = labelWidth)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Normal,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 筛选 Chip 组：精致扁平化胶囊风格
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterChipGroup(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        borderWidth = 1.dp,
                        selectedBorderWidth = 1.dp
                    )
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
 * 空状态提示：高品质极简居中插图与可选引导文案
 */
@Composable
fun EmptyHint(
    message: String,
    secondaryMessage: String? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = message,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (!secondaryMessage.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = secondaryMessage,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}