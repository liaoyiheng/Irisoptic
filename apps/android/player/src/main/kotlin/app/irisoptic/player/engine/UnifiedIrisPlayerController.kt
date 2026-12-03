package app.irisoptic.player.engine

import android.content.Context
import android.os.SystemClock
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.mpv.IrisMpvView
import app.irisoptic.player.mpv.MpvPlayerEngine
import java.lang.ref.WeakReference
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

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val exoEngine = ExoPlayerEngine(context, preferSoftwareDecoder = preferSoftwareDecoder)
    private val mpvEngine = MpvPlayerEngine(context, preferSoftwareDecoder = preferSoftwareDecoder)

    private var activeEngine: PlayerEngineKind = initialEngine
    private var currentSpec: PlaybackMediaSpec? = null
    private var exoPlayerViewRef: WeakReference<PlayerView>? = null
    private var lastThumbCaptureTargetKey: String = ""
    private var lastThumbCaptureElapsedMs: Long = 0L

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

    fun attachExoPlayerView(view: PlayerView) {
        exoPlayerViewRef = WeakReference(view)
    }

    fun detachExoPlayerView() {
        exoPlayerViewRef = null
    }

    fun attachMpvView(view: IrisMpvView) {
        mpvEngine.attachView(view)
    }

    fun detachMpvView() {
        mpvEngine.detachView()
    }

    fun captureHistoryThumbnail(siteKey: String, itemId: String, force: Boolean = false) {
        val cleanSite = siteKey.trim()
        val cleanItem = itemId.trim()
        if (cleanSite.isEmpty() || cleanItem.isEmpty()) return

        val snap = _snapshot.value
        if (!snap.hasRenderedFirstFrame || snap.state != PlaybackLifecycleState.READY) return
        val posMs = _progress.value.positionMs
        if (!force && posMs < THUMB_MIN_POSITION_MS) return
        if (force && posMs < THUMB_FORCE_MIN_POSITION_MS) return

        val targetKey = "$cleanSite|$cleanItem"
        val now = SystemClock.elapsedRealtime()
        if (!force && lastThumbCaptureTargetKey == targetKey &&
            lastThumbCaptureElapsedMs > 0L && (now - lastThumbCaptureElapsedMs) < THUMB_REFRESH_INTERVAL_MS
        ) {
            return
        }
        lastThumbCaptureTargetKey = targetKey
        lastThumbCaptureElapsedMs = now

        when (activeEngine) {
            PlayerEngineKind.EXO -> PlayerFrameCapture.captureFromExo(
                context = appContext,
                playerView = exoPlayerViewRef?.get(),
                siteKey = cleanSite,
                itemId = cleanItem,
            )
            PlayerEngineKind.MPV -> PlayerFrameCapture.captureFromMpv(
                context = appContext,
                mpvEngine = mpvEngine,
                siteKey = cleanSite,
                itemId = cleanItem,
            )
        }
    }

    fun setSoftwareDecodePreferred(prefer: Boolean) {
        exoEngine.setPreferSoftwareDecoder(prefer)
        mpvEngine.setPreferSoftwareDecoder(prefer)
    }

    override fun load(spec: PlaybackMediaSpec) {
        currentSpec = spec
        lastThumbCaptureTargetKey = ""
        lastThumbCaptureElapsedMs = 0L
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
        exoPlayerViewRef = null
        exoEngine.release()
        mpvEngine.release()
        scope.cancel()
    }

    private companion object {
        const val THUMB_MIN_POSITION_MS = 8_000L
        const val THUMB_FORCE_MIN_POSITION_MS = 3_000L
        const val THUMB_REFRESH_INTERVAL_MS = 45_000L
    }
}
