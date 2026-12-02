package app.irisoptic.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Fills the available stage with a persistent cross-dissolve and an ambient ellipse.
 * Supply bounded dimensions via [modifier]. [kenBurns] and [kenBurnsPaused] are kept for API
 * compatibility without running a per-frame animation loop.
 */
@Composable
fun IrisCrossfadeBackdrop(
    src: String?,
    ambientHue: Color,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    blurStage: Boolean = false,
    kenBurns: Boolean = true,
    kenBurnsPaused: Boolean = false,
) {
    val reduced = rememberReducedMotion()
    var displayedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(src) {
        if (src == null) displayedUrl = null
    }
    val ambient by animateColorAsState(
        targetValue = ambientHue,
        animationSpec = IrisMotion.tween(IrisMotionTokens.durAmbientMs, reduced),
        label = "Iris ambient hue",
    )
    val dark = IrisTheme.palette == IrisDarkPalette
    val opacity by animateFloatAsState(
        when { blurStage && dark -> .5f; blurStage || dimmed -> .45f; else -> 1f },
        IrisMotion.tween(IrisMotionTokens.durImageZoomMs, reduced), label = "Iris backdrop opacity",
    )
    val zoom by animateFloatAsState(
        if (blurStage) 1.1f else 1f, IrisMotion.tween(IrisMotionTokens.durImageZoomMs, reduced),
        label = "Iris blur stage zoom",
    )
    val stageVeilAlpha by animateFloatAsState(
        if (blurStage) 1f else 0f, IrisMotion.tween(IrisMotionTokens.durImageZoomMs, reduced),
        label = "Iris blur stage veil",
    )
    val kenBurnsActive = !src.isNullOrBlank() && kenBurns && !reduced && !kenBurnsPaused && !blurStage && !dimmed
    val driftState: State<Float> = if (kenBurnsActive) {
        val transition = rememberInfiniteTransition(label = "Iris ken burns")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 14_000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "Iris ken burns drift",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    Box(modifier.fillMaxSize().clipToBounds().irisAmbient { ambient }) {
        val outgoing = displayedUrl?.takeIf { src != null && it != src }
        for (url in listOfNotNull(outgoing, src)) {
            key(url) {
                var ready by remember { mutableStateOf(false) }
                val reveal = remember { Animatable(0f) }
                LaunchedEffect(ready, reduced, src) {
                    if (!ready || url != src || url == displayedUrl) return@LaunchedEffect
                    if (reduced) {
                        reveal.snapTo(1f)
                    } else {
                        reveal.animateTo(1f, IrisMotion.backdropReveal())
                        val holdMs = (IrisMotionTokens.durBackdropMs - IrisMotion.durBackdropRevealMs).coerceAtLeast(0)
                        if (holdMs > 0) delay(holdMs.toLong())
                    }
                    displayedUrl = url
                }
                IrisPosterImage(
                    url = url,
                    contentDescription = null,
                    modifier = Modifier
                        .matchParentSize()
                        .then(if (blurStage) Modifier.blur(8.dp) else Modifier)
                        .graphicsLayer {
                            // Read driftState inside draw/graphicsLayer phase only: zero Compose recomposition.
                            val drift = if (kenBurnsActive) driftState.value else 0f
                            val kbScale = if (kenBurnsActive) 1.03f + drift * 0.05f else 1f
                            alpha = opacity * if (url == displayedUrl) 1f else reveal.value
                            scaleX = zoom * kbScale
                            scaleY = scaleX
                            translationX = if (kenBurnsActive) -size.width * 0.012f * drift else 0f
                            translationY = if (kenBurnsActive) -size.height * 0.007f * drift else 0f
                        },
                    fallbackTone = Color.Transparent,
                    onImageReady = { ready = true },
                )
            }
        }
        if (stageVeilAlpha > 0.001f) {
            val scrimColor = if (dark) Color(0x990A0C12L) else Color(0xADEEF2F8L)
            Spacer(
                Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val radius = max(size.width, size.height) * 0.85f
                        val radialBrush = if (radius > 0f) {
                            Brush.radialGradient(
                                0f to ambient.copy(alpha = ambient.alpha * 0.36f),
                                0.78f to Color.Transparent,
                                center = Offset(size.width * 0.55f, size.height * 0.32f),
                                radius = radius,
                            )
                        } else {
                            null
                        }
                        onDrawBehind {
                            val veil = stageVeilAlpha
                            if (veil <= 0.001f) return@onDrawBehind
                            drawRect(scrimColor, alpha = veil)
                            if (radialBrush != null) {
                                drawRect(brush = radialBrush, alpha = veil)
                            }
                        }
                    },
            )
        }
    }
}

private fun Modifier.irisAmbient(hue: () -> Color) = drawWithCache {
    if (size.width <= 0f || size.height <= 0f) {
        return@drawWithCache onDrawBehind { }
    }
    val center = Offset(size.width * .62f, size.height * .28f)
    val radius = size.width * .85f
    val stretchY = size.height * .75f / radius
    val topLeft = Offset(0f, center.y - center.y / stretchY)
    val rectSize = Size(size.width, size.height / stretchY)
    val targetHue = hue()
    val brush = Brush.radialGradient(
        0f to targetHue.copy(alpha = targetHue.alpha * (72f / 255f)),
        .72f to Color.Transparent,
        center = center,
        radius = radius,
    )
    onDrawBehind {
        scale(1f, stretchY, center) {
            drawRect(
                brush = brush,
                topLeft = topLeft,
                size = rectSize,
            )
        }
    }
}
