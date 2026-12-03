package app.irisoptic.featurestate

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey

internal class IrisSearchDetailOps(
    private val host: IrisViewModelHost,
) {
    private val searchLock = Any()
    private var searchJob: Job? = null

    fun updateSearchQuery(query: String) {
        host.updateState { it.copy(searchQuery = query) }
    }

    fun search(keyword: String) {
        val trimmed = keyword.trim()
        val job = synchronized(searchLock) {
            searchJob?.cancel()
            searchJob = null
            if (trimmed.isEmpty()) {
                host.updateState { it.copy(searchQuery = trimmed, searchResults = emptyList(), isSearching = false) }
                return
            }
            host.updateState { it.copy(searchQuery = trimmed) }
            val activeCore = host.core ?: return
            host.scope.launch(host.ioDispatcher, start = CoroutineStart.LAZY) {
                runSearch(activeCore, trimmed)
            }.also { searchJob = it }
        }
        job.start()
    }

    private suspend fun runSearch(activeCore: FfiIrisCoreInterface, trimmed: String) {
        val job = currentCoroutineContext().job
        val searchableSites = host.currentState.activeSites
            .filter { site ->
                site.enabled &&
                    site.searchable &&
                    !site.isUnplayableSite() &&
                    !host.sessionFailedSiteKeys.contains(site.key)
            }
            .sortedBy { it.searchSortRank() }
        if (searchableSites.isEmpty()) {
            updateSearchState(job) {
                it.copy(
                    isSearching = false,
                    searchResults = emptyList(),
                    statusMessage = "暂无可搜索的启用站点，请先在源管理中导入或启用配置",
                )
            }
            return
        }
        val initialGroups = searchableSites.map { site ->
            SiteSearchGroup(
                siteKey = site.key,
                siteName = site.name,
                status = SiteSearchState.Loading,
                playCapability = site.playCapability(),
            )
        }
        updateSearchState(job) { it.copy(isSearching = true, searchResults = initialGroups) }

        val arrivalCounter = AtomicInteger(0)
        coroutineScope {
            for (group in initialGroups) {
                launch {
                    val started = host.clockMs()
                    val finished = withTimeoutOrNull(SITE_SEARCH_TIMEOUT_MS) {
                        searchSite(activeCore, trimmed, group)
                    } ?: group.copy(
                        status = SiteSearchState.Error,
                        error = "站点搜索超时",
                        elapsedMs = (host.clockMs() - started).coerceAtLeast(0L),
                    )
                    val stamped = finished.copy(arrivalOrder = arrivalCounter.incrementAndGet())
                    updateSearchState(job) { state ->
                        state.copy(searchResults = state.searchResults.map { current ->
                            if (current.siteKey == stamped.siteKey) stamped else current
                        })
                    }
                }
            }
        }

        val coreHistory = runCatching { activeCore.listSearchHistory(12u) }
            .getOrElse { emptyList() }
        val updatedHistory = (listOf(trimmed) + IrisViewModelHelpers.mergeSearchHistory(host.currentState.searchHistory, coreHistory))
            .distinct()
            .take(12)
        runCatching {
            activeCore.setSetting(SETTING_SEARCH_HISTORY, encodeStringListJson(updatedHistory))
        }

        updateSearchState(job) { it.copy(isSearching = false, searchHistory = updatedHistory) }
    }

    private suspend fun searchSite(
        activeCore: FfiIrisCoreInterface,
        keyword: String,
        group: SiteSearchGroup,
    ): SiteSearchGroup {
        val started = host.clockMs()
        val result = try {
            Result.success(activeCore.searchSite(siteKey = group.siteKey, keyword = keyword, page = 1u))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
        val elapsedMs = (host.clockMs() - started).coerceAtLeast(0L)
        return result.fold(
            onSuccess = { page ->
                group.copy(
                    status = if (page.items.isEmpty()) SiteSearchState.Empty else SiteSearchState.Done,
                    items = page.items,
                    elapsedMs = elapsedMs,
                )
            },
            onFailure = { error ->
                host.sessionFailedSiteKeys.add(group.siteKey)
                group.copy(
                    status = SiteSearchState.Error,
                    error = error.message ?: error.javaClass.simpleName,
                    elapsedMs = elapsedMs,
                )
            },
        )
    }

    private fun updateSearchState(job: Job, transform: (IrisUiState) -> IrisUiState) {
        synchronized(searchLock) {
            if (searchJob === job && job.isActive) host.updateState(transform)
        }
    }

    fun clearSearchHistory() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.clearSearchHistory()
                activeCore.setSetting(SETTING_SEARCH_HISTORY, "[]")
            }
                .onSuccess {
                    host.updateState { it.copy(searchHistory = emptyList(), statusMessage = "已清空搜索历史") }
                }
                .onFailure { error ->
                    host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
                }
        }
    }

    fun openDetail(siteKey: String, itemId: String) {
        val activeCore = host.core ?: return
        host.detailJob?.cancel()
        host.lineProbeJob?.cancel()
        host.userSelectedDetailLine = false
        host.activeDetailProbeTag = null
        host.detailJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                it.copy(
                    detailSiteKey = siteKey,
                    detail = null,
                    detailPanNotice = null,
                    isLoadingDetail = true,
                    detailError = null,
                    detailLineProbeMap = emptyMap(),
                    isProbingDetailLines = false,
                    detailPreferredLineIndex = 0,
                )
            }
            runCatching {
                val outcome = activeCore.siteDetailRich(siteKey = siteKey, itemId = itemId)
                val detail = outcome.detail
                val fav = activeCore.isFavorite(detail.mediaKey)
                Triple(detail, outcome.panNotice, fav)
            }.onSuccess { (detail, panNotice, isFav) ->
                val probeTag = IrisViewModelHelpers.buildLineProbeCacheKey(detail)
                host.activeDetailProbeTag = probeTag
                val cachedProbe = synchronized(host.lineProbeCache) { host.lineProbeCache[probeTag] }
                val initialPreferredIdx = if (cachedProbe != null) {
                    IrisViewModelHelpers.selectPreferredLineIndex(detail.lines, cachedProbe, currentIndex = 0)
                } else {
                    0
                }
                val cachedSwitchNotice = if (cachedProbe != null && initialPreferredIdx != 0) {
                    val bestLine = detail.lines.getOrNull(initialPreferredIdx)
                    val bestName = bestLine?.name?.ifBlank { "线路${initialPreferredIdx + 1}" }
                    bestName?.let { "已自动优选可用线路「$it」" }
                } else {
                    null
                }
                host.updateState {
                    it.copy(
                        detail = detail,
                        detailIsFavorite = isFav,
                        detailPanNotice = panNotice,
                        isLoadingDetail = false,
                        detailError = null,
                        detailLineProbeMap = cachedProbe.orEmpty(),
                        isProbingDetailLines = false,
                        detailPreferredLineIndex = initialPreferredIdx,
                        statusMessage = cachedSwitchNotice ?: it.statusMessage,
                    )
                }
                if (cachedProbe == null && detail.lines.isNotEmpty()) {
                    probeDetailLines(activeCore = activeCore, detail = detail, probeTag = probeTag)
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isLoadingDetail = false,
                        detailError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun selectDetailLine(lineIndex: Int) {
        val lines = host.currentState.detail?.lines.orEmpty()
        if (lines.isEmpty()) return
        host.userSelectedDetailLine = true
        val clamped = lineIndex.coerceIn(0, lines.lastIndex)
        host.updateState { it.copy(detailPreferredLineIndex = clamped) }
    }

    fun reprobeActiveLines() {
        val activeCore = host.core ?: return
        val detail = host.currentState.detail ?: host.activePlayerDetail ?: return
        if (detail.lines.isEmpty()) return
        val probeTag = IrisViewModelHelpers.buildLineProbeCacheKey(detail)
        synchronized(host.lineProbeCache) { host.lineProbeCache.remove(probeTag) }
        host.activeDetailProbeTag = probeTag
        probeDetailLines(activeCore = activeCore, detail = detail, probeTag = probeTag)
    }

    private fun probeDetailLines(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        probeTag: String,
    ) {
        host.lineProbeJob?.cancel()
        host.lineProbeJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                if (host.activeDetailProbeTag == probeTag) {
                    it.copy(isProbingDetailLines = true)
                } else {
                    it
                }
            }
            val statuses = runCatching {
                activeCore.probePlayLines(detail.lines, IrisViewModelHelpers.DEFAULT_LINE_PROBE_MAX_LINES)
            }.getOrDefault(emptyList())

            val probeMap = LinkedHashMap<String, FfiLineProbeStatus>(statuses.size)
            for (st in statuses) {
                val key = st.lineKey.ifBlank { st.lineName }
                if (key.isNotBlank()) {
                    probeMap[key] = st
                }
            }
            if (probeMap.isNotEmpty()) {
                synchronized(host.lineProbeCache) {
                    host.lineProbeCache.remove(probeTag)
                    host.lineProbeCache[probeTag] = probeMap
                    if (host.lineProbeCache.size > IrisViewModelHelpers.MAX_LINE_PROBE_CACHE_SIZE) {
                        val oldestKey = host.lineProbeCache.entries.firstOrNull()?.key
                        if (oldestKey != null) host.lineProbeCache.remove(oldestKey)
                    }
                }
            }

            val matchesDetail = host.activeDetailProbeTag == probeTag
            val matchesPlayer = host.activePlayerDetail?.mediaKey == detail.mediaKey
            if (!matchesDetail && !matchesPlayer) return@launch

            host.updateState { current ->
                val detailActive = matchesDetail && current.detail?.mediaKey == detail.mediaKey
                val currentIdx = current.detailPreferredLineIndex.coerceIn(0, (detail.lines.size - 1).coerceAtLeast(0))
                val nextIdx = if (!detailActive || host.userSelectedDetailLine) {
                    currentIdx
                } else {
                    IrisViewModelHelpers.selectPreferredLineIndex(detail.lines, probeMap, currentIndex = currentIdx)
                }
                val notice = if (detailActive && nextIdx != currentIdx) {
                    val chosen = detail.lines.getOrNull(nextIdx)
                    val chosenName = chosen?.name?.ifBlank { "线路${nextIdx + 1}" } ?: "线路${nextIdx + 1}"
                    "已自动优选可用线路「$chosenName」"
                } else {
                    null
                }
                current.copy(
                    detailLineProbeMap = if (detailActive) probeMap else current.detailLineProbeMap,
                    isProbingDetailLines = false,
                    detailPreferredLineIndex = if (detailActive) nextIdx else current.detailPreferredLineIndex,
                    activePlayerLineProbeMap = if (matchesPlayer) probeMap else current.activePlayerLineProbeMap,
                    statusMessage = notice ?: current.statusMessage,
                )
            }
        }
    }

    fun closeDetail() {
        host.detailJob?.cancel()
        host.lineProbeJob?.cancel()
        host.userSelectedDetailLine = false
        host.activeDetailProbeTag = null
        host.updateState {
            it.copy(
                detail = null,
                detailSiteKey = null,
                detailIsFavorite = false,
                detailPanNotice = null,
                isLoadingDetail = false,
                detailError = null,
                detailLineProbeMap = emptyMap(),
                isProbingDetailLines = false,
                detailPreferredLineIndex = 0,
            )
        }
    }

    fun toggleFavorite(detail: FfiMediaDetail) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            val currentlyFav = host.currentState.detailIsFavorite
            runCatching {
                if (currentlyFav) {
                    activeCore.removeFavorite(detail.mediaKey)
                } else {
                    activeCore.upsertFavorite(
                        FfiFavoriteRecord(
                            mediaKey = detail.mediaKey,
                            title = detail.title,
                            posterUrl = detail.posterUrl,
                            remarks = detail.remarks,
                            addedAtMs = host.clockMs(),
                        ),
                    )
                }
                activeCore.listFavorites(100u)
            }.onSuccess { favs ->
                host.updateState {
                    it.copy(
                        detailIsFavorite = !currentlyFav,
                        favorites = favs,
                        statusMessage = if (!currentlyFav) "已收藏：${detail.title}" else "已取消收藏：${detail.title}",
                    )
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun removeFavorite(key: FfiMediaKey) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.removeFavorite(key)
                activeCore.listFavorites(100u)
            }.onSuccess { favs ->
                host.updateState {
                    it.copy(
                        favorites = favs,
                        detailIsFavorite = if (it.detail?.mediaKey == key) false else it.detailIsFavorite,
                        statusMessage = "已移出收藏",
                    )
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    private companion object {
        const val SITE_SEARCH_TIMEOUT_MS = 25_000L
    }
}
