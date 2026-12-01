package app.irisoptic.featurestate

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveGroup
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
class IrisAppViewModelTest {

    @Test
    fun autoFallbackSwitchesUpToThreeLinesMatchesEpisodeAndResetsOnManualSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = PlaybackStubIrisCore()
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        val lines = listOf(
            FfiPlayLine("line-0", "VIP线路", listOf(FfiEpisodeItem("e0-1", "第01集", "https://cdn0/1.m3u8"))),
            FfiPlayLine("line-1", "高清线路1", listOf(FfiEpisodeItem("e1-1", "EP1", "https://cdn1/1.m3u8"))),
            FfiPlayLine("line-2", "高清线路2", listOf(FfiEpisodeItem("e2-1", "第1集", "https://cdn2/1.m3u8"))),
            FfiPlayLine("line-3", "备用线路3", listOf(FfiEpisodeItem("e3-1", "1", "https://cdn3/1.m3u8"))),
            FfiPlayLine("line-4", "备用线路4", listOf(FfiEpisodeItem("e4-1", "第01集", "https://cdn4/1.m3u8"))),
        )
        val detail = sampleDetail(lines)

        viewModel.playEpisode(detail, lines[0], lines[0].episodes[0])
        advanceUntilIdle()

        assertEquals("https://cdn0/1.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertEquals(5, viewModel.uiState.value.activePlayerLines.size)
        assertEquals(0, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("第01集", viewModel.uiState.value.activePlayerEpisodeName)

        // Attempt 1 -> line-1
        assertTrue(viewModel.tryAutoFallbackNextLine("TLS handshake failed"))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn1/1.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertTrue(viewModel.uiState.value.playerSwitchNotice.orEmpty().contains("VIP线路"))
        assertTrue(viewModel.uiState.value.playerSwitchNotice.orEmpty().contains("高清线路1"))

        // Attempt 2 -> line-2
        assertTrue(viewModel.tryAutoFallbackNextLine("HTTP 403"))
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn2/1.m3u8", viewModel.uiState.value.activePlayback?.url)

        // Attempt 3 -> line-3
        assertTrue(viewModel.tryAutoFallbackNextLine("HTTP 404"))
        advanceUntilIdle()
        assertEquals(3, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn3/1.m3u8", viewModel.uiState.value.activePlayback?.url)

        // Attempt 4 -> rejected because cap of 3 automatic switches reached
        assertFalse(viewModel.tryAutoFallbackNextLine("Connection timeout"))
        assertNull(viewModel.uiState.value.playerSwitchNotice)

        // Manual switch resets attempt counter and tried set
        viewModel.switchPlayerLineAndEpisode(lineIndex = 4, episodeIndex = 0)
        advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn4/1.m3u8", viewModel.uiState.value.activePlayback?.url)

        // Auto-fallback works again after manual switch (wraps to line-0)
        assertTrue(viewModel.tryAutoFallbackNextLine("HTTP 502"))
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn0/1.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertNotNull(viewModel.uiState.value.playerSwitchNotice)

        viewModel.clearPlayerSwitchNotice()
        assertNull(viewModel.uiState.value.playerSwitchNotice)
    }

    @Test
    fun autoFallbackSkipsParserLineAndSwitchesToNextDirectLine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = PlaybackStubIrisCore(parserLineKeys = setOf("line-parser"))
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        val lines = listOf(
            FfiPlayLine("line-a", "主线", listOf(FfiEpisodeItem("ea-1", "第1集", "https://bad/1.m3u8"))),
            FfiPlayLine("line-parser", "需解析线", listOf(FfiEpisodeItem("ep-1", "第1集", "https://vip/1"))),
            FfiPlayLine("line-b", "直连备线", listOf(FfiEpisodeItem("eb-1", "第1集", "https://good/1.m3u8"))),
        )
        val detail = sampleDetail(lines)

        viewModel.playEpisode(detail, lines[0], lines[0].episodes[0])
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.activePlayerLineIndex)

        assertTrue(viewModel.tryAutoFallbackNextLine("HTTP 403"))
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://good/1.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertTrue(viewModel.uiState.value.playerSwitchNotice.orEmpty().contains("直连备线"))
    }

    @Test
    fun manualSwitchUpdatesEpisodeAndCloseClearsPlayerState() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = PlaybackStubIrisCore()
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        val lines = listOf(
            FfiPlayLine(
                "line-0",
                "主线",
                listOf(
                    FfiEpisodeItem("e0-1", "第1集", "https://cdn0/1.m3u8"),
                    FfiEpisodeItem("e0-2", "第2集", "https://cdn0/2.m3u8"),
                ),
            ),
            FfiPlayLine(
                "line-1",
                "蓝光线",
                listOf(
                    FfiEpisodeItem("e1-1", "第1集", "https://cdn1/1.m3u8"),
                    FfiEpisodeItem("e1-2", "第2集", "https://cdn1/2.m3u8"),
                ),
            ),
        )
        val detail = sampleDetail(lines)

