package app.irisoptic.featurestate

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
