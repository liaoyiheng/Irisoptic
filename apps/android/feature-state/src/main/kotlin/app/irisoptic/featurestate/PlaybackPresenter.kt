package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

class PlaybackPresenter internal constructor(
    private val runtime: FeatureRuntime,
    val controller: UnifiedIrisPlayerController?,
    private val simulatePreview: Boolean,
    private val thumbnailCapture: PlaybackThumbnailCapture?,
) {
    private val mutable = PlaybackFlows()
    private val prompts = VodPrompts(mutable)
    val state = mutable.state
    val progress = mutable.progress
    val stableState = mutable.stableState
    val torrentStats: StateFlow<JsonObject?> = mutable.torrentStats
    private var command: Job? = null
    private val sniff = PlaybackSniffHandoff(runtime, mutable, prompts, ::showError) { request, media ->
        load(generation, request.requestId, PlaybackScene.VOD, media, request.loadToken, request.resumePosition)
    }
    internal val selectionGeneration: Long get() = generation
    private var previewJob: Job? = null
    private var generation = 0L
    private var lineChange = false
    private var engineId = 0L
    private var active: PlaybackLoad? = null
    private var vodTarget = obj()
    private var pickAmbiguous: ((JsonObject) -> JsonObject)? = null
    internal var onSourceResolution: suspend (JsonObject, JsonObject) -> Unit = { _, _ -> }
    internal var onLivePlaybackFailed: () -> Boolean = { false }
    private val danmakuPreferences = DanmakuPreferences(runtime, mutable)

    init {
        if (controller != null) {
            runtime.launch { controller.events.collect(::acceptEngineEvent) }
            runtime.launch { controller.snapshot.collect(::acceptSnapshot) }
        }
    }

    internal fun acceptSnapshot(snapshot: PlayerSnapshot) {
        if (snapshot.requestId == active?.engineId) mutable.update { it.copy(engine = snapshot) }
    }

    internal fun acceptTorrentStats(event: JsonObject) {
        val load = active ?: return
        mutable.update {
            if (active === load && it.engine.phase.acceptsTorrentStats && load.ownsTorrentStats(event, it.torrentStats)) {
                it.copy(torrentStats = event)
            } else it
        }
    }

    fun loadPreferences() = runtime.launch { mutable.loadPreferences(runtime, ::switchEngine); danmakuPreferences.restore() }

    fun select(target: JsonObject, allowAuth: Boolean = true, sharePassword: String? = null) =
        selectVod(target, allowAuth, null, false, sharePassword = sharePassword)

    fun submitSharePassword(password: String) {
        if (state.value.sharePasswordRequirement != null && password.isNotBlank()) continueSelection(vodTarget, sharePassword = password)
    }

    fun dismissSharePassword() { mutable.update { it.copy(sharePasswordRequirement = null) } }

    fun completeSniff(request: PlaybackSniffRequest, result: PlaybackSniffResult) = sniff.submit(request, result)

    internal suspend fun selectAndAwait(target: JsonObject, playback: JsonObject? = null): LibraryResumeOutcome {
        val id = beginVodSelection(target, historyAttempt = generation + 1)
        val selection = runtime.scope.async { resolveVod(id, target, true, null, false, selection = playback) }
        command = selection
        try {
            return selection.await()
        } finally {
            selection.cancel()
        }
    }

    internal fun continueSelection(target: JsonObject, allowAuth: Boolean = true, sharePassword: String? = null) =
        selectVod(target, allowAuth, null, false, sharePassword = sharePassword, historyAttempt = state.value.historyAttempt)
    fun dismissHistoryPrompt() { mutable.update { it.copy(historyAttempt = null) } }

    private fun selectVod(target: JsonObject, allowAuth: Boolean, resumePosition: Long?, retry: Boolean,
                          switching: Boolean = false, sharePassword: String? = null, historyAttempt: Long? = null) {
        val id = beginVodSelection(target, switching, historyAttempt)
        command = runtime.launch { resolveVod(id, target, allowAuth, resumePosition, retry, sharePassword) }
    }

    private fun beginVodSelection(target: JsonObject, switching: Boolean = false, historyAttempt: Long? = null): Long {
        val id = replace(PlaybackScene.VOD, target, switching, historyAttempt)
        vodTarget = target
        return id
    }

    private suspend fun resolveVod(id: Long, target: JsonObject, allowAuth: Boolean, resumePosition: Long?, retry: Boolean,
                                   sharePassword: String? = null, selection: JsonObject? = null): LibraryResumeOutcome {
        val response = selection ?: if (retry) runtime.sourceRequest("playback.retry", obj(), null, ::showError)
            else runtime.sourceRequest("playback.select", obj("target" to target), sharePassword, ::showError)
        if (id != generation) return LibraryResumeOutcome.Failed("播放请求已替换")
        if (response == null) return selectionFailure()
        val coreState = response.child("state")
        mutable.update { it.copy(coreState = coreState) }
        val coreId = coreState.number("requestId")
        prompts.handle(response, response, target, resumePosition)?.let { return it }
        val result = when {
            response.text("outcome").isNotBlank() -> response
            response.child("playRequest").isNotEmpty() -> response.with("outcome" to "media")
            else -> runtime.sourceRequest("source_pack.resolve_episode", JsonObject(target - "nextEpisode"), sharePassword, ::showError)
        }
        if (id != generation) return LibraryResumeOutcome.Failed("播放请求已替换")
        if (result == null) {
            val failure = selectionFailure()
            sendVodEvent("failed", coreId, response, state.value.error?.code ?: "RESOLVE_FAILED")
            return failure
        }
        prompts.handle(result, response, target, resumePosition)?.let { return it }
        if (result.text("outcome") == "media") {
            val resolved = sendVodEvent("resolved", coreId, response, onFailure = ::showError)
            if (id != generation) return LibraryResumeOutcome.Failed("播放请求已替换")
            return if (resolved != null && load(id, coreId, PlaybackScene.VOD, result.child("playRequest"), response["loadToken"], resumePosition)) {
                LibraryResumeOutcome.Started(target)
            } else selectionFailure()
        }
        when (result.text("outcome")) {
            "needsAuth" -> {
                if (allowAuth) {
                    onSourceResolution(target, result)
                    return LibraryResumeOutcome.NeedsAuth(result.child("authRequirement").ifEmpty { result.child("needsAuth") })
                }
                showError(CoreError("AUTH_REQUIRED", "网盘仍需要授权"))
                return selectionFailure()
            }
            "fileChoices" -> {
                onSourceResolution(target, result)
                return LibraryResumeOutcome.FileChoices(result)
            }
            "needsParser" -> {
                onSourceResolution(target, result)
                showError(CoreError("PLAYBACK_UNSUPPORTED", "该线路需要网页嗅探解析，暂不支持直接播放，请切换其他线路", false))
            }
            else -> {
                val error = result.child("error")
                showError(CoreError(error.text("code", "RESOLVE_FAILED"), error.text("message", "该集暂时不可播放"), error.bool("retryable", true)))
            }
        }
        val failure = selectionFailure()
        sendVodEvent("failed", coreId, response, state.value.error?.code ?: "RESOLVE_FAILED")
        return failure
    }

    private fun selectionFailure() = state.value.error?.let { historyFailure(it.code, it.message) }
        ?: LibraryResumeOutcome.Failed("该集暂时不可播放")

    internal fun resumeAuthorized(playRequest: JsonObject, token: kotlinx.serialization.json.JsonElement?) {
        val id = generation
        val coreId = playRequest.number("requestId", state.value.coreState.number("requestId"))
        command = runtime.launch {
            val resolved = sendVodEvent("resolved", coreId, obj("loadToken" to token), onFailure = { error ->
                if (generation == id) {
                    showError(error)
                    runtime.onError(error)
                }
            })
            if (resolved != null && generation == id) {
                load(id, coreId, PlaybackScene.VOD, playRequest, token)
            }
        }
    }

    fun retry() {
        val current = state.value
        if (current.target.isLocalFile()) {
            openLocalFile(current.target.text("uri"), current.target.text("title"), current.target.bool("audioOnly"),
                current.target.text("subtitleUri").ifBlank { null }, current.target.text("subtitleLabel", "外挂字幕"))
        } else if (current.scene == PlaybackScene.VOD && vodTarget.isNotEmpty()) {
            selectVod(vodTarget, true, null, true)
        }
    }

    fun openLocalFile(uri: String, title: String, audioOnly: Boolean = false) =
        openLocalFile(uri, title, audioOnly, subtitleUri = null)

    fun openLocalFile(
        uri: String, title: String, audioOnly: Boolean = false,
        subtitleUri: String? = null, subtitleLabel: String = "外挂字幕",
    ) {
        val parsed = runCatching { java.net.URI(uri) }.getOrNull()
        if (parsed == null || (parsed.scheme != "content" && parsed.scheme != "file") ||
            parsed.isOpaque || parsed.path.isNullOrBlank() || (parsed.scheme == "file" && parsed.authority != null)
        ) {
            showError(CoreError("INVALID_INPUT", "请选择有效的本地媒体文件"))
            return
        }
        if (subtitleUri != null && localVtt(subtitleUri, subtitleLabel) == null) {
            showError(CoreError("INVALID_INPUT", "请选择本地 WebVTT 字幕文件"))
            return
        }
        val stopParams = coreStopParams()
        val local = obj("delivery" to "local_file", "uri" to uri, "title" to title, "audioOnly" to audioOnly)
        val request = if (subtitleUri == null) local else local.with("subtitleUri" to subtitleUri, "subtitleLabel" to subtitleLabel)
        playExternal(PlaybackScene.VOD, request, request)
        if (stopParams != null) command = runtime.launch { runtime.request("playback.stop", stopParams) }
    }

    internal fun playExternal(scene: PlaybackScene, target: JsonObject, request: JsonObject, firstFrame: (suspend () -> Unit)? = null) {
        val id = replace(scene, target)
        vodTarget = obj()
        load(id, request.number("requestId"), scene, request, firstFrame = firstFrame)
    }

    internal fun stopScene(scene: PlaybackScene) {
        if (state.value.scene == scene) stop()
    }

    private fun replace(scene: PlaybackScene?, target: JsonObject, switching: Boolean = false, historyAttempt: Long? = null): Long {
        lineChange = switching && target.child("mediaKey") == vodTarget.child("mediaKey")
        generation++
        command?.cancel()
        previewJob?.cancel()
        active = null
        sniff.reset()
        prompts.reset()
        pickAmbiguous = null
        if (lineChange) controller?.pause() else controller?.stop()
        mutable.update {
            val engine = PlayerSnapshot(engineKind = it.engine.engineKind, aspectMode = it.engine.aspectMode,
                playbackSpeed = if (lineChange) it.engine.playbackSpeed else 1f, volume = it.volume, muted = it.muted)
            it.copy(scene = scene, target = target, historyAttempt = historyAttempt, coreState = obj(), engine = engine,
                resumedFromMs = null, error = null, ambiguousEpisodes = emptyList(), torrentStats = null, sniffCancelled = false)
        }
        return generation
    }

    private fun load(id: Long, coreId: Long, scene: PlaybackScene, request: JsonObject, token: kotlinx.serialization.json.JsonElement? = null,
                     resumePosition: Long? = null, firstFrame: (suspend () -> Unit)? = null): Boolean {
        val load = PlaybackLoad(id, ++engineId, coreId, scene, request, firstFrame, token, resumePosition)
        val start = if (resumePosition != null) 0L else request.number("startPositionMs",
            if (load.tracksVodHistory) vodTarget.number("startPositionMs") else 0L).coerceAtLeast(0)
        val spec = request.playbackSpec(load.engineId, scene, start).copy(requestAlias = load.alias)
        runCatching { android.util.Log.i("PlaybackPresenter", "load ${load.alias}") }
        if (spec.uri.isBlank()) {
            showError(CoreError("MEDIA_MISSING", "核心未返回媒体地址"))
            return false
        }
        active = load
        mutable.update { it.copy(resumedFromMs = start.takeIf { ms -> ms > 0 }, torrentStats = null,
            engine = it.engine.copy(requestId = load.engineId, positionMs = start, phase = PlaybackPhase.CONNECTING)) }
        if (spec.uri.startsWith("preview:")) {
            if (simulatePreview) previewJob = playPreview(runtime, load, start) { active === load }
        } else controller?.load(spec, resetSpeed = !lineChange)
        return true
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

    private suspend fun acceptProgress(load: PlaybackLoad, event: PlayerEngineEvent.ProgressUpdated) {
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

    private suspend fun acceptFirstFrame(load: PlaybackLoad) {
        if (load.frameSeen) return
        load.frameSeen = true
        load.pendingSeek = null
        mutable.update { it.copy(engine = it.engine.copy(hasConfirmedFirstFrame = true)) }
        if (load.tracksVodHistory) {
            val position = state.value.engine.positionMs
            val target = vodTarget
            val response = sendVodEvent("firstFrame", load.coreId, loadToken(load), positionMs = position)
            if (active === load && response?.items("commits")?.isNotEmpty() == true && !previewActive()) {
                thumbnailCapture?.saveFirstFrame(runtime, load, target, position, { active === load }, onThumbnailBound)
            }
        } else load.firstFrame?.invoke()
    }

    internal var onThumbnailBound: () -> Unit = {}

    private suspend fun acceptEnd(load: PlaybackLoad) {
        mutable.update { it.copy(engine = it.engine.copy(phase = PlaybackPhase.ENDED, isPlaying = false)) }
        if (!load.tracksVodHistory) return
        val response = sendVodEvent("ended", load.coreId, loadToken(load))
        if (active !== load || !state.value.autoNext) return
        val next = response?.child("nextEpisodeTarget")?.takeIf { it.isNotEmpty() }
            ?: vodTarget.child("nextEpisode").takeIf { it.isNotEmpty() }?.let { episode ->
                vodTarget.with("episodeKey" to episode["episodeKey"], "episodeName" to episode["episodeName"],
                    "episodeToken" to episode["episodeToken"], "fileId" to null, "fileName" to null, "nextEpisode" to null, "startPositionMs" to 0)
            }
        if (next != null) select(next)
    }

    private fun loadToken(load: PlaybackLoad) = obj("loadToken" to load.loadToken, "seq" to ++load.sequence)

    private suspend fun sendVodEvent(type: String, coreId: Long, meta: JsonObject, code: String? = null,
                                     positionMs: Long = state.value.engine.positionMs, onFailure: (CoreError) -> Unit = runtime.onError): JsonObject? {
        val id = generation
        val snapshot = state.value.engine
        val response = runtime.request("playback.engine_event", obj("type" to type, "requestId" to coreId,
            "positionMs" to positionMs, "durationMs" to snapshot.durationMs, "seekWindow" to snapshot.seekWindow?.toJson(),
            "errorCode" to code, "loadToken" to meta["loadToken"], "seq" to meta["seq"]), onFailure)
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
            if (request.isEmpty() && response.text("outcome").isBlank() && response.sniffPayload() == null &&
                response.passwordRequirement("play", target.child("mediaKey")) == null) {
                selectVod(target, true, position, false, switching = true)
                return@launch
            }
            val nextGeneration = replace(PlaybackScene.VOD, target, switching = true)
            vodTarget = target
            val coreState = response.child("state")
            mutable.update { it.copy(coreState = coreState) }
            if (prompts.handle(response, response, target, position) != null) return@launch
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

    fun chooseAmbiguousEpisode(episode: JsonObject) {
        pickAmbiguous?.invoke(episode)?.let { selectVod(it, true, null, false, switching = true) }
    }
    fun setFullscreen(enabled: Boolean) { mutable.update { it.copy(fullscreen = enabled) } }
    fun setDanmaku(enabled: Boolean) {
        mutable.update { it.copy(danmaku = enabled) }
        danmakuPreferences.save()
    }
    fun setAutoNext(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set_auto_next", obj("enabled" to enabled))?.let { response -> mutable.update { it.copy(autoNext = response.bool("enabled")) } }
    }
    fun setInformation(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set", obj("key" to "always_show_playback_info", "value" to enabled.toString())) ?: return@launch
        mutable.update { it.copy(showInformation = enabled) }
    }
    fun switchEngine(kind: PlayerEngineKind) { controller?.switchEngine(kind); mutable.update { it.copy(engine = it.engine.copy(engineKind = kind)) } }
    fun setAspectMode(mode: VideoAspectMode) = setAspectRatioMode(mode)
    fun setAspectRatioMode(mode: VideoAspectMode) {
        controller?.setAspectRatioMode(mode)
        mutable.update { it.copy(engine = it.engine.copy(aspectMode = mode)) }
    }

    fun setMuted(muted: Boolean) {
        mutable.update { it.copy(muted = muted) }
        controller?.setMuted(muted)
    }

    fun setVolume(volume: Float) {
        if (!volume.isFinite()) return
        val level = volume.coerceIn(0f, 1f)
        mutable.update { it.copy(volume = level, muted = level <= 0f) }
        controller?.setVolume(level)
        controller?.setMuted(level <= 0f)
    }

    fun seekBy(deltaMs: Long) {
        if (!previewActive()) {
            controller?.seekBy(deltaMs)
            return
        }
        val engine = state.value.engine
        val window = engine.seekWindow?.takeIf { it.isValid } ?: return
        val position = window.clamp(engine.positionMs)
        seek(position + deltaMs.coerceIn(window.startMs - position, window.endMs - position))
    }

    fun attachExternalSubtitle(uri: String, label: String = "外挂字幕"): Boolean {
        val spec = localVtt(uri, label) ?: return false
        return active != null && controller?.attachExternalSubtitle(spec) == true
    }
    fun setExternalSubtitleVisible(visible: Boolean) { controller?.setExternalSubtitleVisible(visible) }
    fun clearExternalSubtitles() { controller?.clearExternalSubtitles() }

    fun setBrightness(brightness: Float) {
        if (!brightness.isFinite()) return
        val level = if (brightness == -1f) brightness else brightness.coerceIn(0f, 1f)
        mutable.update { it.copy(brightness = level) }
    }

    fun updateDanmakuStyle(style: DanmakuStyleConfig) {
        mutable.update { it.copy(danmakuStyle = style) }
        danmakuPreferences.save()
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
        val load = active
        val position = state.value.engine.positionMs
        if (stopParams != null) runtime.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (load != null && load.tracksVodHistory && load.frameSeen && position >= 0) {
                    sendVodEvent("progress", load.coreId, loadToken(load), positionMs = position)
                }
            } finally {
                runtime.request("playback.stop", stopParams)
            }
        }
        replace(null, obj())
        mutable.update { it.copy(fullscreen = false) }
    }

    private fun coreStopParams(): JsonObject? {
        val previous = state.value
        val scene = previous.scene ?: return null
        if (scene != PlaybackScene.IPTV && (scene != PlaybackScene.VOD || previous.target.isLocalFile())) return null
        val coreId = active?.coreId ?: previous.coreState.number("requestId")
        val params = obj("scene" to scene.wireName)
        return if (coreId > 0L) params.with("requestId" to coreId) else params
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
    private fun showError(error: CoreError) {
        val alias = active?.alias ?: playbackRequestAlias(state.value.coreState.number("requestId"), null)
        runCatching { android.util.Log.w("PlaybackPresenter", "error $alias") }
        val safe = if (state.value.historyAttempt == null) error else error.copy(message = historyFailure(error.code, error.message).message)
        mutable.update { it.copy(error = safe) }
    }
}
