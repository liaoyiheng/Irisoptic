package app.irisoptic.player.exo

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.irisoptic.player.engine.DeliveryMode
import app.irisoptic.player.engine.EngineFeedback
import app.irisoptic.player.engine.IrisPlayerEngine
import app.irisoptic.player.engine.MediaFormatHint
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerStats
import app.irisoptic.player.engine.SeekWindow
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.engine.withAspectMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
internal fun VideoAspectMode.exoResizeMode(): Int = when (this) {
    VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    VideoAspectMode.RATIO_16_9, VideoAspectMode.RATIO_4_3, VideoAspectMode.RATIO_239 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}

@OptIn(UnstableApi::class)
class ExoPlayerEngine(context: Context, client: OkHttpClient = OkHttpClient()) : IrisPlayerEngine {
    private val appContext = context.applicationContext
    private val feedback = EngineFeedback(PlayerEngineKind.EXO)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val aspectMode = MutableStateFlow(VideoAspectMode.FIT)
    override val snapshot = feedback.snapshot.withAspectMode(aspectMode, scope)
    override val events = feedback.events
    private var playerInstance: ExoPlayer? = null
    private var loadCount = 0L
    private var load: Load? = null
    private var view: PlayerView? = null
    private var sampler: Job? = null
    private var volume = 1f
    private var playbackSpeed = 1f
    private var released = false

