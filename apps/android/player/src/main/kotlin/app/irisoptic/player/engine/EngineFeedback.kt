package app.irisoptic.player.engine

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transform

internal class EngineFeedback(private val kind: PlayerEngineKind) {
    private val state = MutableStateFlow(PlayerSnapshot(engineKind = kind))
    private data class Update(val generation: Long, val event: PlayerEngineEvent)

    private val stream = MutableSharedFlow<Update>(extraBufferCapacity = 128)
    private var generation = 0L
    val snapshot = state.asStateFlow()
    val events = stream.transform { if (it.generation == generation) emit(it.event) }

    private fun emit(event: PlayerEngineEvent) {
        stream.tryEmit(Update(generation, event))
    }

    fun start(spec: PlaybackMediaSpec) {
        generation++
        state.value = PlayerSnapshot(
            requestId = spec.requestId,
            engineKind = kind,
            positionMs = spec.startPositionMs.coerceAtLeast(0),
        ).withSurface(surfaceReason(requireProtected = spec.requireProtectedSurface))
        phase(PlaybackPhase.CONNECTING)
    }

    fun reset() {
        generation++
        state.value = PlayerSnapshot(engineKind = kind)
    }

    fun surface(reason: String?) {
        val previous = state.value
        val updated = previous.withSurface(reason)
        if (updated == previous) return
        state.value = updated
        emit(PlayerEngineEvent.SurfaceChanged(updated.requestId, updated.surfaceProtectionReason))
    }

    fun seek() {
        generation++
        state.value = state.value.copy(hasConfirmedFirstFrame = false, stats = PlayerStats(isLocalFile = state.value.stats.isLocalFile))
        // A seek discards queued events, but does not change the current output requirement.
        emit(PlayerEngineEvent.SurfaceChanged(state.value.requestId, state.value.surfaceProtectionReason))
        phase(PlaybackPhase.BUFFERING)
    }

    fun phase(phase: PlaybackPhase) {
        if (state.value.phase == phase) return
        state.value = state.value.copy(phase = phase, isPlaying = phase == PlaybackPhase.PLAYING)
        emit(PlayerEngineEvent.StateChanged(state.value.requestId, phase))
    }

    fun firstFrame() {
        if (state.value.hasConfirmedFirstFrame) return
        state.value = state.value.copy(hasConfirmedFirstFrame = true)
        emit(PlayerEngineEvent.FirstFrameRendered(state.value.requestId))
    }

    fun progress(positionMs: Long, durationMs: Long, seekWindow: SeekWindow?) {
        val previous = state.value
        if (previous.positionMs == positionMs && previous.durationMs == durationMs && previous.seekWindow == seekWindow) return
        state.value = previous.copy(positionMs = positionMs, durationMs = durationMs, seekWindow = seekWindow)
        emit(PlayerEngineEvent.ProgressUpdated(previous.requestId, positionMs, durationMs, seekWindow))
    }

    fun stats(stats: PlayerStats) {
        if (state.value.stats == stats) return
        state.value = state.value.copy(stats = stats)
        emit(PlayerEngineEvent.StatsUpdated(state.value.requestId, stats))
    }

    fun tracks(video: List<TrackOption>, audio: List<TrackOption>, subtitle: List<TrackOption>) {
        val previous = state.value
        if (previous.videoTracks == video && previous.audioTracks == audio && previous.subtitleTracks == subtitle) return
        state.value = previous.copy(videoTracks = video, audioTracks = audio, subtitleTracks = subtitle)
        emit(PlayerEngineEvent.TracksUpdated(previous.requestId, video, audio, subtitle))
    }

    fun speed(speed: Float) {
        state.value = state.value.copy(playbackSpeed = speed)
    }

    fun ended() {
        state.value = state.value.copy(phase = PlaybackPhase.ENDED, isPlaying = false)
        emit(PlayerEngineEvent.Ended(state.value.requestId))
    }

    fun failed(errorCode: String, message: String) {
        state.value = state.value.copy(
            phase = PlaybackPhase.FAILED, isPlaying = false, errorCode = errorCode,
            errorMessage = message, diagnosticDetail = message,
        )
        emit(PlayerEngineEvent.Failed(state.value.requestId, errorCode, message))
    }
}
