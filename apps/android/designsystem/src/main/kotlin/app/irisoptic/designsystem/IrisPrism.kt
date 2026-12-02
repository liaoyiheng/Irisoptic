package app.irisoptic.designsystem

import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Horizontal optical prism underline (`#9B7BFF -> #F5B36D -> #5EE0EA`) with soft violet glow,
 * matching `.prism-underline` for active Mobile/TV navigation indicators.
 */
@Composable
fun IrisPrismUnderline(
    modifier: Modifier = Modifier,
    height: Dp = 2.5.dp,
) {
    val glowColor = IrisTheme.palette.prismStart.copy(alpha = 0.35f)
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 24.dp)
            .height(height)
            .shadow(8.dp, CircleShape, clip = false, ambientColor = glowColor, spotColor = glowColor)
            .background(brush = IrisTheme.prismBrush, shape = CircleShape),
    )
}

/**
 * Optical prism spectrum progress bar (`#9B7BFF -> #F5B36D -> #5EE0EA`) matching `.prism-progress`,
 * shared across continue-watching cards and player scrubbers.
 */
@Composable
fun IrisPrismProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
    trackColor: Color = IrisTheme.palette.fill2,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val prismBrush = IrisTheme.prismBrush
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp)
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
            .drawBehind {
                if (clamped <= 0f || size.width <= 0f || size.height <= 0f) return@drawBehind
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(prismBrush, size = Size(size.width * clamped, size.height), cornerRadius = radius)
            },
    )
}

/**
 * TV 10ft optical prism focus ring (`2.5.dp` `#9B7BFF` stroke + outer `#5EE0EA` caustic glow +
 * subtle focus highlight), matching `.prism-focus-cta` and `.prism-focus-card`.
 */
@Composable
fun Modifier.irisPrismFocusRing(
    focused: Boolean,
    shape: Shape,
    isCta: Boolean = false,
): Modifier {
    if (!focused) return this
    val palette = IrisTheme.palette
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val primaryStroke = 2.5.dp.toPx()
        val haloStroke = if (isCta) 10.dp.toPx() else 7.dp.toPx()
        val ringColor = palette.prismStart.copy(alpha = if (isCta) 0.88f else 0.90f)
        val haloColor = palette.prismEnd.copy(alpha = if (isCta) 0.25f else 0.28f)
        val highlightOverlay = if (isCta) {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Transparent))
        } else {
            Brush.linearGradient(
                listOf(palette.prismStart.copy(alpha = 0.10f), Color.White.copy(alpha = 0.05f), palette.prismEnd.copy(alpha = 0.08f)),
            )
        }
        val glowPaint = shadowPaint(
            color = palette.prismEnd.copy(alpha = if (isCta) 0.42f else 0.46f),
            blurPx = if (isCta) 18.dp.toPx() else 14.dp.toPx(),
            dyPx = if (isCta) 4.dp.toPx() else 0f,
        )
        onDrawWithContent {
            if (glowPaint != null) {
                clipPath(path, ClipOp.Difference) { drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), glowPaint) } }
            }
            drawContent()
            clipPath(path) { drawPath(path, highlightOverlay) }
            clipPath(path, ClipOp.Difference) { drawPath(path, haloColor, style = Stroke(haloStroke)) }
            drawPath(path, ringColor, style = Stroke(primaryStroke))
        }
    }
}

/** Mobile floating liquid-glass bottom dock modifier matching `.phone-liquid-dock`. */
@Composable
fun Modifier.irisPhoneLiquidDock(shape: Shape = CircleShape): Modifier =
    irisGlass(variant = IrisGlassVariant.PhoneLiquidDock, shape = shape)

/** Mobile liquid-glass active navigation pill matching `.phone-dock-active-pill`. */
@Composable
fun Modifier.irisPhoneDockActivePill(shape: Shape = CircleShape): Modifier {
    val dark = IrisTheme.palette == IrisDarkPalette
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val pixel = 1.dp.toPx()
        val fill = if (dark) {
            Brush.linearGradient(0f to Color(0x479B7BFFL), 0.55f to Color(0x24FFFFFFL), 1f to Color(0x425EE0EAL), end = Offset(size.width, size.height))
        } else {
            Brush.linearGradient(0f to Color(0xEBFFFFFFL), 0.55f to Color(0xDBEEF4FFL), 1f to Color(0xE0E8FCFFL), end = Offset(size.width, size.height))
        }
        val border = if (dark) Color(0x38FFFFFFL) else Color(0xF2FFFFFFL)
        val topRim = if (dark) Color(0x42FFFFFFL) else Color.White
        val down = Path().apply { addPath(path, Offset(0f, pixel * 1.5f)) }
        val pillShadow = shadowPaint(
            color = if (dark) Color(0x8C000000L) else Color(0x475B6CF5L),
            blurPx = if (dark) 9.dp.toPx() else 7.dp.toPx(),
            dyPx = if (dark) 5.dp.toPx() else 4.dp.toPx(),
        )
        onDrawWithContent {
            if (pillShadow != null) {
                clipPath(path, ClipOp.Difference) { drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), pillShadow) } }
            }
            drawPath(path, fill)
            clipPath(path) {
                clipPath(down, ClipOp.Difference) { drawPath(path, topRim) }
                drawPath(path, border, style = Stroke(2f * pixel))
                this@onDrawWithContent.drawContent()
            }
        }
    }
}

private fun shadowPaint(color: Color, blurPx: Float, dyPx: Float): Paint? =
    if (Build.VERSION.SDK_INT >= 28) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            setShadowLayer(blurPx, 0f, dyPx, this.color)
        }
    } else {
        null
    }
