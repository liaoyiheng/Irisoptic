package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

enum class PlaybackScene(val wireName: String) { VOD("vod"), LIVE("platform_live"), IPTV("iptv"), RECEIVER("receiver") }

data class PlaybackState(
    val scene: PlaybackScene? = null,
    val target: JsonObject = obj(),
    val coreState: JsonObject = obj(),
    val engine: PlayerSnapshot = PlayerSnapshot(),
    val fullscreen: Boolean = false,
    val showInformation: Boolean = false,
    val autoNext: Boolean = true,
    val danmaku: Boolean = true,
    val error: CoreError? = null,
    val ambiguousEpisodes: List<JsonObject> = emptyList(),
    val volume: Float = 1f,
    val muted: Boolean = false,
    val brightness: Float = -1f,
    val danmakuStyle: DanmakuStyleConfig = DanmakuStyleConfig(),
)

class PlaybackPresenter internal constructor(
    private val runtime: FeatureRuntime,
    val controller: UnifiedIrisPlayerController?,
    private val simulatePreview: Boolean,
    private val thumbnailCapture: PlaybackThumbnailCapture?,
) {
    private val mutable = MutableStateFlow(PlaybackState())
    val state = mutable.asStateFlow()
    private var command: Job? = null
    private var previewJob: Job? = null
    private var generation = 0L
    private var engineId = 0L
    private var active: Load? = null
    private var vodTarget = obj()
    private var pickAmbiguous: ((JsonObject) -> JsonObject)? = null
    internal var onSourceResolution: suspend (JsonObject, JsonObject) -> Unit = { _, _ -> }
    internal var onLivePlaybackFailed: () -> Boolean = { false }

    private data class Load(
        val generation: Long,
        val engineId: Long,
        val coreId: Long,
        val scene: PlaybackScene,
        val request: JsonObject,
        val firstFrame: (suspend () -> Unit)? = null,
        val loadToken: kotlinx.serialization.json.JsonElement? = null,
        var pendingSeek: Long? = null,
        var frameSeen: Boolean = false,
        var lastProgress: Long? = null,
        var sequence: Long = 0,
    ) {
        val tracksVodHistory = scene == PlaybackScene.VOD && !request.isLocalFile()
    }

    init {
        if (controller != null) {
            runtime.launch { controller.events.collect(::acceptEngineEvent) }
            runtime.launch { controller.snapshot.collect { snapshot ->
                if (snapshot.requestId == active?.engineId) mutable.update { it.copy(engine = snapshot) }
            } }
        }
    }

    fun loadPreferences() = runtime.launch {
        runtime.request("settings.get_auto_next")?.let { value -> mutable.update { it.copy(autoNext = value.bool("enabled", true)) } }
        runtime.request("settings.get", obj("key" to "always_show_playback_info"))?.let { value -> mutable.update { it.copy(showInformation = value.text("value") == "true") } }
        val kind = runtime.request("settings.get", obj("key" to "default_player_engine"))?.text("value")
        if (kind == "MPV") switchEngine(PlayerEngineKind.MPV)
    }

    fun select(target: JsonObject, allowAuth: Boolean = true) = selectVod(target, allowAuth, null, false)

    private fun selectVod(target: JsonObject, allowAuth: Boolean, resumePosition: Long?, retry: Boolean) {
        val id = replace(PlaybackScene.VOD, target)
        vodTarget = target
        command = runtime.launch {
            val response = if (retry) runtime.request("playback.retry", onFailure = ::showError)
            else runtime.request("playback.select", obj("target" to target), ::showError)
            if (response == null || id != generation) return@launch
            val coreState = response.child("state")
            mutable.update { it.copy(coreState = coreState) }
            val coreId = coreState.number("requestId")
            val result = if (response.text("outcome").isNotBlank()) response else if (response.child("playRequest").isNotEmpty()) {
                response.with("outcome" to "media")
            } else {
                runtime.request("source_pack.resolve_episode", JsonObject(target - "nextEpisode"), ::showError)
            }
            if (generation != id) return@launch
            if (result == null) {
                sendVodEvent("failed", coreId, response, mutable.value.error?.code ?: "RESOLVE_FAILED")
                return@launch
            }
            when (result.text("outcome")) {
                "media" -> {
                    val resolved = sendVodEvent("resolved", coreId, response)
                    if (generation != id || resolved == null) return@launch
                    load(id, coreId, PlaybackScene.VOD, result.child("playRequest"), response["loadToken"], resumePosition)
                }
                "needsAuth" -> if (allowAuth) onSourceResolution(target, result) else showError(CoreError("AUTH_REQUIRED", "网盘仍需要授权"))
                "fileChoices" -> onSourceResolution(target, result)
                "needsParser" -> {
                    onSourceResolution(target, result)
                    showError(CoreError("PLAYBACK_UNSUPPORTED", "该线路需要网页嗅探解析，暂不支持直接播放，请切换其他线路", false))
                    sendVodEvent("failed", coreId, response, "PLAYBACK_UNSUPPORTED")
                }
                else -> {
                    val error = result.child("error")
                    showError(CoreError(error.text("code", "RESOLVE_FAILED"), error.text("message", "该集暂时不可播放"), error.bool("retryable", true)))
                    sendVodEvent("failed", coreId, response, mutable.value.error?.code)
                }
            }
        }
    }

    internal fun resumeAuthorized(playRequest: JsonObject, token: kotlinx.serialization.json.JsonElement?) {
        val id = generation
        val coreId = playRequest.number("requestId", state.value.coreState.number("requestId"))
        command = runtime.launch {
            if (sendVodEvent("resolved", coreId, obj("loadToken" to token)) != null && generation == id) {
                load(id, coreId, PlaybackScene.VOD, playRequest, token)
            }
        }
    }

    fun retry() {
        val current = state.value
        if (current.target.isLocalFile()) {
            openLocalFile(current.target.text("uri"), current.target.text("title"), current.target.bool("audioOnly"))
        } else if (current.scene == PlaybackScene.VOD && vodTarget.isNotEmpty()) {
            selectVod(vodTarget, true, null, true)
        }
    }

    fun openLocalFile(uri: String, title: String, audioOnly: Boolean = false) {
        val parsed = runCatching { java.net.URI(uri) }.getOrNull()
        if (parsed == null || (parsed.scheme != "content" && parsed.scheme != "file") ||
            parsed.isOpaque || parsed.path.isNullOrBlank() || (parsed.scheme == "file" && parsed.authority != null)
        ) {
            showError(CoreError("INVALID_INPUT", "请选择有效的本地媒体文件"))
            return
        }
        val stopParams = coreStopParams()
        val request = obj("delivery" to "local_file", "uri" to uri, "title" to title, "audioOnly" to audioOnly)
        playExternal(PlaybackScene.VOD, request, request)
        stopCorePlayback(stopParams)
    }

    internal fun playExternal(scene: PlaybackScene, target: JsonObject, request: JsonObject, firstFrame: (suspend () -> Unit)? = null) {
        val id = replace(scene, target)
        vodTarget = obj()
        load(id, request.number("requestId"), scene, request, firstFrame = firstFrame)
    }

    internal fun stopScene(scene: PlaybackScene) {
        if (state.value.scene == scene) stop()
    }

    private fun replace(scene: PlaybackScene?, target: JsonObject): Long {
        generation++
        command?.cancel()
        previewJob?.cancel()
        active = null
        pickAmbiguous = null
        controller?.stop()
        mutable.update {
            it.copy(scene = scene, target = target, coreState = obj(), engine = PlayerSnapshot(engineKind = it.engine.engineKind,
                aspectMode = it.engine.aspectMode), error = null, ambiguousEpisodes = emptyList())
        }
        return generation
    }

    private fun load(id: Long, coreId: Long, scene: PlaybackScene, request: JsonObject, token: kotlinx.serialization.json.JsonElement? = null,
                     resumePosition: Long? = null, firstFrame: (suspend () -> Unit)? = null) {
        val media = request.child("source").takeIf { it.isNotEmpty() } ?: request
        val uri = media.text("engineUri", media.text("uri", media.text("url")))
        if (uri.isBlank()) {
            showError(CoreError("MEDIA_MISSING", "核心未返回媒体地址"))
            return
        }
        val load = Load(id, ++engineId, coreId, scene, request, firstFrame, token, resumePosition)
        active = load
        val start = if (resumePosition != null) 0 else request.number("startPositionMs", if (load.tracksVodHistory) vodTarget.number("startPositionMs") else 0).coerceAtLeast(0)
        mutable.update { it.copy(engine = it.engine.copy(requestId = load.engineId, positionMs = start, phase = PlaybackPhase.CONNECTING)) }
        if (uri.startsWith("preview:")) {
            if (simulatePreview) playPreview(load, start)
            return
        }
        val delivery = wireEnum(media.text("delivery"), DeliveryMode.DIRECT)
        val formatHint = media.text("formatHint")
        val format = wireEnum(formatHint, MediaFormatHint.AUTO)
        val explicitAudioOnly = request.bool("audioOnly")
        val audioOnly = explicitAudioOnly || format == MediaFormatHint.AUDIO ||
            formatHint.startsWith("audio/", ignoreCase = true) || isAudioUri(uri)
        val headerFields = media.child("engineHeaders").takeIf { it.isNotEmpty() } ?: media.child("headers")
        val headers = headerFields.keys.associateWith { headerFields.text(it) }
        val subtitles = request.items("subtitles").mapIndexed { index, subtitle ->
            SubtitleSpec(subtitle.text("id", "subtitle-$index"), subtitle.text("label"), subtitle.text("uri"),
                subtitle.text("mimeType").ifBlank { null }, subtitle.text("language").ifBlank { null })
        }
        controller?.load(PlaybackMediaSpec(load.engineId, uri, delivery, format, headers, start,
            scene != PlaybackScene.VOD, subtitles, audioOnly = audioOnly))
    }

    private fun playPreview(load: Load, start: Long) {
        previewJob = runtime.launch {
            delay(125)
            val seek = SeekWindow(0, 1_440_000).takeIf { load.scene == PlaybackScene.VOD }
            acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(load.engineId, start, seek?.endMs ?: 0, seek))
            acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(load.engineId))
            acceptEngineEvent(PlayerEngineEvent.StateChanged(load.engineId, PlaybackPhase.PLAYING))
            while (active === load) {
                delay(1000)
                val snapshot = state.value.engine
                if (snapshot.isPlaying && seek != null) {
                    val position = (snapshot.positionMs + (1000 * snapshot.playbackSpeed).toLong()).coerceAtMost(seek.endMs)
                    acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(load.engineId, position, seek.endMs, seek))
                    if (position == seek.endMs) { acceptEngineEvent(PlayerEngineEvent.Ended(load.engineId)); break }
                }
            }
        }
    }

    suspend fun acceptEngineEvent(event: PlayerEngineEvent) {
        val load = active ?: return
        if (event.requestId != load.engineId || load.generation != generation) return
        when (event) {
            is PlayerEngineEvent.ProgressUpdated -> acceptProgress(load, event)
            is PlayerEngineEvent.FirstFrameRendered -> acceptFirstFrame(load)
            is PlayerEngineEvent.Failed -> {
                if (load.scene == PlaybackScene.LIVE && onLivePlaybackFailed()) return
                showError(CoreError(event.errorCode, event.message, true))
                if (load.tracksVodHistory) sendVodEvent("failed", load.coreId, loadToken(load), event.errorCode)
            }
            is PlayerEngineEvent.Ended -> acceptEnd(load)
            is PlayerEngineEvent.StateChanged -> mutable.update { it.copy(engine = it.engine.copy(phase = event.phase, isPlaying = event.phase == PlaybackPhase.PLAYING)) }
            else -> Unit
        }
    }

    private suspend fun acceptProgress(load: Load, event: PlayerEngineEvent.ProgressUpdated) {
        mutable.update { it.copy(engine = it.engine.copy(positionMs = event.positionMs, durationMs = event.durationMs, seekWindow = event.seekWindow)) }
        val window = event.seekWindow?.takeIf { it.isValid }
        if (window != null) load.pendingSeek?.let { position ->
            load.pendingSeek = null
            seek(window.clamp(position))
        }
        val last = load.lastProgress
        if (load.tracksVodHistory && load.frameSeen && (last == null || kotlin.math.abs(event.positionMs - last) >= 5000)) {
            load.lastProgress = event.positionMs
            sendVodEvent("progress", load.coreId, loadToken(load))
        }
    }

    private suspend fun acceptFirstFrame(load: Load) {
        if (load.frameSeen) return
        load.frameSeen = true
        load.pendingSeek = null
        mutable.update { it.copy(engine = it.engine.copy(hasConfirmedFirstFrame = true)) }
        if (load.tracksVodHistory) {
            val response = sendVodEvent("firstFrame", load.coreId, loadToken(load))
            if (response?.items("commits")?.isNotEmpty() == true && !previewActive()) saveFirstFrame(load)
        } else load.firstFrame?.invoke()
    }

    private fun saveFirstFrame(load: Load) {
        val capture = thumbnailCapture ?: return
        val target = vodTarget
        val position = state.value.engine.positionMs
        runtime.launch {
            val history = runtime.request("library.watch_history", obj("limit" to 12), onFailure = {}) ?: return@launch
            val record = history.items("items").firstOrNull {
                it.child("mediaKey") == target.child("mediaKey") && it.text("episodeKey") == target.text("episodeKey") &&
                    it.text("lineKey") == target.text("lineKey") && it.number("positionMs") == position
            } ?: return@launch
            val checkpointId = record.text("checkpointId")
            if (active !== load || checkpointId.isBlank()) return@launch
            val checkpoint = PlaybackThumbnailCheckpoint(load.engineId, position, MediaKey.fromJson(record.child("mediaKey")),
                record.text("lineKey"), record.text("episodeKey"), checkpointId)
            val ref = capture.capture(checkpoint) ?: return@launch
            if (active !== load) return@launch
            val result = runtime.request("playback.bind_thumb", obj("mediaKey" to checkpoint.mediaKey.toJson(), "lineKey" to checkpoint.lineKey,
                "episodeKey" to checkpoint.episodeKey, "checkpointId" to checkpoint.checkpointId, "thumbRef" to ref, "thumbPositionMs" to position), onFailure = {})
            if (result?.bool("bound") == true) onThumbnailBound()
        }
    }

    internal var onThumbnailBound: () -> Unit = {}

    private suspend fun acceptEnd(load: Load) {
        mutable.update { it.copy(engine = it.engine.copy(phase = PlaybackPhase.ENDED, isPlaying = false)) }
        if (!load.tracksVodHistory) return
        val response = sendVodEvent("ended", load.coreId, loadToken(load))
        if (active !== load || !state.value.autoNext) return
        val next = response?.child("nextEpisodeTarget")?.takeIf { it.isNotEmpty() }
            ?: vodTarget.child("nextEpisode").takeIf { it.isNotEmpty() }?.let { episode ->
                vodTarget.with("episodeKey" to episode["episodeKey"], "episodeName" to episode["episodeName"],
                    "episodeToken" to episode["episodeToken"], "nextEpisode" to null, "startPositionMs" to 0)
            }
        if (next != null) select(next)
    }

    private fun loadToken(load: Load) = obj("loadToken" to load.loadToken, "seq" to ++load.sequence)

    private suspend fun sendVodEvent(type: String, coreId: Long, meta: JsonObject, code: String? = null, positionMs: Long = state.value.engine.positionMs): JsonObject? {
        val id = generation
        val snapshot = state.value.engine
        val response = runtime.request("playback.engine_event", obj("type" to type, "requestId" to coreId,
            "positionMs" to positionMs, "durationMs" to snapshot.durationMs, "seekWindow" to snapshot.seekWindow?.toJson(),
            "errorCode" to code, "loadToken" to meta["loadToken"], "seq" to meta["seq"]))
        if (response != null && id == generation) mutable.update { it.copy(coreState = response.child("state")) }
        return response
    }

    fun switchLine(line: JsonObject, targetFor: (JsonObject, Long) -> JsonObject) {
        if (state.value.scene != PlaybackScene.VOD || state.value.target.isLocalFile()) return
        val id = generation
        runtime.launch {
            val position = state.value.engine.positionMs
            val episodes = line.items("episodes")
            val response = runtime.request("playback.line_switch", obj("targetLineKey" to line.text("lineKey"),
                "targetLineName" to line.text("lineName", line.text("name")), "targetEpisodes" to episodes, "currentPositionMs" to position)) ?: return@launch
            if (id != generation) return@launch
            val matched = response.child("matchedEpisode")
            if (response.bool("ambiguous") || matched.isEmpty()) {
                pickAmbiguous = { targetFor(it, 0) }
                mutable.update { it.copy(ambiguousEpisodes = episodes) }
                return@launch
            }
            val target = targetFor(matched.asPlaybackEpisode(), 0)
            val request = response.child("playRequest")
            if (request.isEmpty() && response.text("outcome").isBlank()) {
                selectVod(target, true, position, false)
                return@launch
            }
            val nextGeneration = replace(PlaybackScene.VOD, target)
            vodTarget = target
            val coreState = response.child("state")
            mutable.update { it.copy(coreState = coreState) }
            if (request.isEmpty()) {
                onSourceResolution(target, response)
                return@launch
            }
            val coreId = request.number("requestId", coreState.number("requestId"))
            if (sendVodEvent("resolved", coreId, response) != null && nextGeneration == generation) {
                load(nextGeneration, coreId, PlaybackScene.VOD, request, response["loadToken"], position)
            }
        }
    }

    fun chooseAmbiguousEpisode(episode: JsonObject) { pickAmbiguous?.invoke(episode)?.let { select(it) } }
    fun setFullscreen(enabled: Boolean) { mutable.update { it.copy(fullscreen = enabled) } }
    fun setDanmaku(enabled: Boolean) { mutable.update { it.copy(danmaku = enabled) } }
    fun setAutoNext(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set_auto_next", obj("enabled" to enabled))?.let { response -> mutable.update { it.copy(autoNext = response.bool("enabled")) } }
    }
    fun setInformation(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set", obj("key" to "always_show_playback_info", "value" to enabled.toString())) ?: return@launch
        mutable.update { it.copy(showInformation = enabled) }
    }
    fun switchEngine(kind: PlayerEngineKind) { controller?.switchEngine(kind); mutable.update { it.copy(engine = it.engine.copy(engineKind = kind)) } }
    fun setAspectMode(mode: VideoAspectMode) {
        controller?.setAspectMode(mode)
        mutable.update { it.copy(engine = it.engine.copy(aspectMode = mode)) }
    }

    fun setMuted(muted: Boolean) {
        mutable.update { it.copy(muted = muted) }
        controller?.setVolume(if (muted) 0f else state.value.volume)
    }

    fun setVolume(volume: Float) {
        if (!volume.isFinite()) return
        val level = volume.coerceIn(0f, 1f)
        mutable.update { it.copy(volume = level, muted = level <= 0f) }
        controller?.setVolume(level)
    }

    fun setBrightness(brightness: Float) {
        if (!brightness.isFinite()) return
        val level = if (brightness == -1f) brightness else brightness.coerceIn(0f, 1f)
        mutable.update { it.copy(brightness = level) }
    }

    fun updateDanmakuStyle(style: DanmakuStyleConfig) {
        mutable.update { it.copy(danmakuStyle = style) }
    }
    fun setSpeed(speed: Float) { controller?.setSpeed(speed); mutable.update { it.copy(engine = it.engine.copy(playbackSpeed = speed)) } }
    fun selectVideoTrack(id: String?) { controller?.selectVideoTrack(id) }
    fun selectAudioTrack(id: String?) { controller?.selectAudioTrack(id) }
    fun selectSubtitleTrack(id: String?) { controller?.selectSubtitleTrack(id) }
    fun play() { controller?.play(); if (previewActive()) mutable.update { it.copy(engine = it.engine.copy(isPlaying = true, phase = PlaybackPhase.PLAYING)) } }
    fun pause() { controller?.pause(); if (previewActive()) mutable.update { it.copy(engine = it.engine.copy(isPlaying = false, phase = PlaybackPhase.PAUSED)) } }
    fun seek(positionMs: Long) {
        val window = state.value.engine.seekWindow?.takeIf { it.isValid } ?: return
        val position = window.clamp(positionMs)
        if (previewActive()) mutable.update { it.copy(engine = it.engine.copy(positionMs = position)) } else controller?.seekTo(position)
    }

    fun stop() {
        val stopParams = coreStopParams()
        replace(null, obj())
        mutable.update { it.copy(fullscreen = false) }
        stopCorePlayback(stopParams)
    }

    private fun coreStopParams(): JsonObject? {
        val previous = state.value
        val scene = previous.scene ?: return null
        if (scene != PlaybackScene.IPTV && (scene != PlaybackScene.VOD || previous.target.isLocalFile())) return null
        val coreId = active?.coreId ?: previous.coreState.number("requestId")
        val params = obj("scene" to scene.wireName)
        return if (coreId > 0L) params.with("requestId" to coreId) else params
    }

    private fun stopCorePlayback(params: JsonObject?) {
        if (params != null) command = runtime.launch { runtime.request("playback.stop", params) }
    }

    internal data class Transfer(val scene: PlaybackScene, val target: JsonObject, val request: JsonObject, val engineRequestId: Long,
                                 val firstFrame: (suspend () -> Unit)?)

    internal fun prepareTransfer(): Transfer? {
        val current = active?.takeUnless { it.request.isLocalFile() } ?: return null
        val target = if (current.scene == PlaybackScene.VOD) vodTarget else state.value.target
        return Transfer(current.scene, target, current.request, current.engineId, current.firstFrame)
    }

    internal suspend fun recordRemoteProgress(transfer: Transfer, positionMs: Long) {
        val load = active ?: return
        if (load.engineId != transfer.engineRequestId || !load.tracksVodHistory || positionMs < 0) return
        val event = if (load.frameSeen) "progress" else "firstFrame"
        if (sendVodEvent(event, load.coreId, loadToken(load), positionMs = positionMs) != null) load.frameSeen = true
    }

    internal fun restartLocal(transfer: Transfer, positionMs: Long) {
        if (transfer.scene == PlaybackScene.VOD) select(transfer.target.with("startPositionMs" to positionMs))
        else playExternal(transfer.scene, transfer.target, transfer.request.with("startPositionMs" to positionMs), transfer.firstFrame)
    }
    private fun previewActive() = active?.request?.text("uri")?.startsWith("preview:") == true
    private fun showError(error: CoreError) { mutable.update { it.copy(error = error) } }
}

private fun JsonObject.isLocalFile() = text("delivery") == "local_file"

private val audioExtensions = setOf("mp3", "flac", "aac", "m4a", "ogg", "opus", "wav", "wma")

private fun isAudioUri(uri: String): Boolean {
    val filename = uri.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return filename.substringAfterLast('.', "").lowercase() in audioExtensions
}

private fun SeekWindow.toJson() = obj("startMs" to startMs, "endMs" to endMs)
private inline fun <reified T : Enum<T>> wireEnum(value: String, fallback: T): T = enumValues<T>().firstOrNull {
    it.name.replace("_", "").equals(value.replace("_", "").replace("-", ""), ignoreCase = true)
} ?: fallback
