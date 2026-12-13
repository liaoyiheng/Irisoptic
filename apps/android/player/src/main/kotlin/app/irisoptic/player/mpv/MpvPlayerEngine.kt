package app.irisoptic.player.mpv

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.Surface
import android.view.TextureView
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
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

class MpvPlayerEngine(context: Context) : IrisPlayerEngine {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val feedback = EngineFeedback(PlayerEngineKind.MPV)
    private val aspectMode = MutableStateFlow(VideoAspectMode.FIT)
    override val snapshot = feedback.snapshot.withAspectMode(aspectMode, scope)
    override val events = feedback.events

    private var load: Load? = null
    private var sampler: Job? = null
    private var surface: Surface? = null
    internal var captureView: TextureView? = null
        private set
    private var surfaceSize = "0x0"
    private var speed = 1f
    private var volume = 1f
    private var released = false

    private class Load(val spec: PlaybackMediaSpec, val native: MPV) {
        lateinit var observer: MPV.EventObserver
        val files = mutableListOf<ParcelFileDescriptor>()
        var loaded = false
        var restarted = false
        var seeking = false
        var sawSeek = false
        var frameCount = 0L
        var frameBaseline = 0L
        var audioStartMs: Long? = null
        var terminal = false
        var upstreamSpeed: Long? = null
    }

    override fun load(spec: PlaybackMediaSpec) {
        if (released) return
        stop()
        feedback.start(spec)
        val current = try {
            Load(spec, MPV()).also { load = it }
        } catch (error: LinkageError) {
            feedback.failed("PLAYBACK_UNSUPPORTED", "当前设备暂不支持备用解码器，请切换默认播放器重试")
            return
        }
        val mpv = current.native
        current.observer = observer(current)
        try {
            val uri = inputUri(current, spec.uri)
            mpv.create(appContext)
            configure(current)
            mpv.addObserver(current.observer)
            mpv.init()
            applyAspectMode(mpv, aspectMode.value)
            surface?.takeIf { it.isValid && !spec.audioOnly }?.let { attach(mpv, it) }
            setHeaders(mpv, spec.headers)
            mpv.command("loadfile", uri, "replace")
        } catch (error: IOException) {
            failStart(current, "无法打开本地媒体文件，请检查文件权限或重新选择")
            return
        } catch (error: SecurityException) {
            failStart(current, "无法打开本地媒体文件，请检查文件权限或重新选择")
            return
        } catch (error: IllegalArgumentException) {
            failStart(current, "播放地址或参数无效，请切换线路重试")
            return
        }
        sampler = scope.launch {
            while (isActive && active(current)) {
                if (current.loaded && !current.seeking) sample(current)
                delay(250)
            }
        }
    }

    private fun configure(current: Load) = with(current.native) {
        val spec = current.spec
        setOptionString("config", "no")
        setOptionString("input-default-bindings", "no")
        setOptionString("idle", "yes")
        setOptionString("pause", "yes")
        setOptionString("vo", "null")
        setOptionString("gpu-context", "android")
        setOptionString("opengl-es", "yes")
        setOptionString("hwdec", "auto-safe")
        setOptionString("ao", "audiotrack,opensles")
        setOptionString("tls-verify", "yes")
        setOptionString("speed", speed.toString())
        setOptionString("volume", (volume * 100).toString())
        setOptionString("force-window", "no")
        if (spec.audioOnly) setOptionString("vid", "no")
        if (spec.startPositionMs > 0) setOptionString("start", (spec.startPositionMs / 1000.0).toString())
        val format = when (spec.formatHint) {
            MediaFormatHint.HLS -> "hls"
            MediaFormatHint.DASH -> "dash"
            MediaFormatHint.MP4 -> "mov"
            MediaFormatHint.FLV -> "flv"
            MediaFormatHint.MPEG_TS -> "mpegts"
            MediaFormatHint.MKV -> "matroska"
            MediaFormatHint.Y4M -> "yuv4mpegpipe"
            else -> null
        }
        if (format != null) setOptionString("demuxer-lavf-format", format)
    }

    private fun inputUri(current: Load, value: String): String {
        require(value.isNotBlank() && '\u0000' !in value)
        val uri = Uri.parse(value)
        if (uri.scheme != "content") return value
        val file = appContext.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("No descriptor")
        current.files.add(file)
        return "fd://${file.fd}"
    }

    private fun setHeaders(mpv: MPV, headers: Map<String, String>) {
        val headerLines = headers.filterNot { (key, _) -> key.equals("User-Agent", ignoreCase = true) }
            .map { (key, value) -> MPVNode.StringNode("$key: $value") }
        mpv.setPropertyNode("http-header-fields", MPVNode.ArrayNode(headerLines.toTypedArray<MPVNode>()))
        val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        mpv.setPropertyString("user-agent", userAgent ?: "libmpv")
    }

