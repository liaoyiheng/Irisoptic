package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val followedAnchors: List<JsonObject> = emptyList(),
    val favoriteChannels: List<JsonObject> = emptyList(),
    val searchHistory: List<JsonObject> = emptyList(),
    val libraryRevision: Long = 0L,
)

class LibraryPresenter internal constructor(
    private val runtime: FeatureRuntime,
    private val playback: PlaybackPresenter,
    private val onSourceDetailResolved: (String, JsonObject) -> Unit = { _, _ -> },
) {
    private val mutable = MutableStateFlow(LibraryState())
    val state = mutable.asStateFlow()
    private var historyJob: Job? = null
    private var historyGeneration = 0L
    private var loadMoreHistoryJob: Job? = null
    private var favoritesJob: Job? = null
    private var clearJob: Job? = null
    private var resumeJob: Job? = null
    private var pendingEpisodes: LibraryResumeOutcome.EpisodeChoices? = null
    private var anchorsJob: Job? = null
    private var channelsJob: Job? = null
    private var searchJob: Job? = null
    private var favoritesGeneration = 0L
    private val writes = Mutex()

    private fun write(block: suspend () -> Unit) = runtime.launch {
        writes.withLock { block() }
    }

    private fun revised() = mutable.update { it.copy(libraryRevision = it.libraryRevision + 1) }

    fun refresh() {
        refreshHistory()
        refreshFavorites()
    }

    fun refreshFollowedAnchors() {
        anchorsJob?.cancel()
        anchorsJob = readItems({ followedAnchors() }) { copy(followedAnchors = it) }
    }

    fun followAnchor(platform: String, roomId: String, anchorName: String, avatar: String? = null, title: String? = null) {
        mutate(::refreshFollowedAnchors) { this.followAnchor(platform, roomId, anchorName, avatar, title) }
    }

    fun unfollowAnchor(platform: String, roomId: String) {
        mutate(::refreshFollowedAnchors) { this.unfollowAnchor(platform, roomId) }
    }

    fun refreshFavoriteChannels() {
        channelsJob?.cancel()
        channelsJob = readItems({ favoriteChannels() }) { copy(favoriteChannels = it) }
    }

    fun favoriteChannel(channelId: String, name: String, group: String? = null, logo: String? = null, url: String? = null) {
        mutate(::refreshFavoriteChannels) { this.favoriteChannel(channelId, name, group, logo, url) }
    }

    fun unfavoriteChannel(channelId: String) {
        mutate(::refreshFavoriteChannels) { this.unfavoriteChannel(channelId) }
    }

    fun refreshSearchHistory(limit: Int? = null) {
        searchJob?.cancel()
        searchJob = readItems({ searchHistory(limit) }) { copy(searchHistory = it) }
    }

    fun addSearchHistory(keyword: String) {
        mutate({ refreshSearchHistory() }) { this.addSearchHistory(keyword) }
    }

    fun removeSearchHistory(keyword: String) {
        mutate({ refreshSearchHistory() }) { this.removeSearchHistory(keyword) }
    }

    fun clearSearchHistory() {
        mutate({ refreshSearchHistory() }) { this.clearSearchHistory() }
    }

    private fun readItems(
        read: suspend IrisCoreGateway.() -> CoreCallResult,
        apply: LibraryState.(List<JsonObject>) -> LibraryState,
    ) = runtime.launch {
        when (val result = runtime.gateway.read()) {
            is CoreCallResult.Success -> {
                val items = runtime.offMain { result.data.asObject().items("items") }
                mutable.update { it.apply(items).copy(libraryRevision = it.libraryRevision + 1) }
            }
            // Older and preview gateways may not expose these optional collections.
            is CoreCallResult.Failure -> if (result.error.code != "UNKNOWN_METHOD") runtime.notify(result)
        }
    }

    private fun mutate(refresh: () -> Unit, write: suspend IrisCoreGateway.() -> CoreCallResult) {
        runtime.launch {
            writes.withLock {
                val result = runtime.gateway.write()
                if (result is CoreCallResult.Success) {
                    revised()
                    refresh()
                } else runtime.notify(result)
            }
        }
    }

    fun refreshHistory() {
        val generation = ++historyGeneration
        historyJob?.cancel()
        loadMoreHistoryJob?.cancel()
        mutable.update { it.copy(refreshing = true) }
        historyJob = runtime.launch {
            try {
                val (response, drama, anime) = coroutineScope {
                    val history = async { runtime.request("library.watch_history", obj("limit" to 50)) }
                    val drama = async { runtime.request("library.continue_watching", obj("scope" to "drama", "limit" to 12)) }
                    val anime = async { runtime.request("library.continue_watching", obj("scope" to "anime", "limit" to 12)) }
                    Triple(history.await(), drama.await(), anime.await())
                }
                if (generation != historyGeneration) return@launch
                mutable.update { it.copy(libraryRevision = it.libraryRevision + 1, history = response?.items("items") ?: it.history, hasMoreHistory = response?.bool("hasMore") ?: it.hasMoreHistory,
                    dramaContinue = drama?.items("items") ?: it.dramaContinue, animeContinue = anime?.items("items") ?: it.animeContinue) }
            } finally {
                if (generation == historyGeneration) mutable.update { it.copy(refreshing = false) }
            }
        }
    }

    fun loadMoreHistory() {
        val current = state.value
        if (current.refreshing || loadMoreHistoryJob?.isActive == true || !current.hasMoreHistory) return
        val last = current.history.lastOrNull() ?: return
        loadMoreHistoryJob = runtime.launch {
            val params = obj("cursorUpdatedAtMs" to last.number("updatedAtMs"), "cursorKey" to last.child("mediaKey"), "limit" to 50)
            val response = runtime.request("library.watch_history", params) ?: return@launch
            mutable.update {
                if (!it.hasMoreHistory || it.history.lastOrNull() != last) return@update it
                it.copy(libraryRevision = it.libraryRevision + 1, history = (it.history + response.items("items")).distinctBy { row -> row.child("mediaKey") }, hasMoreHistory = response.bool("hasMore"))
            }
        }
    }

    fun refreshFavorites() {
        // IrisAppContainer routes non-watch library_changed events here.
        refreshFollowedAnchors()
        refreshFavoriteChannels()
        refreshSearchHistory()
        val generation = ++favoritesGeneration
        favoritesJob?.cancel()
        favoritesJob = runtime.launch {
            val catalog = runtime.request("library.list_catalog_favorites")
            val source = runtime.request("library.list_source_favorites")
            if (generation != favoritesGeneration) return@launch
            mutable.update { it.copy(libraryRevision = it.libraryRevision + 1, catalogFavorites = catalog?.items("items") ?: it.catalogFavorites, sourceFavorites = source?.items("items") ?: it.sourceFavorites) }
        }
    }

    fun setCatalogFavorite(item: JsonObject, desired: Boolean) = write {
        runtime.request("library.set_catalog_favorite", obj("key" to item.child("key"), "title" to item.text("title"), "posterUrl" to item["posterUrl"], "desired" to desired)) ?: return@write
        revised()
        refreshFavorites()
        runtime.toast(if (desired) "已收藏作品" else "已取消作品收藏", "success")
    }

    fun setSourceFavorite(item: JsonObject, desired: Boolean) = write {
        val key = MediaKey.fromJson(item.child("mediaKey")).toJson()
        runtime.request("library.set_source_favorite", obj("mediaKey" to key, "title" to item.text("title"),
            "posterUrl" to item["posterUrl"], "remarks" to item["remarks"], "siteName" to item["siteName"], "packName" to item["packName"], "desired" to desired)) ?: return@write
        revised()
        refreshFavorites()
        runtime.toast(if (desired) "已收藏片源" else "已取消片源收藏", "success")
    }

    fun cancelResume() {
        resumeJob?.cancel()
        resumeJob = null
        pendingEpisodes = null
    }

    fun resume(record: JsonObject) {
        val operation = startResume(record)
        runtime.launch {
            when (val result = operation.await()) {
                is LibraryResumeOutcome.Failed -> runtime.onError(CoreError(result.code, result.message))
                is LibraryResumeOutcome.EpisodeChoices -> {
                    dismissEpisodes(result)
                    runtime.toast("有多条同名分集，请在详情中选择线路", "info")
                }
                else -> Unit
            }
        }
    }

    suspend fun resumeAndAwait(record: JsonObject): LibraryResumeOutcome {
        currentCoroutineContext().ensureActive()
        val resume = startResume(record)
        try {
            return resume.await()
        } finally {
            resume.cancel()
        }
    }

    private fun startResume(record: JsonObject): Deferred<LibraryResumeOutcome> {
        cancelResume()
        return runtime.scope.async { resolveResume(record) }.also { resumeJob = it }
    }

    fun dismissEpisodes(choices: LibraryResumeOutcome.EpisodeChoices) {
        if (pendingEpisodes === choices) pendingEpisodes = null
    }

    suspend fun chooseEpisodeAndAwait(
        choices: LibraryResumeOutcome.EpisodeChoices, candidate: JsonObject,
    ): LibraryResumeOutcome {
        currentCoroutineContext().ensureActive()
        if (pendingEpisodes !== choices || playback.selectionGeneration != choices.generation ||
            candidate !in choices.candidates) return LibraryResumeOutcome.Failed("选集请求已过期")
        pendingEpisodes = null
        val selection = runtime.scope.async { playback.selectAndAwait(choices.targetFor(candidate)) }
        resumeJob = selection
        return try { selection.await() } finally { selection.cancel() }
    }

    private suspend fun resolveResume(record: JsonObject): LibraryResumeOutcome {
        val generation = playback.selectionGeneration
        val media = MediaKey.fromJson(record.child("mediaKey"))
        if (listOf(media.configId, media.siteKey, media.itemId).any(String::isBlank)) return invalidResume()
        val key = obj("configId" to media.configId, "siteKey" to media.siteKey, "itemId" to media.itemId)
        var failure: CoreError? = null
        val response = runtime.request("playback.resume_history", obj("mediaKey" to key)) { failure = it }
        currentCoroutineContext().ensureActive()
        if (generation != playback.selectionGeneration) return LibraryResumeOutcome.Failed("播放请求已替换")
        if (response == null) return historyFailure(failure?.code.orEmpty(), failure?.message.orEmpty())
        val detail = response.child("detail")
        val normalized = JsonObject(detail.child("card") + detail).with(
            "mediaKey" to media.toJson(), "lines" to detail.items("lines").map { it.asPlaybackLine() },
        )
        if (detail.isNotEmpty()) onSourceDetailResolved("${media.configId}:${media.siteKey}:${media.itemId}", normalized)
        val base = record.historyTarget(key)
        val outcome = response.text("outcome")
        if (outcome == "episodeChoices") {
            val candidates = response.items("candidates")
            if (candidates.isEmpty() || !candidates.all { it.validHistoryEpisode() }) return invalidResume()
            return LibraryResumeOutcome.EpisodeChoices(candidates, base, normalized, generation)
                .also { pendingEpisodes = it }
        }
        val matched = response.child("matchedTarget")
        val selection = response.child("playback")
        if (outcome !in setOf("media", "needsParser", "fileChoices", "needsAuth") ||
            MediaKey.fromJson(matched.child("mediaKey")) != media || !matched.validHistoryEpisode() ||
            selection.isEmpty() || selection.text("outcome", outcome) != outcome) return invalidResume()
        val target = JsonObject(base + matched)
        return playback.selectAndAwait(target, selection.with("outcome" to outcome))
    }

    private fun invalidResume() = LibraryResumeOutcome.Failed("续播信息不完整，请重新选择片源", "INVALID_INPUT")

    fun removeHistory(key: MediaKey) = write {
        val result = runtime.gateway.removeWatchHistory(key.configId, key.siteKey, key.itemId)
        if (result is CoreCallResult.Failure) {
            runtime.notify(result)
            return@write
        }
        revised()
        refreshHistory()
        runtime.toast("已删除播放记录", "info")
    }
    fun requestClearHistory() { mutable.update { it.copy(confirmClearHistory = true) } }
    fun cancelClearHistory() { mutable.update { it.copy(confirmClearHistory = false) } }
    fun confirmClearHistory() {
        if (!state.value.confirmClearHistory || clearJob?.isActive == true) return
        cancelClearHistory()
        clearJob = write {
            val result = runtime.gateway.clearWatchHistory()
            if (result is CoreCallResult.Failure) {
                runtime.notify(result)
                return@write
            }
            revised()
            refreshHistory()
            runtime.toast("已清空全部播放历史", "info")
        }
    }
}
