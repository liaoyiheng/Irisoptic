package app.irisoptic.uimobile.local

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.uimobile.player.shouldEmitThrottledGestureUpdate

internal class VolumeSliderWriter(private val playback: PlaybackPresenter) {
    private var lastNanos: Long? = null
    private var requestId = 0L
    var pending by mutableStateOf<Float?>(null)
        private set

    fun move(value: Float) {
        val current = playback.stableState.value.engine.requestId
        if (pending == null) requestId = current
        if (requestId != current) return
        pending = value
        emit(value, forceCommit = false)
    }

    fun finish() {
        val value = pending ?: return
        pending = null
        if (requestId == playback.stableState.value.engine.requestId) emit(value, forceCommit = true)
    }

    private fun emit(value: Float, forceCommit: Boolean) {
        val now = System.nanoTime()
        if (!shouldEmitThrottledGestureUpdate(lastNanos, now, forceCommit)) return
        lastNanos = now
        playback.setVolume(value)
    }
}

// LiquidSlider only reports successful finishes. Observe without consuming input and
// flush on cancellation too. A normal finish has already cleared the pending value.
internal fun Modifier.finishVolumeDrag(writer: VolumeSliderWriter) = pointerInput(writer) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        try {
            do {
                val changes = awaitPointerEvent(PointerEventPass.Final).changes
            } while (changes.any { it.id == down.id && it.pressed })
        } finally {
            writer.finish()
        }
    }
}
