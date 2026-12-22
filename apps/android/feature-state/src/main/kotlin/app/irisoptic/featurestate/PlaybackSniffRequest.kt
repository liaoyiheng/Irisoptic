package app.irisoptic.featurestate

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

class PlaybackSniffRequest internal constructor(
    val pageUrl: String,
    val navigationHeaders: JsonObject,
    internal val requestId: Long,
    internal val loadToken: JsonPrimitive,
    internal val resumePosition: Long?,
)

enum class PlaybackSniffFormat(internal val wireName: String) { HLS("hls"), MP4("mp4") }

sealed interface PlaybackSniffResult {
    class Confirmed(val url: String, val format: PlaybackSniffFormat, val headers: Map<String, String>) : PlaybackSniffResult
    enum class Failure : PlaybackSniffResult { PAGE_LOAD, NO_MEDIA }
    data object Cancelled : PlaybackSniffResult
}

internal fun PlaybackSniffResult.params(request: PlaybackSniffRequest): JsonObject = when (this) {
    is PlaybackSniffResult.Confirmed -> obj(
        "requestId" to request.requestId, "loadToken" to request.loadToken, "outcome" to "success",
        "url" to url, "format" to format.wireName, "headers" to JsonObject(headers.mapValues { JsonPrimitive(it.value) }),
    )
    is PlaybackSniffResult.Failure ->
        obj("requestId" to request.requestId, "loadToken" to request.loadToken, "outcome" to "failed")
    PlaybackSniffResult.Cancelled ->
        obj("requestId" to request.requestId, "loadToken" to request.loadToken, "outcome" to "cancelled")
}

internal fun JsonObject.confirmedMedia(request: PlaybackSniffRequest, format: PlaybackSniffFormat): JsonObject? {
    if (text("outcome") != "media" || this["loadToken"] != request.loadToken) return null
    val play = child("playRequest")
    val id = play["requestId"] as? JsonPrimitive
    if (id == null || id.isString || id.longOrNull != request.requestId) return null
    if (play.text("engineUri").isBlank() || play.text("formatHint") != format.wireName) return null
    val delivery = play.text("delivery")
    if (delivery != "loopbackProxy" && delivery != "direct") return null
    if (delivery == "loopbackProxy" && play.text("proxyTaskId").isBlank()) return null
    if (format == PlaybackSniffFormat.HLS && delivery != "loopbackProxy") return null
    // The shared delivery owns engineHeaders. The ordinary loader also accepts legacy upstream headers.
    return JsonObject(play - "headers")
}
