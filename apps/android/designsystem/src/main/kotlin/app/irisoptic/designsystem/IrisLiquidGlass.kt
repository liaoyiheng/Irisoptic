package app.irisoptic.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class LiquidGlassTier { GLASS, SLAB, ORB, FROSTED_NAV, INSET }

@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    tier: LiquidGlassTier = LiquidGlassTier.GLASS,
    forceDark: Boolean = false,
    accentTint: Color? = null,
    focused: Boolean = false,
    pressed: Boolean = false,
): Modifier {
    val dark = forceDark || IrisTheme.isDark
    val tokens = if (dark) darkIrisTokens else lightIrisTokens
    return clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val (baseTop, baseBottom) = glassFillStops(tier, dark)
        val pressedTint = if (pressed) white(if (dark) 0.14f else 0.38f) else null
        val top = applyOverlays(baseTop, accentTint, pressedTint)
        val bottom = applyOverlays(baseBottom, accentTint, pressedTint)
        val fillBrush = if (top != bottom) Brush.verticalGradient(0f to top, 1f to bottom) else null
        val rimColor = glassRimColor(tier, dark)
        val rimStroke = Stroke(1.dp.toPx())
        onDrawWithContent {
            if (focused) {
                drawOutline(outline, color = tokens.focusBg)
            } else if (fillBrush != null) {
                drawOutline(outline, brush = fillBrush)
            } else {
                drawOutline(outline, color = top)
            }
            drawContent()
            if (!focused) {
                drawOutline(outline, color = rimColor, style = rimStroke)
            }
        }
    }
}

private fun glassFillStops(tier: LiquidGlassTier, dark: Boolean): Pair<Color, Color> = when (tier) {
    LiquidGlassTier.ORB -> if (dark) {
        white(0.24f) to white(0.10f)
    } else {
        white(0.86f) to white(0.64f)
    }
    LiquidGlassTier.SLAB -> if (dark) {
        Color(0xFF181921).copy(alpha = 0.88f) to Color(0xFF0D0E13).copy(alpha = 0.92f)
    } else {
        white(0.90f) to white(0.78f)
    }
    LiquidGlassTier.INSET -> if (dark) {
        Color(0xFF15161C).copy(alpha = 0.84f) to Color(0xFF0E0F14).copy(alpha = 0.88f)
    } else {
        white(0.88f) to white(0.80f)
    }
    LiquidGlassTier.FROSTED_NAV -> if (dark) {
        Color(0xFF1E1F27).copy(alpha = 0.92f) to Color(0xFF121319).copy(alpha = 0.94f)
    } else {
        white(0.95f) to white(0.88f)
    }
    LiquidGlassTier.GLASS -> if (dark) {
        white(0.11f) to white(0.04f)
    } else {
        white(0.76f) to white(0.58f)
    }
}

private fun glassRimColor(tier: LiquidGlassTier, dark: Boolean): Color = if (dark) {
    white(if (tier == LiquidGlassTier.ORB) 0.28f else 0.18f)
} else if (tier == LiquidGlassTier.ORB) {
    white(0.88f)
} else {
    Color(0xFF18181B).copy(alpha = 0.10f)
}

private fun applyOverlays(base: Color, accentTint: Color?, pressedTint: Color?): Color {
    var color = base
    if (accentTint != null) color = accentTint.compositeOver(color)
    if (pressedTint != null) color = pressedTint.compositeOver(color)
    return color
}

internal fun Size.gradient(degrees: Int, vararg stops: Pair<Float, Color>): Brush {
    val radians = degrees * (Math.PI / 180)
    val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat())
    val extent = (abs(direction.x) * width + abs(direction.y) * height) / 2f
    val center = Offset(width / 2f, height / 2f)
    return Brush.linearGradient(*stops, start = center - direction * extent, end = center + direction * extent)
}

private fun white(alpha: Float) = Color.White.copy(alpha = alpha)
