package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

/**
 * Data model for a single capsule item in [FilterChipBar].
 */
@Immutable
data class FilterChipItem(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val selected: Boolean = false,
    val hasDropdown: Boolean = false,
    val accentColor: Color? = null,
    val countLabel: String? = null,
)

/**
 * Compact Liquid capsule filter chip aligned with `public/mobile/components.css` (`.ui-chip`).
 */
@Composable
fun LiquidFilterChip(
    item: FilterChipItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidFilterChip(
        label = item.label,
        selected = item.selected,
        onClick = onClick,
        modifier = modifier,
        icon = item.icon,
        hasDropdown = item.hasDropdown,
        accentColor = item.accentColor,
        countLabel = item.countLabel,
    )
}

/**
 * Overload of [LiquidFilterChip] accepting explicit properties directly.
 */
@Composable
fun LiquidFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    hasDropdown: Boolean = false,
    accentColor: Color? = null,
    countLabel: String? = null,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)

    val targetContainer = when {
        accentColor != null && selected -> accentColor
        accentColor != null -> accentColor.copy(alpha = if (colors.darkTheme) 0.18f else 0.12f)
        selected -> colors.fg
        else -> colors.grouped.copy(alpha = 0.84f)
    }
    val targetContent = when {
        accentColor != null && selected -> Color.White
        accentColor != null -> accentColor
        selected -> colors.bg
        else -> colors.fg
    }
    val targetBorder = when {
        selected -> Color.Transparent
        accentColor != null -> accentColor.copy(alpha = if (colors.darkTheme) 0.36f else 0.24f)
        else -> colors.hairline
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(160),
        label = "filterChipBg",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = tween(160),
        label = "filterChipFg",
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(160),
        label = "filterChipBorder",
    )

    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(containerColor, shape)
            .border(1.dp, borderColor, shape)
            .tactilePress(
                scale = TactilePressScale.Pill,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChipContent(label, icon, selected, contentColor, countLabel, hasDropdown)
    }
}

@Composable
private fun ChipContent(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    contentColor: Color,
    countLabel: String?,
    hasDropdown: Boolean,
) {
    if (icon != null) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(15.dp),
        )
    }
    Text(
        text = label,
        color = contentColor,
        fontSize = 13.5.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
    )
    if (!countLabel.isNullOrBlank()) {
        Text(countLabel, color = contentColor.copy(alpha = 0.68f), fontSize = 12.sp, maxLines = 1)
    }
    if (hasDropdown) {
        Icon(
            imageVector = LiquidIcons.ChevronDown,
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.78f),
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * Horizontal scrolling liquid filter chip bar for discovery shortcuts (筛选 / 日历 / 电影系列)
 * and explore/library filtering.
 */
@Composable
fun FilterChipBar(
    items: List<FilterChipItem>,
    onSelect: (FilterChipItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues? = null,
) {
    val resolvedPadding = contentPadding ?: PaddingValues(
        horizontal = IrisLiquidTheme.metrics.pageMargin,
        vertical = 4.dp,
    )
    LazyRow(
        modifier = modifier,
        contentPadding = resolvedPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(items = items, key = { it.id }) { item ->
            LiquidFilterChip(
                item = item,
                onClick = { onSelect(item) },
            )
        }
    }
}
