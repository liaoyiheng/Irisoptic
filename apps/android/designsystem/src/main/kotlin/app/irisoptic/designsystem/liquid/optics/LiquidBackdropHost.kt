package app.irisoptic.designsystem.liquid.optics

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.ulp

internal const val DefaultBackdropDownsampleScale = 0.33f

internal fun normalizeBackdropScale(scale: Float): Float =
    if (scale.isFinite()) scale.coerceIn(0.125f, 1f) else DefaultBackdropDownsampleScale

internal fun computeDownsampledBackdropSize(
    size: IntSize,
    downsampleScale: Float = DefaultBackdropDownsampleScale,
): IntSize {
    val scale = normalizeBackdropScale(downsampleScale)
    // Ignore one ULP of float noise (2400 * 0.33f = 792.00006f), then round outwards.
    fun pixels(value: Float) = ceil(value - value.ulp).toInt().coerceAtLeast(1)
    return IntSize(pixels(size.width * scale), pixels(size.height * scale))
}

internal fun scaleBlurRadiusForDownsample(
    blurRadiusPx: Float,
    downsampleScale: Float = DefaultBackdropDownsampleScale,
): Float = blurRadiusPx.coerceAtLeast(0f) * normalizeBackdropScale(downsampleScale)

internal fun shouldRecordLiquidBackdrop(
    enabled: Boolean,
    activeSamplerCount: Int,
    capability: LiquidRenderCapability,
): Boolean = enabled && activeSamplerCount > 0 && capability != LiquidRenderCapability.SolidFallback

internal class LiquidSamplerRegistry {
    var activeSamplerCount by mutableIntStateOf(0)
        private set

    fun registerSampler() {
        activeSamplerCount++
    }

    fun unregisterSampler() {
        if (activeSamplerCount > 0) activeSamplerCount--
    }
}

internal fun backdropInvalidateIntervalNanos(isScrollingFast: Boolean): Long =
    if (isScrollingFast) 24_000_000L else DefaultBackdropInvalidateMinIntervalNanos

internal const val DefaultBackdropInvalidateMinIntervalNanos: Long = 8_000_000L

/**
 * Pure throttle predicate preventing redundant backdrop invalidations within [minIntervalNanos].
 */
fun shouldThrottleBackdropInvalidation(
    lastNanos: Long,
    nowNanos: Long,
    minIntervalNanos: Long = DefaultBackdropInvalidateMinIntervalNanos,
): Boolean {
    if (lastNanos == Long.MIN_VALUE || minIntervalNanos <= 0L) return false
    return (nowNanos - lastNanos) < minIntervalNanos
}

/**
 * Holds a display-list [GraphicsLayer] capturing content behind floating Liquid Glass overlays.
 * Glass surfaces read [drawVersion] strictly inside `drawBehind` so scroll/content refreshes
 * trigger draw-only invalidation with zero recomposition overhead.
 */
@Stable
class LiquidBackdropState(
    val layer: GraphicsLayer,
) {
    private val samplers = LiquidSamplerRegistry()
    val activeSamplerCount: Int get() = samplers.activeSamplerCount
    internal fun registerSampler() = samplers.registerSampler()
    internal fun unregisterSampler() = samplers.unregisterSampler()

    var recordingEnabled by mutableStateOf(false)
        internal set

    var hostOriginInWindow: Offset by mutableStateOf(Offset.Zero)
        internal set

    var hostSize: IntSize by mutableStateOf(IntSize.Zero)
        internal set

    var drawVersion: Long by mutableLongStateOf(0L)
        private set

    private var lastScrollInvalidateNanos: Long = Long.MIN_VALUE
    private var lastScrollNanos = Long.MIN_VALUE

    internal fun onScroll(nowNanos: Long, fast: Boolean) {
        val continuous = shouldThrottleBackdropInvalidation(lastScrollNanos, nowNanos, 20_000_000L)
        lastScrollNanos = nowNanos
        invalidateBackdropThrottled(nowNanos, backdropInvalidateIntervalNanos(fast || continuous))
    }

    internal fun notifyScrollSettled() {
        lastScrollNanos = Long.MIN_VALUE
        lastScrollInvalidateNanos = Long.MIN_VALUE
        if (recordingEnabled && activeSamplerCount > 0) invalidateBackdrop()
    }

    fun invalidateBackdrop() {
        drawVersion += 1L
    }

    internal fun invalidateBackdropThrottled(
        nowNanos: Long = System.nanoTime(),
        minIntervalNanos: Long = DefaultBackdropInvalidateMinIntervalNanos,
    ) {
        if (shouldThrottleBackdropInvalidation(lastScrollInvalidateNanos, nowNanos, minIntervalNanos)) {
            return
        }
        lastScrollInvalidateNanos = nowNanos
        invalidateBackdrop()
    }
}

