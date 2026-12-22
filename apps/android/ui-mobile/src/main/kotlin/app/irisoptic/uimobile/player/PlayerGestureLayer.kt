package app.irisoptic.uimobile.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.SeekWindow
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DoubleTapWindowMs = 260L
private const val LongPressSpeedDelayMs = 460L
private const val SeekStepMs = 10_000L
private const val AxisDominanceRatio = 1.25f


private enum class DragAxis { BRIGHTNESS, VOLUME, SEEK }

internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.findHostActivity()
    else -> null
}

@Composable
internal fun PlayerGestureLayer(
    playback: PlaybackPresenter,
    locked: Boolean,
    sessionRate: Float,
    onToggleHud: () -> Unit,
    onLockedTap: () -> Unit,
    onInteraction: () -> Unit,
    onFeedback: (PlayerGestureFeedback?) -> Unit,
    onTouchingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activity = LocalContext.current.findHostActivity()
    val callbacks by rememberUpdatedState(
        GestureCallbacks(sessionRate, onToggleHud, onLockedTap, onInteraction, onFeedback, onTouchingChange),
    )
    Box(
        modifier = modifier.fillMaxSize().pointerInput(playback, locked, activity) {
            coroutineScope {
                val taps = TapTracker(this, 52.dp.toPx())
                val dragThresholdPx = 8.dp.toPx()
                awaitEachGesture {
                    dispatchGesture(locked, playback, activity, dragThresholdPx, taps) { callbacks }
                }
            }
        },
    )
}

private suspend fun AwaitPointerEventScope.dispatchGesture(
    locked: Boolean,
    playback: PlaybackPresenter,
    activity: Activity?,
    threshold: Float,
    taps: TapTracker,
    callbacks: () -> GestureCallbacks,
) {
    val down = awaitFirstDown(requireUnconsumed = true)
    if (locked) {
        if (waitForUpOrCancellation() != null) callbacks().lockedTap()
        return
    }
    callbacks().touching(true)
    try {
        handleGesture(down, playback, activity, threshold, taps, callbacks)
    } finally {
        callbacks().touching(false)
    }
}

private class GestureCallbacks(
    val rate: Float,
    val toggleHud: () -> Unit,
    val lockedTap: () -> Unit,
    val interaction: () -> Unit,
    val feedback: (PlayerGestureFeedback?) -> Unit,
    val touching: (Boolean) -> Unit,
)

private class TapTracker(private val scope: CoroutineScope, private val slop: Float) {
    private var time = 0L
    private var position = Offset.Unspecified
    private var job: Job? = null

    fun reset() {
        job?.cancel()
        position = Offset.Unspecified
    }

    fun doubleTap(down: PointerInputChange, onSingle: () -> Unit): Boolean {
        if (position != Offset.Unspecified && down.uptimeMillis - time <= DoubleTapWindowMs &&
            (down.position - position).getDistance() < slop
        ) {
            reset()
            return true
        }
        time = down.uptimeMillis
        position = down.position
        job = scope.launch {
            delay(DoubleTapWindowMs)
            onSingle()
        }
        return false
    }
}

private suspend fun AwaitPointerEventScope.handleGesture(
    down: PointerInputChange,
    playback: PlaybackPresenter,
    activity: Activity?,
    threshold: Float,
    taps: TapTracker,
    callbacks: () -> GestureCallbacks,
) {
    val state = playback.state.value
    val motion = withTimeoutOrNull(LongPressSpeedDelayMs) { awaitUntilMoveOrUp(down, threshold) }
    if (state.engine.requestId != playback.state.value.engine.requestId || motion?.isConsumed == true) return
    val actions = callbacks()
    when {
        motion == null -> {
            if (!state.engine.isPlaying) return
            taps.reset()
            handleLongPressSpeed(playback, state.engine.requestId, actions.rate, actions.feedback)
        }
        motion.pressed -> {
            taps.reset()
            handleDragGesture(down, motion, playback, state, activity, actions.feedback)
        }
        else -> {
            val double = taps.doubleTap(down) {
                callbacks().toggleHud()
                callbacks().interaction()
            }
            if (!double) return
            applyDoubleTapZone(playback, down.position.x / size.width.coerceAtLeast(1), actions.feedback)
        }
    }
    callbacks().interaction()
}

private suspend fun AwaitPointerEventScope.awaitUntilMoveOrUp(
    down: PointerInputChange,
    dragThresholdPx: Float,
): PointerInputChange {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return down
        val delta = change.position - down.position
        val movedPastSlop = abs(delta.x) > dragThresholdPx || abs(delta.y) > dragThresholdPx
        if (!change.pressed || change.isConsumed || movedPastSlop) {
            return change
        }
    }
}

private suspend fun AwaitPointerEventScope.handleLongPressSpeed(
    playback: PlaybackPresenter,
    requestId: Long,
    restoreRate: Float,
    onFeedback: (PlayerGestureFeedback?) -> Unit,
) {
    playback.setSpeed(2.0f)
    onFeedback(
        PlayerGestureFeedback(
            kind = GestureFeedbackKind.SPEED_HOLD,
            title = "2.0× 倍速播放中",
            persistent = true,
        ),
    )
    try {
        waitForUpOrCancellation()
    } finally {
        if (playback.state.value.engine.requestId == requestId) {
            playback.setSpeed(restoreRate)
        }
        onFeedback(null)
    }
}