        viewModel.playEpisode(detail, lines[0], lines[0].episodes[0])
        advanceUntilIdle()

        viewModel.switchPlayerLineAndEpisode(lineIndex = 1, episodeIndex = 1)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("第2集", viewModel.uiState.value.activePlayerEpisodeName)
        assertEquals("https://cdn1/2.m3u8", viewModel.uiState.value.activePlayback?.url)

        viewModel.closePlayback()
        assertNull(viewModel.uiState.value.activePlayback)
        assertTrue(viewModel.uiState.value.activePlayerLines.isEmpty())
        assertNull(viewModel.uiState.value.playerSwitchNotice)
    }

    @Test
    fun openDetailProbesLinesAutoSelectsFastestAvailableAndCachesResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val lines = listOf(
            FfiPlayLine("line-dead", "失效主线", listOf(FfiEpisodeItem("e0", "第1集", "https://dead/1.m3u8"))),
            FfiPlayLine("line-slow", "较慢备线", listOf(FfiEpisodeItem("e1", "第1集", "https://slow/1.m3u8"))),
            FfiPlayLine("line-fast", "极速直连", listOf(FfiEpisodeItem("e2", "第1集", "https://fast/1.m3u8"))),
        )
        val detail = sampleDetail(lines)
        val probeResults = listOf(
            FfiLineProbeStatus("line-dead", "失效主线", IrisUiState.LINE_PROBE_STATUS_FAILED, null, "HTTP 404"),
            FfiLineProbeStatus("line-slow", "较慢备线", IrisUiState.LINE_PROBE_STATUS_SLOW, 1250UL, null),
            FfiLineProbeStatus("line-fast", "极速直连", IrisUiState.LINE_PROBE_STATUS_OK, 180UL, null),
        )
        val fakeCore = PlaybackStubIrisCore(
            detailByKey = mapOf("site-1::item-1" to detail),
            probeResults = probeResults,
        )
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        viewModel.openDetail("site-1", "item-1")
        advanceUntilIdle()

        assertEquals(1, fakeCore.probeCallCount)
        assertFalse(viewModel.uiState.value.isProbingDetailLines)
        assertEquals(3, viewModel.uiState.value.detailLineProbeMap.size)
        assertEquals(IrisUiState.LINE_PROBE_STATUS_OK, viewModel.uiState.value.detailProbeStatusFor(lines[2])?.status)
        // Line 0 failed -> auto-selected fastest OK line (index 2)
        assertEquals(2, viewModel.uiState.value.detailPreferredLineIndex)

        // Closing and reopening same detail hits cache without re-probing
        viewModel.closeDetail()
        viewModel.openDetail("site-1", "item-1")
        advanceUntilIdle()

        assertEquals(1, fakeCore.probeCallCount)
        assertEquals(2, viewModel.uiState.value.detailPreferredLineIndex)
        assertEquals(180UL, viewModel.uiState.value.detailProbeStatusFor(lines[2])?.latencyMs)
    }

    @Test
    fun manualDetailLineSelectionIsPreservedOverAutoPreference() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val lines = listOf(
            FfiPlayLine("line-dead", "失效主线", listOf(FfiEpisodeItem("e0", "第1集", "https://dead/1.m3u8"))),
            FfiPlayLine("line-ok", "可用线路", listOf(FfiEpisodeItem("e1", "第1集", "https://ok/1.m3u8"))),
            FfiPlayLine("line-manual", "手动备线", listOf(FfiEpisodeItem("e2", "第1集", "https://manual/1.m3u8"))),
        )
        val probeGate = CompletableDeferred<List<FfiLineProbeStatus>>()
        val fakeCore = PlaybackStubIrisCore(
            detailByKey = mapOf("site-1::item-1" to sampleDetail(lines)),
            probeDeferred = probeGate,
        )
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        viewModel.openDetail("site-1", "item-1")
        runCurrent()
        assertNotNull(viewModel.uiState.value.detail)
        assertTrue(viewModel.uiState.value.isProbingDetailLines)

        viewModel.selectDetailLine(2)
        probeGate.complete(
            listOf(
                FfiLineProbeStatus("line-dead", "失效主线", IrisUiState.LINE_PROBE_STATUS_FAILED, null, "timeout"),
                FfiLineProbeStatus("line-ok", "可用线路", IrisUiState.LINE_PROBE_STATUS_OK, 120UL, null),
            ),
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isProbingDetailLines)
        assertEquals(2, viewModel.uiState.value.detailLineProbeMap.size)
        assertEquals(2, viewModel.uiState.value.detailPreferredLineIndex)
    }

    @Test
    fun directDanmakuLoadsAsyncRespectsSettingToggleAndClearsOnClose() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sampleDanmaku = listOf(
            FfiDanmakuItem(1200UL, FfiDanmakuMode.SCROLL, 0xFFFFFFu, "前排打卡"),
            FfiDanmakuItem(5400UL, FfiDanmakuMode.TOP, 0x7DD3FCu, "高能名场面"),
        )
        val fakeCore = PlaybackStubIrisCore(
            initialSettings = mutableMapOf(IrisUiState.SETTING_DANMAKU_ENABLED to "false"),
            danmakuItems = sampleDanmaku,
        )
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        // Loaded persisted setting = false
        assertFalse(viewModel.uiState.value.danmakuEnabled)

        val line = FfiPlayLine("line-0", "高清线路", listOf(FfiEpisodeItem("e1", "第01集", "https://cdn/1.m3u8")))
        val detail = sampleDetail(listOf(line))

        viewModel.playEpisode(detail, line, line.episodes[0])
        advanceUntilIdle()

        // Danmaku disabled -> should not fetch
        assertEquals(0, fakeCore.danmakuCallCount)
        assertTrue(viewModel.uiState.value.activeDanmakuItems.isEmpty())

        // Enabling danmaku mid-playback persists setting & triggers async fetch
        viewModel.setDanmakuEnabled(true)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.danmakuEnabled)
        assertEquals("true", fakeCore.settings[IrisUiState.SETTING_DANMAKU_ENABLED])
        assertEquals(1, fakeCore.danmakuCallCount)
        assertEquals("测试剧集", fakeCore.lastDanmakuTitle)
        assertEquals("第01集", fakeCore.lastDanmakuEpisode)
        assertEquals("2026", fakeCore.lastDanmakuYear)
        assertEquals(2, viewModel.uiState.value.activeDanmakuCount)
        assertFalse(viewModel.uiState.value.isLoadingDanmaku)

        // Closing playback clears active danmaku items
        viewModel.closePlayback()
        assertTrue(viewModel.uiState.value.activeDanmakuItems.isEmpty())
        assertFalse(viewModel.uiState.value.isLoadingDanmaku)
    }

    private fun sampleDetail(lines: List<FfiPlayLine>): FfiMediaDetail = FfiMediaDetail(
        mediaKey = FfiMediaKey("cfg", "site-1", "item-1"),
        title = "测试剧集",
        posterUrl = null,
        remarks = "HD",
        year = "2026",
        area = "CN",
        actors = null,
        director = null,
        description = null,
        lines = lines,
    )

    private class PlaybackStubIrisCore(
        private val parserLineKeys: Set<String> = emptySet(),
        private val detailByKey: Map<String, FfiMediaDetail> = emptyMap(),
        private val probeResults: List<FfiLineProbeStatus> = emptyList(),
        private val probeDeferred: CompletableDeferred<List<FfiLineProbeStatus>>? = null,
        private val danmakuItems: List<FfiDanmakuItem> = emptyList(),
        initialSettings: MutableMap<String, String> = mutableMapOf(),
    ) : FfiIrisCoreInterface {
        val settings: MutableMap<String, String> = initialSettings
        var probeCallCount: Int = 0
            private set
        var danmakuCallCount: Int = 0
            private set
        var lastDanmakuTitle: String? = null
            private set
        var lastDanmakuEpisode: String? = null
            private set
        var lastDanmakuYear: String? = null
            private set

        override fun classifySourceHint(rawType: Int, api: String): FfiSourceProtocol = FfiSourceProtocol.CMS_JSON
        override fun coreVersion(): String = "0.1.0-test"
        override fun ping(): String = "pong"
        override fun getHomeRecommendMode(): String = IrisUiState.HOME_MODE_OFF
        override fun setHomeRecommendMode(mode: String) = Unit
        override fun listConfigs(): List<FfiConfigRecord> = emptyList()
        override fun activeSites(): List<FfiSiteDescriptor> = emptyList()
        override fun listWatchHistory(limit: UInt): List<FfiWatchHistoryRecord> = emptyList()
        override fun listFavorites(limit: UInt): List<FfiFavoriteRecord> = emptyList()
        override fun listSearchHistory(limit: UInt): List<String> = emptyList()
        override fun clearSearchHistory() = Unit
        override fun clearWatchHistory() = Unit
        override fun saveWatchHistory(record: FfiWatchHistoryRecord) = Unit
        override fun isFavorite(key: FfiMediaKey): Boolean = false
        override fun upsertFavorite(fav: FfiFavoriteRecord) = Unit
        override fun removeFavorite(key: FfiMediaKey) = Unit
        override fun getSetting(key: String): String? = settings[key]
        override fun setSetting(key: String, value: String) {
            settings[key] = value
        }
        override fun setSiteEnabled(siteKey: String, enabled: Boolean) = Unit
        override fun switchActiveConfig(configId: String) = Unit
        override fun getSkipIntroOutro(key: FfiMediaKey): FfiSkipIntroOutro? = null
        override fun setSkipIntroOutro(key: FfiMediaKey, skip: FfiSkipIntroOutro) = Unit
        override fun computeEffectiveStartMs(savedPosMs: ULong, skip: FfiSkipIntroOutro?): ULong = savedPosMs
        override fun shouldSkipOutro(positionMs: ULong, durationMs: ULong?, skip: FfiSkipIntroOutro?): Boolean = false
        override fun parseDanmakuAuto(raw: String): List<FfiDanmakuItem> = emptyList()
        override fun exportLocalBackupJson(nowMs: Long): String = "{}"
        override fun restoreLocalBackupJson(json: String, overwriteExisting: Boolean): FfiRestoreSummary =
            FfiRestoreSummary(0u, 0u, 0u)
        override fun parseLivePlaylist(rawText: String): List<FfiLiveGroup> = emptyList()
        override fun parseXmltvGuide(rawXml: String): FfiEpgGuide = FfiEpgGuide(emptyList(), emptyList())
        override fun previewConfigText(sourceUrl: String, rawText: String): FfiConfigCandidate =
            throw UnsupportedOperationException()
        override suspend fun previewConfigUrl(sourceUrl: String): FfiConfigCandidate =
            throw UnsupportedOperationException()
        override fun activateConfig(
            id: String,
            name: String,
            candidate: FfiConfigCandidate,
            nowMs: Long,
        ): FfiConfigRecord = throw UnsupportedOperationException()
        override fun decidePlaybackRecovery(
            lines: List<FfiPlayLine>,
            currentLineKey: String,
            currentEpisodeName: String,
            triedLineKeys: List<String>,
            errorKind: FfiPlayerErrorKind,
            autoSwitchEnabled: Boolean,
        ): FfiPlaybackRecoveryAction = FfiPlaybackRecoveryAction.ManualIntervention("test")
        override suspend fun doubanRecommendations(category: String, page: UInt): FfiMediaPage =
            FfiMediaPage(page, 1u, emptyList())
        override suspend fun siteHome(siteKey: String): FfiSiteHomeData =
            FfiSiteHomeData(emptyList(), emptyMap(), emptyList())
        override suspend fun siteList(siteKey: String, categoryId: String, filtersJson: String, page: UInt): FfiMediaPage =
            FfiMediaPage(page, 1u, emptyList())
        override suspend fun searchSite(siteKey: String, keyword: String, page: UInt): FfiMediaPage =
            FfiMediaPage(page, 1u, emptyList())
        override suspend fun siteDetail(siteKey: String, itemId: String): FfiMediaDetail =
            detailByKey["$siteKey::$itemId"] ?: throw UnsupportedOperationException()
        override suspend fun demoResolvePlay(
            mediaKey: FfiMediaKey,
            episodeKey: String,
            lineKey: String,
            testUrl: String,
        ): FfiPlayRequest = throw UnsupportedOperationException()

        override suspend fun resolveEpisode(
            siteKey: String,
            itemId: String,
            lineKey: String,
            episode: FfiEpisodeItem,
        ): FfiResolveOutcome {
            if (lineKey in parserLineKeys) {
                return FfiResolveOutcome.NeedsParser(rawUrl = episode.token, headers = emptyList())
            }
            return FfiResolveOutcome.Direct(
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
        }

        override suspend fun probePlayLines(lines: List<FfiPlayLine>, maxLines: UInt): List<FfiLineProbeStatus> {
            probeCallCount++
            return probeDeferred?.await() ?: probeResults
        }

        override suspend fun fetchDanmakuByTitle(
            title: String,
            episodeName: String,
            year: String?,
            directUrl: String?,
        ): List<FfiDanmakuItem> {
            danmakuCallCount++
            lastDanmakuTitle = title
            lastDanmakuEpisode = episodeName
            lastDanmakuYear = year
            return danmakuItems
        }
    }
}
