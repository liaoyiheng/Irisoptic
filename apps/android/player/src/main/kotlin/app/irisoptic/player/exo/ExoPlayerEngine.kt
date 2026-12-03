package app.irisoptic.player.exo

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.session.IrisMediaSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class ExoPlayerEngine(
    private val context: Context,
    preferSoftwareDecoder: Boolean = false,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionManager = IrisMediaSessionManager(appContext)

    private val _snapshot = MutableStateFlow(
        PlayerSnapshot(
            engine = PlayerEngineKind.EXO,
            isHardwareDecodeActive = !preferSoftwareDecoder,
        ),
    )
    val snapshot: StateFlow<PlayerSnapshot> = _snapshot.asStateFlow()

    private val _progress = MutableStateFlow(PlayerProgress())
    val progress: StateFlow<PlayerProgress> = _progress.asStateFlow()

    private var preferSoftware: Boolean = preferSoftwareDecoder
    private var currentPlayer: ExoPlayer? = null
    private var hlsSourceFactory: HlsMediaSource.Factory? = null
    private var currentSpec: PlaybackMediaSpec? = null
    private var progressJob: Job? = null

    @Volatile
    private var activeHeaders: Pair<String?, Map<String, String>> = null to emptyMap()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val lifecycle = when (playbackState) {
                Player.STATE_IDLE -> PlaybackLifecycleState.IDLE
                Player.STATE_BUFFERING -> PlaybackLifecycleState.BUFFERING
                Player.STATE_READY -> PlaybackLifecycleState.READY
                Player.STATE_ENDED -> PlaybackLifecycleState.ENDED
                else -> PlaybackLifecycleState.IDLE
            }
            _snapshot.update { current ->
                val updated = current.withLifecycle(
                    newState = lifecycle,
                    playing = currentPlayer?.isPlaying == true,
                )
                if (playbackState == Player.STATE_READY) {
                    updated
                        .withFirstFrameRendered(true)
                        .withHardwareDecodeActive(!preferSoftware)
                } else {
                    updated
                }
            }
            syncProgressOnce()
        }

        override fun onRenderedFirstFrame() {
            _snapshot.update { current ->
                current
                    .withFirstFrameRendered(true)
                    .withHardwareDecodeActive(!preferSoftware)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _snapshot.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressLoop()
            } else {
                progressJob?.cancel()
                progressJob = null
                syncProgressOnce()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            _snapshot.update { current ->
                current.withTracks(
                    video = extractTracks(tracks, C.TRACK_TYPE_VIDEO),
                    audio = extractTracks(tracks, C.TRACK_TYPE_AUDIO),
                    subtitle = extractSubtitleTracks(tracks),
                )
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _snapshot.update { it.withSpeed(playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val mapped = ExoErrorMapper.map(error)
            _snapshot.update { it.withError(mapped.formatDisplay()) }
        }
    }

    val player: ExoPlayer
        get() = ensurePlayer()

    fun setPreferSoftwareDecoder(prefer: Boolean) {
        if (preferSoftware == prefer) return
        preferSoftware = prefer
        _snapshot.update { it.withHardwareDecodeActive(!prefer) }
        val spec = currentSpec ?: run {
            if (currentPlayer != null) {
                rebuildPlayer()
            }
            return
        }
        val resumePos = currentPlayer?.currentPosition?.coerceAtLeast(0L) ?: spec.startPositionMs
        rebuildPlayer()
        load(spec.copy(startPositionMs = resumePos))
    }

    fun load(spec: PlaybackMediaSpec) {
        currentSpec = spec
        activeHeaders = spec.userAgent() to spec.nonUserAgentHeaders()
        val exo = ensurePlayer()
        val mediaItem = buildMediaItem(spec)
        val startPos = spec.startPositionMs.coerceAtLeast(0L)
        val hlsFactory = hlsSourceFactory
        if (hlsFactory != null && spec.subtitles.isEmpty() && looksLikeHlsUrl(spec.url)) {
            exo.setMediaSource(hlsFactory.createMediaSource(mediaItem), startPos)
        } else {
            exo.setMediaItem(mediaItem, startPos)
        }
        exo.setPlaybackSpeed(_snapshot.value.speed)
        exo.prepare()
        exo.playWhenReady = true
        _progress.value = PlayerProgress(positionMs = spec.startPositionMs.coerceAtLeast(0L), durationMs = 0L, bufferedPercent = 0)
        _snapshot.update { current ->
            current
                .withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
                .withFirstFrameRendered(false)
                .withHardwareDecodeActive(!preferSoftware)
        }
        startProgressLoop()
    }

    fun play() {
        currentPlayer?.play()
    }

    fun pause() {
        currentPlayer?.pause()
    }

    fun togglePlayPause() {
        val exo = currentPlayer ?: return
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        currentPlayer?.seekTo(safePos)
        _progress.update { it.updated(position = safePos) }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(PlayerSnapshot.MIN_SPEED, PlayerSnapshot.MAX_SPEED)
        currentPlayer?.setPlaybackSpeed(clamped)
        _snapshot.update { it.withSpeed(clamped) }
    }

    fun setAspectMode(mode: VideoAspectMode) {
        _snapshot.update { it.withAspectMode(mode) }
    }

    fun selectVideoTrack(id: String) {
        selectTrackById(C.TRACK_TYPE_VIDEO, id)
    }

    fun selectAudioTrack(id: String) {
        selectTrackById(C.TRACK_TYPE_AUDIO, id)
    }

    fun selectSubtitleTrack(id: String) {
        val exo = currentPlayer ?: return
        if (id == PlayerSnapshot.SUBTITLE_OFF_ID) {
            val params = exo.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            exo.trackSelectionParameters = params
            return
        }
        selectTrackById(C.TRACK_TYPE_TEXT, id)
    }

    fun currentPositionMs(): Long = currentPlayer?.currentPosition?.coerceAtLeast(0L)
        ?: _progress.value.positionMs

    fun release() {
        progressJob?.cancel()
        progressJob = null
        releaseCurrentPlayer()
        scope.cancel()
    }

    fun stopWithoutCancellingScope() {
        progressJob?.cancel()
        progressJob = null
        releaseCurrentPlayer()
        _progress.value = PlayerProgress()
        _snapshot.update {
            it.withLifecycle(PlaybackLifecycleState.IDLE, playing = false)
                .withFirstFrameRendered(false)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        return currentPlayer ?: createPlayer().also { currentPlayer = it }
    }

    private fun rebuildPlayer() {
        releaseCurrentPlayer()
        currentPlayer = createPlayer()
    }

    private fun createPlayer(): ExoPlayer {
        val extensionMode = if (preferSoftware) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }
        val renderersFactory = DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(extensionMode)

        val dynamicHttpFactory = DataSource.Factory {
            val (ua, extraHeaders) = activeHeaders
            DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(READ_TIMEOUT_MS)
                .apply {
                    ua?.let { setUserAgent(it) }
                    if (extraHeaders.isNotEmpty()) {
                        setDefaultRequestProperties(extraHeaders)
                    }
                }
                .createDataSource()
        }

        val filteredHttpFactory = IrisM3u8FilterDataSource.Factory(dynamicHttpFactory)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, filteredHttpFactory)
        hlsSourceFactory = HlsMediaSource.Factory(dataSourceFactory)
            .setAllowChunklessPreparation(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_REBUFFER_MS,
            )
            .setTargetBufferBytes(TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        return ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                addListener(listener)
                sessionManager.attach(this)
            }
    }

    private fun releaseCurrentPlayer() {
        sessionManager.release()
        currentPlayer?.let { exo ->
            exo.removeListener(listener)
            runCatching { exo.release() }
        }
        currentPlayer = null
        hlsSourceFactory = null
    }

    private fun buildMediaItem(spec: PlaybackMediaSpec): MediaItem {
        val subtitleConfigs = spec.subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.mimeType ?: inferSubtitleMimeType(sub))
                .setLanguage(sub.language)
                .setLabel(sub.label.ifBlank { sub.language ?: "外挂字幕" })
                .build()
        }
        return MediaItem.Builder()
            .setUri(Uri.parse(spec.url))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(spec.title)
                    .build(),
            )
            .setSubtitleConfigurations(subtitleConfigs)
            .build()
    }

    private fun inferSubtitleMimeType(spec: SubtitleSpec): String {
        val lower = spec.url.lowercase()
        return when {
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            lower.endsWith(".ttml") || lower.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    private fun selectTrackById(trackType: Int, id: String) {
        val exo = currentPlayer ?: return
        val parts = id.split(":")
        if (parts.size != 2) return
        val groupIndex = parts[0].toIntOrNull() ?: return
        val trackIndex = parts[1].toIntOrNull() ?: return
        val groups = exo.currentTracks.groups
        if (groupIndex !in groups.indices) return
        val group = groups[groupIndex]
        if (group.type != trackType || trackIndex !in 0 until group.length) return

        val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex))
        val params = exo.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .addOverride(override)
            .build()
        exo.trackSelectionParameters = params
    }

    private fun extractTracks(tracks: Tracks, trackType: Int): List<TrackOption> {
        val options = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type != trackType) return@forEachIndexed
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val label = buildTrackLabel(trackType, format, options.size + 1)
                options += TrackOption(
                    id = "$groupIndex:$trackIndex",
                    label = label,
                    language = format.language,
                    selected = group.isTrackSelected(trackIndex),
                )
            }
        }
        return options
    }

    private fun extractSubtitleTracks(tracks: Tracks): List<TrackOption> {
        val raw = extractTracks(tracks, C.TRACK_TYPE_TEXT)
        val anySelected = raw.any { it.selected }
        val offOption = TrackOption(
            id = PlayerSnapshot.SUBTITLE_OFF_ID,
            label = "关闭字幕",
            language = null,
            selected = !anySelected,
        )
        return listOf(offOption) + raw
    }

    private fun buildTrackLabel(
        trackType: Int,
        format: androidx.media3.common.Format,
        fallbackIndex: Int,
    ): String {
        val explicitLabel = format.label?.takeIf { it.isNotBlank() }
        return when (trackType) {
            C.TRACK_TYPE_VIDEO -> {
                val res = if (format.height > 0) "${format.height}p" else "画质 #$fallbackIndex"
                val bitrate = if (format.bitrate > 0) " (${format.bitrate / 1000} kbps)" else ""
                explicitLabel ?: "$res$bitrate"
            }
            C.TRACK_TYPE_AUDIO -> {
                val lang = format.language?.takeIf { it.isNotBlank() } ?: "音轨 #$fallbackIndex"
                val codec = format.sampleMimeType?.substringAfter("/")?.uppercase()
                val base = explicitLabel ?: lang
                if (codec != null) "$base · $codec" else base
            }
            else -> explicitLabel ?: format.language?.takeIf { it.isNotBlank() } ?: "字幕 #$fallbackIndex"
        }
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                syncProgressOnce()
                delay(PROGRESS_POLL_MS)
            }
        }
    }

    private fun syncProgressOnce() {
        val exo = currentPlayer ?: return
        val position = exo.currentPosition.coerceAtLeast(0L)
        val duration = exo.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val buffered = exo.bufferedPercentage.coerceIn(0, 100)
        _progress.update { it.updated(position = position, duration = duration, buffered = buffered) }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MIN_BUFFER_MS = 20_000
        private const val MAX_BUFFER_MS = 60_000
        private const val BUFFER_FOR_PLAYBACK_MS = 800
        private const val BUFFER_FOR_REBUFFER_MS = 1_500
        private const val TARGET_BUFFER_BYTES = 64 * 1024 * 1024
        private const val PROGRESS_POLL_MS = 500L

        private fun looksLikeHlsUrl(url: String): Boolean {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return path.endsWith(".m3u8") || url.lowercase().contains(".m3u8")
        }
    }
}
