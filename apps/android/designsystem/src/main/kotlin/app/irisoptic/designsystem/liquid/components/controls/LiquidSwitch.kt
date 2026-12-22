package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val SwitchTrackWidth = 50.dp
private val SwitchTrackHeight = 30.dp
private val SwitchThumbSize = 26.dp
private val SwitchThumbPressedWidth = 30.dp
private val SwitchTrackPadding = 2.dp
private val SwitchCheckedGreenLight = Color(0xFF34C759)
private val SwitchCheckedGreenDark = Color(0xFF30D158)

/**
 * iOS 27 Liquid Glass capsule switch aligned with `public/mobile/components.css` (`.ui-switch`).
 */
@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val activeTrackColor = if (colors.darkTheme) SwitchCheckedGreenDark else SwitchCheckedGreenLight
    val trackColor by animateColorAsState(
        targetValue = if (checked) activeTrackColor else colors.ctrlBg,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 220, easing = LiquidMotionTokens.StandardEasing),
        label = "liquidSwitchTrack",
    )

    val stretchThumb = pressed && enabled && !reducedMotion
    val targetThumbWidth = if (stretchThumb) SwitchThumbPressedWidth else SwitchThumbSize
    val targetThumbOffset = if (checked) {
        SwitchTrackWidth - SwitchTrackPadding - targetThumbWidth
    } else {
        SwitchTrackPadding
    }

    val thumbWidth by animateDpAsState(
        targetValue = targetThumbWidth,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 160),
        label = "liquidSwitchThumbWidth",
    )
    val thumbOffsetX by animateDpAsState(
        targetValue = targetThumbOffset,
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring<Dp>(),
        label = "liquidSwitchThumbOffset",
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .size(width = SwitchTrackWidth, height = SwitchTrackHeight)
            .clip(CircleShape)
            .background(trackColor, CircleShape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { next ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(next)
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .shadow(
                    elevation = 3.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.24f),
                    spotColor = Color.Black.copy(alpha = 0.28f),
                )
                .size(width = thumbWidth, height = SwitchThumbSize)
                .background(Color.White, CircleShape),
        )
    }
}
