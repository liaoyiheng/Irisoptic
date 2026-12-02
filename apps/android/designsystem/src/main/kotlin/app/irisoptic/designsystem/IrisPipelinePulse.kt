package app.irisoptic.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Draws the prototype's 2.4-second pipeline sweep. A running pulse is static in reduced motion. */
@Composable
fun IrisPipelinePulse(
    color: Color,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val reduced = rememberReducedMotion()
    val fraction: () -> Float = if (active && !reduced) {
        val transition = rememberInfiniteTransition(label = "Iris pipeline pulse")
        val progress = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(IrisMotionTokens.durPulseMs, easing = LinearEasing)),
            label = "Iris pipeline sweep",
        )
        progress::value
    } else {
        { .5f }
    }
    Canvas(modifier.size(width = 32.dp, height = 2.dp).clip(CircleShape)) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(Color.White.copy(alpha = .15f), cornerRadius = radius)
        if (active) {
            val t = fraction()
            val width = size.width / 2f
            val offset = if (reduced) .5f else -1f + 4.2f * EaseApple.transform(t)
            val alpha = when {
                t < .3f -> EaseApple.transform(t / .3f)
                t > .7f -> 1f - EaseApple.transform((t - .7f) / .3f)
                else -> 1f
            }
            drawRoundRect(
                color.copy(alpha = color.alpha * alpha),
                topLeft = Offset(width * offset, 0f),
                size = Size(width, size.height),
                cornerRadius = radius,
            )
        }
    }
}
