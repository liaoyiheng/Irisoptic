package app.irisoptic.designsystem.liquid.motion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

internal fun easeInOutSine(t: Double): Double = (1 - kotlin.math.cos(Math.PI * t)) / 2

internal fun heroFeatherStops(): List<Pair<Float, Float>> = (0..14).map { index ->
    val fraction = index / 14.0
    (0.54 + 0.39 * fraction).toFloat() to easeInOutSine(fraction).toFloat()
}

// Clamp extends the transparent and solid endpoints to the bounds of the artwork.
fun heroDissolveBrush(bgColor: Color): Brush = Brush.verticalGradient(
    *heroFeatherStops().map { (position, alpha) -> position to bgColor.copy(alpha = alpha) }.toTypedArray(),
)

internal fun lightScrimStops() = arrayOf(
    0.30f to Color.Transparent,
    0.52f to Color(0x52000000),
    0.66f to Color(0x8C000000),
    0.76f to Color(0x40000000),
    0.84f to Color.Transparent,
)

fun heroReadabilityBrush(darkTheme: Boolean, bgColor: Color): Brush = if (darkTheme) {
    Brush.verticalGradient(
        0f to Color(0x66000000),
        .20f to Color.Transparent,
        .42f to Color.Transparent,
        .64f to Color(0x59000000),
        .82f to Color(0xB8000000),
        1f to bgColor,
    )
} else {
    Brush.verticalGradient(
        0f to Color(0x70000000),
        .18f to Color.Transparent,
        *lightScrimStops(),
    )
}

/**
 * Full-bleed Hero bottom feather dissolve overlay.
 */
@Composable
fun HeroFeatherMask(
    modifier: Modifier = Modifier,
    bgColor: Color = IrisLiquidTheme.colors.bg,
) {
    val brush = remember(bgColor) { heroDissolveBrush(bgColor) }
    Box(modifier = modifier.background(brush)) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(2.dp)
                .background(bgColor),
        )
    }
}
