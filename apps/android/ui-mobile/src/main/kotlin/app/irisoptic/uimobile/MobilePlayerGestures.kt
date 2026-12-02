package app.irisoptic.uimobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sign

internal enum class PlayerEdge { Brightness, Volume }

private sealed interface DragStart {
    data class Edge(val overSlop: Float, val pointerId: PointerId) : DragStart
    data class Scrub(val overSlop: Float, val pointerId: PointerId) : DragStart
    data object Aborted : DragStart
}

private const val LONG_PRESS_SPEED_TIMEOUT_MS = 450L

@Composable
internal fun Modifier.mobilePlayerGestures(
    onTap: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: ((Long) -> Unit)?,
    onLevel: (PlayerEdge, Float) -> Unit,
    locked: Boolean = false,
    longPressSpeedEnabled: Boolean = false,
    onLongPressSpeedStart: () -> Unit = {},
    onLongPressSpeedEnd: () -> Unit = {},
    horizontalScrubEnabled: Boolean = false,
    onHorizontalScrubStart: () -> Unit = {},
    onHorizontalScrubDelta: (Float) -> Unit = {},
    onHorizontalScrubEnd: (cancelled: Boolean) -> Unit = {},
): Modifier {
    val context = LocalContext.current
    val controls = remember(context) { PlayerLevelControls(context) }
    DisposableEffect(controls) { onDispose(controls::restoreBrightness) }
    val tap = rememberUpdatedState(onTap)
    val togglePlay = rememberUpdatedState(onTogglePlayPause)
    val seek = rememberUpdatedState(onSeek)
    val level = rememberUpdatedState(onLevel)
    val isLocked = rememberUpdatedState(locked)
    val longPressEnabled = rememberUpdatedState(longPressSpeedEnabled)
    val longPressStart = rememberUpdatedState(onLongPressSpeedStart)
    val longPressEnd = rememberUpdatedState(onLongPressSpeedEnd)
    val scrubEnabled = rememberUpdatedState(horizontalScrubEnabled)
    val scrubStart = rememberUpdatedState(onHorizontalScrubStart)
    val scrubDelta = rememberUpdatedState(onHorizontalScrubDelta)
    val scrubEnd = rememberUpdatedState(onHorizontalScrubEnd)

    return this
        .semantics {
            onClick(label = "切换播放器界面显示") {
                tap.value()
                true
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { tap.value() },
                onDoubleTap = { offset ->
                    if (isLocked.value) return@detectTapGestures
                    val width = size.width.coerceAtLeast(1).toFloat()
                    val fraction = offset.x / width
                    val seekAction = seek.value
                    when {
                        fraction < 0.35f -> seekAction?.invoke(-10_000L)
                        fraction > 0.65f -> seekAction?.invoke(10_000L)
                        else -> togglePlay.value()
                    }
                },
            )
        }
        .pointerInput(controls) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (isLocked.value) return@awaitEachGesture

                val width = size.width.coerceAtLeast(1).toFloat()
                val systemEdgeMarginPx = 20.dp.toPx()
                val insideSafeHorizontal = down.position.x in systemEdgeMarginPx..(width - systemEdgeMarginPx)
                if (!insideSafeHorizontal) return@awaitEachGesture

                val edge = when {
                    down.position.x < width * .16f -> PlayerEdge.Brightness
                    down.position.x > width * .84f -> PlayerEdge.Volume
                    else -> null
                }

                var preDetectedDrag: DragStart? = null
                if (longPressEnabled.value) {
                    val startPos = down.position
                    val touchSlop = viewConfiguration.touchSlop
                    var liftedEarly = false
                    val timedOut = withTimeoutOrNull(LONG_PRESS_SPEED_TIMEOUT_MS) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed || change.isConsumed) {
                                liftedEarly = true
                                return@withTimeoutOrNull Unit
                            }
                            val dx = change.position.x - startPos.x
                            val dy = change.position.y - startPos.y
                            if (edge != null && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                change.consume()
                                preDetectedDrag = DragStart.Edge(dy - sign(dy) * touchSlop, change.id)
                                return@withTimeoutOrNull Unit
                            } else if (edge == null && scrubEnabled.value && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                                change.consume()
                                preDetectedDrag = DragStart.Scrub(dx - sign(dx) * touchSlop, change.id)
                                return@withTimeoutOrNull Unit
                            } else if (hypot(dx, dy) > touchSlop) {
                                preDetectedDrag = DragStart.Aborted
                                return@withTimeoutOrNull Unit
                            }
                        }
                    }
                    if (timedOut == null) {
                        longPressStart.value()
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                event.changes.forEach { it.consume() }
                                if (change == null || !change.pressed) break
                            }
                        } finally {
                            longPressEnd.value()
                        }
                        return@awaitEachGesture
                    }
                    if (liftedEarly || preDetectedDrag == DragStart.Aborted) return@awaitEachGesture
                }

                if (edge != null) {
                    val start = controls.read(edge) ?: return@awaitEachGesture
                    var delta = 0f
                    val dragId = when (val preset = preDetectedDrag) {
                        is DragStart.Edge -> {
                            delta = preset.overSlop
                            preset.pointerId
                        }
                        is DragStart.Scrub, DragStart.Aborted -> return@awaitEachGesture
                        null -> {
                            val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                delta = overSlop
                                change.consume()
                            } ?: return@awaitEachGesture
                            drag.id
                        }
                    }
                    fun adjust() = level.value(edge, controls.set(edge, start - delta / density * .0045f))
                    adjust()
                    verticalDrag(dragId) { change ->
                        delta += change.positionChange().y
                        change.consume()
                        adjust()
                    }
                } else if (scrubEnabled.value) {
                    var totalDx = 0f
                    val dragId = when (val preset = preDetectedDrag) {
                        is DragStart.Scrub -> {
                            totalDx = preset.overSlop
                            preset.pointerId
                        }
                        is DragStart.Edge, DragStart.Aborted -> return@awaitEachGesture
                        null -> {
                            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                totalDx = overSlop
                                change.consume()
                            } ?: return@awaitEachGesture
                            drag.id
                        }
                    }
                    scrubStart.value()
                    scrubDelta.value(totalDx / width)
                    val completed = horizontalDrag(dragId) { change ->
                        totalDx += change.positionChange().x
                        change.consume()
                        scrubDelta.value(totalDx / width)
                    }
                    scrubEnd.value(!completed)
                }
            }
        }
}

