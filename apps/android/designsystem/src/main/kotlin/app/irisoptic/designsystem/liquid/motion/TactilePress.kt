package app.irisoptic.designsystem.liquid.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

/**
 * Smooth 90ms tactile press scale + optional haptic feedback.
 * When `reducedMotion` is enabled, scaling is suppressed while preserving subtle alpha feedback.
 */
fun Modifier.tactilePress(
    scale: TactilePressScale = TactilePressScale.Pill,
    haptic: Boolean = true,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current

    val targetScale = if (pressed && enabled && !reducedMotion) scale.factor else 1f
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = LiquidMotionTokens.PressDurationMs),
        label = "tactilePressScale",
    )
    val animatedAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled && reducedMotion) 0.78f else 1f,
        animationSpec = tween(durationMillis = LiquidMotionTokens.PressDurationMs),
        label = "tactilePressAlpha",
    )

    this
        .graphicsLayer {
            scaleX = animatedScale
            scaleY = animatedScale
            alpha = animatedAlpha
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (haptic) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
}
