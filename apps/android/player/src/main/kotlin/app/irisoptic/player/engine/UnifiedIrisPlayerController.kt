package app.irisoptic.player.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Owns both engines. Invoke commands on the same thread that runs [scope]. */
class UnifiedIrisPlayerController(
    private val exo: IrisPlayerEngine,
    private val mpv: IrisPlayerEngine,
    private val scope: CoroutineScope,
    initialKind: PlayerEngineKind = PlayerEngineKind.EXO,
) : IrisPlayerEngine {
    private val state = MutableStateFlow(PlayerSnapshot(engineKind = initialKind))
    override val snapshot = state.asStateFlow()
    private val feedback = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 64)
    override val events = feedback.asSharedFlow()
    internal val activeEngine: IrisPlayerEngine get() = if (state.value.engineKind == PlayerEngineKind.EXO) exo else mpv

    private var current: PlaybackMediaSpec? = null
    private var subscription: Job? = null
    private var confirmedPositionMs: Long? = null
    private var pendingResume: Resume? = null
    private var wantsPlayback = true
    private var volume = 1f
    private var released = false
    internal var outputGeneration = 0L
        private set

    private data class Resume(val positionMs: Long?, var play: Boolean, var waitingForReady: Boolean = true)

    override fun load(spec: PlaybackMediaSpec) {
        if (released) return
        replace(spec, state.value.engineKind, resume = null)
    }

    fun switchEngine(kind: PlayerEngineKind) {
        if (released || kind == state.value.engineKind) return
        val spec = current
        if (spec == null) {
            state.value = state.value.copy(engineKind = kind)
            activeEngine.setAspectMode(state.value.aspectMode)
            return
        }
        val resume = Resume(confirmedPositionMs ?: pendingResume?.positionMs, wantsPlayback)
        replace(spec.copy(startPositionMs = 0), kind, resume)
    }

    private fun replace(spec: PlaybackMediaSpec, kind: PlayerEngineKind, resume: Resume?) {
        outputGeneration++
        subscription?.cancel()
        activeEngine.stop()
        if (kind != state.value.engineKind) {
            if (kind == PlayerEngineKind.EXO) exo.stop() else mpv.stop()
        }
        current = spec
        confirmedPositionMs = resume?.positionMs
        pendingResume = resume
        wantsPlayback = resume?.play ?: true
        state.value = PlayerSnapshot(
            requestId = spec.requestId,
            engineKind = kind,
            phase = PlaybackPhase.CONNECTING,
            positionMs = spec.startPositionMs.coerceAtLeast(0),
            playbackSpeed = state.value.playbackSpeed,
            aspectMode = state.value.aspectMode,
        )
        val engine = activeEngine
        subscription = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.events.collect { event ->
                if (current !== spec || event.requestId != spec.requestId) return@collect
                if (apply(event)) feedback.emit(event)
            }
        }
        engine.setVolume(volume)
        engine.setSpeed(state.value.playbackSpeed)
        engine.setAspectMode(state.value.aspectMode)
        engine.load(spec)
        if (resume == null) engine.play()
    }

    private fun apply(event: PlayerEngineEvent): Boolean {
        val previous = state.value
        if (previous.phase == PlaybackPhase.FAILED || previous.phase == PlaybackPhase.ENDED) return false
        state.value = when (event) {
            is PlayerEngineEvent.FirstFrameRendered -> {
                if (previous.hasConfirmedFirstFrame || pendingResume?.waitingForReady == true) return false
                confirmedPositionMs = previous.positionMs
                previous.copy(hasConfirmedFirstFrame = true)
            }
            is PlayerEngineEvent.StateChanged -> previous.copy(
                phase = event.phase,
                isPlaying = event.phase == PlaybackPhase.PLAYING,
            )
            is PlayerEngineEvent.ProgressUpdated -> {
                if (previous.hasConfirmedFirstFrame) confirmedPositionMs = event.positionMs
                previous.copy(positionMs = event.positionMs, durationMs = event.durationMs, seekWindow = event.seekWindow)
            }
            is PlayerEngineEvent.StatsUpdated -> previous.copy(stats = event.stats)
            is PlayerEngineEvent.TracksUpdated -> previous.copy(
                videoTracks = event.video,
                audioTracks = event.audio,
                subtitleTracks = event.subtitle,
            )
            is PlayerEngineEvent.Ended -> previous.copy(phase = PlaybackPhase.ENDED, isPlaying = false)
            is PlayerEngineEvent.Failed -> previous.copy(
                phase = PlaybackPhase.FAILED,
                isPlaying = false,
                errorCode = event.errorCode,
                errorMessage = event.message,
            )
        }
        val window = state.value.seekWindow?.takeIf { it.isValid }
        val ready = event is PlayerEngineEvent.StateChanged &&
            event.phase in setOf(PlaybackPhase.WAITING_FIRST_FRAME, PlaybackPhase.PAUSED, PlaybackPhase.PLAYING)
        if (window != null || ready) resumeWhenReady(window, ready)
        return true
    }

    private fun resumeWhenReady(window: SeekWindow?, ready: Boolean) {
        val resume = pendingResume ?: return
        val position = resume.positionMs
        if (window != null && position != null) {
            pendingResume = null
            seekTo(window.clamp(position))
        } else {
            if (!ready || !resume.waitingForReady) return
            resume.waitingForReady = false
            // A dynamic timeline can acquire a seek window after its first READY transition.
            if (position == null) pendingResume = null
        }
        if (resume.play) activeEngine.play() else activeEngine.pause()
    }

    override fun play() {
        if (released || current == null) return
        wantsPlayback = true
        pendingResume?.play = true
        activeEngine.play()
    }

    override fun pause() {
        if (released || current == null) return
        wantsPlayback = false
        pendingResume?.play = false
        activeEngine.pause()
    }

    override fun seekTo(positionMs: Long) {
        if (released || current == null) return
        val window = state.value.seekWindow?.takeIf { it.isValid } ?: return
        pendingResume = null
        outputGeneration++
        state.value = state.value.copy(stats = PlayerStats(), hasConfirmedFirstFrame = false, phase = PlaybackPhase.BUFFERING, isPlaying = false)
        activeEngine.seekTo(window.clamp(positionMs))
    }

    override fun setSpeed(speed: Float) {
        if (released || !speed.isFinite() || speed <= 0f) return
        state.value = state.value.copy(playbackSpeed = speed.coerceIn(0.25f, 5f))
        activeEngine.setSpeed(state.value.playbackSpeed)
    }

    override fun setVolume(volume: Float) {
        if (released || !volume.isFinite()) return
        this.volume = volume.coerceIn(0f, 1f)
        activeEngine.setVolume(this.volume)
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        if (released) return
        state.value = state.value.copy(aspectMode = mode)
        activeEngine.setAspectMode(mode)
    }

    override fun selectVideoTrack(id: String?) { if (current != null) activeEngine.selectVideoTrack(id) }
    override fun selectAudioTrack(id: String?) { if (current != null) activeEngine.selectAudioTrack(id) }
    override fun selectSubtitleTrack(id: String?) { if (current != null) activeEngine.selectSubtitleTrack(id) }

    override fun stop() {
        if (current == null) return
        current = null
        outputGeneration++
        pendingResume = null
        confirmedPositionMs = null
        subscription?.cancel()
        subscription = null
        activeEngine.stop()
        state.value = PlayerSnapshot(
            engineKind = state.value.engineKind,
            playbackSpeed = state.value.playbackSpeed,
            aspectMode = state.value.aspectMode,
        )
    }

    override fun release() {
        if (released) return
        stop()
        released = true
        exo.release()
        mpv.release()
    }
}