private class PlayerLevelControls(private val context: Context) {
    private val window = context.findActivity()?.window
    private val initialBrightness = window?.attributes?.screenBrightness
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val maxVolume = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1

    fun read(edge: PlayerEdge): Float? = when (edge) {
        PlayerEdge.Brightness -> window?.attributes?.screenBrightness?.let { current ->
            if (current >= 0f) {
                current.coerceIn(.05f, 1f)
            } else {
                val mode = Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                )
                if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                    val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                    if (raw in 0..255) (raw / 255f).coerceIn(.05f, 1f) else 0.5f
                } else {
                    0.5f
                }
            }
        }
        PlayerEdge.Volume -> audio?.takeUnless { it.isVolumeFixed }
            ?.getStreamVolume(AudioManager.STREAM_MUSIC)?.div(maxVolume.toFloat())
    }

    fun set(edge: PlayerEdge, value: Float): Float = when (edge) {
        PlayerEdge.Brightness -> value.coerceIn(.05f, 1f).also(::setBrightness)
        PlayerEdge.Volume -> {
            val step = (value.coerceIn(0f, 1f) * maxVolume).roundToInt()
            if (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) != step) {
                try {
                    audio?.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                } catch (restricted: SecurityException) {
                    android.util.Log.d("MobilePlayerGestures", "Media volume adjustment is restricted", restricted)
                }
            }
            read(edge) ?: 0f
        }
    }

    fun restoreBrightness() {
        initialBrightness?.let(::setBrightness)
    }

    private fun setBrightness(value: Float) {
        val target = window ?: return
        target.attributes = target.attributes.apply { screenBrightness = value }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
