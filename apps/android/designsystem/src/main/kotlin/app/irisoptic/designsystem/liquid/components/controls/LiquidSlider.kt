package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlin.math.roundToInt

/**
 * Maps [value] inside [valueRange] to a normalized `[0f, 1f]` fraction with full non-finite safety.
 */
fun normalizeSliderFraction(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (!value.isFinite() || !start.isFinite() || !end.isFinite()) return 0f
    val span = end - start
    if (span <= 0f) return 0f
    return ((value - start) / span).coerceIn(0f, 1f)
}

/**
 * Converts a normalized [fraction] back into [valueRange], snapping to discrete intervals when [steps] > 0.
 *
 * Follows Compose Slider convention: [steps] denotes the number of intermediate ticks between
 * `start` and `endInclusive`, resulting in `steps + 1` segments.
 */
fun snapSliderValue(
    fraction: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
): Float {
    val start = valueRange.start
    val end = valueRange.endInclusive
    if (!start.isFinite() || !end.isFinite()) return 0f
    if (end <= start) return start
    val safeFraction = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    val resolvedFraction = if (steps > 0) {
        val segments = steps + 1
        (safeFraction * segments).roundToInt().toFloat() / segments.toFloat()
    } else {
        safeFraction
    }
    return (start + (end - start) * resolvedFraction).coerceIn(start, end)
}

/**
 * Liquid Glass capsule slider for settings, glass transparency, danmaku styling, and general value tuning.
 */
@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    activeColor: Color = IrisLiquidTheme.colors.accent,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val density = LocalDensity.current

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)

    val fraction = normalizeSliderFraction(value, valueRange)
    val thumbSize by animateDpAsState(
        targetValue = if (dragging && !reducedMotion) 26.dp else 22.dp,
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring<Dp>(),
        label = "liquidSliderThumb",
    )
    val horizontalInsetPx = with(density) { 13.dp.toPx() }
    val semanticCurrent = snapSliderValue(fraction, valueRange, steps = 0)

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .sliderRangeSemantics(valueRange, semanticCurrent, steps)
            .sliderGestureModifier(
                enabled = enabled,
                horizontalInsetPx = horizontalInsetPx,
                trackWidthPxProvider = { trackWidthPx },
                onDragStart = { f ->
                    dragging = true
                    latestOnValueChange(snapSliderValue(f, latestRange, latestSteps))
                },
                onDragMove = { f ->
                    latestOnValueChange(snapSliderValue(f, latestRange, latestSteps))
                },
                onDragEnd = {
                    dragging = false
                    latestOnFinished?.invoke()
                },
                onDragCancel = { dragging = false },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        LiquidSliderTrack(
            fraction = fraction,
            activeColor = activeColor,
            trackColor = colors.ctrlBg,
            borderColor = colors.ctrlBorder,
            horizontalInsetPx = horizontalInsetPx,
            trackHeight = 4.dp,
        )
        LiquidSliderThumb(
            fraction = fraction,
            trackWidthPx = trackWidthPx,
            horizontalInsetPx = horizontalInsetPx,
            thumbSize = thumbSize,
            dragging = dragging,
            borderColor = colors.ctrlBorder,
        )
    }
}

/**
 * Media playback timeline scrubber: thin resting capsule that expands smoothly during drag
 * with buffered progress indicator and live scrub preview callbacks.
 */
@Composable
fun LiquidScrubber(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bufferedProgress: Float = 0f,
    enabled: Boolean = true,
    activeColor: Color = Color.White,
    trackColor: Color = Color.White.copy(alpha = 0.24f),
    bufferedColor: Color = Color.White.copy(alpha = 0.44f),
    trackHeight: Dp = 4.dp,
    expandedTrackHeight: Dp = 7.dp,
    onScrubStateChanged: ((dragging: Boolean, previewFraction: Float) -> Unit)? = null,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val density = LocalDensity.current

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var previewFraction by remember { mutableFloatStateOf(coerceProgressFraction(progress)) }

    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnScrubState by rememberUpdatedState(onScrubStateChanged)
    val displayFraction = if (dragging) previewFraction else coerceProgressFraction(progress)
    val animatedHeight by animateDpAsState(
        targetValue = if (dragging) expandedTrackHeight else trackHeight,
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring<Dp>(),
        label = "scrubberTrackHeight",
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 160),
        label = "scrubberThumbScale",
    )
    val horizontalInsetPx = with(density) { 7.dp.toPx() }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .fillMaxWidth()
            .height(32.dp)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(displayFraction, 0f..1f) }
            .sliderGestureModifier(
                enabled = enabled,
                horizontalInsetPx = horizontalInsetPx,
                trackWidthPxProvider = { trackWidthPx },
                onDragStart = { f ->
                    dragging = true
                    previewFraction = f
                    latestOnScrubState?.invoke(true, f)
                },
                onDragMove = { f ->
                    previewFraction = f
                    latestOnScrubState?.invoke(true, f)
                },
                onDragEnd = {
                    val target = previewFraction
                    dragging = false
                    latestOnScrubState?.invoke(false, target)
                    latestOnSeek(target)
                },
                onDragCancel = {
                    dragging = false
                    latestOnScrubState?.invoke(false, coerceProgressFraction(progress))
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        ScrubberTrackCanvas(
            displayFraction = displayFraction,
            bufferedFraction = coerceProgressFraction(bufferedProgress),
            activeColor = activeColor,
            trackColor = trackColor,
            bufferedColor = bufferedColor,
            horizontalInsetPx = horizontalInsetPx,
            trackHeight = animatedHeight,
        )
        ScrubberThumbDot(
            fraction = displayFraction,
            trackWidthPx = trackWidthPx,
            horizontalInsetPx = horizontalInsetPx,
            thumbScale = thumbScale,
            activeColor = activeColor,
        )
    }
}

