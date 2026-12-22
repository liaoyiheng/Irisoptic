package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.serialization.json.JsonObject

const val HISTORY_THUMBNAIL_DIRECTORY = "history-thumbnails"

data class PlaybackThumbnailCheckpoint(
    val engineRequestId: Long,
    val positionMs: Long,
    val mediaKey: MediaKey,
    val lineKey: String,
    val episodeKey: String,
    val checkpointId: String,
) {
    fun storageKeyParts() = arrayOf(mediaKey.configId, mediaKey.siteKey, mediaKey.itemId, lineKey, episodeKey, checkpointId)
}

fun interface PlaybackThumbnailCapture {
    suspend fun capture(checkpoint: PlaybackThumbnailCheckpoint): String?
}

internal fun PlaybackThumbnailCapture.saveFirstFrame(
    runtime: FeatureRuntime, load: PlaybackLoad, target: JsonObject, position: Long,
    isCurrent: () -> Boolean, onThumbnailBound: () -> Unit,
) = runtime.launch {
    val history = runtime.request("library.watch_history", obj("limit" to 12), onFailure = {}) ?: return@launch
    val record = history.items("items").firstOrNull {
        it.child("mediaKey") == target.child("mediaKey") && it.text("episodeKey") == target.text("episodeKey") &&
            it.text("lineKey") == target.text("lineKey") && it.number("positionMs") == position
    } ?: return@launch
    val checkpointId = record.text("checkpointId")
    if (!isCurrent() || checkpointId.isBlank()) return@launch
    val checkpoint = PlaybackThumbnailCheckpoint(load.engineId, position, MediaKey.fromJson(record.child("mediaKey")),
        record.text("lineKey"), record.text("episodeKey"), checkpointId)
    val ref = capture(checkpoint) ?: return@launch
    if (!isCurrent()) return@launch
    val result = runtime.request("playback.bind_thumb", obj("mediaKey" to checkpoint.mediaKey.toJson(), "lineKey" to checkpoint.lineKey,
        "episodeKey" to checkpoint.episodeKey, "checkpointId" to checkpoint.checkpointId, "thumbRef" to ref, "thumbPositionMs" to position), onFailure = {})
    if (result?.bool("bound") == true) onThumbnailBound()
}
