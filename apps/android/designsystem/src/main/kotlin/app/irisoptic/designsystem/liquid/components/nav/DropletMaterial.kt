package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.optics.GlassShadow
import app.irisoptic.designsystem.liquid.optics.glassShadow
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode

@Composable
internal fun dropletMaterial(dark: Boolean, pressed: Boolean): Modifier {
    val clear = IrisLiquidTheme.config.effectiveMode == LiquidGlassMode.Clear
    return remember(dark, pressed, clear) {
        val shadow = if (pressed) GlassShadow(8f, 18f, if (dark) 0.26f else 0.18f)
            else GlassShadow(1.5f, 4f, if (dark) 0.24f else 0.09f)
        val plate = Modifier.glassShadow(CircleShape, listOf(shadow))
        if (pressed) plate.pressedLensCap(dark, clear) else plate.activePlate(dark, clear)
    }
}

private fun Modifier.activePlate(dark: Boolean, clear: Boolean): Modifier {
    val white = Color.White
    val fill = when {
        !clear -> List(2) { white.copy(alpha = if (dark) 0.18f else 1f) }
        dark -> listOf(white.copy(alpha = 0.24f), white.copy(alpha = 0.12f))
        else -> listOf(white.copy(alpha = 0.96f), Color(0xFFEEF2F9).copy(alpha = 0.78f))
    }
    val edge = when {
        dark -> List(2) { white.copy(alpha = if (clear) 0.28f else 0.24f) }
        !clear -> List(2) { Color.Black.copy(alpha = 0.07f) }
        else -> listOf(white.copy(alpha = 0.95f), Color.Black.copy(alpha = 0.08f))
    }
    return background(Brush.verticalGradient(fill), CircleShape)
        .border(0.6.dp, Brush.verticalGradient(edge), CircleShape)
}

private fun Modifier.pressedLensCap(dark: Boolean, clear: Boolean): Modifier {
    val fill = Brush.verticalGradient(
        0f to Color(0xFFEEFAFF).copy(alpha = if (dark) 0.22f else 0.38f),
        0.5f to Color.White.copy(alpha = if (dark) 0.02f else 0.04f),
        1f to Color(0xFFDCEBFF).copy(alpha = if (dark) 0.10f else 0.18f),
    )
    val edge = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (dark) 0.80f else 0.92f),
        0.6f to Color.Transparent,
    )
    val cap = background(fill, CircleShape).border(1.5.dp, edge, CircleShape)
    if (!clear) return cap
    val prism = Brush.horizontalGradient(
        0f to Color(0xFF4ECEFF).copy(alpha = 0.22f),
        0.5f to Color.Transparent,
        1f to Color(0xFFFF84D9).copy(alpha = 0.16f),
    )
    return cap.border(1.dp, prism, CircleShape)
}
