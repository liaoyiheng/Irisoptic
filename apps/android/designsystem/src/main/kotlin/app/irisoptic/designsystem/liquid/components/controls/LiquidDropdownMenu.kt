package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.runtime.CompositionLocalProvider
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val DropdownDestructiveLight = Color(0xFFFF3B30)
private val DropdownDestructiveDark = Color(0xFFFF453A)

/**
 * Single action/option entry rendered inside [LiquidDropdownMenu].
 */
@Immutable
data class LiquidDropdownItem(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val isDestructive: Boolean = false,
)

/**
 * Filters [items] to those currently enabled and selectable.
 */
fun filterSelectableDropdownItems(items: List<LiquidDropdownItem>): List<LiquidDropdownItem> =
    items.filter { it.enabled }

/**
 * Resolves the active [LiquidDropdownItem] matching [selectedId], returning `null` if absent.
 */
fun resolveSelectedDropdownItem(
    items: List<LiquidDropdownItem>,
    selectedId: String?,
): LiquidDropdownItem? = if (selectedId == null) null else items.firstOrNull { it.id == selectedId }

/**
 * Liquid Glass floating dropdown menu aligned with `public/mobile/components.css` (`.ui-menu`).
 */
@Composable
fun LiquidDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<LiquidDropdownItem>,
    onSelect: (LiquidDropdownItem) -> Unit,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
    offset: IntOffset = IntOffset(0, 8),
    maxHeight: Dp = 320.dp,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val visibleState = remember { MutableTransitionState(false) }
    LaunchedEffect(expanded) {
        visibleState.targetState = expanded
    }

    if (!expanded && !visibleState.currentState && !visibleState.targetState) return

    val enterTransition = if (reducedMotion) {
        fadeIn(animationSpec = tween(durationMillis = 90))
    } else {
        fadeIn(animationSpec = tween(durationMillis = 180, easing = LiquidMotionTokens.StandardEasing)) +
            scaleIn(
                initialScale = 0.92f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = tween(durationMillis = 200, easing = LiquidMotionTokens.StandardEasing),
            )
    }
    val exitTransition = if (reducedMotion) {
        fadeOut(animationSpec = tween(durationMillis = 80))
    } else {
        fadeOut(animationSpec = tween(durationMillis = 140, easing = LiquidMotionTokens.StandardEasing)) +
            scaleOut(
                targetScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = tween(durationMillis = 140, easing = LiquidMotionTokens.StandardEasing),
            )
    }

    CompositionLocalProvider(LocalLiquidBackdropState provides null) {
        Popup(
            alignment = Alignment.TopStart,
            offset = offset,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true),
        ) {
            AnimatedVisibility(
                visibleState = visibleState,
                enter = enterTransition,
                exit = exitTransition,
            ) {
                DropdownPanel(modifier, maxHeight, items, selectedId, onSelect, onDismissRequest)
            }
        }
    }
}

@Composable
private fun DropdownPanel(
    modifier: Modifier, maxHeight: Dp, items: List<LiquidDropdownItem>, selectedId: String?,
    onSelect: (LiquidDropdownItem) -> Unit, onDismissRequest: () -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier.widthIn(min = 188.dp, max = 280.dp),
        shape = RoundedCornerShape(18.dp),
        isSheet = true,
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DropdownItems(items, selectedId, onSelect, onDismissRequest)
        }
    }
}

@Composable
private fun DropdownItems(
    items: List<LiquidDropdownItem>, selectedId: String?,
    onSelect: (LiquidDropdownItem) -> Unit, onDismissRequest: () -> Unit,
) {
    items.forEach { item ->
        LiquidDropdownRow(
            item = item,
            isSelected = selectedId != null && item.id == selectedId,
            onClick = {
                onSelect(item)
                onDismissRequest()
            },
        )
    }
}

@Composable
private fun LiquidDropdownRow(
    item: LiquidDropdownItem,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val destructiveColor = if (colors.darkTheme) DropdownDestructiveDark else DropdownDestructiveLight
    val rowShape = RoundedCornerShape(12.dp)
    val textColor = when {
        item.isDestructive -> destructiveColor
        isSelected -> colors.accent
        else -> colors.fg
    }
    val rowBg = when {
        isSelected -> colors.accentSoft
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (item.enabled) 1f else 0.42f)
            .heightIn(min = 40.dp)
            .clip(rowShape)
            .background(rowBg, rowShape)
            .tactilePress(
                scale = TactilePressScale.Row,
                enabled = item.enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { selected = isSelected }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (item.icon != null) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.label,
                color = textColor,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!item.subtitle.isNullOrBlank()) {
                Text(
                    text = item.subtitle,
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isSelected) {
            Icon(
                imageVector = LiquidIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
