package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import java.net.URI

enum class PlaybackScene(val wireName: String) { VOD("vod"), LIVE("platform_live"), IPTV("iptv"), RECEIVER("receiver") }

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
)

internal class PlaybackFlows {
    private val full = MutableStateFlow(PlaybackState())
    private val timeline = MutableStateFlow(PlaybackProgress())
    private val stable = MutableStateFlow(full.value.withoutTelemetry())
    private val torrent = MutableStateFlow<JsonObject?>(null)
    val state = full.asStateFlow()
    val progress = timeline.asStateFlow()
    val stableState = stable.asStateFlow()
    val torrentStats = torrent.asStateFlow()

    @Synchronized
    fun update(transform: (PlaybackState) -> PlaybackState) {
        val next = transform(full.value)
        val engine = next.engine
        full.value = if (engine.phase.acceptsTorrentStats) next else next.copy(torrentStats = null)
        timeline.value = PlaybackProgress(engine.positionMs, engine.durationMs, engine.stats.bufferedDurationMs ?: 0L)
        torrent.value = full.value.torrentStats
        stable.value = full.value.withoutTelemetry()
    }

    private fun PlaybackState.withoutTelemetry() = copy(
        engine = engine.copy(positionMs = 0L, stats = engine.stats.copy(bufferedDurationMs = 0L)),
        torrentStats = null,
    )
}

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
    val resumedFromMs: Long? = null,
    val sharePasswordRequirement: JsonObject? = null,
    val sniffRequest: PlaybackSniffRequest? = null,
    val sniffCancelled: Boolean = false,
    val historyAttempt: Long? = null,
    val torrentStats: JsonObject? = null,
) {
    val isHardwareProtectedSurface: Boolean get() = engine.isHardwareProtectedSurface
    val surfaceMode: VideoSurfaceMode get() = engine.surfaceMode
    val surfaceProtectionReason: String? get() = engine.surfaceProtectionReason
    val autoFallbackToMpv: Boolean get() = engine.autoFallbackToMpv
    val diagnosticDetail: String? get() = engine.diagnosticDetail
}

internal val PlaybackPhase.acceptsTorrentStats: Boolean
    get() = this != PlaybackPhase.IDLE && this != PlaybackPhase.ENDED && this != PlaybackPhase.FAILED

internal fun PlaybackLoad.ownsTorrentStats(event: JsonObject, previousStats: JsonObject?): Boolean {
    if (!tracksVodHistory || coreId <= 0L) return false
    if (event.field("requestId") != null) return event.number("requestId") == coreId
    val task = event.text("taskId")
    return task.isNotBlank() && (task == request.text("proxyTaskId") || task == previousStats?.text("taskId"))
}

internal fun JsonObject.isLocalFile() = text("delivery") == "local_file"

internal fun SeekWindow.toJson() = obj("startMs" to startMs, "endMs" to endMs)

internal fun localVtt(uri: String, label: String): SubtitleSpec? {
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
    val path = parsed.path?.takeIf { it.isNotBlank() } ?: return null
    when (parsed.scheme) {
        "content" -> if (parsed.authority.isNullOrBlank()) return null
        "file" -> if (parsed.authority != null || !path.endsWith(".vtt", ignoreCase = true)) return null
        else -> return null
    }
    return SubtitleSpec("local-vtt", label, uri, "text/vtt")
}

internal fun JsonObject.playbackSpec(id: Long, scene: PlaybackScene, start: Long): PlaybackMediaSpec {
    val media = child("source").takeIf { it.isNotEmpty() } ?: this
    val uri = media.text("engineUri", media.text("uri", media.text("url")))
    val delivery = wireEnum(media.text("delivery"), DeliveryMode.DIRECT)
    val formatHint = media.text("formatHint")
    val format = wireEnum(formatHint, MediaFormatHint.AUTO)
    val audioOnly = bool("audioOnly") || format == MediaFormatHint.AUDIO ||
        formatHint.startsWith("audio/", ignoreCase = true) || isAudioUri(uri)
    val headerFields = media.child("engineHeaders").takeIf { it.isNotEmpty() } ?: media.child("headers")
    val headers = headerFields.keys.associateWith { headerFields.text(it) }
    val subtitles = if (delivery == DeliveryMode.LOCAL_FILE) {
        listOfNotNull(localVtt(text("subtitleUri"), text("subtitleLabel", "外挂字幕")))
    } else items("subtitles").mapIndexed { index, subtitle ->
        SubtitleSpec(subtitle.text("id", "subtitle-$index"), subtitle.text("label"), subtitle.text("uri"),
            subtitle.text("mimeType").ifBlank { null }, subtitle.text("language").ifBlank { null })
    }
    return PlaybackMediaSpec(id, uri, delivery, format, headers, start, scene != PlaybackScene.VOD,
        subtitles, audioOnly = audioOnly, requireProtectedSurface = media.bool("requireProtectedSurface", bool("requireProtectedSurface")))
}

private val audioExtensions = setOf("mp3", "flac", "aac", "m4a", "ogg", "opus", "wav", "wma")

private fun isAudioUri(uri: String): Boolean {
    val filename = uri.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return filename.substringAfterLast('.', "").lowercase() in audioExtensions
}

private inline fun <reified T : Enum<T>> wireEnum(value: String, fallback: T): T = enumValues<T>().firstOrNull {
    it.name.replace("_", "").equals(value.replace("_", "").replace("-", ""), ignoreCase = true)
} ?: fallback

internal data class PlaybackLoad(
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
    val alias = playbackRequestAlias(coreId, request.text("proxyTaskId", request.child("source").text("proxyTaskId")))
    val tracksVodHistory = scene == PlaybackScene.VOD && !request.isLocalFile()
}

internal fun PlaybackPresenter.playPreview(
    runtime: FeatureRuntime, load: PlaybackLoad, start: Long, isCurrent: () -> Boolean,
) = runtime.launch {
    delay(125)
    val seek = SeekWindow(0, 1_440_000).takeIf { load.scene == PlaybackScene.VOD }
    acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(load.engineId, start, seek?.endMs ?: 0, seek))
    acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(load.engineId))
    acceptEngineEvent(PlayerEngineEvent.StateChanged(load.engineId, PlaybackPhase.PLAYING))
    while (isCurrent()) {
        delay(1000)
        val snapshot = state.value.engine
        if (snapshot.isPlaying && seek != null) {
            val position = (snapshot.positionMs + (1000 * snapshot.playbackSpeed).toLong()).coerceAtMost(seek.endMs)
            acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(load.engineId, position, seek.endMs, seek))
            if (position == seek.endMs) { acceptEngineEvent(PlayerEngineEvent.Ended(load.engineId)); break }
        }
    }
}

internal suspend fun PlaybackFlows.loadPreferences(runtime: FeatureRuntime, switch: (PlayerEngineKind) -> Unit) {
    runtime.request("settings.get_auto_next")?.let { value -> update { it.copy(autoNext = value.bool("enabled", true)) } }
    runtime.request("settings.get", obj("key" to "always_show_playback_info"))?.let { value ->
        update { it.copy(showInformation = value.text("value") == "true") }
    }
    when (runtime.request("settings.get", obj("key" to "default_player_engine"))?.text("value")) {
        "EXO" -> switch(PlayerEngineKind.EXO)
        "MPV" -> switch(PlayerEngineKind.MPV)
    }
}
