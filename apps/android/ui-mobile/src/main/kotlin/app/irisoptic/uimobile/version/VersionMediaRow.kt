package app.irisoptic.uimobile.version

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun VersionMediaRow(
    index: Int,
    name: String,
    sizeLabel: String?,
    qualityLabel: String?,
    durationLabel: String?,
    progress: VersionProgressUi?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    isResolving: Boolean = false,
    enabled: Boolean = true,
    showDivider: Boolean = true,
) {
    val colors = IrisLiquidTheme.colors
    val current = isResolving || isSelected
    val rowShape = RoundedCornerShape(12.dp)
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(rowShape)
        .background(if (current) colors.accentSoft else Color.Transparent, rowShape)
        .then(if (current) Modifier.border(1.dp, colors.accent, rowShape) else Modifier)
        .alpha(if (enabled || isResolving) 1f else 0.56f)
        .tactilePress(
            enabled = enabled && !isResolving,
            scale = TactilePressScale.Card,
            role = Role.Button,
            onClick = onClick,
        )

    Column(modifier = rowModifier) {
        VersionMediaRowBody(
            index = index,
            name = name,
            sizeLabel = sizeLabel,
            qualityLabel = qualityLabel,
            durationLabel = durationLabel,
            progress = progress,
            isSelected = isSelected,
            isResolving = isResolving,
        )
        if (showDivider && !current) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.hairline))
        }
    }
}

@Composable
private fun VersionMediaRowBody(
    index: Int,
    name: String,
    sizeLabel: String?,
    qualityLabel: String?,
    durationLabel: String?,
    progress: VersionProgressUi?,
    isSelected: Boolean,
    isResolving: Boolean,
) {
    val colors = IrisLiquidTheme.colors
    val highlighted = progress != null || isResolving || isSelected
    val resumable = progress != null && !progress.isFinished
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 62.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (highlighted) colors.accentSoft else colors.grouped),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatTwoDigitIndex(index),
                color = if (highlighted) colors.accent else colors.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        VersionMediaMetaColumn(
            name = name,
            sizeLabel = sizeLabel,
            qualityLabel = qualityLabel,
            durationLabel = durationLabel,
            progress = progress,
            highlighted = highlighted,
            emphasizedTitle = isSelected || isResolving,
            isResolving = isResolving,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (resumable) LiquidIcons.Play else LiquidIcons.ChevronRight,
            contentDescription = if (isResolving) "正在解析" else "播放",
            tint = if (resumable || isSelected || isResolving) colors.accent else colors.muted,
            modifier = Modifier.size(17.dp),
        )
    }
}

@Composable
private fun VersionMediaMetaColumn(
    name: String,
    sizeLabel: String?,
    qualityLabel: String?,
    durationLabel: String?,
    progress: VersionProgressUi?,
    highlighted: Boolean,
    emphasizedTitle: Boolean,
    isResolving: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = name,
            color = colors.fg,
            fontSize = 14.5.sp,
            fontWeight = if (emphasizedTitle) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val metaParts = buildList {
            if (isResolving) add("正在解析播放地址…")
            qualityLabel?.let(::add)
            sizeLabel?.let(::add)
            durationLabel?.let(::add)
            progress?.label?.let(::add)
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                color = if (highlighted) colors.accent else colors.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isResolving) {
            VersionResolvingProgressLine()
        } else if (progress != null && progress.ratio > 0f) {
            LiquidProgressBar(
                progress = progress.ratio.coerceIn(0.03f, 1f),
                trackColor = colors.hairline,
                height = 5.dp,
                modifier = Modifier.widthIn(max = 144.dp).fillMaxWidth(),
            )
        }
    }
}