    private fun observer(current: Load) = object : MPV.EventObserver {
        override fun eventProperty(property: String) = Unit
        override fun eventProperty(property: String, value: Long) = Unit
        override fun eventProperty(property: String, value: Boolean) = Unit
        override fun eventProperty(property: String, value: String) = Unit
        override fun eventProperty(property: String, value: Double) = Unit
        override fun eventProperty(property: String, value: MPVNode) = Unit

        override fun event(eventId: Int, data: MPVNode) {
            scope.launch {
                if (active(current)) onEvent(current, eventId, data)
            }
        }
    }

    private fun onEvent(current: Load, eventId: Int, data: MPVNode) {
        when (eventId) {
            MPV.mpvEvent.MPV_EVENT_START_FILE -> feedback.phase(PlaybackPhase.BUFFERING)
            MPV.mpvEvent.MPV_EVENT_FILE_LOADED -> {
                current.loaded = true
                addSubtitles(current)
                sample(current)
            }
            MPV.mpvEvent.MPV_EVENT_SEEK -> if (current.seeking) current.sawSeek = true
            MPV.mpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                if (current.seeking && !current.sawSeek) return
                current.seeking = false
                current.restarted = true
                current.audioStartMs = millis(current.native.getPropertyDouble("time-pos"))
                if (current.loaded) sample(current)
            }
            MPV.mpvEvent.MPV_EVENT_END_FILE -> endFile(current, data)
            MPV.mpvEvent.MPV_EVENT_SHUTDOWN -> endFile(current, MPVNode.None)
        }
    }

    private fun addSubtitles(current: Load) {
        if (current.spec.subtitles.isEmpty()) return
        val mpv = current.native
        setHeaders(mpv, emptyMap())
        try {
            for (subtitle in current.spec.subtitles) {
                val uri = runCatching { inputUri(current, subtitle.uri) }.getOrNull() ?: continue
                mpv.command("sub-add", uri, "auto", subtitle.label, subtitle.language.orEmpty())
            }
        } finally {
            setHeaders(mpv, current.spec.headers)
        }
    }

    private fun endFile(current: Load, data: MPVNode) {
        val reason = ((data as? MPVNode.MapNode)?.value?.get("reason") as? MPVNode.StringNode)?.value
        if (reason == "redirect") {
            current.loaded = false
            current.restarted = false
            current.frameBaseline = current.frameCount
            return
        }
        current.terminal = true
        if (reason == "eof" && feedback.snapshot.value.hasConfirmedFirstFrame && !current.spec.isLive) {
            feedback.ended()
        } else {
            feedback.failed("SITE_UNAVAILABLE", "播放流意外中断，请重试或切换线路")
        }
    }

    private fun active(current: Load): Boolean = load === current && !current.terminal

    private fun sample(current: Load) {
        val mpv = current.native
        val position = millis(mpv.getPropertyDouble("time-pos")) ?: 0L
        val duration = millis(mpv.getPropertyDouble("duration")) ?: 0L
        feedback.progress(position, duration, seekWindow(current, duration, position))
        if (!active(current) || current.seeking) return
        val waitingForCache = mpv.getPropertyBoolean("paused-for-cache") == true
        val paused = mpv.getPropertyBoolean("pause") != false
        val playing = !paused && !waitingForCache && current.restarted
        feedback.phase(when {
            waitingForCache -> PlaybackPhase.BUFFERING
            !feedback.snapshot.value.hasConfirmedFirstFrame -> PlaybackPhase.WAITING_FIRST_FRAME
            playing -> PlaybackPhase.PLAYING
            else -> PlaybackPhase.PAUSED
        })
        if (!active(current) || current.seeking) return
        val tracks = tracks(mpv)
        if (current.restarted && confirmsOutput(current, playing, position, tracks)) {
            feedback.firstFrame()
            feedback.phase(if (playing) PlaybackPhase.PLAYING else PlaybackPhase.PAUSED)
        }
        publishStats(current)
        feedback.tracks(tracks["video"].orEmpty(), tracks["audio"].orEmpty(), tracks["sub"].orEmpty())
    }

    private fun confirmsOutput(
        current: Load,
        playing: Boolean,
        positionMs: Long,
        tracks: Map<String, List<TrackOption>>,
    ): Boolean {
        val mpv = current.native
        val detectedAudioOnly = !tracks["audio"].isNullOrEmpty() && tracks["video"].isNullOrEmpty() &&
            !mpv.getPropertyString("audio-codec-name").isNullOrBlank() && mpv.getPropertyString("video-codec").isNullOrBlank()
        if (current.spec.audioOnly || detectedAudioOnly) {
            val audioStart = current.audioStartMs ?: return false
            return playing && positionMs > audioStart && !mpv.getPropertyString("current-ao").isNullOrEmpty()
        }
        return surface?.isValid == true && current.frameCount > current.frameBaseline &&
            mpv.getPropertyBoolean("vo-configured") == true
    }

    private fun seekWindow(current: Load, duration: Long, position: Long): SeekWindow? {
        val mpv = current.native
        if (mpv.getPropertyBoolean("seekable") != true) return null
        if (!current.spec.isLive && mpv.getPropertyBoolean("partially-seekable") != true) {
            return SeekWindow(0L, duration).takeIf { it.isValid }
        }
        val ranges = mpv.getPropertyNode("demuxer-cache-state/seekable-ranges") as? MPVNode.ArrayNode ?: return null
        return ranges.value.mapNotNull { range ->
            val values = (range as? MPVNode.MapNode)?.value ?: return@mapNotNull null
            val start = millis((values["start"] as? MPVNode.DoubleNode)?.value) ?: return@mapNotNull null
            val end = millis((values["end"] as? MPVNode.DoubleNode)?.value) ?: return@mapNotNull null
            SeekWindow(start, end).takeIf { it.isValid && position in start..end }
        }.maxByOrNull { it.endMs - it.startMs }
    }

    private fun publishStats(current: Load) {
        val mpv = current.native
        val upstream = current.upstreamSpeed
        feedback.stats(PlayerStats(
            videoWidth = mpv.getPropertyInt("video-out-params/w")?.takeIf { it > 0 },
            videoHeight = mpv.getPropertyInt("video-out-params/h")?.takeIf { it > 0 },
            videoCodec = mpv.getPropertyString("video-codec"),
            audioCodec = mpv.getPropertyString("audio-codec-name"),
            fps = mpv.getPropertyDouble("container-fps")?.takeIf { it > 0 }?.toFloat(),
            hwDecode = mpv.getPropertyString("hwdec-current")?.let { it.isNotEmpty() && it != "no" },
            bufferedDurationMs = millis(mpv.getPropertyDouble("demuxer-cache-duration")),
            downloadBytesPerSec = upstream ?: mpv.getPropertyLong("cache-speed")
                ?.takeIf { it >= 0 && current.spec.delivery == DeliveryMode.DIRECT },
            speedFromUpstreamProxy = upstream != null,
            mediaBitrateBps = mpv.getPropertyLong("video-bitrate")?.takeIf { it > 0 },
            isLocalFile = current.spec.delivery == DeliveryMode.LOCAL_FILE,
        ))
    }

    fun updateUpstreamSpeed(requestId: Long, bytesPerSecond: Long?) {
        val current = load ?: return
        if (current.spec.requestId == requestId && current.spec.delivery == DeliveryMode.LOOPBACK_PROXY) {
            current.upstreamSpeed = bytesPerSecond?.takeIf { it >= 0 }
        }
    }

    private fun tracks(mpv: MPV): Map<String, List<TrackOption>> {
        val list = mpv.getPropertyNode("track-list") as? MPVNode.ArrayNode ?: return emptyMap()
        val result = mutableMapOf<String, MutableList<TrackOption>>()
        list.value.forEachIndexed { index, entry ->
            val props = (entry as? MPVNode.MapNode)?.value ?: return@forEachIndexed
            val type = (props["type"] as? MPVNode.StringNode)?.value ?: return@forEachIndexed
            val id = (props["id"] as? MPVNode.IntNode)?.value?.toString() ?: return@forEachIndexed
            val language = (props["lang"] as? MPVNode.StringNode)?.value
            val width = (props["demux-w"] as? MPVNode.IntNode)?.value?.toInt()
            val height = (props["demux-h"] as? MPVNode.IntNode)?.value?.toInt()
            val label = (props["title"] as? MPVNode.StringNode)?.value ?: height?.let { "${it}p" } ?: language ?: id
            val bitrate = (props["demux-bitrate"] as? MPVNode.IntNode)?.value
            val selected = (props["selected"] as? MPVNode.BooleanNode)?.value == true
            result.getOrPut(type) { mutableListOf() }.add(TrackOption(id, index, 0, label, language, width, height, bitrate, selected))
        }
        return result
    }

    override fun play() { load?.takeIf(::active)?.native?.setPropertyBoolean("pause", false) }
    override fun pause() { load?.takeIf(::active)?.native?.setPropertyBoolean("pause", true) }

    override fun seekTo(positionMs: Long) {
        val current = load?.takeIf(::active) ?: return
        val window = feedback.snapshot.value.seekWindow ?: return
        current.seeking = true
        current.sawSeek = false
        current.restarted = false
        current.frameBaseline = current.frameCount
        current.upstreamSpeed = null
        feedback.seek()
        current.native.command("seek", (window.clamp(positionMs) / 1000.0).toString(), "absolute+exact")
    }

    override fun setSpeed(speed: Float) {
        if (released || !speed.isFinite() || speed <= 0f) return
        this.speed = speed.coerceIn(0.25f, 5f)
        load?.native?.setPropertyDouble("speed", this.speed.toDouble())
        feedback.speed(this.speed)
    }

    override fun setVolume(volume: Float) {
        if (released || !volume.isFinite()) return
        this.volume = volume.coerceIn(0f, 1f)
        load?.native?.setPropertyDouble("volume", this.volume * 100.0)
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        if (released) return
        aspectMode.value = mode
        load?.takeIf(::active)?.native?.let { applyAspectMode(it, mode) }
    }

    private fun applyAspectMode(mpv: MPV, mode: VideoAspectMode) {
        val ratio = when (mode) {
            VideoAspectMode.FIT, VideoAspectMode.FILL -> "-1"
            VideoAspectMode.RATIO_16_9 -> "16:9"
            VideoAspectMode.RATIO_4_3 -> "4:3"
            VideoAspectMode.RATIO_239 -> "2.39:1"
        }
        mpv.setPropertyString("video-aspect-override", ratio)
        mpv.setPropertyString("panscan", if (mode == VideoAspectMode.FILL) "1.0" else "0.0")
    }

    override fun selectVideoTrack(id: String?) { load?.native?.setPropertyString("vid", id ?: "auto") }
    override fun selectAudioTrack(id: String?) { load?.native?.setPropertyString("aid", id ?: "auto") }
    override fun selectSubtitleTrack(id: String?) { load?.native?.setPropertyString("sid", id ?: "no") }

    internal fun bindSurface(target: Surface, view: TextureView, width: Int, height: Int) {
        if (released || !target.isValid) return
        surfaceSize = "${width}x$height"
        val current = load?.takeIf { !it.spec.audioOnly }
        if (surface === target) {
            current?.native?.setPropertyString("android-surface-size", surfaceSize)
            return
        }
        surface?.let(::unbindSurface)
        surface = target
        captureView = view
        if (current != null) attach(current.native, target)
    }

    internal fun resizeSurface(target: Surface, width: Int, height: Int) {
        if (surface !== target) return
        surfaceSize = "${width}x$height"
        load?.takeUnless { it.spec.audioOnly }?.native?.setPropertyString("android-surface-size", surfaceSize)
    }

    private fun attach(mpv: MPV, target: Surface) {
        mpv.attachSurface(target)
        mpv.setPropertyString("android-surface-size", surfaceSize)
        mpv.setPropertyString("vo", "gpu")
    }

    internal fun unbindSurface(target: Surface) {
        if (surface !== target) return
        surface = null
        captureView = null
        load?.takeUnless { it.spec.audioOnly }?.let { current ->
            current.frameBaseline = current.frameCount
            current.native.setPropertyString("vo", "null")
            current.native.detachSurface()
        }
    }

    internal fun onSurfaceFrame(target: Surface) {
        val current = load?.takeIf(::active) ?: return
        if (surface !== target || !current.loaded) return
        current.frameCount++
        if (!current.seeking && !feedback.snapshot.value.hasConfirmedFirstFrame) sample(current)
    }

    override fun stop() {
        val current = load ?: return
        load = null
        sampler?.cancel()
        sampler = null
        close(current)
        feedback.reset()
    }

    private fun failStart(current: Load, message: String) {
        load = null
        close(current)
        feedback.failed("INVALID_INPUT", message)
    }

    private fun close(current: Load) {
        val mpv = current.native
        try {
            if (!mpv.isInitialized) return
            mpv.setPropertyDouble("volume", 0.0)
            mpv.setPropertyBoolean("pause", true)
            mpv.command("stop")
            mpv.removeObserver(current.observer)
            if (surface != null && !current.spec.audioOnly) {
                mpv.setPropertyString("vo", "null")
                mpv.detachSurface()
            }
            mpv.destroy()
        } finally {
            current.files.forEach { descriptor -> runCatching { descriptor.close() } }
        }
    }

    override fun release() {
        if (released) return
        stop()
        released = true
        surface = null
        captureView = null
        scope.cancel()
    }

    private fun millis(seconds: Double?): Long? = seconds?.takeIf { it.isFinite() && it >= 0 }?.let { (it * 1000).toLong() }
}
