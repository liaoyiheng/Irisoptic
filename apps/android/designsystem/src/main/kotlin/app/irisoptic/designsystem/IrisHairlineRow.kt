package app.irisoptic.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Unboxed hairline section header matching prototype section labels and dividers.
 */
@Composable
fun IrisHairlineSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    cinemaStyle: Boolean = false,
    showDivider: Boolean = false,
    dividerColor: Color = if (cinemaStyle) Color.White.copy(alpha = 0.12f) else IrisTheme.palette.line,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    titleStyle: TextStyle = IrisTypography.sectionTitle,
    subtitleStyle: TextStyle = IrisTypography.caption,
) {
    val palette = IrisTheme.palette
    val titleColor = if (cinemaStyle) Color.White else palette.tx
    val subtitleColor = if (cinemaStyle) Color.White.copy(alpha = 0.60f) else palette.tx3

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (showDivider) Modifier.bottomHairline(dividerColor) else Modifier)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = titleStyle,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = subtitleStyle,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}

/**
 * Unboxed Hairline row with optional leading slot, primary/secondary text, trailing slot,
 * subtle press/TV-focus highlight, and a 1dp bottom hairline (`palette.line`).
 */
@Composable
fun IrisHairlineRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    cinemaStyle: Boolean = false,
    tvFocusRing: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(vertical = 13.dp),
    titleStyle: TextStyle = IrisTypography.label,
    subtitleStyle: TextStyle = IrisTypography.caption,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()

    val highlightBase = if (cinemaStyle) Color.White.copy(alpha = 0.10f) else palette.fill
    val bg by animateColorAsState(
        targetValue = if (enabled && (pressed || hovered || focused)) highlightBase else Color.Transparent,
        animationSpec = IrisMotion.press(reduced),
        label = "Iris hairline row highlight",
    )

    val rowShape = RoundedCornerShape(IrisRadiusTokens.md.dp)
    val dividerColor = if (cinemaStyle) Color.White.copy(alpha = 0.12f) else palette.line
    val titleColor = if (cinemaStyle) Color.White else palette.tx
    val secondaryColor = if (cinemaStyle) Color.White.copy(alpha = 0.74f) else palette.tx2
    val subtitleColor = if (cinemaStyle) Color.White.copy(alpha = 0.56f) else palette.tx3

    val interactiveModifier = if (onClick != null) {
        Modifier
            .pressScale(interactions, hoverScale = 1.008f, pressedScale = 0.99f)
            .then(if (tvFocusRing) Modifier.irisPrismFocusRing(focused, rowShape) else Modifier)
            .clip(rowShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (showDivider) Modifier.bottomHairline(dividerColor) else Modifier)
            .then(interactiveModifier)
            .background(bg, rowShape)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalContentColor provides secondaryColor) {
                Box(contentAlignment = Alignment.Center) {
                    leading()
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = titleStyle,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = subtitleStyle,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            CompositionLocalProvider(LocalContentColor provides secondaryColor) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing,
                )
            }
        }
    }
}

/** Convenience [IrisHairlineRow] overload accepting an [ImageVector] leading icon. */
@Composable
fun IrisHairlineRow(
    title: String,
    leadingIcon: ImageVector,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingTint: Color = Color.Unspecified,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    cinemaStyle: Boolean = false,
    tvFocusRing: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(vertical = 13.dp),
    titleStyle: TextStyle = IrisTypography.label,
    subtitleStyle: TextStyle = IrisTypography.caption,
) {
    val resolvedTint = when {
        leadingTint != Color.Unspecified -> leadingTint
        cinemaStyle -> Color.White.copy(alpha = 0.74f)
        else -> IrisTheme.palette.tx2
    }
    IrisHairlineRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        leading = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(18.dp),
            )
        },
        trailing = trailing,
        onClick = onClick,
        enabled = enabled,
        showDivider = showDivider,
        cinemaStyle = cinemaStyle,
        tvFocusRing = tvFocusRing,
        contentPadding = contentPadding,
        titleStyle = titleStyle,
        subtitleStyle = subtitleStyle,
    )
}

private fun Modifier.bottomHairline(color: Color): Modifier = drawBehind {
    val stroke = 1.dp.toPx()
    val y = size.height - stroke / 2f
    drawLine(color = color, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = stroke)
}
