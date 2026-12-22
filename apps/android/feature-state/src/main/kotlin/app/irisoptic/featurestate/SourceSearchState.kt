package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.serialization.json.JsonObject

data class SourceSearchState(
    val pack: JsonObject = obj(),
    val rawQuery: String = "",
    val pendingQuery: String? = null,
    val requestId: Long? = null,
    val searching: Boolean = false,
    val siteResults: List<JsonObject> = emptyList(),
    val detail: JsonObject? = null,
    val detailKey: MediaKey? = null,
    val loadingDetail: Boolean = false,
    val detailError: CoreError? = null,
    val installingPack: Boolean = false,
    val selection: JsonObject? = null,
    val auth: JsonObject? = null,
    val files: List<JsonObject> = emptyList(),
    val parserUrl: String? = null,
    val detailSeed: JsonObject? = null,
    val detailCache: Map<String, JsonObject> = emptyMap(),
    val packRevision: Long = 0L,
    val sharePasswordRequirement: JsonObject? = null,
) {
    fun siteTier(siteKey: String): Int? {
        fun List<JsonObject>.tier() = firstOrNull {
            it.text("siteKey").ifBlank { it.text("key") } == siteKey
        }?.text("tier")?.toIntOrNull()
        return siteResults.tier() ?: pack.items("sites").tier()
    }

    fun sourceDetailFor(detailKey: String): JsonObject? = detailCache[detailKey]

    fun cacheDetail(detailKey: String, detail: JsonObject): SourceSearchState {
        val mediaKey = detail.child("mediaKey").takeIf { it.isNotEmpty() }?.let { MediaKey.fromJson(it) }
        return copy(
            sharePasswordRequirement = null, detail = detail, detailKey = mediaKey, loadingDetail = false, detailError = null,
            detailSeed = detailSeed.takeIf { mediaKey != null && mediaKey == this.detailKey },
            detailCache = detailCache.withCachedDetail(detailKey, detail, 24),
        )
    }
}