    private fun ensurePlayer(): ExoPlayer = playerInstance ?: ExoPlayer.Builder(
        appContext,
        DefaultRenderersFactory(appContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true),
    ).setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(),
        true,
    ).setHandleAudioBecomingNoisy(true).setLoadControl(
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
            .build(),
    ).build().also { built ->
        playerInstance = built
        built.setPlaybackSpeed(playbackSpeed)
        built.volume = volume
        view?.let { target -> PlayerView.switchTargetView(built, null, target) }
    }

    private class Load(val spec: PlaybackMediaSpec, val mediaId: String, context: Context, client: OkHttpClient) {
        val tracker = ExoMediaTransferTracker()
        val sources = ExoMediaSources(context, client, tracker)
        lateinit var listener: AnalyticsListener
        var pendingSeek = false
        var firstFrameAfterMs = 0L
        var hwDecode: Boolean? = null
        var upstreamSpeed: Long? = null
        val startPositionMs = if (spec.isLive && spec.startPositionMs == 0L) C.TIME_UNSET else spec.startPositionMs.coerceAtLeast(0)
        var terminal = false
        var retriedAsHls = false
        var usedHls = false
    }

    private val httpClient = client

    override fun load(spec: PlaybackMediaSpec) {
        if (released) return
        stop()
        val player = ensurePlayer()
        val current = Load(spec, "${spec.requestId}/${++loadCount}", appContext, httpClient)
        load = current
        feedback.start(spec)
        current.listener = analytics(current)
        player.addAnalyticsListener(current.listener)
        try {
            current.usedHls = spec.formatHint == MediaFormatHint.HLS || spec.uri.contains(".m3u8", ignoreCase = true)
            val source = current.sources.create(spec, current.mediaId)
            player.volume = volume
            player.setMediaSource(source, current.startPositionMs)
            player.prepare()
            Log.i("IrisExoPlayer", "load mediaId=${current.mediaId} live=${spec.isLive} delivery=${spec.delivery} format=${spec.formatHint}")
        } catch (error: IllegalArgumentException) {
            current.terminal = true
            feedback.failed("INVALID_INPUT", "播放地址或参数无效，请切换线路重试")
            return
        }
        sampler = scope.launch {
            while (isActive && load === current && !current.terminal) {
                val activePlayer = playerInstance ?: break
                if (!current.pendingSeek && activePlayer.currentMediaItem?.mediaId == current.mediaId && activePlayer.playbackState != Player.STATE_IDLE) {
                    publishProgress(current)
                    if (!current.pendingSeek && active(current)) publishStats(current)
                }
                delay(250)
            }
        }
    }

    private fun analytics(current: Load) = object : AnalyticsListener {
        override fun onEvents(player: Player, events: AnalyticsListener.Events) {
            if (!active(current)) return
            if (events.contains(AnalyticsListener.EVENT_TRACKS_CHANGED)) publishTracks(player.currentTracks)
            if (player.playbackState != Player.STATE_IDLE) publishProgress(current)
            if (active(current)) publishPhase(current)
        }

        override fun onPositionDiscontinuity(
            eventTime: AnalyticsListener.EventTime,
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (active(current) && reason == Player.DISCONTINUITY_REASON_SEEK && newPosition.mediaItem?.mediaId == current.mediaId) {
                current.pendingSeek = false
            }
        }

        override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
            val surfaceView = view?.videoSurfaceView
            val surfaceMatches = when (surfaceView) {
                is SurfaceView -> output === surfaceView.holder.surface
                is TextureView -> output is Surface
                else -> view != null && output is Surface
            }
            if (surfaceMatches && belongs(current, eventTime) && !current.pendingSeek &&
                !current.spec.audioOnly && renderTimeMs >= current.firstFrameAfterMs
            ) {
                Log.i("IrisExoPlayer", "firstFrame mediaId=${current.mediaId}")
                confirmOutput(current)
            }
        }

        override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
            if (!belongs(current, eventTime) || current.pendingSeek) return
            val tracks = playerInstance?.currentTracks ?: return
            val detectedAudioOnly = tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.containsType(C.TRACK_TYPE_VIDEO)
            if (current.spec.audioOnly || detectedAudioOnly) confirmOutput(current)
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            if (belongs(current, eventTime)) current.hwDecode = hardwareDecoder(decoderName)
        }

        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            val player = playerInstance ?: return
            if (!belongs(current, eventTime)) return
            if (!current.usedHls && !current.retriedAsHls && current.spec.formatHint == MediaFormatHint.AUTO &&
                (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.cause is UnrecognizedInputFormatException)
            ) {
                current.retriedAsHls = true
                current.usedHls = true
                current.sources.close()
                player.setMediaSource(current.sources.create(current.spec, current.mediaId, forceHls = true), current.startPositionMs)
                player.prepare()
                Log.i("IrisExoPlayer", "retry as HLS mediaId=${current.mediaId}")
                return
            }
            current.terminal = true
            val code = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "TIMEOUT"
                in 2000..2999 -> "NETWORK"
                in 3000..3999, in 6000..6999 -> "PLAYBACK_UNSUPPORTED"
                in 4000..4999 -> "DECODE_FAILED"
                else -> "INTERNAL"
            }
            Log.w("IrisExoPlayer", "error mediaId=${current.mediaId} code=$code exo=${error.errorCodeName} cause=${error.cause?.javaClass?.simpleName}")
            val message = when (code) {
                "TIMEOUT" -> "视频加载超时，请检查网络或切换线路"
                "NETWORK" -> "视频网络加载失败，请检查网络或切换线路"
                "PLAYBACK_UNSUPPORTED" -> "当前视频格式暂不支持，请切换线路或解码器"
                "DECODE_FAILED" -> "视频解码失败，请切换解码器或线路重试"
                else -> "播放失败，请重试或切换线路"
            }
            feedback.failed(code, message)
        }
    }

    private fun active(current: Load): Boolean = load === current && !current.terminal && playerInstance?.currentMediaItem?.mediaId == current.mediaId

    private fun belongs(current: Load, eventTime: AnalyticsListener.EventTime): Boolean {
        if (!active(current)) return false
        if (eventTime.timeline.isEmpty) return true
        if (eventTime.windowIndex !in 0 until eventTime.timeline.windowCount) return false
        return eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem.mediaId == current.mediaId
    }

    private fun confirmOutput(current: Load) {
        publishProgress(current)
        if (!active(current) || current.pendingSeek) return
        feedback.firstFrame()
        publishPhase(current)
    }

    private fun publishPhase(current: Load) {
        val player = playerInstance ?: return
        if (current.pendingSeek || current.terminal) return
        when (player.playbackState) {
            Player.STATE_BUFFERING -> feedback.phase(PlaybackPhase.BUFFERING)
            Player.STATE_READY -> feedback.phase(when {
                !feedback.snapshot.value.hasConfirmedFirstFrame -> PlaybackPhase.WAITING_FIRST_FRAME
                player.isPlaying -> PlaybackPhase.PLAYING
                else -> PlaybackPhase.PAUSED
            })
            Player.STATE_ENDED -> {
                current.terminal = true
                if (current.spec.isLive || !feedback.snapshot.value.hasConfirmedFirstFrame) {
                    feedback.failed("SITE_UNAVAILABLE", "播放流意外中断，请重试或切换线路")
                } else {
                    feedback.ended()
                }
            }
        }
    }

    private fun publishProgress(current: Load) {
        val player = playerInstance ?: return
        if (current.pendingSeek) return
        val duration = player.duration.coerceAtLeast(0)
        val window = SeekWindow(0, duration).takeIf { player.isCurrentMediaItemSeekable && it.isValid }
        feedback.progress(player.currentPosition.coerceAtLeast(0), duration, window)
    }

    private fun publishStats(current: Load) {
        val player = playerInstance ?: return
        val video = player.videoFormat
        val audio = player.audioFormat
        val upstream = current.upstreamSpeed
        feedback.stats(PlayerStats(
            videoWidth = player.videoSize.width.takeIf { it > 0 },
            videoHeight = player.videoSize.height.takeIf { it > 0 },
            videoCodec = video?.codecs ?: video?.sampleMimeType,
            audioCodec = audio?.codecs ?: audio?.sampleMimeType,
            fps = video?.frameRate?.takeIf { it > 0 },
            hwDecode = current.hwDecode,
            bufferedDurationMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0),
            downloadBytesPerSec = upstream ?: current.tracker.bytesPerSecond(),
            speedFromUpstreamProxy = upstream != null,
            mediaBitrateBps = listOfNotNull(video?.bitrate, audio?.bitrate).filter { it > 0 }.sumOf(Int::toLong).takeIf { it > 0 },
            isLocalFile = current.spec.delivery == DeliveryMode.LOCAL_FILE,
        ))
    }

    fun updateUpstreamSpeed(requestId: Long, bytesPerSecond: Long?) {
        val current = load ?: return
        if (current.spec.requestId == requestId && current.spec.delivery == DeliveryMode.LOOPBACK_PROXY) {
            current.upstreamSpeed = bytesPerSecond?.takeIf { it >= 0 }
        }
    }

    private fun publishTracks(tracks: Tracks) {
        val byType = mutableMapOf<Int, MutableList<TrackOption>>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val resolution = format.height.takeIf { it > 0 }?.let { "${it}p" }
                byType.getOrPut(group.type) { mutableListOf() }.add(TrackOption(
                    id = "$groupIndex:$trackIndex", groupIndex = groupIndex, trackIndex = trackIndex,
                    label = format.label ?: resolution ?: format.language ?: (trackIndex + 1).toString(),
                    language = format.language, width = format.width.takeIf { it > 0 }, height = format.height.takeIf { it > 0 },
                    bitrateBps = format.bitrate.toLong().takeIf { it > 0 }, selected = group.isTrackSelected(trackIndex),
                ))
            }
        }
        feedback.tracks(byType[C.TRACK_TYPE_VIDEO].orEmpty(), byType[C.TRACK_TYPE_AUDIO].orEmpty(), byType[C.TRACK_TYPE_TEXT].orEmpty())
    }

    private fun select(type: Int, id: String?) {
        val player = playerInstance ?: return
        if (released || load == null) return
        val parameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
        if (id == null) {
            player.trackSelectionParameters = parameters.setTrackTypeDisabled(type, type == C.TRACK_TYPE_TEXT).build()
            return
        }
        val group = player.currentTracks.groups.getOrNull(id.substringBefore(':').toIntOrNull() ?: return) ?: return
        val index = id.substringAfter(':').toIntOrNull() ?: return
        if (group.type != type || index !in 0 until group.length || !group.isTrackSupported(index)) return
        player.trackSelectionParameters = parameters.setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
    }

    override fun selectVideoTrack(id: String?) = select(C.TRACK_TYPE_VIDEO, id)
    override fun selectAudioTrack(id: String?) = select(C.TRACK_TYPE_AUDIO, id)
    override fun selectSubtitleTrack(id: String?) = select(C.TRACK_TYPE_TEXT, id)

    override fun play() { if (!released && load?.terminal == false) playerInstance?.play() }
    override fun pause() { if (!released) playerInstance?.pause() }

    override fun seekTo(positionMs: Long) {
        val player = playerInstance ?: return
        val current = load?.takeUnless { it.terminal } ?: return
        val window = feedback.snapshot.value.seekWindow ?: return
        current.pendingSeek = true
        current.firstFrameAfterMs = SystemClock.elapsedRealtime()
        current.upstreamSpeed = null
        current.tracker.reset()
        val cancelPreviousReads = current.sources.pendingReadCancellation()
        feedback.seek()
        player.seekTo(window.clamp(positionMs))
        cancelPreviousReads?.invoke()
    }

    override fun setSpeed(speed: Float) {
        if (released || !speed.isFinite() || speed <= 0f) return
        val rate = speed.coerceIn(0.25f, 5f)
        playbackSpeed = rate
        playerInstance?.setPlaybackSpeed(rate)
        feedback.speed(rate)
    }

    override fun setVolume(volume: Float) {
        if (released || !volume.isFinite()) return
        this.volume = volume.coerceIn(0f, 1f)
        if (load != null) playerInstance?.volume = this.volume
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        if (released) return
        aspectMode.value = mode
        view?.resizeMode = mode.exoResizeMode()
    }

    internal fun bindView(target: PlayerView?) {
        if (released) return
        target?.resizeMode = aspectMode.value.exoResizeMode()
        if (target === view) return
        playerInstance?.let { PlayerView.switchTargetView(it, view, target) }
        view = target
    }

    internal val captureView: SurfaceView? get() = view?.videoSurfaceView as? SurfaceView

    internal fun unbindView(target: PlayerView) { if (view === target) bindView(null) }

    override fun stop() {
        val current = load ?: return
        load = null
        sampler?.cancel()
        sampler = null
        playerInstance?.let { player ->
            player.volume = 0f
            player.pause()
            current.sources.close()
            player.removeAnalyticsListener(current.listener)
            player.stop()
            player.clearMediaItems()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        } ?: current.sources.close()
        current.tracker.reset()
        feedback.reset()
    }

    override fun release() {
        if (released) return
        stop()
        bindView(null)
        released = true
        scope.cancel()
        playerInstance?.release()
        playerInstance = null
    }

    private fun hardwareDecoder(name: String): Boolean? {
        if (Build.VERSION.SDK_INT < 29) return null
        return MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name }?.isHardwareAccelerated
    }
}
