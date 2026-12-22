package app.irisoptic.designsystem.liquid.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PARALLAX_SHIFT_FRACTION = 0.24f
private const val BACKDROP_DIM_MAX_ALPHA = 0.14f // equivalent to brightness(0.86)
private const val COMPLETE_PROGRESS_THRESHOLD = 0.30f
private const val COMPLETE_VELOCITY_DP_PER_SEC = 550f

/**
 * Interactive left-edge swipe-back container with background parallax (`translateX(-24%)` + dim `0.86`).
 *
 * Supports two input sources without pulling `activity-compose` into `:designsystem`:
 * 1. Built-in left-edge (`edgeWidth = 28.dp`) horizontal drag gesture with anti-vertical-scroll guard.
 * 2. Optional [externalProgress] (`0f..1f`) fed by `:ui-mobile`'s `PredictiveBackHandler`.
 */
@Composable
fun EdgeSwipeBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    edgeWidth: Dp = 28.dp,
    externalProgress: Float? = null,
    backgroundContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = EdgeSwipeBackContainerWithProgress(
    enabled = enabled,
    onBack = onBack,
    modifier = modifier,
    edgeWidth = edgeWidth,
    externalProgress = { externalProgress },
    backgroundContent = backgroundContent,
    content = content,
)

/**
 * Supply predictive progress by reading its state inside [externalProgress].
 * The provider is also consulted when deciding whether to mount the background.
 */
@Composable
fun EdgeSwipeBackContainerWithProgress(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    edgeWidth: Dp = 28.dp,
    externalProgress: () -> Float? = { null },
    backgroundContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val reducedMotion = IrisLiquidTheme.config.reducedMotion

    val edgeWidthPx = with(density) { edgeWidth.toPx() }
    val touchSlopPx = with(density) { 8.dp.toPx() }
    val velocityThresholdPx = with(density) { COMPLETE_VELOCITY_DP_PER_SEC.dp.toPx() }

    var containerWidthPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val latestOnBack by rememberUpdatedState(onBack)
    val latestExternalProgress by rememberUpdatedState(externalProgress)
    val activeProgress = remember { { (latestExternalProgress() ?: dragProgress).coerceIn(0f, 1f) } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .edgeSwipeBackGesture(
                enabled = enabled,
                edgeWidthPx = edgeWidthPx,
                touchSlopPx = touchSlopPx,
                velocityThresholdPx = velocityThresholdPx,
                containerWidthPx = { containerWidthPx },
                onProgressChange = { dragProgress = it },
                onDraggingChange = { isDragging = it },
                onBack = { latestOnBack() },
            ),
    ) {
        if (backgroundContent != null) {
            EdgeSwipeBackdrop({ containerWidthPx }, activeProgress, backgroundContent)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = if (reducedMotion && !isDragging) 0f else containerWidthPx * activeProgress()
                },
        ) {
            content()
        }
    }
}

@Composable
private fun EdgeSwipeBackdrop(
    containerWidthPx: () -> Float,
    activeProgress: () -> Float,
    content: @Composable () -> Unit,
) {
    val isVisible by remember(activeProgress) {
        derivedStateOf(structuralEqualityPolicy()) { activeProgress() > 0.001f }
    }
    if (!isVisible) return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = -containerWidthPx() * PARALLAX_SHIFT_FRACTION * (1f - activeProgress())
            }
            .drawWithContent {
                drawContent()
                val scrimAlpha = BACKDROP_DIM_MAX_ALPHA * (1f - activeProgress())
                if (scrimAlpha > 0.001f) drawRect(Color.Black.copy(alpha = scrimAlpha))
            },
    ) {
        content()
    }
}

private fun Modifier.edgeSwipeBackGesture(
    enabled: Boolean,
    edgeWidthPx: Float,
    touchSlopPx: Float,
    velocityThresholdPx: Float,
    containerWidthPx: () -> Float,
    onProgressChange: (Float) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    onBack: () -> Unit,
): Modifier = pointerInput(enabled, edgeWidthPx, touchSlopPx, velocityThresholdPx) {
    if (!enabled) return@pointerInput
    coroutineScope {
        var settleJob: Job? = null
        try {
            awaitEachGesture {
                val release = trackEdgeDrag(
                    edgeWidthPx, touchSlopPx, velocityThresholdPx, containerWidthPx,
                    onStart = {
                        settleJob?.cancel()
                        onDraggingChange(true)
                    },
                    onProgressChange = onProgressChange,
                ) ?: return@awaitEachGesture
                onDraggingChange(false)
                if (!release.shouldComplete) {
                    settleJob = springBack(release.progress, onProgressChange)
                    return@awaitEachGesture
                }
                onProgressChange(0f)
                onBack()
            }
        } finally {
            settleJob?.cancel()
            onDraggingChange(false)
            onProgressChange(0f)
        }
    }
}

private fun CoroutineScope.springBack(progress: Float, onProgressChange: (Float) -> Unit): Job = launch {
    Animatable(progress).animateTo(
        targetValue = 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
    ) { onProgressChange(value) }
}

private data class EdgeDragRelease(val progress: Float, val shouldComplete: Boolean)

private suspend fun AwaitPointerEventScope.trackEdgeDrag(
    edgeWidthPx: Float,
    touchSlopPx: Float,
    velocityThresholdPx: Float,
    containerWidthPx: () -> Float,
    onStart: () -> Unit,
    onProgressChange: (Float) -> Unit,
): EdgeDragRelease? {
    val down = awaitFirstDown(requireUnconsumed = false)
    val widthPx = containerWidthPx()
    if (down.position.x > edgeWidthPx || widthPx <= 0f) return null

    val tracker = VelocityTracker()
    tracker.addPosition(down.uptimeMillis, down.position)
    var totalDx = 0f
    var totalDy = 0f
    var lockedHorizontal = false

    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) break

        val delta = change.positionChange()
        totalDx += delta.x
        totalDy += delta.y
        tracker.addPosition(change.uptimeMillis, change.position)

        if (!lockedHorizontal) {
            if (abs(totalDy) > touchSlopPx && abs(totalDy) > abs(totalDx)) return null
            if (totalDx <= touchSlopPx || totalDx <= abs(totalDy) * 1.2f) continue
            lockedHorizontal = true
            onStart()
        }
        change.consume()
        onProgressChange((totalDx / widthPx).coerceIn(0f, 1f))
    }

    if (!lockedHorizontal) return null
    val currentProgress = (totalDx / widthPx).coerceIn(0f, 1f)
    val shouldComplete = currentProgress >= COMPLETE_PROGRESS_THRESHOLD ||
        tracker.calculateVelocity().x >= velocityThresholdPx
    return EdgeDragRelease(currentProgress, shouldComplete)
}
