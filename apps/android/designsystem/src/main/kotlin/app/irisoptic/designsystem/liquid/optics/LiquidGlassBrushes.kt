package app.irisoptic.designsystem.liquid.optics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import android.os.Build
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode
import app.irisoptic.designsystem.liquid.theme.LiquidGlassOpticsParams

internal data class GlassAlphaPair(
    val topAlpha: Float,
    val bottomAlpha: Float,
)

internal data class GlassDarkAlphas(
    val topAlpha: Float,
    val midAlpha: Float,
    val bottomAlpha: Float,
)

/**
 * Pure alpha resolver for Dark Clear glass (standard vs `.lg-adaptive-dark` high-contrast stops
 * `0.54 / 0.64 / 0.58` from `base.css`).
 */
internal fun resolveDarkClearGlassAlphas(
    opacityScale: Float,
    hasLiveBackdrop: Boolean,
    adaptiveDark: Boolean,
): GlassDarkAlphas {
    val scale = opacityScale / 1.09f
    return when {
        hasLiveBackdrop && adaptiveDark -> GlassDarkAlphas(
            topAlpha = (0.54f * scale).coerceAtMost(0.95f),
            midAlpha = (0.64f * scale).coerceAtMost(0.96f),
            bottomAlpha = (0.58f * scale).coerceAtMost(0.95f),
        )
        hasLiveBackdrop -> GlassDarkAlphas(0.34f * scale, 0.40f * scale, 0.33f * scale)
        else -> GlassDarkAlphas(0.82f, 0.78f, 0.86f)
    }
}

/**
 * Pure alpha resolver for Light Clear glass so slider changes (`0f..1f`) remain
 * visibly continuous while default `0.5f` (`opacityScale = 1.09f`) lands in crisp translucent glaze.
 */
internal fun resolveLightClearGlassAlphas(
    opacityScale: Float,
    hasLiveBackdrop: Boolean,
): GlassAlphaPair {
    val factor = opacityScale / 1.09f
    return if (hasLiveBackdrop) GlassAlphaPair(0.48f * factor, 0.40f * factor)
    else GlassAlphaPair((0.86f * factor).coerceAtMost(0.97f), (0.84f * factor).coerceAtMost(0.96f))
}

// The four root controls sample different poster pixels beneath the same translucent edge.
internal val LocalLightChromeGlass = compositionLocalOf { false }

@Composable
internal fun rememberGlassBackgroundBrush(
    solid: Boolean,
    live: Boolean,
    optics: LiquidGlassOpticsParams,
    dark: Boolean,
    adaptiveDark: Boolean = false,
    lightChrome: Boolean = LocalLightChromeGlass.current,
): Brush = remember(solid, live, optics, dark, adaptiveDark, lightChrome) {
    val scale = optics.opacityScale / 1.09f
    val light = resolveLightClearGlassAlphas(optics.opacityScale, live)
    val darkAlphas = resolveDarkClearGlassAlphas(optics.opacityScale, live, adaptiveDark)
    fun gradient(top: Color, mid: Color, bottom: Color) = Brush.verticalGradient(
        0f to top, (if (live) 0.54f else 0.52f) to mid, 1f to bottom,
    )
    when {
        solid -> Brush.verticalGradient(
            if (dark) listOf(Color(0xFF27272E), Color(0xFF1C1C1E))
            else listOf(Color(0xFFF5F5FA), Color(0xFFF2F2F7)),
        )
        optics.mode == LiquidGlassMode.Tinted || (lightChrome && !dark && live) -> tintedGlaze(dark, live)
        dark && live -> gradient(
            Color(0xFF3A3C48).copy(alpha = darkAlphas.topAlpha),
            Color(0xFF16171E).copy(alpha = darkAlphas.midAlpha),
            Color(0xFF282A34).copy(alpha = darkAlphas.bottomAlpha),
        )
        dark -> gradient(
            Color(0xFF32343F).copy(alpha = darkAlphas.topAlpha),
            Color(0xFF202129).copy(alpha = darkAlphas.midAlpha),
            Color(0xFF181920).copy(alpha = darkAlphas.bottomAlpha),
        )
        live -> gradient(
            Color.White.copy(alpha = light.topAlpha), Color(0xFFF0F3FA).copy(alpha = 0.28f * scale),
            Color(0xFFFAFBFD).copy(alpha = light.bottomAlpha),
        )
        else -> gradient(
            Color.White.copy(alpha = light.topAlpha), Color(0xFFF4F6FB).copy(alpha = 0.78f * scale),
            Color(0xFFECEFF7).copy(alpha = light.bottomAlpha),
        )
    }
}

private fun tintedGlaze(dark: Boolean, live: Boolean): Brush {
    val top = when {
        dark && live -> Color(0xFF202026).copy(alpha = 0.86f)
        dark -> Color(0xFF24252C).copy(alpha = 0.94f)
        live -> Color(0xFFF9FAFE).copy(alpha = 0.88f)
        else -> Color(0xFFFAFAFE).copy(alpha = 0.94f)
    }
    val bottom = when {
        dark && live -> Color(0xFF16161C).copy(alpha = 0.90f)
        dark -> Color(0xFF18181E).copy(alpha = 0.96f)
        live -> Color(0xFFEFF1F7).copy(alpha = 0.84f)
        else -> Color(0xFFF0F2F8).copy(alpha = 0.92f)
    }
    return Brush.verticalGradient(listOf(top, androidx.compose.ui.graphics.lerp(top, bottom, 0.5f), bottom))
}

