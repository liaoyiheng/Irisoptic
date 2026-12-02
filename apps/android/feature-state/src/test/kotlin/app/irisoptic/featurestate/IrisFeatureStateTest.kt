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
import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateConfig
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus
import uniffi.iris_ffi.FfiAppUpdatePackage
import uniffi.iris_ffi.FfiCategoryItem
import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiFilterOption
import uniffi.iris_ffi.FfiImportUrlOutcome
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiJarSpiderHost
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveGroup
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiMediaPage
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanCleanupResult
import uniffi.iris_ffi.FfiPanQrPollResult
import uniffi.iris_ffi.FfiPanQrSession
import uniffi.iris_ffi.FfiPanVerifyResult
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiPlaybackHealth
import uniffi.iris_ffi.FfiPlaybackRecoveryAction
import uniffi.iris_ffi.FfiPlayerErrorKind
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiRestoreSummary
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSiteHomeData
import uniffi.iris_ffi.FfiSkipIntroOutro
import uniffi.iris_ffi.FfiSourcePackBenchmarkReport
import uniffi.iris_ffi.FfiSourcePackDetailOutcome
import uniffi.iris_ffi.FfiSourcePackPlayOutcome
import uniffi.iris_ffi.FfiSourcePackStatus
import uniffi.iris_ffi.FfiSourceProtocol
import uniffi.iris_ffi.FfiTmdbConfig
import uniffi.iris_ffi.FfiTmdbTestResult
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
        assertEquals(IrisUiState.HOME_MODE_TMDB, viewModel.uiState.value.homeRecommendMode)
        assertEquals(2, viewModel.uiState.value.tmdbHomeFeed.trending.size)
        assertFalse(viewModel.uiState.value.tmdbMissingKey)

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
    fun catalogFixedToTmdbAndPresetUpdatesCategoryAndSort() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        assertEquals("movie", viewModel.uiState.value.selectedCategoryId)
        assertEquals(TMDB_SITE_KEY, fakeCore.lastSiteListKey)
        assertTrue(viewModel.uiState.value.canFilter)

        viewModel.updateFilter("year", "2025")
        advanceUntilIdle()
        assertEquals(mapOf("year" to "2025"), viewModel.uiState.value.selectedFilters)
        assertEquals(TMDB_SITE_KEY, fakeCore.lastSiteListKey)
        assertEquals("{\"year\":\"2025\"}", fakeCore.lastFiltersJson)

        viewModel.openTmdbCatalogPreset(categoryId = "tv", sortValue = "vote_average.desc")
        advanceUntilIdle()
        assertEquals(NavTab.Vod, viewModel.uiState.value.selectedTab)
        assertEquals("tv", viewModel.uiState.value.selectedCategoryId)
        assertEquals(mapOf("sort" to "vote_average.desc"), viewModel.uiState.value.selectedFilters)
        assertEquals(TMDB_SITE_KEY, fakeCore.lastSiteListKey)
        assertEquals("{\"sort\":\"vote_average.desc\"}", fakeCore.lastFiltersJson)
    }

    @Test
    fun missingTmdbKeySetsFlagAndSavingConfigRefreshesHomeAndCatalog() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore(initialApiKey = "")
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.tmdbConfig.isConfigured)
        assertTrue(viewModel.uiState.value.tmdbMissingKey)
        assertTrue(viewModel.uiState.value.tmdbHomeFeed.isEmpty)

        viewModel.testTmdbConnection(
            apiKey = "v3-test-key",
            region = "CN",
            apiBaseUrl = "",
            imageBaseUrl = "",
        )
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.tmdbTesting)
        assertEquals(true, viewModel.uiState.value.tmdbTestResult?.ok)
        assertEquals("v3-test-key", fakeCore.lastTestedConfig?.apiKey)

        viewModel.saveTmdbConfig(
            apiKey = "v3-test-key",
            region = "US",
            apiBaseUrl = "https://proxy.tmdb.example/3/",
            imageBaseUrl = "",
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.tmdbConfig.isConfigured)
        assertEquals("US", viewModel.uiState.value.tmdbConfig.region)
        assertFalse(viewModel.uiState.value.tmdbMissingKey)
        assertEquals(2, viewModel.uiState.value.tmdbHomeFeed.trending.size)
        assertEquals(1, viewModel.uiState.value.catalogItems.size)
    }

    @Test
    fun tmdbDetailLoadsSeasonCollectionBackStackAndRoutesToSearch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        val tvCard = viewModel.uiState.value.tmdbHomeFeed.trending.first {
            it.mediaKey.itemId == "tv:1399"
        }
        viewModel.openTmdbDetailFromCard(tvCard)
        advanceUntilIdle()

        val state1 = viewModel.uiState.value
        assertTrue(state1.tmdbDetailOpen)
        assertEquals("tv", state1.tmdbDetail?.mediaType)
        assertEquals(1399L, state1.tmdbDetail?.tmdbId)
        assertEquals(1, state1.selectedTmdbSeasonNumber)
        assertEquals(2, state1.tmdbSeasonDetail?.episodes?.size)
        assertEquals(10L, state1.tmdbCollectionDetail?.id)
        assertTrue(state1.tmdbDetailHistory.isEmpty())

        viewModel.selectTmdbSeason(2)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.selectedTmdbSeasonNumber)
        assertEquals(2, viewModel.uiState.value.tmdbSeasonDetail?.seasonNumber)

        viewModel.openTmdbDetail("movie", 550L)
        advanceUntilIdle()
        val state2 = viewModel.uiState.value
        assertEquals("movie", state2.tmdbDetail?.mediaType)
        assertEquals(550L, state2.tmdbDetail?.tmdbId)
        assertEquals(listOf("tv" to 1399L), state2.tmdbDetailHistory)

        assertTrue(viewModel.goBackOrCloseTmdbDetail())
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.tmdbDetailOpen)
        assertEquals("tv", viewModel.uiState.value.tmdbDetail?.mediaType)
        assertEquals(1399L, viewModel.uiState.value.tmdbDetail?.tmdbId)
        assertTrue(viewModel.uiState.value.tmdbDetailHistory.isEmpty())

        viewModel.searchFromTmdbDetail("权力的游戏")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.tmdbDetailOpen)
        assertEquals(NavTab.Search, viewModel.uiState.value.selectedTab)
        assertEquals("权力的游戏", viewModel.uiState.value.searchQuery)
        assertEquals(3, viewModel.uiState.value.searchResults.size)
        assertTrue(viewModel.uiState.value.searchResults.first().items.isNotEmpty())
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
    fun recommendModeSwitchesCleanlyBetweenTmdbAndOff() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
        )

        advanceUntilIdle()
        assertEquals(IrisUiState.HOME_MODE_TMDB, viewModel.uiState.value.homeRecommendMode)

        viewModel.setHomeRecommendMode(IrisUiState.HOME_MODE_OFF)
        advanceUntilIdle()
        assertEquals(IrisUiState.HOME_MODE_OFF, viewModel.uiState.value.homeRecommendMode)
        assertEquals(IrisUiState.HOME_MODE_OFF, fakeCore.recommendMode)

        viewModel.setHomeRecommendMode("legacy")
        advanceUntilIdle()
        assertEquals(IrisUiState.HOME_MODE_TMDB, viewModel.uiState.value.homeRecommendMode)
        assertEquals(IrisUiState.HOME_MODE_TMDB, fakeCore.recommendMode)
    }

    @Test
    fun candidateIdAndSettingsCodecsHandleSpecialCharactersSafely() {
        val encoded = encodeCandidateId("site/a", "vod/1%2", "line/hd", "ep/01")
        assertEquals("site%2Fa/vod%2F1%252/line%2Fhd/ep%2F01", encoded)
        assertEquals(CandidateKey("site/a", "vod/1%2", "line/hd", "ep/01"), decodeCandidateKey(encoded))
        assertNull(decodeCandidateKey("a/b/c"))
        assertNull(decodeCandidateKey("a/b/c/d/e"))
        assertNull(decodeCandidateKey("a/ /c/d"))

        val prefs = IrisPlaybackPrefs(
            engineName = "mpv",
            softDecodePreferred = true,
            skipIntroOutro = false,
            autoEnterPip = true,
            danmakuEnabled = false,
            incognitoMode = true,
            autoFallbackLine = false,
        )
        val decodedPrefs = decodePlaybackPrefsJson(encodePlaybackPrefsJson(prefs))
        assertEquals(prefs.copy(engineName = "MPV"), decodedPrefs)

        val history = listOf("三体 \"第一部\"", "a\\b/c")
        assertEquals(history, decodeStringListJson(encodeStringListJson(history)))
    }

    private class FakeIrisCore(
        initialApiKey: String = "test-tmdb-key",
    ) : FfiIrisCoreInterface {
        var recommendMode: String = IrisUiState.HOME_MODE_TMDB
        private var currentTmdbConfig: FfiTmdbConfig = FfiTmdbConfig(
            apiKey = initialApiKey,
            region = TMDB_DEFAULT_REGION,
            language = TMDB_DEFAULT_LANGUAGE,
            apiBaseUrl = "",
            imageBaseUrl = "",
        )
        var lastTestedConfig: FfiTmdbConfig? = null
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
                jar = null,
                playerType = null,
                timeoutSec = null,
                click = null,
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
                jar = null,
                playerType = null,
                timeoutSec = null,
                click = null,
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
                jar = null,
                playerType = null,
                timeoutSec = null,
                click = null,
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
            danmakuUrl = null,
            formatHintOverride = null,
        )

        override fun getTmdbConfig(): FfiTmdbConfig = currentTmdbConfig

        override fun setTmdbConfig(config: FfiTmdbConfig) {
            currentTmdbConfig = config.copy(
                apiBaseUrl = config.apiBaseUrl.trimEnd('/'),
                imageBaseUrl = config.imageBaseUrl.trimEnd('/'),
            )
        }

        override suspend fun testTmdbConnection(config: FfiTmdbConfig?): FfiTmdbTestResult {
            lastTestedConfig = config
            return FfiTmdbTestResult(ok = true, message = "连接成功", latencyMs = 35uL)
        }

        override suspend fun tmdbHomeFeedJson(): String {
            if (currentTmdbConfig.apiKey.isBlank()) {
                throw IllegalStateException("$TMDB_KEY_MISSING_PREFIX 请先在设置中配置 TMDB API Key")
            }
            return """
                {
                  "hero": [
                    {
                      "media_key": {"config_id": "builtin-tmdb", "site_key": "tmdb", "item_id": "tv:1399"},
                      "title": "权力的游戏",
                      "poster_url": "https://img/poster.jpg",
                      "remarks": "8.4",
                      "year": "2011",
                      "is_folder": false,
                      "backdrop_url": "https://img/backdrop.jpg",
                      "synopsis": "七大王国史诗"
                    }
                  ],
                  "trending": [
                    {
                      "media_key": {"config_id": "builtin-tmdb", "site_key": "tmdb", "item_id": "tv:1399"},
                      "title": "权力的游戏",
                      "remarks": "8.4",
                      "year": "2011",
                      "is_folder": false
                    },
                    {
                      "media_key": {"config_id": "builtin-tmdb", "site_key": "tmdb", "item_id": "movie:550"},
                      "title": "搏击俱乐部",
                      "remarks": "8.4",
                      "year": "1999",
                      "is_folder": false
                    }
                  ],
                  "now_playing": [],
                  "on_the_air": [],
                  "top_rated": [],
                  "upcoming": []
                }
            """.trimIndent()
        }

        override suspend fun tmdbDetailJson(mediaType: String, tmdbId: ULong): String {
            if (currentTmdbConfig.apiKey.isBlank()) {
                throw IllegalStateException("$TMDB_KEY_MISSING_PREFIX 请先在设置中配置 TMDB API Key")
            }
            return if (mediaType == "tv") {
                """
                    {
                      "media_type": "tv",
                      "tmdb_id": $tmdbId,
                      "item_id": "tv:$tmdbId",
                      "title": "权力的游戏",
                      "original_title": "Game of Thrones",
                      "overview": "奇幻史诗",
                      "vote_average": 8.4,
                      "vote_count": 20000,
                      "status": "已完结",
                      "genres": ["剧情", "奇幻"],
                      "seasons": [
                        {"season_number": 0, "name": "特别篇", "episode_count": 10},
                        {"season_number": 1, "name": "第 1 季", "episode_count": 10},
                        {"season_number": 2, "name": "第 2 季", "episode_count": 10}
                      ],
                      "collection_id": 10,
                      "collection_name": "冰与火之歌系列",
                      "cast": [{"id": 1, "name": "Emilia Clarke", "role": "Daenerys", "department": "Acting"}],
                      "recommendations": [
                        {
                          "media_key": {"config_id": "builtin-tmdb", "site_key": "tmdb", "item_id": "movie:550"},
                          "title": "搏击俱乐部",
                          "is_folder": false
                        }
                      ]
                    }
                """.trimIndent()
            } else {
                """
                    {
                      "media_type": "movie",
                      "tmdb_id": $tmdbId,
                      "item_id": "movie:$tmdbId",
                      "title": "搏击俱乐部",
                      "original_title": "Fight Club",
                      "overview": "失眠职员的故事",
                      "vote_average": 8.4,
                      "vote_count": 28000,
                      "status": "已上映",
                      "genres": ["剧情"]
                    }
                """.trimIndent()
            }
        }

        override suspend fun tmdbSeasonDetailJson(seriesId: ULong, seasonNumber: UInt): String = """
            {
              "series_id": $seriesId,
              "season_number": $seasonNumber,
              "name": "第 $seasonNumber 季",
              "overview": "季简介",
              "episodes": [
                {"episode_number": 1, "season_number": $seasonNumber, "name": "第 1 集", "overview": "ep1"},
                {"episode_number": 2, "season_number": $seasonNumber, "name": "第 2 集", "overview": "ep2"}
              ]
            }
        """.trimIndent()

        override suspend fun tmdbCollectionDetailJson(collectionId: ULong): String = """
            {
              "id": $collectionId,
              "name": "冰与火之歌系列",
              "overview": "系列合集",
              "parts": [
                {
                  "media_key": {"config_id": "builtin-tmdb", "site_key": "tmdb", "item_id": "tv:1399"},
                  "title": "权力的游戏",
                  "is_folder": false
                }
              ]
            }
        """.trimIndent()

        override fun getHomeRecommendMode(): String = recommendMode

        override fun setHomeRecommendMode(mode: String) {
            recommendMode = mode
        }

        override fun ping(): String = "pong"

        var castDevices: List<FfiDlnaDevice> = emptyList()
        var castFailure: Exception? = null
        val castCalls = mutableListOf<Triple<String, String, String?>>()
        val playbackReports = mutableListOf<Triple<String, UInt?, Long>>()

        override suspend fun discoverDlnaRenderers(timeoutMs: ULong): List<FfiDlnaDevice> = castDevices
        override suspend fun castToDlnaRenderer(location: String, uri: String, metadata: String?) {
            castCalls += Triple(location, uri, metadata)
            castFailure?.let { throw it }
        }
        override fun reportPlaybackVerified(candidateId: String, startupLatencyMs: UInt?, checkedAtMs: Long) {
            playbackReports += Triple(candidateId, startupLatencyMs, checkedAtMs)
        }
        override fun playbackHealth(candidateId: String): FfiPlaybackHealth? = null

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

        override fun setJarSpiderHost(host: FfiJarSpiderHost, cacheDir: String, timeoutMs: ULong) = Unit

        override fun clearJarSpiderHost() = Unit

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
                    danmakuUrl = null,
                    formatHintOverride = null,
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
                        backdropUrl = null,
                        synopsis = null,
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
            TMDB_SITE_KEY -> FfiSiteHomeData(
                categories = listOf(
                    FfiCategoryItem("movie", "电影"),
                    FfiCategoryItem("tv", "剧集"),
                ),
                filters = mapOf(
                    "movie" to listOf(
                        FfiFilterGroup(
                            key = "year",
                            name = "年代",
                            options = listOf(FfiFilterOption("2025", "2025")),
                        ),
                    ),
                    "tv" to listOf(
                        FfiFilterGroup(
                            key = "sort",
                            name = "排序",
                            options = listOf(FfiFilterOption("评分最高", "vote_average.desc")),
                        ),
                    ),
                ),
                recommendations = emptyList(),
            )
            else -> FfiSiteHomeData(emptyList(), emptyMap(), emptyList())
        }

        override suspend fun siteList(
            siteKey: String,
            categoryId: String,
            filtersJson: String,
            page: UInt,
        ): FfiMediaPage {
            lastSiteListKey = siteKey
            lastFiltersJson = filtersJson
            if (siteKey == TMDB_SITE_KEY && currentTmdbConfig.apiKey.isBlank()) {
                throw IllegalStateException("$TMDB_KEY_MISSING_PREFIX 请先在设置中配置 TMDB API Key")
            }
            return FfiMediaPage(
                page = page,
                pageCount = 1u,
                items = listOf(
                    FfiMediaCard(
                        mediaKey = FfiMediaKey(TMDB_CONFIG_ID, TMDB_SITE_KEY, "movie:550"),
                        title = "搏击俱乐部",
                        posterUrl = null,
                        remarks = "8.4",
                        year = "1999",
                        isFolder = false,
                        backdropUrl = null,
                        synopsis = null,
                    ),
                ),
            )
        }

        override suspend fun benchmarkSourcePackSearch(
            keyword: String,
            maxConcurrency: UInt,
            cancelAfterMs: ULong?,
        ): FfiSourcePackBenchmarkReport = FfiSourcePackBenchmarkReport(
            keyword = keyword,
            totalSites = 0u,
            completedSites = 0u,
            succeededSites = 0u,
            failedSites = 0u,
            cancelledSites = 0u,
            totalElapsedMs = 0uL,
            cancelLatencyMs = null,
            peakJsMemoryBytes = 0uL,
            currentJsMemoryBytes = 0uL,
            timings = emptyList(),
        )

        override suspend fun checkSourcePackUpdate(): FfiSourcePackStatus = sourcePackStatus()

        override suspend fun cleanupPanTemp(panId: String): FfiPanCleanupResult =
            FfiPanCleanupResult(0uL, null, null, null)

        override fun deletePanCreds(panId: String) = Unit

        override suspend fun getPanCapabilities(): List<FfiPanCapability> = emptyList()

        override suspend fun installOrUpdateSourcePack(manifestUrl: String): FfiSourcePackStatus =
            sourcePackStatus()

        override fun listPanAccountSummaries(): List<FfiPanAccountSummary> = emptyList()

        override suspend fun resolveEpisodeRich(
            siteKey: String,
            itemId: String,
            lineKey: String,
            episode: FfiEpisodeItem,
        ): FfiSourcePackPlayOutcome = FfiSourcePackPlayOutcome(
            outcome = resolveEpisode(siteKey, itemId, lineKey, episode),
            qualityOptions = emptyList(),
            panNotice = null,
            pan = null,
        )

        override suspend fun restoreCachedSourcePack(): FfiSourcePackStatus = sourcePackStatus()

        override fun savePanCredsJson(panId: String, credsJson: String): FfiPanAccountSummary =
            FfiPanAccountSummary(panId, true, emptyList(), "")

        override suspend fun siteDetailRich(siteKey: String, itemId: String): FfiSourcePackDetailOutcome =
            FfiSourcePackDetailOutcome(
                detail = siteDetail(siteKey, itemId),
                panNotice = null,
            )

        override fun sourcePackStatus(): FfiSourcePackStatus = FfiSourcePackStatus(
            installed = false,
            manifestUrl = "",
            packId = "",
            name = "",
            version = "",
            sitesVersion = "",
            enabledSiteCount = 0u,
            hostApiVersion = 1u,
            minHostVersion = "0.1.0",
            hostVersionWarning = null,
            updatedAtMs = 0L,
            lastError = null,
        )

        override fun uninstallSourcePack() = Unit

        override suspend fun verifyPanCreds(panId: String): FfiPanVerifyResult =
            FfiPanVerifyResult(false, null, null, null, null, null, null, null)

        override fun supportedPanQrIds(): List<String> = emptyList()

        override suspend fun startPanQrLogin(panId: String): FfiPanQrSession =
            throw UnsupportedOperationException("unused in unit test")

        override suspend fun pollPanQrLogin(sessionId: String): FfiPanQrPollResult =
            throw UnsupportedOperationException("unused in unit test")

        override fun cancelPanQrLogin(sessionId: String): Boolean = false

        override suspend fun importConfigOrSourcePackUrl(
            id: String,
            name: String,
            sourceUrl: String,
            nowMs: Long,
        ): FfiImportUrlOutcome = throw UnsupportedOperationException("unused in unit test")

        override fun getAppUpdateConfig(): FfiAppUpdateConfig =
            FfiAppUpdateConfig("", emptyList(), "")

        override fun saveAppUpdateConfig(manifestUrl: String, mirrorUrls: List<String>): FfiAppUpdateConfig =
            FfiAppUpdateConfig(manifestUrl, mirrorUrls, "")

        override fun setIgnoredUpdateVersion(version: String) = Unit

        override suspend fun checkAppUpdate(
            currentVersion: String,
            currentVersionCode: ULong,
            platform: String,
            arch: String,
            includeIgnored: Boolean,
        ): FfiAppUpdateCheckResult = throw UnsupportedOperationException("unused in unit test")

        override suspend fun downloadAppUpdate(
            version: String,
            `package`: FfiAppUpdatePackage,
            cacheDir: String,
        ): FfiAppUpdateDownloadStatus = throw UnsupportedOperationException("unused in unit test")

        override fun getAppUpdateDownloadStatus(): FfiAppUpdateDownloadStatus = FfiAppUpdateDownloadStatus(
            state = "idle",
            version = "",
            packageType = "",
            downloadedBytes = 0uL,
            totalBytes = 0uL,
            percent = 0u,
            speedBytesPerSec = 0uL,
            localPath = null,
            error = null,
        )

        override fun cancelAppUpdateDownload(): Boolean = false

        override fun resetAppUpdateDownloadStatus() = Unit
    }
}
