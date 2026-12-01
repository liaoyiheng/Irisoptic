package app.irisoptic.featurestate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiWatchHistoryRecord

class IrisAppViewModel(
    private val core: FfiIrisCoreInterface?,
    private val initialError: String? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        IrisUiState(lastError = initialError),
    )
    val uiState: StateFlow<IrisUiState> = _uiState.asStateFlow()

    private var doubanJob: Job? = null
    private var siteHomeJob: Job? = null
    private var catalogJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var lineProbeJob: Job? = null
    private var playbackJob: Job? = null
    private var danmakuJob: Job? = null

    private var userSelectedDetailLine: Boolean = false
    private var activeDetailProbeTag: String? = null
    private val lineProbeCache: LinkedHashMap<String, Map<String, FfiLineProbeStatus>> = LinkedHashMap()

    private var activePlayerDetail: FfiMediaDetail? = null
    private var activePlayerEpisode: FfiEpisodeItem? = null
    private var activePlayerEpisodeIndex: Int = 0
    private val triedPlayerLineIndices: MutableSet<Int> = mutableSetOf()
    private var autoSwitchAttempts: Int = 0
    private var nextPlaybackRequestId: Long = 1L

    init {
        if (core != null) {
            refreshCoreStatus()
        }
    }

    fun selectTab(tab: NavTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun refreshCoreStatus() {
        val activeCore = core
        if (activeCore == null) {
            _uiState.update {
                it.copy(
                    coreReady = false,
                    coreVersion = "未连接",
                    pingStatus = "不可用",
                    lastError = initialError ?: "Rust 核心未初始化",
                )
            }
            return
        }
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val version = activeCore.coreVersion()
                val pong = activeCore.ping()
                val mode = activeCore.getHomeRecommendMode().ifBlank { IrisUiState.HOME_MODE_DOUBAN }
                val configs = activeCore.listConfigs()
                val sites = activeCore.activeSites()
                val history = activeCore.listWatchHistory(8u)
                val favorites = activeCore.listFavorites(100u)
                val searchHistory = activeCore.listSearchHistory(12u)
                val danmakuEnabled = runCatching {
                    activeCore.getSetting(IrisUiState.SETTING_DANMAKU_ENABLED)
                }.getOrNull()?.let { parseBooleanSetting(it, default = true) } ?: true
                BootstrapSnapshot(version, pong, mode, configs, sites, history, favorites, searchHistory, danmakuEnabled)
            }.onSuccess { snap ->
                val currentKey = _uiState.value.selectedSiteKey
                val resolvedSiteKey = when {
                    currentKey == null || currentKey == IrisUiState.DOUBAN_CATALOG_SITE_KEY -> {
                        IrisUiState.DOUBAN_CATALOG_SITE_KEY
                    }
                    snap.sites.any { it.key == currentKey && it.enabled } -> currentKey
                    else -> IrisUiState.DOUBAN_CATALOG_SITE_KEY
                }
                _uiState.update {
                    it.copy(
                        coreReady = true,
                        coreVersion = snap.version,
                        pingStatus = snap.pong,
                        homeRecommendMode = snap.mode,
                        configs = snap.configs,
                        activeSites = snap.sites,
                        selectedSiteKey = resolvedSiteKey,
                        nonCatalogSiteKeys = emptySet(),
                        watchHistory = snap.history,
                        favorites = snap.favorites,
                        searchHistory = snap.searchHistory,
                        danmakuEnabled = snap.danmakuEnabled,
                        lastError = null,
                    )
                }
                if (snap.mode == IrisUiState.HOME_MODE_DOUBAN) {
                    loadDoubanRecommendations(_uiState.value.doubanCategory, 1u)
                }
                loadSiteHome(resolvedSiteKey)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        coreReady = false,
                        pingStatus = "异常",
                        lastError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun setHomeRecommendMode(mode: String) {
        val normalized = when (mode) {
            IrisUiState.HOME_MODE_DOUBAN,
            IrisUiState.HOME_MODE_SITE,
            IrisUiState.HOME_MODE_OFF,
            -> mode
            else -> IrisUiState.HOME_MODE_DOUBAN
        }
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                activeCore.setHomeRecommendMode(normalized)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        homeRecommendMode = normalized,
                        statusMessage = when (normalized) {
                            IrisUiState.HOME_MODE_DOUBAN -> "首页推荐已切换为豆瓣热门"
                            IrisUiState.HOME_MODE_SITE -> "首页推荐已切换为当前站点"
                            else -> "已关闭首页推荐"
                        },
                    )
                }
                if (normalized == IrisUiState.HOME_MODE_DOUBAN && _uiState.value.doubanRecommendations.isEmpty()) {
                    loadDoubanRecommendations(_uiState.value.doubanCategory, 1u)
                } else if (normalized == IrisUiState.HOME_MODE_SITE) {
                    val siteKey = _uiState.value.selectedSite?.key
                    if (siteKey != null && _uiState.value.siteHome == null) {
                        loadSiteHome(siteKey)
                    }
                }
            }.onFailure { error ->
                _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun selectDoubanCategory(category: String) {
        _uiState.update { it.copy(doubanCategory = category) }
        loadDoubanRecommendations(category, 1u)
    }

    fun loadDoubanRecommendations(category: String = _uiState.value.doubanCategory, page: UInt = 1u) {
        val activeCore = core ?: return
        doubanJob?.cancel()
        doubanJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isLoadingDouban = true, doubanError = null) }
            runCatching {
                activeCore.doubanRecommendations(category = category, page = page)
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isLoadingDouban = false,
                        doubanRecommendations = result.items.take(IrisUiState.HOME_RECOMMEND_LIMIT),
                        doubanError = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoadingDouban = false,
                        doubanError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun selectSite(siteKey: String) {
        _uiState.update {
            it.copy(
                selectedSiteKey = siteKey,
                siteHome = null,
                siteHomeError = null,
                selectedCategoryId = null,
                selectedFilters = emptyMap(),
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadSiteHome(siteKey)
    }

    fun loadSiteHome(siteKey: String) {
        val activeCore = core ?: return
        siteHomeJob?.cancel()
        catalogJob?.cancel()
        siteHomeJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isLoadingSiteHome = true, siteHomeError = null) }
            runCatching {
                activeCore.siteHome(siteKey)
            }.onSuccess { home ->
                val firstCat = home.categories.firstOrNull()?.id
                val isSearchOnlySite = siteKey != IrisUiState.DOUBAN_CATALOG_SITE_KEY && home.categories.isEmpty()
                _uiState.update { current ->
                    val nextNonCatalogKeys = when {
                        isSearchOnlySite -> current.nonCatalogSiteKeys + siteKey
                        siteKey in current.nonCatalogSiteKeys -> current.nonCatalogSiteKeys - siteKey
                        else -> current.nonCatalogSiteKeys
                    }
                    current.copy(
                        isLoadingSiteHome = false,
                        siteHome = home,
                        siteHomeError = null,
                        nonCatalogSiteKeys = nextNonCatalogKeys,
                        selectedCategoryId = firstCat,
                        selectedFilters = emptyMap(),
                        catalogItems = if (firstCat == null) home.recommendations else emptyList(),
                        catalogPage = 1u,
                        catalogPageCount = null,
                        statusMessage = if (isSearchOnlySite) {
                            "该子站无片库分类，已从片库列表隐藏（仍支持全站搜索）"
                        } else {
                            current.statusMessage
                        },
                    )
                }
                if (firstCat != null) {
                    loadCatalog(siteKey = siteKey, categoryId = firstCat, filters = emptyMap(), page = 1u, append = false)
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoadingSiteHome = false,
                        siteHomeError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun selectCategory(categoryId: String) {
        val siteKey = _uiState.value.effectiveCatalogSiteKey
        _uiState.update {
            it.copy(
                selectedCategoryId = categoryId,
                selectedFilters = emptyMap(),
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(siteKey = siteKey, categoryId = categoryId, filters = emptyMap(), page = 1u, append = false)
    }

    fun updateFilter(groupKey: String, optionValue: String) {
        val state = _uiState.value
        val siteKey = state.effectiveCatalogSiteKey
        val categoryId = state.selectedCategoryId ?: return
        val nextFilters = state.selectedFilters.toMutableMap()
        if (optionValue.isBlank()) {
            nextFilters.remove(groupKey)
        } else {
            nextFilters[groupKey] = optionValue
        }
        _uiState.update {
            it.copy(
                selectedFilters = nextFilters,
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(siteKey = siteKey, categoryId = categoryId, filters = nextFilters, page = 1u, append = false)
    }

    fun clearFilters() {
        val state = _uiState.value
        val siteKey = state.effectiveCatalogSiteKey
        val categoryId = state.selectedCategoryId ?: return
        _uiState.update {
            it.copy(
                selectedFilters = emptyMap(),
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(siteKey = siteKey, categoryId = categoryId, filters = emptyMap(), page = 1u, append = false)
    }

    fun loadMoreCatalog() {
        val state = _uiState.value
        if (state.isLoadingCatalog) return
        val siteKey = state.effectiveCatalogSiteKey
        val categoryId = state.selectedCategoryId ?: return
        val maxPage = state.catalogPageCount
        if (maxPage != null && state.catalogPage >= maxPage) return
        loadCatalog(
            siteKey = siteKey,
            categoryId = categoryId,
            filters = state.selectedFilters,
            page = state.catalogPage + 1u,
            append = true,
        )
    }

    private fun loadCatalog(
        siteKey: String,
        categoryId: String,
        filters: Map<String, String>,
        page: UInt,
        append: Boolean,
    ) {
        val activeCore = core ?: return
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isLoadingCatalog = true, catalogError = null) }
            runCatching {
                activeCore.siteList(
                    siteKey = siteKey,
                    categoryId = categoryId,
                    filtersJson = encodeFiltersJson(filters),
                    page = page,
                )
            }.onSuccess { result ->
                _uiState.update { current ->
                    val merged = if (append) current.catalogItems + result.items else result.items
                    current.copy(
                        isLoadingCatalog = false,
                        catalogItems = merged,
                        catalogPage = result.page,
                        catalogPageCount = result.pageCount,
                        catalogError = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoadingCatalog = false,
                        catalogError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun searchFromDouban(title: String) {
        _uiState.update { it.copy(selectedTab = NavTab.Search, searchQuery = title) }
        search(title)
    }

    fun search(keyword: String) {
        val trimmed = keyword.trim()
        _uiState.update { it.copy(searchQuery = trimmed) }
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        val activeCore = core ?: return
        searchJob?.cancel()
        searchJob = viewModelScope.launch(ioDispatcher) {
            val searchableSites = _uiState.value.activeSites.filter { it.enabled && it.searchable }
            if (searchableSites.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchResults = emptyList(),
                        statusMessage = "暂无可搜索的启用站点，请先在源管理中导入或启用配置",
                    )
                }
                return@launch
            }
            val initialGroups = searchableSites.map { site ->
                SiteSearchGroup(siteKey = site.key, siteName = site.name, status = SiteSearchState.Loading)
            }
            _uiState.update { it.copy(isSearching = true, searchResults = initialGroups) }

            val results = coroutineScope {
                searchableSites.map { site ->
                    async {
                        val started = clockMs()
                        runCatching {
                            activeCore.searchSite(siteKey = site.key, keyword = trimmed, page = 1u)
                        }.fold(
                            onSuccess = { page ->
                                SiteSearchGroup(
                                    siteKey = site.key,
                                    siteName = site.name,
                                    status = if (page.items.isEmpty()) SiteSearchState.Empty else SiteSearchState.Done,
                                    items = page.items,
                                    elapsedMs = (clockMs() - started).coerceAtLeast(0L),
                                )
                            },
                            onFailure = { error ->
                                SiteSearchGroup(
                                    siteKey = site.key,
                                    siteName = site.name,
                                    status = SiteSearchState.Error,
                                    error = error.message ?: error.javaClass.simpleName,
                                    elapsedMs = (clockMs() - started).coerceAtLeast(0L),
                                )
                            },
                        )
                    }
                }.awaitAll()
            }

            val updatedHistory = runCatching { activeCore.listSearchHistory(12u) }
                .getOrElse { _uiState.value.searchHistory }
                .let { list ->
                    if (list.contains(trimmed)) list else (listOf(trimmed) + list).take(12)
                }

            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchResults = results,
                    searchHistory = updatedHistory,
                )
            }
        }
    }

    fun clearSearchHistory() {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching { activeCore.clearSearchHistory() }
                .onSuccess {
                    _uiState.update { it.copy(searchHistory = emptyList(), statusMessage = "已清空搜索历史") }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
                }
        }
    }

    fun openDetail(siteKey: String, itemId: String) {
        val activeCore = core ?: return
        detailJob?.cancel()
        lineProbeJob?.cancel()
        userSelectedDetailLine = false
        activeDetailProbeTag = null
        detailJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                it.copy(
                    detailSiteKey = siteKey,
                    detail = null,
                    isLoadingDetail = true,
                    detailError = null,
                    detailLineProbeMap = emptyMap(),
                    isProbingDetailLines = false,
                    detailPreferredLineIndex = 0,
                )
            }
            runCatching {
                val detail = activeCore.siteDetail(siteKey = siteKey, itemId = itemId)
                val fav = activeCore.isFavorite(detail.mediaKey)
                detail to fav
            }.onSuccess { (detail, isFav) ->
                val probeTag = buildLineProbeCacheKey(detail)
                activeDetailProbeTag = probeTag
                val cachedProbe = synchronized(lineProbeCache) { lineProbeCache[probeTag] }
                val initialPreferredIdx = if (cachedProbe != null) {
                    selectPreferredLineIndex(detail.lines, cachedProbe, currentIndex = 0)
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
                _uiState.update {
                    it.copy(
                        detail = detail,
                        detailIsFavorite = isFav,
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
                _uiState.update {
                    it.copy(
                        isLoadingDetail = false,
                        detailError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun selectDetailLine(lineIndex: Int) {
        val lines = _uiState.value.detail?.lines.orEmpty()
        if (lines.isEmpty()) return
        userSelectedDetailLine = true
        val clamped = lineIndex.coerceIn(0, lines.lastIndex)
        _uiState.update { it.copy(detailPreferredLineIndex = clamped) }
    }

    private fun probeDetailLines(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        probeTag: String,
    ) {
        lineProbeJob?.cancel()
        lineProbeJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                if (activeDetailProbeTag == probeTag) {
                    it.copy(isProbingDetailLines = true)
                } else {
                    it
                }
            }
            val statuses = runCatching {
                activeCore.probePlayLines(detail.lines, DEFAULT_LINE_PROBE_MAX_LINES)
            }.getOrDefault(emptyList())

            val probeMap = LinkedHashMap<String, FfiLineProbeStatus>(statuses.size)
            for (st in statuses) {
                val key = st.lineKey.ifBlank { st.lineName }
                if (key.isNotBlank()) {
                    probeMap[key] = st
                }
            }
            if (probeMap.isNotEmpty()) {
                synchronized(lineProbeCache) {
                    lineProbeCache.remove(probeTag)
                    lineProbeCache[probeTag] = probeMap
                    if (lineProbeCache.size > MAX_LINE_PROBE_CACHE_SIZE) {
                        val oldestKey = lineProbeCache.entries.firstOrNull()?.key
                        if (oldestKey != null) lineProbeCache.remove(oldestKey)
                    }
                }
            }

            if (activeDetailProbeTag != probeTag) return@launch

            _uiState.update { current ->
                val currentIdx = current.detailPreferredLineIndex.coerceIn(0, (detail.lines.size - 1).coerceAtLeast(0))
                val nextIdx = if (userSelectedDetailLine) {
                    currentIdx
                } else {
                    selectPreferredLineIndex(detail.lines, probeMap, currentIndex = currentIdx)
                }
                val notice = if (nextIdx != currentIdx) {
                    val chosen = detail.lines.getOrNull(nextIdx)
                    val chosenName = chosen?.name?.ifBlank { "线路${nextIdx + 1}" } ?: "线路${nextIdx + 1}"
                    "已自动优选可用线路「$chosenName」"
                } else {
                    null
                }
                val shouldSyncPlayerMap = activePlayerDetail?.mediaKey == detail.mediaKey
                current.copy(
                    detailLineProbeMap = probeMap,
                    isProbingDetailLines = false,
                    detailPreferredLineIndex = nextIdx,
                    activePlayerLineProbeMap = if (shouldSyncPlayerMap) probeMap else current.activePlayerLineProbeMap,
                    statusMessage = notice ?: current.statusMessage,
                )
            }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        lineProbeJob?.cancel()
        userSelectedDetailLine = false
        activeDetailProbeTag = null
        _uiState.update {
            it.copy(
                detail = null,
                detailSiteKey = null,
                detailIsFavorite = false,
                isLoadingDetail = false,
                detailError = null,
                detailLineProbeMap = emptyMap(),
                isProbingDetailLines = false,
                detailPreferredLineIndex = 0,
            )
        }
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        val wasEnabled = _uiState.value.danmakuEnabled
        _uiState.update {
            it.copy(
                danmakuEnabled = enabled,
                isLoadingDanmaku = if (!enabled) false else it.isLoadingDanmaku,
            )
        }
        val activeCore = core
        if (activeCore != null) {
            viewModelScope.launch(ioDispatcher) {
                runCatching {
                    activeCore.setSetting(IrisUiState.SETTING_DANMAKU_ENABLED, enabled.toString())
                }
            }
        }
        if (!enabled) {
            danmakuJob?.cancel()
            return
        }
        val playback = _uiState.value.activePlayback
        val detail = activePlayerDetail
        val episode = activePlayerEpisode
        if (!wasEnabled && activeCore != null && playback != null && detail != null && episode != null && _uiState.value.activeDanmakuItems.isEmpty()) {
            fetchDanmakuForPlayback(
                activeCore = activeCore,
                detail = detail,
                episode = episode,
                requestId = playback.requestId,
            )
        }
    }

    fun reloadActiveDanmaku() {
        val activeCore = core ?: return
        val playback = _uiState.value.activePlayback ?: return
        val detail = activePlayerDetail ?: return
        val episode = activePlayerEpisode ?: return
        if (!_uiState.value.danmakuEnabled) return
        fetchDanmakuForPlayback(
            activeCore = activeCore,
            detail = detail,
            episode = episode,
            requestId = playback.requestId,
        )
    }

    private fun fetchDanmakuForPlayback(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        episode: FfiEpisodeItem,
        requestId: Long,
    ) {
        danmakuJob?.cancel()
        if (!_uiState.value.danmakuEnabled || detail.title.isBlank()) {
            _uiState.update {
                if (it.activePlayback?.requestId == requestId) {
                    it.copy(activeDanmakuItems = emptyList(), isLoadingDanmaku = false)
                } else {
                    it
                }
            }
            return
        }
        danmakuJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                if (it.activePlayback?.requestId == requestId) {
                    it.copy(isLoadingDanmaku = true)
                } else {
                    it
                }
            }
            val items = runCatching {
                activeCore.fetchDanmakuByTitle(
                    title = detail.title,
                    episodeName = episode.name,
                    year = detail.year?.takeIf { it.isNotBlank() },
                    directUrl = null,
                )
            }.getOrDefault(emptyList())

            _uiState.update { current ->
                if (current.activePlayback?.requestId == requestId && current.danmakuEnabled) {
                    current.copy(
                        activeDanmakuItems = items,
                        isLoadingDanmaku = false,
                    )
                } else if (current.activePlayback?.requestId == requestId) {
                    current.copy(isLoadingDanmaku = false)
                } else {
                    current
                }
            }
        }
    }

    fun toggleFavorite(detail: FfiMediaDetail) {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            val currentlyFav = _uiState.value.detailIsFavorite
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
                            addedAtMs = clockMs(),
                        ),
                    )
                }
                activeCore.listFavorites(100u)
            }.onSuccess { favs ->
                _uiState.update {
                    it.copy(
                        detailIsFavorite = !currentlyFav,
                        favorites = favs,
                        statusMessage = if (!currentlyFav) "已收藏：${detail.title}" else "已取消收藏：${detail.title}",
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun removeFavorite(key: FfiMediaKey) {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                activeCore.removeFavorite(key)
                activeCore.listFavorites(100u)
            }.onSuccess { favs ->
                _uiState.update {
                    it.copy(
                        favorites = favs,
                        detailIsFavorite = if (it.detail?.mediaKey == key) false else it.detailIsFavorite,
                        statusMessage = "已移出收藏",
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun clearWatchHistory() {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching { activeCore.clearWatchHistory() }
                .onSuccess {
                    _uiState.update { it.copy(watchHistory = emptyList(), statusMessage = "已清空观看历史") }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
                }
        }
    }

    fun playEpisode(detail: FfiMediaDetail, line: FfiPlayLine, episode: FfiEpisodeItem) {
        val activeCore = core ?: return
        if (_uiState.value.isResolvingEpisode) return
        val initialLineIndex = detail.lines.indexOfFirst { it.key == line.key }.coerceAtLeast(0)
        val initialEpisodeIndex = line.episodes.indexOfFirst {
            it.key == episode.key || it.name == episode.name
        }.coerceAtLeast(0)
        activePlayerDetail = detail
        activePlayerEpisodeIndex = initialEpisodeIndex
        autoSwitchAttempts = 0
        triedPlayerLineIndices.clear()
        triedPlayerLineIndices.add(initialLineIndex)

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isResolvingEpisode = true) }
            runCatching {
                activeCore.resolveEpisode(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = line.key,
                    episode = episode,
                )
            }.onSuccess { outcome ->
                when (outcome) {
                    is FfiResolveOutcome.Direct -> {
                        launchResolvedPlayback(
                            activeCore = activeCore,
                            detail = detail,
                            line = line,
                            lineIndex = initialLineIndex,
                            episode = episode,
                            episodeIndex = initialEpisodeIndex,
                            req = outcome.request,
                            statusMessage = null,
                            playerSwitchNotice = null,
                        )
                    }

                    is FfiResolveOutcome.NeedsParser -> {
                        val fallback = findDirectFallbackLine(activeCore, detail, line, episode)
                        if (fallback != null) {
                            triedPlayerLineIndices.add(fallback.lineIndex)
                            val fallbackNotice = "原线路需解析，已自动切换直连线路：${fallback.line.name}"
                            launchResolvedPlayback(
                                activeCore = activeCore,
                                detail = detail,
                                line = fallback.line,
                                lineIndex = fallback.lineIndex,
                                episode = fallback.episode,
                                episodeIndex = fallback.episodeIndex,
                                req = fallback.request,
                                statusMessage = fallbackNotice,
                                playerSwitchNotice = fallbackNotice,
                            )
                        } else {
                            val hint = if (detail.lines.size > 1) {
                                "该集需要解析器处理，其他线路暂无直连源：${outcome.rawUrl}"
                            } else {
                                "该集需要解析器处理：${outcome.rawUrl}"
                            }
                            _uiState.update {
                                it.copy(
                                    isResolvingEpisode = false,
                                    statusMessage = hint,
                                )
                            }
                        }
                    }

                    is FfiResolveOutcome.Unsupported -> {
                        _uiState.update {
                            it.copy(
                                isResolvingEpisode = false,
                                statusMessage = "暂不支持播放：${outcome.reason}",
                            )
                        }
                    }
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isResolvingEpisode = false,
                        statusMessage = "解析失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun tryAutoFallbackNextLine(errorDetail: String): Boolean {
        val activeCore = core ?: return false
        val state = _uiState.value
        val detail = activePlayerDetail ?: state.detail ?: return false
        val lines = state.activePlayerLines.ifEmpty { detail.lines }
        if (lines.size <= 1) return false
        if (state.isResolvingEpisode) return true
        if (autoSwitchAttempts >= MAX_AUTO_SWITCH_ATTEMPTS) {
            _uiState.update { it.copy(playerSwitchNotice = null) }
            return false
        }

        val currentLineIndex = state.activePlayerLineIndex.coerceIn(0, lines.lastIndex)
        triedPlayerLineIndices.add(currentLineIndex)
        val firstCandidate = findNextUntriedLineCandidate(
            lines = lines,
            startAfterIndex = currentLineIndex,
            targetEpisodeName = state.activePlayerEpisodeName,
            fallbackEpisodeIndex = activePlayerEpisodeIndex,
        ) ?: run {
            _uiState.update { it.copy(playerSwitchNotice = null) }
            return false
        }

        val prevLineName = lines.getOrNull(currentLineIndex)?.name?.ifBlank { "线路${currentLineIndex + 1}" } ?: "当前线路"
        val firstLineName = firstCandidate.line.name.ifBlank { "线路${firstCandidate.lineIndex + 1}" }
        autoSwitchAttempts += 1
        triedPlayerLineIndices.add(firstCandidate.lineIndex)
        val firstNotice = buildAutoSwitchNotice(prevLineName, firstLineName)
        _uiState.update {
            it.copy(
                isResolvingEpisode = true,
                playerSwitchNotice = firstNotice,
            )
        }

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(ioDispatcher) {
            var candidate = firstCandidate
            var notice = firstNotice

            while (true) {
                val outcome = runCatching {
                    activeCore.resolveEpisode(
                        siteKey = detail.mediaKey.siteKey,
                        itemId = detail.mediaKey.itemId,
                        lineKey = candidate.line.key,
                        episode = candidate.episode,
                    )
                }.getOrNull()

                if (outcome is FfiResolveOutcome.Direct) {
                    launchResolvedPlayback(
                        activeCore = activeCore,
                        detail = detail,
                        line = candidate.line,
                        lineIndex = candidate.lineIndex,
                        episode = candidate.episode,
                        episodeIndex = candidate.episodeIndex,
                        req = outcome.request,
                        statusMessage = null,
                        playerSwitchNotice = notice,
                    )
                    return@launch
                }

                if (autoSwitchAttempts >= MAX_AUTO_SWITCH_ATTEMPTS) {
                    _uiState.update {
                        it.copy(
                            isResolvingEpisode = false,
                            playerSwitchNotice = null,
                        )
                    }
                    return@launch
                }

                val next = findNextUntriedLineCandidate(
                    lines = lines,
                    startAfterIndex = candidate.lineIndex,
                    targetEpisodeName = state.activePlayerEpisodeName,
                    fallbackEpisodeIndex = activePlayerEpisodeIndex,
                )
                if (next == null) {
                    _uiState.update {
                        it.copy(
                            isResolvingEpisode = false,
                            playerSwitchNotice = null,
                        )
                    }
                    return@launch
                }

                val failedName = candidate.line.name.ifBlank { "线路${candidate.lineIndex + 1}" }
                val nextName = next.line.name.ifBlank { "线路${next.lineIndex + 1}" }
                candidate = next
                autoSwitchAttempts += 1
                triedPlayerLineIndices.add(candidate.lineIndex)
                notice = buildAutoSwitchNotice(failedName, nextName)
                _uiState.update { it.copy(playerSwitchNotice = notice) }
            }
        }
        return true
    }

    fun switchPlayerLineAndEpisode(lineIndex: Int, episodeIndex: Int) {
        val activeCore = core ?: return
        val state = _uiState.value
        val detail = activePlayerDetail ?: state.detail ?: return
        val lines = state.activePlayerLines.ifEmpty { detail.lines }
        val line = lines.getOrNull(lineIndex) ?: return
        val episode = line.episodes.getOrNull(episodeIndex) ?: return

        autoSwitchAttempts = 0
        triedPlayerLineIndices.clear()
        triedPlayerLineIndices.add(lineIndex)
        activePlayerEpisodeIndex = episodeIndex

        val lineLabel = line.name.ifBlank { "线路${lineIndex + 1}" }
        _uiState.update {
            it.copy(
                isResolvingEpisode = true,
                playerSwitchNotice = "正在切换至「$lineLabel」· ${episode.name}...",
            )
        }

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(ioDispatcher) {
            runCatching {
                activeCore.resolveEpisode(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = line.key,
                    episode = episode,
                )
            }.onSuccess { outcome ->
                when (outcome) {
                    is FfiResolveOutcome.Direct -> {
                        launchResolvedPlayback(
                            activeCore = activeCore,
                            detail = detail,
                            line = line,
                            lineIndex = lineIndex,
                            episode = episode,
                            episodeIndex = episodeIndex,
                            req = outcome.request,
                            statusMessage = null,
                            playerSwitchNotice = null,
                        )
                    }

                    is FfiResolveOutcome.NeedsParser -> {
                        _uiState.update {
                            it.copy(
                                isResolvingEpisode = false,
                                playerSwitchNotice = "线路「$lineLabel」需解析器处理，请切换其他线路",
                            )
                        }
                    }

                    is FfiResolveOutcome.Unsupported -> {
                        _uiState.update {
                            it.copy(
                                isResolvingEpisode = false,
                                playerSwitchNotice = "线路「$lineLabel」暂不支持播放：${outcome.reason}",
                            )
                        }
                    }
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isResolvingEpisode = false,
                        playerSwitchNotice = "切换线路失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun clearPlayerSwitchNotice() {
        if (_uiState.value.playerSwitchNotice != null) {
            _uiState.update { it.copy(playerSwitchNotice = null) }
        }
    }

    private fun findNextUntriedLineCandidate(
        lines: List<FfiPlayLine>,
        startAfterIndex: Int,
        targetEpisodeName: String,
        fallbackEpisodeIndex: Int,
    ): LineEpisodeCandidate? {
        if (lines.isEmpty()) return null
        for (offset in 1..lines.size) {
            val idx = (startAfterIndex + offset) % lines.size
            if (idx in triedPlayerLineIndices) continue
            val candidateLine = lines[idx]
            val epIdx = matchEpisodeIndexForLine(
                line = candidateLine,
                targetEpisodeName = targetEpisodeName,
                fallbackIndex = fallbackEpisodeIndex,
            )
            val matchedEp = candidateLine.episodes.getOrNull(epIdx) ?: continue
            return LineEpisodeCandidate(
                lineIndex = idx,
                line = candidateLine,
                episodeIndex = epIdx,
                episode = matchedEp,
            )
        }
        return null
    }

    private suspend fun findDirectFallbackLine(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        failedLine: FfiPlayLine,
        episode: FfiEpisodeItem,
    ): ResolvedFallbackLine? {
        val epIdx = failedLine.episodes.indexOfFirst { it.key == episode.key || it.name == episode.name }
        for ((idx, otherLine) in detail.lines.withIndex()) {
            if (otherLine.key == failedLine.key) continue
            val matchedIdx = matchEpisodeIndexForLine(
                line = otherLine,
                targetEpisodeName = episode.name,
                fallbackIndex = epIdx.coerceAtLeast(0),
            )
            val matchedEp = otherLine.episodes.getOrNull(matchedIdx) ?: continue
            val outcome = runCatching {
                activeCore.resolveEpisode(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = otherLine.key,
                    episode = matchedEp,
                )
            }.getOrNull()
            if (outcome is FfiResolveOutcome.Direct) {
                return ResolvedFallbackLine(
                    lineIndex = idx,
                    line = otherLine,
                    episodeIndex = matchedIdx,
                    episode = matchedEp,
                    request = outcome.request,
                )
            }
        }
        return null
    }

    private fun launchResolvedPlayback(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        line: FfiPlayLine,
        lineIndex: Int,
        episode: FfiEpisodeItem,
        episodeIndex: Int,
        req: uniffi.iris_ffi.FfiPlayRequest,
        statusMessage: String?,
        playerSwitchNotice: String?,
    ) {
        activePlayerDetail = detail
        activePlayerEpisode = episode
        activePlayerEpisodeIndex = episodeIndex
        val requestId = nextPlaybackRequestId++
        danmakuJob?.cancel()
        val cachedProbe = synchronized(lineProbeCache) { lineProbeCache[buildLineProbeCacheKey(detail)] }
        val effectiveProbeMap = _uiState.value.detailLineProbeMap.ifEmpty { cachedProbe.orEmpty() }
        runCatching {
            activeCore.saveWatchHistory(
                FfiWatchHistoryRecord(
                    mediaKey = detail.mediaKey,
                    title = detail.title,
                    posterUrl = detail.posterUrl,
                    lineKey = line.key,
                    episodeKey = episode.key,
                    episodeName = episode.name,
                    positionMs = req.startPositionMs,
                    durationMs = null,
                    updatedAtMs = clockMs(),
                ),
            )
        }
        val history = runCatching { activeCore.listWatchHistory(8u) }
            .getOrElse { _uiState.value.watchHistory }
        _uiState.update {
            it.copy(
                isResolvingEpisode = false,
                watchHistory = history,
                statusMessage = statusMessage ?: it.statusMessage,
                activePlayerLines = detail.lines,
                activePlayerLineIndex = lineIndex.coerceAtLeast(0),
                activePlayerEpisodeName = episode.name,
                activePlayerLineProbeMap = effectiveProbeMap,
                playerSwitchNotice = playerSwitchNotice,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                activePlayback = PlaybackLaunchSpec(
                    title = "${detail.title} · ${episode.name}",
                    url = req.url,
                    headers = req.headers.associate { h -> h.name to h.value },
                    startPositionMs = req.startPositionMs.toLong(),
                    requestId = requestId,
                ),
            )
        }
        if (_uiState.value.danmakuEnabled) {
            fetchDanmakuForPlayback(
                activeCore = activeCore,
                detail = detail,
                episode = episode,
                requestId = requestId,
            )
        }
    }

    fun launchDirectPlayback(title: String, url: String) {
        playbackJob?.cancel()
        danmakuJob?.cancel()
        activePlayerDetail = null
        activePlayerEpisode = null
        activePlayerEpisodeIndex = 0
        autoSwitchAttempts = 0
        triedPlayerLineIndices.clear()
        val requestId = nextPlaybackRequestId++
        _uiState.update {
            it.copy(
                activePlayback = PlaybackLaunchSpec(
                    title = title,
                    url = url,
                    requestId = requestId,
                ),
                activePlayerLines = emptyList(),
                activePlayerLineIndex = 0,
                activePlayerEpisodeName = "",
                activePlayerLineProbeMap = emptyMap(),
                playerSwitchNotice = null,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                isResolvingEpisode = false,
            )
        }
    }

    fun closePlayback() {
        playbackJob?.cancel()
        danmakuJob?.cancel()
        activePlayerDetail = null
        activePlayerEpisode = null
        activePlayerEpisodeIndex = 0
        autoSwitchAttempts = 0
        triedPlayerLineIndices.clear()
        _uiState.update {
            it.copy(
                activePlayback = null,
                activePlayerLines = emptyList(),
                activePlayerLineIndex = 0,
                activePlayerEpisodeName = "",
                activePlayerLineProbeMap = emptyMap(),
                playerSwitchNotice = null,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                isResolvingEpisode = false,
            )
        }
    }

    fun previewConfig(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(configImportError = "请输入有效的配置 URL 或 JSON 文本") }
            return
        }
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isImportingConfig = true, configImportError = null) }
            runCatching {
                if (trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    activeCore.previewConfigUrl(trimmed)
                } else {
                    activeCore.previewConfigText("local://manual", trimmed)
                }
            }.onSuccess { candidate ->
                _uiState.update {
                    it.copy(
                        isImportingConfig = false,
                        configCandidatePreview = candidate,
                        configImportError = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isImportingConfig = false,
                        configCandidatePreview = null,
                        configImportError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun importAndActivateConfig(input: String, customName: String? = null) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(configImportError = "请输入有效的配置 URL 或 JSON 文本") }
            return
        }
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isImportingConfig = true, configImportError = null) }
            runCatching {
                val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    activeCore.previewConfigUrl(trimmed)
                } else {
                    activeCore.previewConfigText("local://manual", trimmed)
                }
                val now = clockMs()
                val configId = "cfg-$now"
                val configName = customName?.takeIf { it.isNotBlank() }
                    ?: if (trimmed.startsWith("http", ignoreCase = true)) {
                        trimmed.substringAfter("://").substringBefore("/").ifBlank { "自定义配置" }
                    } else {
                        "本地导入配置"
                    }
                activeCore.activateConfig(configId, configName, candidate, now)
                val configs = activeCore.listConfigs()
                val sites = activeCore.activeSites()
                Triple(configName, configs, sites)
            }.onSuccess { (configName, configs, sites) ->
                val nextSite = IrisUiState.DOUBAN_CATALOG_SITE_KEY
                _uiState.update {
                    it.copy(
                        isImportingConfig = false,
                        configCandidatePreview = null,
                        configImportError = null,
                        configs = configs,
                        activeSites = sites,
                        selectedSiteKey = nextSite,
                        nonCatalogSiteKeys = emptySet(),
                        siteHome = null,
                        selectedCategoryId = null,
                        selectedFilters = emptyMap(),
                        catalogItems = emptyList(),
                        statusMessage = "已导入并启用配置：$configName",
                    )
                }
                loadSiteHome(nextSite)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isImportingConfig = false,
                        configImportError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun switchConfig(configId: String) {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                activeCore.switchActiveConfig(configId)
                activeCore.listConfigs() to activeCore.activeSites()
            }.onSuccess { (configs, sites) ->
                val nextSite = IrisUiState.DOUBAN_CATALOG_SITE_KEY
                _uiState.update {
                    it.copy(
                        configs = configs,
                        activeSites = sites,
                        selectedSiteKey = nextSite,
                        nonCatalogSiteKeys = emptySet(),
                        siteHome = null,
                        selectedCategoryId = null,
                        selectedFilters = emptyMap(),
                        catalogItems = emptyList(),
                        statusMessage = "已切换配置",
                    )
                }
                loadSiteHome(nextSite)
            }.onFailure { error ->
                _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun setSiteEnabled(siteKey: String, enabled: Boolean) {
        val activeCore = core ?: return
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                activeCore.setSiteEnabled(siteKey, enabled)
                activeCore.activeSites()
            }.onSuccess { sites ->
                _uiState.update { it.copy(activeSites = sites) }
            }.onFailure { error ->
                _uiState.update { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun runDemoResolvePlay(
        testUrl: String = DEFAULT_DEMO_PLAY_URL,
    ) {
        val activeCore = core
        if (activeCore == null) {
            _uiState.update {
                it.copy(lastError = initialError ?: "Rust 核心未初始化，无法执行 demoResolvePlay")
            }
            return
        }
        if (_uiState.value.isResolvingDemo) return
        _uiState.update { it.copy(isResolvingDemo = true, lastError = null) }
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val mediaKey = FfiMediaKey(
                    configId = "demo-config",
                    siteKey = "demo-site",
                    itemId = "demo-item",
                )
                activeCore.demoResolvePlay(
                    mediaKey = mediaKey,
                    episodeKey = "ep-1",
                    lineKey = "line-default",
                    testUrl = testUrl,
                )
            }.onSuccess { req ->
                _uiState.update {
                    it.copy(
                        isResolvingDemo = false,
                        demoPlayResult = DemoPlayResult(
                            url = req.url,
                            episodeKey = req.episodeKey,
                            lineKey = req.lineKey,
                            formatHint = req.formatHint,
                            requestGeneration = req.requestGeneration,
                        ),
                        lastError = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isResolvingDemo = false,
                        lastError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        lineProbeJob?.cancel()
        danmakuJob?.cancel()
        (core as? AutoCloseable)?.let { closeable ->
            runCatching { closeable.close() }
        }
    }

    private data class LineEpisodeCandidate(
        val lineIndex: Int,
        val line: FfiPlayLine,
        val episodeIndex: Int,
        val episode: FfiEpisodeItem,
    )

    private data class ResolvedFallbackLine(
        val lineIndex: Int,
        val line: FfiPlayLine,
        val episodeIndex: Int,
        val episode: FfiEpisodeItem,
        val request: uniffi.iris_ffi.FfiPlayRequest,
    )

    private data class BootstrapSnapshot(
        val version: String,
        val pong: String,
        val mode: String,
        val configs: List<uniffi.iris_ffi.FfiConfigRecord>,
        val sites: List<uniffi.iris_ffi.FfiSiteDescriptor>,
        val history: List<FfiWatchHistoryRecord>,
        val favorites: List<FfiFavoriteRecord>,
        val searchHistory: List<String>,
        val danmakuEnabled: Boolean,
    )

    companion object {
        const val DEFAULT_DEMO_PLAY_URL = "https://example.com/irisoptic/demo/master.m3u8"
        const val MAX_AUTO_SWITCH_ATTEMPTS = 3
        val DEFAULT_LINE_PROBE_MAX_LINES: UInt = 6u
        private const val MAX_LINE_PROBE_CACHE_SIZE = 32

        private val EPISODE_WRAPPER_REGEX = Regex("[第集话期回\\s\\-_.#\\[\\]()（）]")
        private val EPISODE_PREFIX_REGEX = Regex("^(?:ep|e)(?=\\d)", RegexOption.IGNORE_CASE)
        private val DIGITS_REGEX = Regex("\\d+")

        internal fun buildLineProbeCacheKey(detail: FfiMediaDetail): String {
            val lineSig = detail.lines.joinToString("|") { it.key.ifBlank { it.name } }
            return "${detail.mediaKey.configId}::${detail.mediaKey.siteKey}::${detail.mediaKey.itemId}::$lineSig"
        }

        internal fun selectPreferredLineIndex(
            lines: List<FfiPlayLine>,
            probeMap: Map<String, FfiLineProbeStatus>,
            currentIndex: Int = 0,
        ): Int {
            if (lines.isEmpty()) return 0
            val safeCurrent = currentIndex.coerceIn(0, lines.lastIndex)
            if (probeMap.isEmpty()) return safeCurrent

            val currentLine = lines[safeCurrent]
            val currentProbe = probeMap[currentLine.key] ?: probeMap[currentLine.name]
            val currentFailed = currentProbe?.status == IrisUiState.LINE_PROBE_STATUS_FAILED
            val currentHasEpisodes = currentLine.episodes.isNotEmpty()
            if (!currentFailed && currentHasEpisodes) {
                return safeCurrent
            }

            var bestIdx = -1
            var bestRank = Int.MAX_VALUE
            var bestLatency = ULong.MAX_VALUE
            for ((idx, line) in lines.withIndex()) {
                if (line.episodes.isEmpty()) continue
                val st = probeMap[line.key] ?: probeMap[line.name] ?: continue
                val rank = when (st.status) {
                    IrisUiState.LINE_PROBE_STATUS_OK -> 0
                    IrisUiState.LINE_PROBE_STATUS_SLOW -> 1
                    else -> continue
                }
                val latency = st.latencyMs ?: ULong.MAX_VALUE
                if (rank < bestRank || (rank == bestRank && latency < bestLatency)) {
                    bestRank = rank
                    bestLatency = latency
                    bestIdx = idx
                }
            }
            return if (bestIdx >= 0) bestIdx else safeCurrent
        }

        internal fun parseBooleanSetting(raw: String, default: Boolean): Boolean =
            when (raw.trim().lowercase()) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> default
            }

        fun matchEpisodeIndexForLine(
            line: FfiPlayLine,
            targetEpisodeName: String,
            fallbackIndex: Int = 0,
        ): Int {
            val episodes = line.episodes
            if (episodes.isEmpty()) return -1
            val trimmedTarget = targetEpisodeName.trim()
            if (trimmedTarget.isNotEmpty()) {
                val exactIdx = episodes.indexOfFirst { it.name.trim() == trimmedTarget }
                if (exactIdx >= 0) return exactIdx

                val normTarget = normalizeEpisodeName(trimmedTarget)
                if (normTarget.isNotEmpty()) {
                    val normIdx = episodes.indexOfFirst { normalizeEpisodeName(it.name) == normTarget }
                    if (normIdx >= 0) return normIdx
                }

                val targetNum = extractEpisodeNumber(trimmedTarget)
                if (targetNum != null) {
                    val numIdx = episodes.indexOfFirst { extractEpisodeNumber(it.name) == targetNum }
                    if (numIdx >= 0) return numIdx
                }
            }
            return if (fallbackIndex in episodes.indices) fallbackIndex else 0
        }

        private fun normalizeEpisodeName(raw: String): String {
            val stripped = EPISODE_WRAPPER_REGEX.replace(raw.trim().lowercase(), "")
            val withoutPrefix = EPISODE_PREFIX_REGEX.replace(stripped, "")
            return if (withoutPrefix.isNotEmpty() && withoutPrefix.all { it.isDigit() }) {
                withoutPrefix.trimStart('0').ifEmpty { "0" }
            } else {
                withoutPrefix
            }
        }

        private fun extractEpisodeNumber(raw: String): Int? =
            DIGITS_REGEX.find(raw)?.value?.toIntOrNull()

        private fun buildAutoSwitchNotice(prevLineName: String, nextLineName: String): String =
            "线路「$prevLineName」不可用，正在自动切换至「$nextLineName」..."

        internal fun encodeFiltersJson(filters: Map<String, String>): String {
            if (filters.isEmpty()) return "{}"
            val entries = filters.entries.joinToString(",") { (k, v) ->
                "\"${escapeJson(k)}\":\"${escapeJson(v)}\""
            }
            return "{$entries}"
        }

        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

        fun factory(
            coreProvider: () -> Result<FfiIrisCoreInterface>,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val result = coreProvider()
                val core = result.getOrNull()
                val error = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
                return IrisAppViewModel(core = core, initialError = error) as T
            }
        }
    }
}