private suspend fun AwaitPointerEventScope.handleDragGesture(
    down: PointerInputChange,
    firstMove: PointerInputChange,
    playback: PlaybackPresenter,
    startState: PlaybackState,
    activity: Activity?,
    onFeedback: (PlayerGestureFeedback?) -> Unit,
) {
    val initial = firstMove.position - down.position
    val absX = abs(initial.x)
    val absY = abs(initial.y)
    val axis = when {
        absX > absY * AxisDominanceRatio -> DragAxis.SEEK
        absY > absX * AxisDominanceRatio -> {
            val isLeftHalf = down.position.x < size.width / 2f
            if (isLeftHalf) DragAxis.BRIGHTNESS else DragAxis.VOLUME
        }
        else -> return
    }
    val seekWindow = resolveGestureSeekWindow(startState)
    if (axis == DragAxis.SEEK && seekWindow == null) return

    val level = if (axis == DragAxis.SEEK) null else GestureLevel(axis, activity, playback, startState)
    var pendingSeekMs: Long? = null
    var current = firstMove
    try {
        while (current.pressed && !current.isConsumed) {
            if (playback.state.value.engine.requestId != startState.engine.requestId) return
            val delta = current.position - down.position
            if (level != null) {
                onFeedback(level.move(delta.y / size.height.coerceAtLeast(1)))
            } else if (seekWindow != null) {
                val fraction = delta.x / size.width.coerceAtLeast(1)
                pendingSeekMs = previewSeek(startState.engine.positionMs, fraction, seekWindow, onFeedback)
            }
            current.consume()
            current = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        }
        if (!current.isConsumed && !current.pressed && playback.state.value.engine.requestId == startState.engine.requestId) {
            pendingSeekMs?.let(playback::seek)
        }
    } finally {
        onFeedback(null)
        if (playback.state.value.engine.requestId == startState.engine.requestId) level?.commit()
    }
}

private fun previewSeek(
    startMs: Long,
    fraction: Float,
    window: SeekWindow,
    onFeedback: (PlayerGestureFeedback?) -> Unit,
): Long {
    val duration = (window.endMs - window.startMs).coerceAtLeast(1L)
    val span = (duration / 3L).coerceIn(30_000L, 180_000L)
    val target = (startMs + (fraction * span).toLong()).coerceIn(window.startMs, window.endMs)
    val diffSec = (target - startMs) / 1000L
    onFeedback(
        PlayerGestureFeedback(
            kind = GestureFeedbackKind.SEEK_DRAG,
            title = "${formatPlayerTime(target)} / ${formatPlayerTime(window.endMs)}",
            subtitle = if (diffSec >= 0L) "+${diffSec}s" else "${diffSec}s",
            progress = ((target - window.startMs).toFloat() / duration).coerceIn(0f, 1f),
            persistent = true,
        ),
    )
    return target
}

private class GestureLevel(
    axis: DragAxis,
    activity: Activity?,
    private val playback: PlaybackPresenter,
    state: PlaybackState,
) {
    private val brightness = axis == DragAxis.BRIGHTNESS
    private val window = activity?.window
    private val start = if (brightness) {
        window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: state.brightness.takeIf { it >= 0f } ?: 0.5f
    } else if (state.muted) 0f else state.volume
    private var value = start
    private var lastNanos: Long? = null

    fun move(delta: Float): PlayerGestureFeedback {
        value = (start - delta).coerceIn(if (brightness) 0.02f else 0f, 1f)
        emit(forceCommit = false)
        val label = if (brightness) "亮度" else "音量"
        return PlayerGestureFeedback(
            kind = if (brightness) GestureFeedbackKind.BRIGHTNESS else GestureFeedbackKind.VOLUME,
            title = "$label ${(value * 100).toInt()}%",
            progress = value,
            persistent = true,
        )
    }

    fun commit() = emit(forceCommit = true)

    private fun emit(forceCommit: Boolean) {
        val now = System.nanoTime()
        if (!shouldEmitThrottledGestureUpdate(lastNanos, now, forceCommit)) return
        lastNanos = now
        if (brightness) {
            window?.let { it.attributes = it.attributes.apply { screenBrightness = value } }
            playback.setBrightness(value)
        } else {
            playback.setVolume(value)
        }
    }
}

private fun resolveGestureSeekWindow(state: PlaybackState): SeekWindow? =
    state.engine.seekWindow?.takeIf { it.isValid }
        ?: state.engine.durationMs.takeIf { it > 0L }?.let { SeekWindow(0L, it) }

private fun applyDoubleTapZone(
    playback: PlaybackPresenter,
    xFraction: Float,
    onFeedback: (PlayerGestureFeedback?) -> Unit,
) {
    val state = playback.state.value
    val zone = when {
        xFraction < 1f / 3f -> GestureZone.LEFT
        xFraction > 2f / 3f -> GestureZone.RIGHT
        else -> GestureZone.CENTER
    }
    if (zone == GestureZone.CENTER) {
        if (state.engine.isPlaying) {
            playback.pause()
            onFeedback(PlayerGestureFeedback(GestureFeedbackKind.PLAY_PAUSE, "已暂停", zone = zone))
        } else {
            playback.play()
            onFeedback(PlayerGestureFeedback(GestureFeedbackKind.PLAY_PAUSE, "继续播放", zone = zone))
        }
        return
    }
    val window = resolveGestureSeekWindow(state) ?: return
    val forward = zone == GestureZone.RIGHT
    val target = (state.engine.positionMs + if (forward) SeekStepMs else -SeekStepMs).coerceIn(window.startMs, window.endMs)
    playback.seek(target)
    onFeedback(
        PlayerGestureFeedback(
            kind = GestureFeedbackKind.SEEK_TAP,
            title = if (forward) "+10 秒" else "-10 秒",
            zone = zone,
        ),
    )
}