val LocalLiquidBackdropState = staticCompositionLocalOf<LiquidBackdropState?> { null }

@Composable
fun rememberLiquidBackdropState(): LiquidBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidBackdropState(layer) }
}

private class BackdropScrollConnection(
    private val state: LiquidBackdropState,
    private val controller: LiquidBackdropController?,
    private val scope: CoroutineScope,
) : NestedScrollConnection {
    private var tail: Job? = null
    private var lastEvent = 0L

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (consumed == Offset.Zero || !state.recordingEnabled || state.activeSamplerCount == 0) {
            return Offset.Zero
        }
        lastEvent = System.nanoTime()
        state.onScroll(lastEvent, controller?.isFastScrolling == true)
        if (tail == null) tail = scope.launch { awaitQuietPeriod() }
        return Offset.Zero
    }

    // A drag can end without a fling. Keep one timer alive for the entire gesture.
    private suspend fun awaitQuietPeriod() {
        while (true) {
            val remaining = 48_000_000L - (System.nanoTime() - lastEvent)
            if (remaining <= 0L) break
            delay((remaining + 999_999L) / 1_000_000L)
        }
        tail = null
        state.notifyScrollSettled()
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (tail == null) return Velocity.Zero
        cancelTail()
        state.notifyScrollSettled()
        return Velocity.Zero
    }

    fun cancelTail() {
        tail?.cancel()
        tail = null
    }
}

// Preserve positional calls passing content as the fourth argument.
@Composable
fun LiquidBackdropSource(
    state: LiquidBackdropState,
    modifier: Modifier = Modifier,
    contentKey: Any? = null,
    content: @Composable () -> Unit,
) = LiquidBackdropSource(state, modifier, contentKey, enabled = true, content = content)

@Composable
fun LiquidBackdropSource(
    state: LiquidBackdropState,
    modifier: Modifier = Modifier,
    contentKey: Any? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val capability = rememberLiquidRenderCapability()
    val controller = LocalLiquidBackdropController.current
    val scope = rememberCoroutineScope()
    val connection = remember(state, controller, scope) {
        BackdropScrollConnection(state, controller, scope)
    }
    val canRecord = enabled && capability != LiquidRenderCapability.SolidFallback
    DisposableEffect(state, connection, canRecord) {
        state.recordingEnabled = canRecord
        onDispose {
            connection.cancelTail()
            state.recordingEnabled = false
        }
    }
    LaunchedEffect(state, contentKey, canRecord) {
        if (canRecord) state.invalidateBackdrop()
    }

    Box(
        modifier = modifier
            .nestedScroll(connection)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInWindow()
                if (state.hostOriginInWindow != pos || state.hostSize != coords.size) {
                    state.hostOriginInWindow = pos
                    state.hostSize = coords.size
                    state.invalidateBackdrop()
                }
            }
            .drawWithContent {
                if (!shouldRecordLiquidBackdrop(state.recordingEnabled, state.activeSamplerCount, capability)) {
                    drawContent()
                    return@drawWithContent
                }
                // Keep the page as a native-resolution display list (no effect or forced FBO).
                // Only the glass sampler rasterizes a scaled, local copy for its RenderEffect.
                state.layer.record { this@drawWithContent.drawContent() }
                drawLayer(state.layer)
            },
    ) {
        CompositionLocalProvider(LocalLiquidBackdropState provides null, content = content)
    }
}
