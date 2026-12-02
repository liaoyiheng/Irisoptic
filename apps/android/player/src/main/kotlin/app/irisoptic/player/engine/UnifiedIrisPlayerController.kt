package app.irisoptic.player.engine

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.mpv.IrisMpvView
import app.irisoptic.player.mpv.MpvPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class UnifiedIrisPlayerController(
    context: Context,
    initialEngine: PlayerEngineKind = PlayerEngineKind.EXO,
    preferSoftwareDecoder: Boolean = false,
) : IrisPlayerController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val exoEngine = ExoPlayerEngine(context, preferSoftwareDecoder = preferSoftwareDecoder)
    private val mpvEngine = MpvPlayerEngine(context, preferSoftwareDecoder = preferSoftwareDecoder)

    private var activeEngine: PlayerEngineKind = initialEngine
    private var currentSpec: PlaybackMediaSpec? = null

    private val _snapshot = MutableStateFlow(
        PlayerSnapshot(
            engine = initialEngine,
            isHardwareDecodeActive = !preferSoftwareDecoder,
        ),
    )
    override val snapshot: StateFlow<PlayerSnapshot> = _snapshot.asStateFlow()

    private val _progress = MutableStateFlow(PlayerProgress())
    override val progress: StateFlow<PlayerProgress> = _progress.asStateFlow()

    init {
        scope.launch {
            exoEngine.snapshot.collect { snap ->
                if (activeEngine == PlayerEngineKind.EXO) {
                    _snapshot.value = snap
                }
            }
        }
        scope.launch {
            mpvEngine.snapshot.collect { snap ->
                if (activeEngine == PlayerEngineKind.MPV) {
                    _snapshot.value = snap
                }
            }
        }
        scope.launch {
            exoEngine.progress.collect { prog ->
                if (activeEngine == PlayerEngineKind.EXO) {
                    _progress.value = prog
                }
            }
        }
        scope.launch {
            mpvEngine.progress.collect { prog ->
                if (activeEngine == PlayerEngineKind.MPV) {
                    _progress.value = prog
                }
            }
        }
    }

    fun exoPlayer(): ExoPlayer = exoEngine.player

    fun attachMpvView(view: IrisMpvView) {
        mpvEngine.attachView(view)
    }

    fun detachMpvView() {
        mpvEngine.detachView()
    }

    fun setSoftwareDecodePreferred(prefer: Boolean) {
        exoEngine.setPreferSoftwareDecoder(prefer)
        mpvEngine.setPreferSoftwareDecoder(prefer)
    }

    override fun load(spec: PlaybackMediaSpec) {
        currentSpec = spec
        when (activeEngine) {
            PlayerEngineKind.EXO -> {
                mpvEngine.release()
                exoEngine.load(spec)
            }
            PlayerEngineKind.MPV -> {
                exoEngine.stopWithoutCancellingScope()
                mpvEngine.load(spec)
            }
        }
    }

    override fun play() {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.play()
            PlayerEngineKind.MPV -> mpvEngine.play()
        }
    }

    override fun pause() {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.pause()
            PlayerEngineKind.MPV -> mpvEngine.pause()
        }
    }

    override fun togglePlayPause() {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.togglePlayPause()
            PlayerEngineKind.MPV -> mpvEngine.togglePlayPause()
        }
    }

    override fun seekTo(positionMs: Long) {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.seekTo(positionMs)
            PlayerEngineKind.MPV -> mpvEngine.seekTo(positionMs)
        }
    }

    override fun setSpeed(speed: Float) {
        exoEngine.setSpeed(speed)
        mpvEngine.setSpeed(speed)
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        exoEngine.setAspectMode(mode)
        mpvEngine.setAspectMode(mode)
    }

    override fun selectVideoTrack(id: String) {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.selectVideoTrack(id)
            PlayerEngineKind.MPV -> mpvEngine.selectVideoTrack(id)
        }
    }

    override fun selectAudioTrack(id: String) {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.selectAudioTrack(id)
            PlayerEngineKind.MPV -> mpvEngine.selectAudioTrack(id)
        }
    }

    override fun selectSubtitleTrack(id: String) {
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.selectSubtitleTrack(id)
            PlayerEngineKind.MPV -> mpvEngine.selectSubtitleTrack(id)
        }
    }

    override fun switchEngine(kind: PlayerEngineKind) {
        if (activeEngine == kind) return
        val resumePos = when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.currentPositionMs()
            PlayerEngineKind.MPV -> mpvEngine.currentPositionMs()
        }
        when (activeEngine) {
            PlayerEngineKind.EXO -> exoEngine.stopWithoutCancellingScope()
            PlayerEngineKind.MPV -> mpvEngine.release()
        }
        activeEngine = kind
        _snapshot.value = _snapshot.value.withEngine(kind)
        val spec = currentSpec ?: return
        load(spec.copy(startPositionMs = resumePos))
    }

    override fun release() {
        exoEngine.release()
        mpvEngine.release()
        scope.cancel()
    }
}
