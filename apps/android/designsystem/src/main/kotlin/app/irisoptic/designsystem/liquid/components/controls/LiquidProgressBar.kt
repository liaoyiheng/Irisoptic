package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

/**
 * Clamps any progress fraction into `[0f, 1f]`, mapping non-finite (`NaN` / `Infinity`) values to `0f`.
 */
fun coerceProgressFraction(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

/**
 * Rounded capsule progress bar aligned with `public/mobile/components.css` (`.ui-progress`).
 * Supports buffered progress layer and reduced-motion friendly smooth transitions.
 */
@Composable
fun LiquidProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    bufferedProgress: Float = 0f,
    activeColor: Color = IrisLiquidTheme.colors.accent,
    trackColor: Color = IrisLiquidTheme.colors.ctrlBg,
    bufferedColor: Color = IrisLiquidTheme.colors.accentSoft,
    height: Dp = 4.dp,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val targetProgress = coerceProgressFraction(progress)
    val targetBuffered = coerceProgressFraction(bufferedProgress)

    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 220, easing = LiquidMotionTokens.StandardEasing)
        },
        label = "liquidProgressFill",
    )
    val animatedBuffered by animateFloatAsState(
        targetValue = targetBuffered,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 220, easing = LiquidMotionTokens.StandardEasing)
        },
        label = "liquidProgressBuffered",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(targetProgress, 0f..1f)
            },
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = radius,
        )
        if (animatedBuffered > 0f) {
            drawRoundRect(
                color = bufferedColor,
                size = Size(width = size.width * animatedBuffered, height = size.height),
                cornerRadius = radius,
            )
        }
        if (animatedProgress > 0f) {
            drawRoundRect(
                color = activeColor,
                size = Size(width = size.width * animatedProgress, height = size.height),
                cornerRadius = radius,
            )
        }
    }
}
