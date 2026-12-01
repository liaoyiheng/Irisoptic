package app.irisoptic.featurestate

import app.irisoptic.platform.InMemorySecureStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiCategoryItem
import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiFilterOption
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveGroup
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiMediaPage
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiPlaybackRecoveryAction
import uniffi.iris_ffi.FfiPlayerErrorKind
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiRestoreSummary
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSiteHomeData
import uniffi.iris_ffi.FfiSkipIntroOutro
import uniffi.iris_ffi.FfiSourceProtocol
import uniffi.iris_ffi.FfiWatchHistoryRecord

@OptIn(ExperimentalCoroutinesApi::class)
class IrisFeatureStateTest {

    @Test
    fun navTabOrderMatchesPrimaryPrototypeNavigation() {
        assertEquals(
            listOf(NavTab.Vod, NavTab.Live, NavTab.Search, NavTab.Mine, NavTab.Settings),
            NavTab.entries,
        )
        assertEquals("点播", NavTab.Vod.label)
        assertEquals("直播", NavTab.Live.label)
        assertEquals("搜索", NavTab.Search.label)
        assertEquals("我的", NavTab.Mine.label)
        assertEquals("设置", NavTab.Settings.label)
    }

    @Test
    fun inMemorySecureStoreSupportsSetGetOverwriteAndDelete() {
        val store = InMemorySecureStore()
        assertNull(store.get("token"))

        store.set("token", "secret-1")
        assertEquals("secret-1", store.get("token"))
        assertEquals(1, store.size())

        store.set("token", "secret-2")
        assertEquals("secret-2", store.get("token"))

        store.delete("token")
        assertNull(store.get("token"))
        assertEquals(0, store.size())
    }

