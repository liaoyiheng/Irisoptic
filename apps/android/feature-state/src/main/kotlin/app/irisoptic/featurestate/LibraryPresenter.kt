package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

data class LibraryState(
    val catalogFavorites: List<JsonObject> = emptyList(),
    val sourceFavorites: List<JsonObject> = emptyList(),
    val dramaContinue: List<JsonObject> = emptyList(),
    val animeContinue: List<JsonObject> = emptyList(),
    val history: List<JsonObject> = emptyList(),
    val hasMoreHistory: Boolean = false,
    val confirmClearHistory: Boolean = false,
    val refreshing: Boolean = false,
)

class LibraryPresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(LibraryState())
    val state = mutable.asStateFlow()
    private var historyJob: Job? = null
    private var favoritesJob: Job? = null
    private var clearJob: Job? = null
    private var resumeJob: Job? = null
    private var resumeGeneration = 0L

    fun refreshHistory() {
        historyJob?.cancel()
        mutable.update { it.copy(refreshing = true) }
        historyJob = runtime.launch {
            try {
                val response = runtime.request("library.watch_history", obj("limit" to 50))
                val drama = runtime.request("library.continue_watching", obj("scope" to "drama", "limit" to 12))
                val anime = runtime.request("library.continue_watching", obj("scope" to "anime", "limit" to 12))
                mutable.update { it.copy(history = response?.items("items") ?: it.history, hasMoreHistory = response?.bool("hasMore") ?: it.hasMoreHistory,
                    dramaContinue = drama?.items("items") ?: it.dramaContinue, animeContinue = anime?.items("items") ?: it.animeContinue) }
            } finally {
                mutable.update { it.copy(refreshing = false) }
            }
        }
    }

    fun loadMoreHistory() {
        if (historyJob?.isActive == true || !state.value.hasMoreHistory) return
        val last = state.value.history.lastOrNull() ?: return
        historyJob = runtime.launch {
            runtime.request("library.watch_history", obj("cursorUpdatedAtMs" to last.number("updatedAtMs"), "cursorKey" to last.child("mediaKey"), "limit" to 50))?.let { response ->
                mutable.update { it.copy(history = (it.history + response.items("items")).distinctBy { row -> row.child("mediaKey") }, hasMoreHistory = response.bool("hasMore")) }
            }
        }
    }

    fun refreshFavorites() {
        favoritesJob?.cancel()
        favoritesJob = runtime.launch {
            val catalog = runtime.request("library.list_catalog_favorites")
            val source = runtime.request("library.list_source_favorites")
            mutable.update { it.copy(catalogFavorites = catalog?.items("items") ?: it.catalogFavorites, sourceFavorites = source?.items("items") ?: it.sourceFavorites) }
        }
    }

    fun setCatalogFavorite(item: JsonObject, desired: Boolean) = runtime.launch {
        runtime.request("library.set_catalog_favorite", obj("key" to item.child("key"), "title" to item.text("title"), "posterUrl" to item["posterUrl"], "desired" to desired)) ?: return@launch
        refreshFavorites()
        runtime.toast(if (desired) "已收藏作品" else "已取消作品收藏", "success")
    }

    fun setSourceFavorite(item: JsonObject, desired: Boolean) = runtime.launch {
        val key = MediaKey.fromJson(item.child("mediaKey")).toJson()
        runtime.request("library.set_source_favorite", obj("mediaKey" to key, "title" to item.text("title"),
            "posterUrl" to item["posterUrl"], "remarks" to item["remarks"], "siteName" to item["siteName"], "packName" to item["packName"], "desired" to desired)) ?: return@launch
        refreshFavorites()
        runtime.toast(if (desired) "已收藏片源" else "已取消片源收藏", "success")
    }

    fun cancelResume() {
        resumeGeneration++
        resumeJob?.cancel()
        resumeJob = null
    }

    fun resume(record: JsonObject) {
        cancelResume()
        val gen = resumeGeneration
        val key = MediaKey.fromJson(record.child("mediaKey")).toJson()
        val scope = record.text("historyScope", "drama")
        resumeJob = runtime.launch {
            val detail = runtime.request("source_pack.site_detail", obj("mediaKey" to key))?.child("detail") ?: return@launch
            if (gen != resumeGeneration) return@launch
            val line = detail.items("lines").find { it.text("lineKey", it.text("key")) == record.text("lineKey") }
            val episode = line?.items("episodes")?.find { it.text("episodeKey", it.text("key")) == record.text("episodeKey") }
            if (episode == null) {
                runtime.onError(CoreError("EPISODE_UNAVAILABLE", "原线路或剧集已失效，请重新选集"))
                return@launch
            }
            playback.select(obj("mediaKey" to key, "lineKey" to record.text("lineKey"),
                "lineName" to record.text("lineName", line.text("name")), "episodeKey" to record.text("episodeKey"),
                "episodeName" to record.text("episodeName", episode.text("name")), "title" to record.text("title"),
                "siteName" to record.field("siteName"), "posterUrl" to record.field("posterUrl"), "historyScope" to scope,
                "episodeToken" to (episode.field("episodeToken") ?: episode["token"]), "startPositionMs" to record.number("positionMs"),
                "nextEpisode" to line.items("episodes").dropWhile { it != episode }.drop(1).firstOrNull()?.asPlaybackEpisode()))
        }
    }

    fun removeHistory(key: MediaKey) = runtime.launch {
        runtime.notify(runtime.gateway.removeWatchHistory(key.configId, key.siteKey, key.itemId))
        refreshHistory()
    }
    fun requestClearHistory() { mutable.update { it.copy(confirmClearHistory = true) } }
    fun cancelClearHistory() { mutable.update { it.copy(confirmClearHistory = false) } }
    fun confirmClearHistory() {
        if (!state.value.confirmClearHistory || clearJob?.isActive == true) return
        cancelClearHistory()
        clearJob = runtime.launch {
            runtime.notify(runtime.gateway.clearWatchHistory())
            refreshHistory()
            runtime.toast("已清空全部播放历史", "info")
        }
    }
}