@Composable
private fun LiquidSliderThumb(
    fraction: Float,
    trackWidthPx: Float,
    horizontalInsetPx: Float,
    thumbSize: Dp,
    dragging: Boolean,
    borderColor: Color,
) {
    val thumbSizePx = with(LocalDensity.current) { thumbSize.toPx() }
    val usableWidth = (trackWidthPx - horizontalInsetPx * 2f).coerceAtLeast(0f)
    val thumbCenterX = horizontalInsetPx + usableWidth * fraction
    Box(
        modifier = Modifier
            .offset { IntOffset((thumbCenterX - thumbSizePx / 2f).roundToInt(), 0) }
            .shadow(
                elevation = if (dragging) 6.dp else 3.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.24f),
                spotColor = Color.Black.copy(alpha = 0.28f),
            )
            .size(thumbSize)
            .background(Color.White, CircleShape)
            .border(0.5.dp, borderColor, CircleShape),
    )
}

@Composable
private fun ScrubberTrackCanvas(
    displayFraction: Float,
    bufferedFraction: Float,
    activeColor: Color,
    trackColor: Color,
    bufferedColor: Color,
    horizontalInsetPx: Float,
    trackHeight: Dp,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(trackHeight),
    ) {
        val usableWidth = (size.width - horizontalInsetPx * 2f).coerceAtLeast(0f)
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(horizontalInsetPx, 0f),
            size = Size(usableWidth, size.height),
            cornerRadius = radius,
        )
        if (bufferedFraction > 0f && usableWidth > 0f) {
            drawRoundRect(
                color = bufferedColor,
                topLeft = Offset(horizontalInsetPx, 0f),
                size = Size(usableWidth * bufferedFraction, size.height),
                cornerRadius = radius,
            )
        }
        if (displayFraction > 0f && usableWidth > 0f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(horizontalInsetPx, 0f),
                size = Size(usableWidth * displayFraction, size.height),
                cornerRadius = radius,
            )
        }
    }
}

@Composable
private fun ScrubberThumbDot(
    fraction: Float,
    trackWidthPx: Float,
    horizontalInsetPx: Float,
    thumbScale: Float,
    activeColor: Color,
) {
    if (thumbScale <= 0.01f) return
    val thumbDiameter = 14.dp
    val thumbDiameterPx = with(LocalDensity.current) { thumbDiameter.toPx() }
    val usableWidth = (trackWidthPx - horizontalInsetPx * 2f).coerceAtLeast(0f)
    val thumbCenterX = horizontalInsetPx + usableWidth * fraction
    Box(
        modifier = Modifier
            .offset { IntOffset((thumbCenterX - thumbDiameterPx / 2f).roundToInt(), 0) }
            .alpha(thumbScale)
            .shadow(elevation = 4.dp, shape = CircleShape)
            .size(thumbDiameter * thumbScale)
            .background(activeColor, CircleShape),
    )
}

@Composable
private fun LiquidSliderTrack(
    fraction: Float,
    activeColor: Color,
    trackColor: Color,
    borderColor: Color,
    horizontalInsetPx: Float,
    trackHeight: Dp,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(trackHeight),
    ) {
        val usableWidth = (size.width - horizontalInsetPx * 2f).coerceAtLeast(0f)
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(horizontalInsetPx, 0f),
            size = Size(usableWidth, size.height),
            cornerRadius = radius,
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(horizontalInsetPx, 0f),
            size = Size(usableWidth, size.height),
            cornerRadius = radius,
            alpha = 0.6f,
        )
        if (fraction > 0f && usableWidth > 0f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(horizontalInsetPx, 0f),
                size = Size(usableWidth * fraction, size.height),
                cornerRadius = radius,
            )
        }
    }
}

private fun Modifier.sliderGestureModifier(
    enabled: Boolean,
    horizontalInsetPx: Float,
    trackWidthPxProvider: () -> Float,
    onDragStart: (Float) -> Unit,
    onDragMove: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
): Modifier {
    if (!enabled) return this
    return pointerInput(horizontalInsetPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            onDragStart(computePointerFraction(down.position.x, horizontalInsetPx, trackWidthPxProvider()))

            var completedNormally = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null) break
                    if (!change.pressed) {
                        change.consume()
                        completedNormally = true
                        break
                    }
                    change.consume()
                    onDragMove(computePointerFraction(change.position.x, horizontalInsetPx, trackWidthPxProvider()))
                }
            } finally {
                if (completedNormally) onDragEnd() else onDragCancel()
            }
        }
    }
}

private fun computePointerFraction(
    xPx: Float,
    horizontalInsetPx: Float,
    trackWidthPx: Float,
): Float {
    val usableWidth = (trackWidthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
    return ((xPx - horizontalInsetPx) / usableWidth).coerceIn(0f, 1f)
}

@Composable
fun LiquidSlider(
    label: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    activeColor: Color = IrisLiquidTheme.colors.accent,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = colors.fg, fontSize = 15.sp)
            Text(valueLabel, color = colors.muted, fontSize = 13.sp)
        }
        LiquidSlider(value, onValueChange, Modifier, valueRange, steps, enabled, activeColor, onValueChangeFinished)
    }
}

private fun Modifier.sliderRangeSemantics(range: ClosedFloatingPointRange<Float>, value: Float, steps: Int) =
    semantics {
        if (range.start <= range.endInclusive) {
            progressBarRangeInfo = ProgressBarRangeInfo(value, range, steps.coerceAtLeast(0))
        }
    }
