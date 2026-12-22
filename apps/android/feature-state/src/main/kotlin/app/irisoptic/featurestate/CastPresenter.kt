package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.util.UUID

data class CastState(
    val canSend: Boolean = false,
    val canReceive: Boolean = false,
    val devices: List<JsonObject> = emptyList(),
    val remote: JsonObject = obj(),
    val remoteActive: Boolean = false,
    val remoteVisible: Boolean = false,
    val receiver: JsonObject? = null,
    val searchInputSession: JsonObject? = null,
    val lastAcceptedSearchInput: JsonObject? = null,
    val error: CoreError? = null,
    val senderName: String = "",
    val reportsProgress: Boolean = true,
    val lastConfirmedPositionMs: Long = -1L,
    val discovering: Boolean = false,
)

class CastPresenter internal constructor(
    private val runtime: FeatureRuntime,
    private val playback: PlaybackPresenter,
    canSend: Boolean,
    canReceive: Boolean,
    private val onTakeover: () -> Unit = {},
) {
    private val mutable = MutableStateFlow(CastState(canSend, canReceive))
    val state = mutable.asStateFlow()
    private var castJob: Job? = null
    private var pendingSeekMs: Long? = null
    private var statusJob: Job? = null
    private var receiverFeedbackJob: Job? = null
    private var receiverCommandGeneration = 0L
    private var receiverUri: String = ""
    private var transferred: PlaybackPresenter.Transfer? = null

    fun discover() = discover(3000L)

    fun discover(timeoutMs: Long) = runtime.launch {
        if (!state.value.canSend || state.value.discovering) return@launch
        mutable.update { it.copy(discovering = true, error = null) }
        try {
            val response = runtime.request("cast.discover", obj("timeoutMs" to timeoutMs), ::showError) ?: return@launch
            mutable.update { it.copy(devices = response.items("devices")) }
        } finally {
            mutable.update { it.copy(discovering = false) }
        }
    }

    fun refreshStatus() = runtime.launch {
        if (state.value.canSend) updateStatus(transferred)
    }

    private suspend fun updateStatus(transfer: PlaybackPresenter.Transfer?) {
        if (castJob?.isActive == true) return
        val command = castJob
        val response = runtime.request("cast.status", onFailure = ::showError) ?: return
        if (transferred !== transfer || castJob !== command) return
        mutable.update { it.remoteSnapshot(response).copy(error = null) }
        if (transfer != null && state.value.reportsProgress) playback.recordRemoteProgress(transfer, response.remotePosition())
    }

    fun start(deviceId: String) {
        if (!state.value.canSend || castJob?.isActive == true) return
        val current = playback.state.value
        val scene = current.scene
        if (scene !in setOf(PlaybackScene.VOD, PlaybackScene.IPTV)) {
            showError(CoreError("UNSUPPORTED_SCENE", "当前内容不支持投屏"))
            return
        }
        val transfer = playback.prepareTransfer() ?: return
        val request = transfer.request
        val media = request.child("source").takeIf { it.isNotEmpty() } ?: request
        val params = obj("deviceId" to deviceId, "scene" to scene?.wireName, "mediaUri" to media.text("engineUri", media.text("uri", media.text("url"))),
            "title" to current.target.text("title"), "startPositionMs" to if (scene == PlaybackScene.VOD) current.engine.positionMs else 0,
            "headers" to (media["engineHeaders"] ?: media["headers"]))
        castJob = runtime.launch {
            val response = runtime.request("cast.start", params, ::showError) ?: return@launch
            if (playback.prepareTransfer()?.engineRequestId != transfer.engineRequestId) {
                runtime.request("cast.control", obj("action" to "stop"), ::showError)
                return@launch
            }
            transferred = transfer
            playback.pause()
            mutable.update {
                it.copy(remote = obj("title" to current.target.text("title"), "deviceId" to deviceId),
                    remoteActive = true, remoteVisible = true, error = null, reportsProgress = true, lastConfirmedPositionMs = -1L)
                    .remoteSnapshot(response)
            }
            monitorRemote(transfer)
        }
    }

    fun openRemote() { if (state.value.remoteActive) mutable.update { it.copy(remoteVisible = true) } }
    fun leaveRemote() { mutable.update { it.copy(remoteVisible = false) } }
    fun play() = control("play")
    fun pause() = control("pause")
    fun seek(positionMs: Long) = control("seek", positionMs)
    fun transferBack(onTransferred: () -> Unit = {}) = control("transfer_back", onDone = onTransferred)
    fun end(onEnded: () -> Unit = {}) = control("stop", onDone = onEnded)

    private fun control(action: String, positionMs: Long? = null, onDone: () -> Unit = {}) {
        if (!state.value.remoteActive) return
        if (castJob?.isActive == true) {
            if (action == "seek") pendingSeekMs = positionMs
            return
        }
        castJob = runtime.launch {
            try {
                if (sendControl(action, positionMs)) onDone()
                while (state.value.remoteActive) {
                    val nextSeek = pendingSeekMs ?: break
                    pendingSeekMs = null
                    sendControl("seek", nextSeek)
                }
            } finally {
                pendingSeekMs = null
            }
        }
    }

    private suspend fun sendControl(action: String, positionMs: Long?): Boolean {
        val response = runtime.request("cast.control", obj("action" to action, "positionMs" to positionMs), ::showError) ?: return false
        val ending = action == "stop" || action == "transfer_back"
        mutable.update { it.remoteSnapshot(response).copy(remoteActive = !ending, remoteVisible = !ending && it.remoteVisible, error = null) }
        if (ending) {
            statusJob?.cancel()
            val transfer = transferred
            transferred = null
            val position = response.number("resumeLocalPositionMs", state.value.lastConfirmedPositionMs)
            if (transfer != null) playback.recordRemoteProgress(transfer, position)
            if (transfer != null && action == "transfer_back") playback.restartLocal(transfer, position.coerceAtLeast(0L))
            if (transfer != null && action == "stop" && playback.state.value.engine.requestId == transfer.engineRequestId) playback.stop()
        }
        return true
    }

    private fun monitorRemote(transfer: PlaybackPresenter.Transfer) {
        statusJob?.cancel()
        statusJob = runtime.launch {
            while (transferred === transfer) {
                delay(2500)
                updateStatus(transfer)
            }
        }
    }

    private fun CastState.remoteSnapshot(response: JsonObject): CastState {
        val details = response.child("castState")
        val device = response.child("device")
        val reports = details.progressCapability() ?: response.progressCapability() ?: device.progressCapability()
        val position = response.remotePosition()
        val snapshot = if (details.isNotEmpty()) JsonObject(remote + details) else remote.with(
            "state" to response.text("castState"), "deviceName" to device.text("name", remote.text("deviceName")),
        )
        return copy(
            remote = if (position >= 0L) snapshot.with("positionMs" to position) else snapshot.with("positionMs" to lastConfirmedPositionMs),
            reportsProgress = reports ?: reportsProgress,
            lastConfirmedPositionMs = if (position >= 0L) position else lastConfirmedPositionMs,
        )
    }

    private fun JsonObject.progressCapability(): Boolean? = when {
        field("reportsProgress") != null -> bool("reportsProgress", true)
        field("supportsProgress") != null -> bool("supportsProgress", true)
        else -> null
    }

    private fun JsonObject.remotePosition() = child("castState").number("positionMs", -1L)
        .takeIf { it >= 0L } ?: number("positionMs", -1L)

    fun startReceiver(deviceName: String) = runtime.launch {
        if (!state.value.canReceive) return@launch
        runtime.request("lan.start_receiver", obj("deviceName" to deviceName), ::showError)?.let { response ->
            receiverCommandGeneration = 0L
            receiverUri = ""
            mutable.update { it.copy(receiver = response, error = null) }
            startReceiverFeedbackLoop()
        }
    }
    fun stopReceiver() = runtime.launch {
        if (!state.value.canReceive) return@launch
        receiverFeedbackJob?.cancel()
        receiverFeedbackJob = null
        receiverCommandGeneration = 0L
        receiverUri = ""
        runtime.request("lan.stop_receiver", onFailure = ::showError) ?: return@launch
        mutable.update { it.copy(receiver = null, senderName = "") }
        playback.stopScene(PlaybackScene.RECEIVER)
    }
    fun handleIncomingCastCommand(event: JsonObject) {
        if (!state.value.canReceive) return
        val command = event.text("command")
        if (command != "set_uri" && playback.state.value.scene != PlaybackScene.RECEIVER) return
        val gen = event.number("commandGeneration", receiverCommandGeneration + 1)
        if (gen < receiverCommandGeneration) return
        receiverCommandGeneration = gen
        mutable.update {
            val sender = when {
                command == "stop" -> ""
                command == "set_uri" || event.field("senderName") != null || event.field("deviceName") != null ->
                    event.text("senderName", event.text("deviceName", "局域网设备"))
                else -> it.senderName
            }
            it.copy(senderName = sender)
        }
        when (command) {
            "set_uri" -> {
                onTakeover()
                receiverUri = event.text("uri")
                playback.playExternal(PlaybackScene.RECEIVER, obj("title" to event.text("title", "局域网投屏")), obj("uri" to receiverUri, "startPositionMs" to event.number("positionMs")))
            }
            "play" -> playback.play()
            "pause" -> playback.pause()
            "stop" -> {
                receiverUri = ""
                playback.stopScene(PlaybackScene.RECEIVER)
            }
            "seek" -> playback.seek(event.number("positionMs"))
        }
        publishReceiverFeedback()
    }
    fun publishReceiverFeedback() = runtime.launch {
        if (!state.value.canReceive || state.value.receiver == null) return@launch
        val snap = playback.state.value
        val active = snap.scene == PlaybackScene.RECEIVER
        val engine = snap.engine
        val transportState = when {
            !active -> "STOPPED"
            engine.phase.name == "PLAYING" -> "PLAYING"
            engine.phase.name == "PAUSED" -> "PAUSED_PLAYBACK"
            engine.phase.name == "BUFFERING" || engine.phase.name == "CONNECTING" || engine.phase.name == "WAITING_FIRST_FRAME" -> "TRANSITIONING"
            else -> "STOPPED"
        }
        runtime.request("lan.publish_receiver_feedback", obj(
            "commandGeneration" to receiverCommandGeneration,
            "transportState" to transportState,
            "positionMs" to if (active) engine.positionMs else 0L,
            "durationMs" to if (active) engine.durationMs else 0L,
            "uri" to if (active) receiverUri else "",
            "hasConfirmedFirstFrame" to (active && engine.hasConfirmedFirstFrame),
        ))
    }
    private fun startReceiverFeedbackLoop() {
        receiverFeedbackJob?.cancel()
        receiverFeedbackJob = runtime.launch {
            while (state.value.receiver != null) {
                delay(2000)
                if (playback.state.value.scene == PlaybackScene.RECEIVER) publishReceiverFeedback()
            }
        }
    }
    fun submitSearchTextToTv(endpointUrl: String, text: String, onResult: (Boolean, String) -> Unit) = runtime.launch {
        if (text.isBlank()) {
            onResult(false, "请输入搜索内容")
            return@launch
        }
        val result = withContext(Dispatchers.IO) { postSearchText(endpointUrl, text) }
        onResult(result.first, result.second)
    }

    internal fun postSearchText(
        endpointUrl: String,
        text: String,
        openConnection: (URI) -> HttpURLConnection = { it.toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection },
    ): Pair<Boolean, String> {
        val supplied = validLanEndpoint(endpointUrl) ?: return false to "请输入有效的局域网 HTTP 地址"
        val token = supplied.fragment?.takeIf { supplied.path == "/search-input" && it.isNotBlank() }
        val endpoint = if (token == null) supplied else supplied.resolve("/api/search-input")
        val submission = obj("text" to text, "submissionId" to UUID.randomUUID().toString())
        val body = if (token == null) submission else submission.with("token" to token)
        return try {
            val connection = openConnection(endpoint)
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Origin", "${endpoint.scheme}://${endpoint.rawAuthority}")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                val status = connection.responseCode
                if (status in 200..299) true to "已发送到电视" else false to "电视接收失败（HTTP $status）"
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            false to "无法连接电视，请检查局域网连接"
        }
    }

    private fun validLanEndpoint(value: String): URI? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (uri.scheme != "http" || uri.userInfo != null || (uri.port != -1 && uri.port !in 1..65535)) return null
        val host = uri.host?.removeSurrounding("[", "]") ?: return null
        val literal = if (':' in host) {
            if ('%' in host) return null
            host
        } else {
            val octets = host.split('.')
            if (octets.size != 4 || octets.any { octet -> octet.toIntOrNull()?.takeIf { it in 0..255 } == null }) return null
            host
        }
        val address = runCatching { InetAddress.getByName(literal) }.getOrNull() ?: return null
        val uniqueLocal = address.address.size == 16 && (address.address[0].toInt() and 0xFE) == 0xFC
        return uri.takeIf { host == "127.0.0.1" || address.isSiteLocalAddress || address.isLinkLocalAddress || uniqueLocal }
    }

    fun startSearchInput(routeId: String, mode: String) = runtime.launch {
        stopSearchInputInternal()
        runtime.request("lan.start_search_input", obj("routeId" to routeId, "mode" to mode), ::showError)?.let { session ->
            mutable.update { it.copy(searchInputSession = session.with("routeId" to routeId, "mode" to mode), error = null) }
        }
    }
    fun stopSearchInput() = runtime.launch { stopSearchInputInternal() }
    private suspend fun stopSearchInputInternal() {
        val current = state.value.searchInputSession ?: return
        val sessionId = current.text("sessionId")
        mutable.update { it.copy(searchInputSession = null) }
        if (sessionId.isNotEmpty()) runtime.request("lan.stop_search_input", obj("sessionId" to sessionId))
    }
    fun handleSearchInputAccepted(event: JsonObject) {
        val session = state.value.searchInputSession ?: return
        val routeMatches = event.text("routeId").let { it.isEmpty() || it == session.text("routeId") }
        val modeMatches = event.text("mode").let { it.isEmpty() || it == session.text("mode") }
        if (!routeMatches || !modeMatches) return
        val submissionId = event.text("submissionId")
        val previousId = state.value.lastAcceptedSearchInput?.text("submissionId")
        if (submissionId.isNotEmpty() && submissionId == previousId) return
        mutable.update { it.copy(lastAcceptedSearchInput = event) }
    }
    fun consumeSearchInputAccepted(submissionId: String) {
        mutable.update { current ->
            if (current.lastAcceptedSearchInput?.text("submissionId") == submissionId || submissionId.isEmpty()) {
                current.copy(lastAcceptedSearchInput = null)
            } else current
        }
    }
    private fun showError(error: CoreError) { mutable.update { it.copy(error = error) } }
}
