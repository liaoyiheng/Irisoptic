package app.irisoptic.player.mpv

import android.content.Context
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

class MpvPlayerEngine(
    context: Context,
    preferSoftwareDecoder: Boolean = false,
) {
    private val appContext = context.applicationContext
    private val _snapshot = MutableStateFlow(
        PlayerSnapshot(
            engine = PlayerEngineKind.MPV,
            isHardwareDecodeActive = !preferSoftwareDecoder,
        ),
    )
    val snapshot: StateFlow<PlayerSnapshot> = _snapshot.asStateFlow()

    private val _progress = MutableStateFlow(PlayerProgress())
    val progress: StateFlow<PlayerProgress> = _progress.asStateFlow()

    private val subtitleLock = Any()
    private var mpvView: IrisMpvView? = null
    private var isInitialized = false
    private var pendingSpec: PlaybackMediaSpec? = null
    private var pendingSubtitles: List<SubtitleSpec> = emptyList()
    private var isPausedFlag = true
    @Volatile
    private var preferSoftware: Boolean = preferSoftwareDecoder
    @Volatile
    private var hasLoadedCurrentFile: Boolean = false
    @Volatile
    private var hasRenderedFirstFrame: Boolean = false
    @Volatile
    private var isSeekingFlag: Boolean = false
    @Volatile
    private var isPausedForCacheFlag: Boolean = false

    private val observer = object : MPV.EventObserver {
        override fun eventProperty(property: String) = Unit

        override fun eventProperty(property: String, value: Long) {
            if (property == "cache-buffering-state") {
                _progress.update { it.updated(buffered = value.toInt().coerceIn(0, 100)) }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> {
                    isPausedFlag = value
                    _snapshot.update { current ->
                        val nextState = if (current.state == PlaybackLifecycleState.ERROR) {
                            PlaybackLifecycleState.ERROR
                        } else if (current.state == PlaybackLifecycleState.ENDED && !value) {
                            PlaybackLifecycleState.READY
                        } else {
                            current.state
                        }
                        val isBuffering = isSeekingFlag ||
                            isPausedForCacheFlag ||
                            nextState == PlaybackLifecycleState.BUFFERING
                        val rendered = current.hasRenderedFirstFrame || (!value && hasLoadedCurrentFile)
                        current
                            .withLifecycle(
                                newState = nextState,
                                playing = nextState != PlaybackLifecycleState.ERROR && !isBuffering && !value,
                            )
                            .withFirstFrameRendered(rendered)
                    }
                }
                "paused-for-cache" -> {
                    isPausedForCacheFlag = value
                    syncBufferingLifecycle()
                }
                "seeking" -> {
                    isSeekingFlag = value
                    syncBufferingLifecycle()
                }
                "eof-reached" -> {
                    if (value && hasLoadedCurrentFile) {
                        _snapshot.update { current ->
                            if (current.state == PlaybackLifecycleState.ERROR) {
                                current
                            } else {
                                current.withLifecycle(PlaybackLifecycleState.ENDED, playing = false)
                            }
                        }
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: String) {
            when (property) {
                "aid", "sid", "vid" -> refreshTracks()
                "hwdec-current" -> {
                    val hwActive = resolveMpvHardwareDecodeActive(
                        preferSoftware = preferSoftware,
                        hwdecCurrent = value,
                        hasLoadedVideo = hasLoadedCurrentFile,
                    )
                    _snapshot.update { it.withHardwareDecodeActive(hwActive) }
                }
            }
        }

        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> {
                    val posMs = (value * 1000.0).toLong().coerceAtLeast(0L)
                    _progress.update { it.updated(position = posMs) }
                }
                "duration" -> {
                    val durMs = (value * 1000.0).toLong().coerceAtLeast(0L)
                    _progress.update { it.updated(duration = durMs) }
                }
                "speed" -> {
                    _snapshot.update { it.withSpeed(value.toFloat()) }
                }
            }
        }

        override fun eventProperty(property: String, value: MPVNode) = Unit

        override fun event(eventId: Int, data: MPVNode) {
            when (eventId) {
                MPV.mpvEvent.MPV_EVENT_START_FILE -> {
                    hasLoadedCurrentFile = false
                    hasRenderedFirstFrame = false
                    isSeekingFlag = false
                    isPausedForCacheFlag = false
                    _snapshot.update {
                        it.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
                            .withFirstFrameRendered(false)
                    }
                }
                MPV.mpvEvent.MPV_EVENT_FILE_LOADED -> {
                    hasLoadedCurrentFile = true
                    hasRenderedFirstFrame = true
                    val hwdecCurrent = readHwdecCurrent()
                    val hwActive = resolveMpvHardwareDecodeActive(
                        preferSoftware = preferSoftware,
                        hwdecCurrent = hwdecCurrent,
                        hasLoadedVideo = true,
                    )
                    val isBuffering = isSeekingFlag || isPausedForCacheFlag
                    val nextState = if (isBuffering) {
                        PlaybackLifecycleState.BUFFERING
                    } else {
                        PlaybackLifecycleState.READY
                    }
                    _snapshot.update {
                        it.withLifecycle(nextState, playing = !isBuffering && !isPausedFlag)
                            .withFirstFrameRendered(true)
                            .withHardwareDecodeActive(hwActive)
                    }
                    applyPendingSubtitles()
                    refreshTracks()
                }
                MPV.mpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                    if (hasLoadedCurrentFile) {
                        hasRenderedFirstFrame = true
                        val hwActive = resolveMpvHardwareDecodeActive(
                            preferSoftware = preferSoftware,
                            hwdecCurrent = readHwdecCurrent(),
                            hasLoadedVideo = true,
                        )
                        _snapshot.update {
                            it.withFirstFrameRendered(true)
                                .withHardwareDecodeActive(hwActive)
                        }
                    }
                }
                MPV.mpvEvent.MPV_EVENT_END_FILE -> {
                    val eofReached = runCatching { mpvView?.mpv?.getPropertyBoolean("eof-reached") }.getOrNull()
                    val resolution = resolveMpvEndFileEvent(
                        data = data,
                        hasLoadedFile = hasLoadedCurrentFile,
                        hasRenderedFirstFrame = hasRenderedFirstFrame,
                        eofReached = eofReached,
                    )
                    when (resolution.outcome) {
                        MpvEndFileOutcome.ENDED -> {
                            _snapshot.update { it.withLifecycle(PlaybackLifecycleState.ENDED, playing = false) }
                        }
                        MpvEndFileOutcome.ERROR -> {
                            _snapshot.update {
                                it.withError(resolution.errorMessage ?: "libmpv 播放失败")
                            }
                        }
                        MpvEndFileOutcome.IGNORE -> Unit
                    }
                }
            }
        }
    }

    fun setPreferSoftwareDecoder(prefer: Boolean) {
        if (preferSoftware == prefer) return
        preferSoftware = prefer
        val hardwareEnabled = !prefer
        mpvView?.setHardwareDecodeEnabled(hardwareEnabled)
        _snapshot.update { it.withHardwareDecodeActive(hardwareEnabled) }
    }

    fun attachView(view: IrisMpvView) {
        if (mpvView === view && isInitialized) {
            view.setHardwareDecodeEnabled(!preferSoftware)
            pendingSpec?.let { spec ->
                pendingSpec = null
                loadInternal(view, spec)
            }
            return
        }
        detachView()
        mpvView = view
        runCatching {
            val configDir = File(appContext.filesDir, "mpv_config").apply { mkdirs() }
            val cacheDir = File(appContext.cacheDir, "mpv_cache").apply { mkdirs() }
            view.preferHardwareDecode = !preferSoftware
            view.initialize(configDir.absolutePath, cacheDir.absolutePath)
            view.mpv.addObserver(observer)
            view.mpv.observeProperty("seeking", MPV.mpvFormat.MPV_FORMAT_FLAG)
            isInitialized = true
            applyAspectModeInternal(view, _snapshot.value.aspectMode)
            pendingSpec?.let { spec ->
                pendingSpec = null
                loadInternal(view, spec)
            }
        }.onFailure { error ->
            isInitialized = false
            _snapshot.update {
                it.withError("libmpv 初始化失败: ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }

    fun detachView() {
        val view = mpvView ?: return
        clearPendingSubtitles()
        hasLoadedCurrentFile = false
        hasRenderedFirstFrame = false
        isSeekingFlag = false
        isPausedForCacheFlag = false
        runCatching {
            if (isInitialized) {
                view.mpv.removeObserver(observer)
                view.destroy()
            }
        }
        mpvView = null
        isInitialized = false
    }

    fun load(spec: PlaybackMediaSpec) {
        val view = mpvView
        if (view == null || !isInitialized) {
            pendingSpec = spec
            synchronized(subtitleLock) {
                pendingSubtitles = spec.subtitles.toList()
            }
            hasLoadedCurrentFile = false
            hasRenderedFirstFrame = false
            _progress.value = PlayerProgress(positionMs = spec.startPositionMs.coerceAtLeast(0L), durationMs = 0L, bufferedPercent = 0)
            _snapshot.update {
                it.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
                    .withFirstFrameRendered(false)
                    .withHardwareDecodeActive(!preferSoftware)
            }
            return
        }
        loadInternal(view, spec)
    }

    fun play() = runMpvAction("play") { mpv ->
        mpv.setPropertyBoolean("pause", false)
    }

    fun pause() = runMpvAction("pause") { mpv ->
        mpv.setPropertyBoolean("pause", true)
    }

    fun togglePlayPause() = runMpvAction("togglePlayPause") { mpv ->
        val paused = mpv.getPropertyBoolean("pause") ?: isPausedFlag
        mpv.setPropertyBoolean("pause", !paused)
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        runMpvAction("seekTo") { mpv ->
            val seconds = safePos / 1000.0
            if (hasLoadedCurrentFile) {
                _snapshot.update { current ->
                    if (current.state == PlaybackLifecycleState.ERROR || current.state == PlaybackLifecycleState.IDLE) {
                        current
                    } else {
                        current.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
                    }
                }
            }
            mpv.command("seek", seconds.toString(), "absolute+keyframes")
        }
        _progress.update { it.updated(position = safePos) }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(PlayerSnapshot.MIN_SPEED, PlayerSnapshot.MAX_SPEED)
        runMpvAction("setSpeed") { mpv ->
            mpv.setPropertyDouble("speed", clamped.toDouble())
        }
        _snapshot.update { it.withSpeed(clamped) }
    }

    fun setAspectMode(mode: VideoAspectMode) {
        _snapshot.update { it.withAspectMode(mode) }
        val view = mpvView ?: return
        if (isInitialized) {
            applyAspectModeInternal(view, mode)
        }
    }

    fun captureVideoFrameToFile(targetPath: String): Boolean {
        val view = mpvView ?: return false
        if (!isInitialized || !hasLoadedCurrentFile || isSeekingFlag || isPausedForCacheFlag) {
            return false
        }
        return runCatching {
            view.mpv.command("screenshot-to-file", targetPath, "video")
            true
        }.getOrDefault(false)
    }

    fun selectVideoTrack(id: String) = runMpvAction("selectVideoTrack") { mpv ->
        mpv.setPropertyString("vid", id)
    }

    fun selectAudioTrack(id: String) = runMpvAction("selectAudioTrack") { mpv ->
        mpv.setPropertyString("aid", id)
    }

    fun selectSubtitleTrack(id: String) = runMpvAction("selectSubtitleTrack") { mpv ->
        val mpvSid = if (id == PlayerSnapshot.SUBTITLE_OFF_ID) "no" else id
        mpv.setPropertyString("sid", mpvSid)
    }

    fun currentPositionMs(): Long = _progress.value.positionMs

    fun release() {
        pendingSpec = null
        clearPendingSubtitles()
        detachView()
        _progress.value = PlayerProgress()
        _snapshot.update {
            it.withLifecycle(PlaybackLifecycleState.IDLE, playing = false)
                .withFirstFrameRendered(false)
        }
    }

    private fun loadInternal(view: IrisMpvView, spec: PlaybackMediaSpec) {
        runMpvAction("load") { mpv ->
            val headers = spec.normalizedHeaders()
            headers["User-Agent"]
                ?.let(::sanitizeMpvHeaderComponent)
                ?.takeIf { it.isNotEmpty() }
                ?.let { ua -> mpv.setOptionString("user-agent", ua) }
            applyMpvHttpHeaders(spec.nonUserAgentHeaders()) { name, value ->
                mpv.setOptionString(name, value)
            }
            if (spec.startPositionMs > 0L) {
                mpv.setOptionString("start", "+${spec.startPositionMs / 1000.0}")
            } else {
                mpv.setOptionString("start", "none")
            }
            synchronized(subtitleLock) {
                pendingSubtitles = spec.subtitles.toList()
            }
            hasLoadedCurrentFile = false
            hasRenderedFirstFrame = false
            isSeekingFlag = false
            isPausedForCacheFlag = false
            view.setHardwareDecodeEnabled(!preferSoftware)
            mpv.setPropertyDouble("speed", _snapshot.value.speed.toDouble())
            mpv.setPropertyBoolean("pause", false)
            view.playFile(spec.url)
            _progress.value = PlayerProgress(positionMs = spec.startPositionMs.coerceAtLeast(0L), durationMs = 0L, bufferedPercent = 0)
            _snapshot.update {
                it.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
                    .withFirstFrameRendered(false)
                    .withHardwareDecodeActive(!preferSoftware)
            }
        }
    }

    private fun applyPendingSubtitles() {
        val subtitles = synchronized(subtitleLock) {
            if (pendingSubtitles.isEmpty()) return
            pendingSubtitles.also { pendingSubtitles = emptyList() }
        }
        val view = mpvView ?: return
        if (!isInitialized) return
        subtitles.forEach { sub ->
            runCatching {
                view.mpv.command(
                    "sub-add",
                    sub.url,
                    "auto",
                    sub.label.ifBlank { sub.language ?: "外挂字幕" },
                )
            }
        }
    }

    private fun clearPendingSubtitles() {
        synchronized(subtitleLock) {
            pendingSubtitles = emptyList()
        }
    }

    private fun readHwdecCurrent(): String? {
        val view = mpvView ?: return null
        if (!isInitialized) return null
        return runCatching { view.mpv.getPropertyString("hwdec-current") }.getOrNull()
    }

    private fun applyAspectModeInternal(view: IrisMpvView, mode: VideoAspectMode) {
        runMpvAction("setAspectMode") { mpv ->
            when (mode) {
                VideoAspectMode.FIT -> {
                    mpv.setPropertyString("video-aspect-override", "-1")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                VideoAspectMode.FILL -> {
                    mpv.setPropertyString("video-aspect-override", "-1")
                    mpv.setPropertyDouble("panscan", 1.0)
                }
                VideoAspectMode.RATIO_16_9 -> {
                    mpv.setPropertyString("video-aspect-override", "16:9")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                VideoAspectMode.RATIO_4_3 -> {
                    mpv.setPropertyString("video-aspect-override", "4:3")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
            }
        }
    }

    private fun refreshTracks() {
        val view = mpvView ?: return
        if (!isInitialized) return
        runCatching {
            val mpv = view.mpv
            val count = mpv.getPropertyInt("track-list/count") ?: 0
            val videos = mutableListOf<TrackOption>()
            val audios = mutableListOf<TrackOption>()
            val subtitles = mutableListOf<TrackOption>()
            for (i in 0 until count) {
                val type = mpv.getPropertyString("track-list/$i/type") ?: continue
                val id = mpv.getPropertyInt("track-list/$i/id")?.toString() ?: continue
                val title = mpv.getPropertyString("track-list/$i/title")
                val lang = mpv.getPropertyString("track-list/$i/lang")
                val codec = mpv.getPropertyString("track-list/$i/codec")
                val selected = mpv.getPropertyBoolean("track-list/$i/selected") ?: false
                val label = buildString {
                    append(title?.takeIf { it.isNotBlank() } ?: lang?.takeIf { it.isNotBlank() } ?: "#$id")
                    if (!codec.isNullOrBlank()) {
                        append(" · ")
                        append(codec.uppercase())
                    }
                }
                val option = TrackOption(id = id, label = label, language = lang, selected = selected)
                when (type) {
                    "video" -> videos += option
                    "audio" -> audios += option
                    "sub" -> subtitles += option
                }
            }
            val offSelected = subtitles.none { it.selected }
            val subtitleList = listOf(
                TrackOption(
                    id = PlayerSnapshot.SUBTITLE_OFF_ID,
                    label = "关闭字幕",
                    language = null,
                    selected = offSelected,
                ),
            ) + subtitles
            _snapshot.update { it.withTracks(video = videos, audio = audios, subtitle = subtitleList) }
        }
    }

    private fun syncBufferingLifecycle() {
        val isBuffering = isSeekingFlag || isPausedForCacheFlag
        _snapshot.update { current ->
            if (current.state == PlaybackLifecycleState.ERROR || current.state == PlaybackLifecycleState.IDLE) {
                current
            } else if (isBuffering) {
                current.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
            } else if (!hasLoadedCurrentFile || current.state == PlaybackLifecycleState.ENDED) {
                current
            } else {
                current
                    .withLifecycle(PlaybackLifecycleState.READY, playing = !isPausedFlag)
                    .withFirstFrameRendered(current.hasRenderedFirstFrame || hasLoadedCurrentFile)
            }
        }
    }

    private inline fun runMpvAction(action: String, block: (MPV) -> Unit) {
        val view = mpvView
        if (view == null || !isInitialized) return
        runCatching {
            block(view.mpv)
        }.onFailure { error ->
            _snapshot.update {
                it.withError("libmpv $action 失败: ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }
}

internal fun sanitizeMpvHeaderComponent(raw: String): String =
    raw.replace("\r", "").replace("\n", "").trim()

internal fun formatMpvExtraHeaders(headers: Map<String, String>): List<String> =
    headers.entries.mapNotNull { (rawKey, rawValue) ->
        val key = sanitizeMpvHeaderComponent(rawKey)
        val value = sanitizeMpvHeaderComponent(rawValue)
        if (key.isEmpty() || value.isEmpty()) null else "$key: $value"
    }

internal fun applyMpvHttpHeaders(extraHeaders: Map<String, String>, setOption: (String, String) -> Unit) {
    setOption("http-header-fields-clr", "")
    formatMpvExtraHeaders(extraHeaders).forEach { setOption("http-header-fields-append", it) }
}
