package app.irisoptic.player.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** Owns both engines. Invoke commands on the same thread that runs [scope]. */
class UnifiedIrisPlayerController(
    private val exo: IrisPlayerEngine,
    private val mpv: IrisPlayerEngine,
    private val scope: CoroutineScope,
    initialKind: PlayerEngineKind = PlayerEngineKind.EXO,
) : IrisPlayerEngine {
    private data class Update(val generation: Long, val event: PlayerEngineEvent)
    private data class Resume(val positionMs: Long?, var play: Boolean, var waitingForReady: Boolean = true)

    private val state = MutableStateFlow(PlayerSnapshot(engineKind = initialKind))
    override val snapshot = state.asStateFlow()
    private var loadGeneration = 0L
    private val feedback = MutableSharedFlow<Update>(extraBufferCapacity = 64)
    override val events = feedback.transform { if (it.generation == loadGeneration) emit(it.event) }
    internal val activeEngine: IrisPlayerEngine get() = if (state.value.engineKind == PlayerEngineKind.EXO) exo else mpv
    private val outputVolume get() = if (state.value.muted) 0f else state.value.volume

    private var current: PlaybackMediaSpec? = null
    internal val requiresSecureSurface: Boolean get() = current?.requireProtectedSurface == true
    private var hasPresentedFrame = false
    private var fallbackAttempted = false
    private var subscription: Job? = null
    private var confirmedPositionMs: Long? = null
    private var pendingResume: Resume? = null
    private var wantsPlayback = true
    private var released = false
    internal var outputGeneration = 0L
        private set

    override fun load(spec: PlaybackMediaSpec) = load(spec, resetSpeed = true)

    /** Only a line change within the active work may opt into carrying the current speed. */
    fun load(spec: PlaybackMediaSpec, resetSpeed: Boolean) {
        if (released) return
        val speed = if (resetSpeed || current == null) 1f else state.value.playbackSpeed
        fallbackAttempted = false
        replace(spec.forPlayback(), state.value.engineKind, resume = null, speed = speed)
    }

    fun switchEngine(kind: PlayerEngineKind) {
        if (released || kind == state.value.engineKind) return
        val spec = current
        if (spec == null) {
            state.value = state.value.copy(engineKind = kind)
            activeEngine.setAspectMode(state.value.aspectMode)
            return
        }
        val position = confirmedPositionMs ?: pendingResume?.positionMs ?: spec.startPositionMs.takeIf { it > 0 }
        replace(spec.copy(startPositionMs = 0), kind, Resume(position, wantsPlayback), state.value.playbackSpeed)
    }

    private fun invalidateOutput() {
        loadGeneration++
        outputGeneration++
        subscription?.cancel()
        subscription = null
        activeEngine.stop()
    }

    private fun idleSnapshot(kind: PlayerEngineKind) = PlayerSnapshot(
        engineKind = kind,
        volume = state.value.volume,
        muted = state.value.muted,
        aspectMode = state.value.aspectMode,
    )

    private fun replace(
        spec: PlaybackMediaSpec,
        kind: PlayerEngineKind,
        resume: Resume?,
        speed: Float,
        fallback: PlayerEngineEvent.Failed? = null,
    ) {
        val previous = state.value
        val keepsPlaybackContext = resume != null || fallback != null
        invalidateOutput()
        if (kind != previous.engineKind) {
            if (kind == PlayerEngineKind.EXO) exo.stop() else mpv.stop()
        }
        current = spec
        hasPresentedFrame = false
        confirmedPositionMs = resume?.positionMs
        pendingResume = resume
        wantsPlayback = resume?.play ?: (fallback == null || wantsPlayback)
        state.value = idleSnapshot(kind).copy(
            requestId = spec.requestId,
            phase = PlaybackPhase.CONNECTING,
            positionMs = spec.startPositionMs.coerceAtLeast(0),
            playbackSpeed = speed,
            stats = PlayerStats(isLocalFile = spec.delivery == DeliveryMode.LOCAL_FILE),
            externalSubtitle = previous.externalSubtitle.takeIf { keepsPlaybackContext },
            externalSubtitleVisible = keepsPlaybackContext && previous.externalSubtitleVisible,
            autoFallbackToMpv = fallback != null,
            diagnosticDetail = fallback?.message,
        ).withSurface(surfaceReason(requireProtected = spec.requireProtectedSurface))
        val engine = activeEngine
        val generation = loadGeneration
        subscription = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.events.collect { event ->
                if (generation != loadGeneration || event.requestId != spec.requestId) return@collect
                if (event is PlayerEngineEvent.Failed && shouldFallback(event)) {
                    // Let the native error callback unwind before stopping or replacing its player.
                    yield()
                    if (generation != loadGeneration) return@collect
                    if (shouldFallback(event)) {
                        fallbackToMpv(spec, event)
                        return@collect
                    }
                }
                if (apply(event)) feedback.emit(Update(generation, event))
            }
        }
        engine.setVolume(outputVolume)
        engine.setAspectMode(state.value.aspectMode)
        engine.load(spec)
        engine.setSpeed(speed)
        if (resume == null && wantsPlayback) engine.play()
    }

    private fun shouldFallback(event: PlayerEngineEvent.Failed): Boolean {
        val playback = state.value
        if (fallbackAttempted || playback.engineKind != PlayerEngineKind.EXO || playback.isHardwareProtectedSurface ||
            playback.phase == PlaybackPhase.FAILED || playback.phase == PlaybackPhase.ENDED
        ) return false
        return when (event.errorCode) {
            "DECODE_FAILED", "PLAYBACK_UNSUPPORTED" -> true
            "TIMEOUT", "NETWORK_TIMEOUT", "PARSING_CONTAINER_MALFORMED", "PARSING_CONTAINER_UNSUPPORTED" -> !hasPresentedFrame
            else -> false
        }
    }

    private fun fallbackToMpv(spec: PlaybackMediaSpec, failure: PlayerEngineEvent.Failed) {
        fallbackAttempted = true
        val position = confirmedPositionMs ?: pendingResume?.positionMs ?: spec.startPositionMs
        replace(spec.copy(startPositionMs = position), PlayerEngineKind.MPV, null, state.value.playbackSpeed, failure)
    }

    private fun apply(event: PlayerEngineEvent): Boolean {
        val previous = state.value
        if (previous.phase == PlaybackPhase.FAILED || previous.phase == PlaybackPhase.ENDED) return false
        state.value = when (event) {
            is PlayerEngineEvent.FirstFrameRendered -> {
                if (previous.hasConfirmedFirstFrame || pendingResume?.waitingForReady == true) return false
                hasPresentedFrame = true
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
            is PlayerEngineEvent.SurfaceChanged -> previous.withSurface(
                event.reason.takeIf { it == "DRM" } ?: surfaceReason(requireProtected = requiresSecureSurface),
            )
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
                diagnosticDetail = event.message,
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
        val target = window.clamp(positionMs)
        state.value = state.value.copy(
            positionMs = target, stats = PlayerStats(isLocalFile = state.value.stats.isLocalFile),
            hasConfirmedFirstFrame = false, phase = PlaybackPhase.BUFFERING, isPlaying = false,
        )
        activeEngine.seekTo(target)
    }

    fun seekBy(deltaMs: Long) {
        val window = state.value.seekWindow?.takeIf { it.isValid } ?: return
        val position = window.clamp(state.value.positionMs)
        seekTo(position + deltaMs.coerceIn(window.startMs - position, window.endMs - position))
    }

    override fun setSpeed(speed: Float) {
        if (released || current == null || !speed.isFinite() || speed <= 0f) return
        state.value = state.value.copy(playbackSpeed = speed.playbackRate())
        activeEngine.setSpeed(state.value.playbackSpeed)
    }

    override fun setVolume(volume: Float) {
        if (released || !volume.isFinite()) return
        state.value = state.value.copy(volume = volume.coerceIn(0f, 1f))
        activeEngine.setVolume(outputVolume)
    }

    fun setMuted(muted: Boolean) {
        if (released) return
        state.value = state.value.copy(muted = muted)
        activeEngine.setVolume(outputVolume)
    }

    /** Accepted files are parsed asynchronously by the shared output view. */
    fun attachExternalSubtitle(spec: SubtitleSpec): Boolean {
        if (released || current == null) return false
        val subtitle = spec.asLocalVtt() ?: return false
        state.value = state.value.copy(externalSubtitle = subtitle, externalSubtitleVisible = true, externalSubtitleError = null)
        return true
    }

    fun setExternalSubtitleVisible(visible: Boolean) {
        if (state.value.externalSubtitle == null) return
        state.value = state.value.copy(externalSubtitleVisible = visible)
    }

    fun clearExternalSubtitles() {
        state.value = state.value.copy(externalSubtitle = null, externalSubtitleVisible = false, externalSubtitleError = null)
    }

    internal fun subtitleReadFailed(spec: SubtitleSpec) {
        if (state.value.externalSubtitle !== spec) return
        state.value = state.value.copy(externalSubtitle = null, externalSubtitleVisible = false,
            externalSubtitleError = "无法读取字幕，请检查文件权限或 WebVTT 格式")
    }

    fun setAspectRatioMode(mode: VideoAspectMode) = setAspectMode(mode)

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
        invalidateOutput()
        pendingResume = null
        confirmedPositionMs = null
        state.value = idleSnapshot(state.value.engineKind)
    }

    override fun release() {
        if (released) return
        stop()
        released = true
        exo.release()
        mpv.release()
    }
}