    @Test
    fun viewModelUpdatesTabsAndResolvesDemoPlayThroughCoreInterface() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.coreReady)
        assertEquals("0.1.0-test", viewModel.uiState.value.coreVersion)
        assertEquals("pong", viewModel.uiState.value.pingStatus)
        assertEquals(IrisUiState.HOME_MODE_DOUBAN, viewModel.uiState.value.homeRecommendMode)
        assertEquals(IrisUiState.HOME_RECOMMEND_LIMIT, viewModel.uiState.value.doubanRecommendations.size)

        viewModel.selectTab(NavTab.Settings)
        assertEquals(NavTab.Settings, viewModel.uiState.value.selectedTab)

        viewModel.runDemoResolvePlay("https://example.com/sample.m3u8")
        advanceUntilIdle()

        val result = viewModel.uiState.value.demoPlayResult
        assertEquals("https://example.com/sample.m3u8", result?.url)
        assertEquals("hls", result?.formatHint)
        assertEquals(1UL, result?.requestGeneration)
        assertNull(viewModel.uiState.value.lastError)
    }

    @Test
    fun catalogDefaultsToDoubanAndFilterVisibilityFollowsReturnedFilters() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        // Default catalog site is built-in Douban catalog
        assertEquals(IrisUiState.DOUBAN_CATALOG_SITE_KEY, viewModel.uiState.value.selectedSiteKey)
        assertTrue(viewModel.uiState.value.isDoubanCatalogSelected)
        assertEquals("movie", viewModel.uiState.value.selectedCategoryId)
        assertEquals(IrisUiState.DOUBAN_CATALOG_SITE_KEY, fakeCore.lastSiteListKey)
        assertTrue(viewModel.uiState.value.canFilter)

        viewModel.updateFilter("year", "2025")
        advanceUntilIdle()
        assertEquals(mapOf("year" to "2025"), viewModel.uiState.value.selectedFilters)
        assertEquals(IrisUiState.DOUBAN_CATALOG_SITE_KEY, fakeCore.lastSiteListKey)
        assertEquals("{\"year\":\"2025\"}", fakeCore.lastFiltersJson)

        // Switching to a site whose config has filterable=false but API returns filters still enables canFilter
        viewModel.selectSite("site-dynamic-filter")
        advanceUntilIdle()
        assertEquals("site-dynamic-filter", viewModel.uiState.value.selectedSiteKey)
        assertFalse(viewModel.uiState.value.isDoubanCatalogSelected)
        assertTrue(viewModel.uiState.value.selectedFilters.isEmpty())
        assertTrue(viewModel.uiState.value.canFilter)

        // Switching to a site with no returned filters disables canFilter
        viewModel.selectSite("site-plain")
        advanceUntilIdle()
        assertEquals("site-plain", viewModel.uiState.value.selectedSiteKey)
        assertFalse(viewModel.uiState.value.canFilter)
    }

    @Test
    fun searchOnlySiteIsHiddenFromCatalogSitesButKeptForSearch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.catalogSites.any { it.key == "site-search-only" })

        viewModel.selectSite("site-search-only")
        advanceUntilIdle()
        assertTrue("site-search-only" in viewModel.uiState.value.nonCatalogSiteKeys)
        assertFalse(viewModel.uiState.value.catalogSites.any { it.key == "site-search-only" })
        assertTrue(viewModel.uiState.value.activeSites.any { it.key == "site-search-only" })

        viewModel.search("星际穿越")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchResults.any { it.siteKey == "site-search-only" })
    }

    @Test
    fun playEpisodeAutoSwitchesToDirectLineWhenPrimaryNeedsParser() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        val parserEp = FfiEpisodeItem(key = "ep-1", name = "第1集", token = "https://vip.example.com/1")
        val directEp = FfiEpisodeItem(key = "ep-1-direct", name = "第1集", token = "https://cdn.example.com/1.m3u8")
        val parserLine = FfiPlayLine(key = "line-parser", name = "解析线路", episodes = listOf(parserEp))
        val directLine = FfiPlayLine(key = "line-direct", name = "直连线路", episodes = listOf(directEp))
        val detail = FfiMediaDetail(
            mediaKey = FfiMediaKey("cfg", "site-plain", "item-9"),
            title = "测试影片",
            posterUrl = null,
            remarks = "HD",
            year = "2025",
            area = "CN",
            actors = null,
            director = null,
            description = null,
            lines = listOf(parserLine, directLine),
        )

        viewModel.playEpisode(detail, parserLine, parserEp)
        advanceUntilIdle()

        val playback = viewModel.uiState.value.activePlayback
        assertEquals("https://cdn.example.com/1.m3u8", playback?.url)
        assertTrue(viewModel.uiState.value.statusMessage.orEmpty().contains("直连线路"))
    }

    @Test
    fun doubanClickRoutesToSearchAndRecommendModeSwitchesCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        viewModel.searchFromDouban("星际穿越")
        advanceUntilIdle()
        assertEquals(NavTab.Search, viewModel.uiState.value.selectedTab)
        assertEquals("星际穿越", viewModel.uiState.value.searchQuery)
        assertEquals(3, viewModel.uiState.value.searchResults.size)
        assertTrue(viewModel.uiState.value.searchResults.first().items.isNotEmpty())

        viewModel.setHomeRecommendMode(IrisUiState.HOME_MODE_OFF)
        advanceUntilIdle()
        assertEquals(IrisUiState.HOME_MODE_OFF, viewModel.uiState.value.homeRecommendMode)
        assertEquals(IrisUiState.HOME_MODE_OFF, fakeCore.recommendMode)
    }

    private class FakeIrisCore : FfiIrisCoreInterface {
        var recommendMode: String = IrisUiState.HOME_MODE_DOUBAN
        var lastSiteListKey: String? = null
        var lastFiltersJson: String = "{}"
        private val searchHistoryStore = mutableListOf<String>()
        private val favoritesStore = mutableListOf<FfiFavoriteRecord>()

        private val sites = listOf(
            FfiSiteDescriptor(
                key = "site-dynamic-filter",
                name = "动态筛选站点",
                rawType = 3,
                protocol = FfiSourceProtocol.CMS_JSON,
                api = "https://example.com/api",
                playUrl = null,
                ext = null,
                searchable = true,
                quickSearch = true,
                filterable = false,
                changeable = true,
                enabled = true,
                supportReason = null,
            ),
            FfiSiteDescriptor(
                key = "site-plain",
                name = "普通站点",
                rawType = 1,
                protocol = FfiSourceProtocol.CMS_JSON,
                api = "https://example.com/plain",
                playUrl = null,
                ext = null,
                searchable = true,
                quickSearch = false,
                filterable = false,
                changeable = true,
                enabled = true,
                supportReason = null,
            ),
            FfiSiteDescriptor(
                key = "site-search-only",
                name = "纯搜索站点",
                rawType = 1,
                protocol = FfiSourceProtocol.CMS_JSON,
                api = "https://example.com/search-only",
                playUrl = null,
                ext = null,
                searchable = true,
                quickSearch = false,
                filterable = false,
                changeable = true,
                enabled = true,
                supportReason = null,
            ),
        )

        override fun classifySourceHint(rawType: Int, api: String): FfiSourceProtocol =
            FfiSourceProtocol.CMS_JSON

        override fun coreVersion(): String = "0.1.0-test"

        override suspend fun demoResolvePlay(
            mediaKey: FfiMediaKey,
            episodeKey: String,
            lineKey: String,
            testUrl: String,
        ): FfiPlayRequest = FfiPlayRequest(
            mediaKey = mediaKey,
            episodeKey = episodeKey,
            lineKey = lineKey,
            url = testUrl,
            headers = emptyList(),
            subtitles = emptyList(),
            startPositionMs = 0UL,
            formatHint = "hls",
            requestGeneration = 1UL,
        )

        override suspend fun doubanRecommendations(category: String, page: UInt): FfiMediaPage =
            FfiMediaPage(
                page = page,
                pageCount = 1u,
                items = (1..15).map { idx ->
                    FfiMediaCard(
                        mediaKey = FfiMediaKey("douban", "douban", "db-$idx"),
                        title = if (idx == 1) "星际穿越" else "豆瓣影片 $idx",
                        posterUrl = null,
                        remarks = "9.4",
                        year = "2014",
                        isFolder = false,
                    )
                },
            )

        override fun getHomeRecommendMode(): String = recommendMode

        override fun setHomeRecommendMode(mode: String) {
            recommendMode = mode
        }

        override fun ping(): String = "pong"

        override fun activateConfig(
            id: String,
            name: String,
            candidate: FfiConfigCandidate,
            nowMs: Long,
        ): FfiConfigRecord = throw UnsupportedOperationException("unused in unit test")

        override fun activeSites(): List<FfiSiteDescriptor> = sites

        override fun clearSearchHistory() {
            searchHistoryStore.clear()
        }

        override fun clearWatchHistory() = Unit

        override fun computeEffectiveStartMs(savedPosMs: ULong, skip: FfiSkipIntroOutro?): ULong =
            savedPosMs

        override fun decidePlaybackRecovery(
            lines: List<FfiPlayLine>,
            currentLineKey: String,
            currentEpisodeName: String,
            triedLineKeys: List<String>,
            errorKind: FfiPlayerErrorKind,
            autoSwitchEnabled: Boolean,
        ): FfiPlaybackRecoveryAction = FfiPlaybackRecoveryAction.ManualIntervention("test")

        override fun getSetting(key: String): String? = null

        override fun getSkipIntroOutro(key: FfiMediaKey): FfiSkipIntroOutro? = null

        override fun isFavorite(key: FfiMediaKey): Boolean =
            favoritesStore.any { it.mediaKey == key }

        override fun listConfigs(): List<FfiConfigRecord> = emptyList()

        override fun listFavorites(limit: UInt): List<FfiFavoriteRecord> =
            favoritesStore.take(limit.toInt())

        override fun listSearchHistory(limit: UInt): List<String> =
            searchHistoryStore.take(limit.toInt())

        override fun listWatchHistory(limit: UInt): List<FfiWatchHistoryRecord> = emptyList()

        override fun parseDanmakuAuto(raw: String): List<FfiDanmakuItem> = emptyList()

        override fun previewConfigText(sourceUrl: String, rawText: String): FfiConfigCandidate =
            throw UnsupportedOperationException("unused in unit test")

        override fun removeFavorite(key: FfiMediaKey) {
            favoritesStore.removeAll { it.mediaKey == key }
        }

        override fun saveWatchHistory(record: FfiWatchHistoryRecord) = Unit

        override fun setSetting(key: String, value: String) = Unit

        override fun setSiteEnabled(siteKey: String, enabled: Boolean) = Unit

        override fun setSkipIntroOutro(key: FfiMediaKey, skip: FfiSkipIntroOutro) = Unit

        override fun shouldSkipOutro(
            positionMs: ULong,
            durationMs: ULong?,
            skip: FfiSkipIntroOutro?,
        ): Boolean = false

        override fun switchActiveConfig(configId: String) = Unit

        override fun upsertFavorite(fav: FfiFavoriteRecord) {
            favoritesStore.removeAll { it.mediaKey == fav.mediaKey }
            favoritesStore.add(0, fav)
        }

        override fun exportLocalBackupJson(nowMs: Long): String = "{}"

        override fun parseLivePlaylist(rawText: String): List<FfiLiveGroup> = emptyList()

        override fun parseXmltvGuide(rawXml: String): FfiEpgGuide =
            FfiEpgGuide(emptyList(), emptyList())

        override suspend fun previewConfigUrl(sourceUrl: String): FfiConfigCandidate =
            throw UnsupportedOperationException("unused in unit test")

        override suspend fun resolveEpisode(
            siteKey: String,
            itemId: String,
            lineKey: String,
            episode: FfiEpisodeItem,
        ): FfiResolveOutcome = when (lineKey) {
            "line-parser" -> FfiResolveOutcome.NeedsParser(
                rawUrl = episode.token,
                headers = emptyList(),
            )
            "line-direct" -> FfiResolveOutcome.Direct(
                request = FfiPlayRequest(
                    mediaKey = FfiMediaKey("cfg", siteKey, itemId),
                    episodeKey = episode.key,
                    lineKey = lineKey,
                    url = episode.token,
                    headers = emptyList(),
                    subtitles = emptyList(),
                    startPositionMs = 0UL,
                    formatHint = "hls",
                    requestGeneration = 1UL,
                ),
            )
            else -> FfiResolveOutcome.Unsupported("test")
        }

        override fun restoreLocalBackupJson(json: String, overwriteExisting: Boolean): FfiRestoreSummary =
            FfiRestoreSummary(0u, 0u, 0u)

        override suspend fun probePlayLines(lines: List<FfiPlayLine>, maxLines: UInt): List<FfiLineProbeStatus> =
            emptyList()

        override suspend fun fetchDanmakuByTitle(
            title: String,
            episodeName: String,
            year: String?,
            directUrl: String?,
        ): List<FfiDanmakuItem> = emptyList()

        override suspend fun searchSite(siteKey: String, keyword: String, page: UInt): FfiMediaPage {
            if (keyword !in searchHistoryStore) searchHistoryStore.add(0, keyword)
            return FfiMediaPage(
                page = page,
                pageCount = 1u,
                items = listOf(
                    FfiMediaCard(
                        mediaKey = FfiMediaKey("cfg", siteKey, "item-1"),
                        title = "$keyword ($siteKey)",
                        posterUrl = null,
                        remarks = "HD",
                        year = "2024",
                        isFolder = false,
                    ),
                ),
            )
        }

        override suspend fun siteDetail(siteKey: String, itemId: String): FfiMediaDetail =
            FfiMediaDetail(
                mediaKey = FfiMediaKey("cfg", siteKey, itemId),
                title = "Detail $itemId",
                posterUrl = null,
                remarks = "HD",
                year = "2024",
                area = "CN",
                actors = null,
                director = null,
                description = "desc",
                lines = emptyList(),
            )

        override suspend fun siteHome(siteKey: String): FfiSiteHomeData = when (siteKey) {
            IrisUiState.DOUBAN_CATALOG_SITE_KEY -> FfiSiteHomeData(
                categories = listOf(
                    FfiCategoryItem("movie", "电影"),
                    FfiCategoryItem("tv", "电视剧"),
                ),
                filters = mapOf(
                    "movie" to listOf(
                        FfiFilterGroup(
                            key = "year",
                            name = "年代",
                            options = listOf(FfiFilterOption("2025", "2025")),
                        ),
                    ),
                ),
                recommendations = emptyList(),
            )
            "site-dynamic-filter" -> FfiSiteHomeData(
                categories = listOf(FfiCategoryItem("1", "电影")),
                filters = mapOf(
                    "1" to listOf(
                        FfiFilterGroup(
                            key = "year",
                            name = "年份",
                            options = listOf(FfiFilterOption("2025", "2025")),
                        ),
                    ),
                ),
                recommendations = emptyList(),
            )
            "site-search-only" -> FfiSiteHomeData(
                categories = emptyList(),
                filters = emptyMap(),
                recommendations = emptyList(),
            )
            else -> FfiSiteHomeData(
                categories = listOf(FfiCategoryItem("2", "剧集")),
                filters = emptyMap(),
                recommendations = emptyList(),
            )
        }

        override suspend fun siteList(
            siteKey: String,
            categoryId: String,
            filtersJson: String,
            page: UInt,
        ): FfiMediaPage {
            lastSiteListKey = siteKey
            lastFiltersJson = filtersJson
            return FfiMediaPage(page, 1u, emptyList())
        }
    }
}
