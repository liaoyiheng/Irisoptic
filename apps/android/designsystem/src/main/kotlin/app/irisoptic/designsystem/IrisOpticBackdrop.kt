package app.irisoptic.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * Optical Prism ambient backdrop matching `OpticalBrandBackdrop.tsx`.
 * Renders the crystal prism glass ring watermark at the upper-right horizon with elliptical
 * radial feathering and light/dark blend modes (`Multiply` / `Screen`) over [IrisColorPalette.bg].
 */
@Composable
fun IrisOpticBackdrop(
    darkMode: Boolean = IrisTheme.palette == IrisDarkPalette,
    accentTint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    isHero: Boolean = false,
) {
    val palette = IrisTheme.palette
    val backdropRes = if (darkMode) R.drawable.optic_bg_dark else R.drawable.optic_bg_light
    val widthDp = if (darkMode && isHero) 480.dp else 460.dp
    val heightDp = if (darkMode && isHero) 340.dp else 320.dp
    val ringAlpha = when {
        darkMode && isHero -> 0.38f
        isHero -> 0.34f
        else -> 0.28f
    }
    val midStopAlpha = if (darkMode) 0.36f else 0.38f

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(palette.bg),
    ) {
        if (accentTint != Color.Unspecified && accentTint.alpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.56f)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to accentTint.copy(alpha = if (darkMode) 0.18f else 0.10f),
                                0.52f to accentTint.copy(alpha = if (darkMode) 0.06f else 0.03f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                    ),
            )
        }

        if (visible) {
            val featherBlendModifier = remember(darkMode, midStopAlpha) {
                Modifier.drawWithCache {
                    if (size.width <= 0f || size.height <= 0f) {
                        return@drawWithCache onDrawWithContent { }
                    }
                    val blendPaint = Paint().apply {
                        blendMode = if (darkMode) BlendMode.Screen else BlendMode.Multiply
                    }
                    val bounds = Rect(Offset.Zero, size)
                    val center = Offset(size.width * 0.62f, size.height * 0.46f)
                    val feather = Brush.radialGradient(
                        0.0f to Color.Black.copy(alpha = 0.92f),
                        0.46f to Color.Black.copy(alpha = midStopAlpha),
                        0.74f to Color.Transparent,
                        1.0f to Color.Transparent,
                        center = center,
                        radius = size.width * 0.62f,
                        tileMode = TileMode.Clamp,
                    )
                    val scaleY = size.height / size.width
                    val rectTopLeft = Offset(-size.width, -size.height)
                    val rectSize = Size(size.width * 3f, size.height * 3f)
                    onDrawWithContent {
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(bounds, blendPaint)
                            drawContent()
                            scale(scaleX = 1f, scaleY = scaleY, pivot = center) {
                                drawRect(
                                    brush = feather,
                                    topLeft = rectTopLeft,
                                    size = rectSize,
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                            canvas.restore()
                        }
                    }
                }
            }
            Image(
                painter = painterResource(id = backdropRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alpha = ringAlpha,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .wrapContentSize(Alignment.TopEnd, unbounded = true)
                    .offset(x = 32.dp, y = 8.dp)
                    .size(width = widthDp, height = heightDp)
                    .then(featherBlendModifier),
            )
        }
    }
}