internal fun Size.gradient135Endpoints(): Pair<Offset, Offset> {
    val half = (width + height) * 0.25f
    val center = Offset(width / 2, height / 2)
    val delta = Offset(half, half)
    return center - delta to center + delta
}

internal fun Size.linearGradient135(vararg stops: Pair<Float, Color>): Brush {
    val (start, end) = gradient135Endpoints()
    return Brush.linearGradient(*stops, start = start, end = end)
}

private fun Size.rim(dark: Boolean, clear: Boolean): Brush {
    val gain = if (clear) 1f else if (dark) 0.78f else 0.82f
    return linearGradient135(
        0f to Color.White.copy(alpha = gain * if (dark) 0.58f else 0.96f),
        0.24f to (if (dark) Color(0xFFFFFBF4) else Color(0xFFFFFCF4)).copy(alpha = gain * if (dark) 0.20f else 0.48f),
        0.50f to if (dark) Color.White.copy(alpha = gain * 0.05f) else Color.Black.copy(alpha = gain * 0.07f),
        0.76f to (if (dark) Color(0xFFEEF7FF) else Color(0xFFF0F8FF)).copy(alpha = gain * if (dark) 0.18f else 0.40f),
        1f to Color.White.copy(alpha = gain * if (dark) 0.44f else 0.90f),
    )
}

internal fun Modifier.glassRim(shape: Shape, dark: Boolean, clear: Boolean, solid: Boolean) = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val outer = if (dark) Color.White.copy(alpha = 0.12f)
        else Color.Black.copy(alpha = if (clear) 0.085f else 0.095f)
    val specular = size.rim(dark, clear)
    val thickness = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (dark) 0.36f else 0.95f),
        0.22f to Color.Transparent, 0.78f to Color.Transparent,
        1f to Color.Black.copy(alpha = if (dark) 0.32f else 0.06f),
    )
    // The parent clips the outer half of every centered stroke.
    val prism = Brush.horizontalGradient(
        0f to Color(0xFF4ECEFF).copy(alpha = 0.10f), 0.5f to Color.Transparent,
        1f to Color(0xFFFF84D9).copy(alpha = 0.08f),
    )
    val ring = Stroke(3.dp.toPx())
    val edge = Stroke(1.dp.toPx())
    onDrawWithContent {
        drawContent()
        if (!solid) {
            drawPath(path, specular, style = ring)
            drawPath(path, thickness, style = ring)
            clipRect(bottom = 3.dp.toPx()) { drawPath(path, prism, style = ring) }
        }
        drawPath(path, outer, style = edge)
    }
}

internal data class GlassShadow(val dy: Float, val blur: Float, val alpha: Float)

internal fun glassShadows(dark: Boolean) = if (dark) {
    listOf(GlassShadow(8f, 24f, 0.46f), GlassShadow(2f, 6f, 0.28f))
} else {
    listOf(GlassShadow(7f, 20f, 0.10f), GlassShadow(1.5f, 4f, 0.055f))
}

private fun androidx.compose.ui.unit.Density.shadowPaints(
    shadow: GlassShadow,
): List<Pair<android.graphics.Paint, Float>> {
    val radius = shadow.blur.dp.toPx()
    val dy = shadow.dy.dp.toPx()
    val ink = Color.Black.copy(alpha = shadow.alpha)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val paint = Paint().asFrameworkPaint()
        paint.isAntiAlias = true
        paint.setShadowLayer(radius, 0f, dy, ink.toArgb())
        return listOf(paint to 0f)
    }
    // Expanded nested contours on hardware without path shadows.
    return (1..8).map { step ->
        val paint = Paint().asFrameworkPaint()
        paint.isAntiAlias = true
        paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = radius * step / 4f
        paint.color = ink.copy(alpha = shadow.alpha * (9 - step) / 48f).toArgb()
        paint to dy
    }
}

internal fun Modifier.glassShadow(shape: Shape, shadows: List<GlassShadow>) = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val native = path.asAndroidPath()
    val paints = shadows.flatMap { shadowPaints(it) }
    onDrawBehind {
        clipPath(path, ClipOp.Difference) {
            val canvas = drawContext.canvas.nativeCanvas
            for (index in paints.indices) {
                val (paint, dy) = paints[index]
                canvas.save()
                canvas.translate(0f, dy)
                canvas.drawPath(native, paint)
                canvas.restore()
            }
        }
    }
}


internal fun Modifier.drawGlassSheenAndTouch(
    drawTopSheen: Boolean,
    effectiveDark: Boolean,
    isClear: Boolean,
    drawTouch: Boolean,
    touchOffset: Offset?,
    touchWeight: Float,
): Modifier {
    if (!drawTopSheen && (!drawTouch || touchOffset == null)) return this
    return drawBehind {
        if (drawTopSheen) {
            val sheenPeak = when {
                effectiveDark && isClear -> 0.16f
                effectiveDark -> 0.08f
                isClear -> 0.16f
                else -> 0.09f
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = sheenPeak),
                    0.10f to Color.White.copy(alpha = sheenPeak * 0.22f),
                    0.26f to Color.White.copy(alpha = 0f),
                ),
            )
        }
        if (drawTouch && touchOffset != null) {
            val alpha = (touchWeight * 0.26f).coerceIn(0f, 0.32f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = alpha), Color.White.copy(alpha = 0f)),
                    center = touchOffset,
                    radius = 160f,
                ),
            )
        }
    }
}
