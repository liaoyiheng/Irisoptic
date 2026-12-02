package app.irisoptic.featurestate

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiMediaPage
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSourceProtocol

@OptIn(ExperimentalCoroutinesApi::class)
class IrisSearchDetailViewModelTest {

    @Test
    fun searchPublishesFastSiteWhileSlowSiteIsStillLoading() = runTest {
        val slowResult = CompletableDeferred<FfiMediaPage>()
        val fastResult = CompletableDeferred<FfiMediaPage>()
        val sites = listOf("slow", "fast").map { key ->
            FfiSiteDescriptor(
                key = key, name = key, rawType = 1, protocol = FfiSourceProtocol.CMS_JSON,
                api = "https://example.com/$key", playUrl = null, ext = null, searchable = true,
                quickSearch = false, filterable = false, changeable = true, enabled = true, supportReason = null,
                jar = null, playerType = null, timeoutSec = null, click = null,
            )
        }
        val core = FakeIrisCore(sites = sites, searchPages = mapOf("slow" to slowResult, "fast" to fastResult))
        val viewModel = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler), clockMs = { testScheduler.currentTime })
        runCurrent()
        viewModel.search("电影")
        runCurrent()
        assertEquals(listOf(SiteSearchState.Loading, SiteSearchState.Loading), viewModel.uiState.value.searchResults.map { it.status })

        val card = FfiMediaCard(FfiMediaKey("cfg", "fast", "movie"), "电影", null, null, null, false, null, null)
        advanceTimeBy(10)
        fastResult.complete(FfiMediaPage(1u, 1u, listOf(card)))
        runCurrent()
        val partial = viewModel.uiState.value
        assertTrue(partial.isSearching)
        assertEquals(listOf("slow", "fast"), partial.searchResults.map { it.siteKey })
        assertEquals(listOf(SiteSearchState.Loading, SiteSearchState.Done), partial.searchResults.map { it.status })
        assertEquals(listOf(card), partial.searchResults[1].items)
        assertEquals(10L, partial.searchResults[1].elapsedMs)

        advanceTimeBy(20)
        slowResult.complete(FfiMediaPage(1u, 1u, emptyList()))
        runCurrent()
        val finished = viewModel.uiState.value
        assertFalse(finished.isSearching)
        assertEquals(SiteSearchState.Empty, finished.searchResults[0].status)
        assertEquals(30L, finished.searchResults[0].elapsedMs)
        assertEquals(partial.searchResults[1], finished.searchResults[1])
        assertEquals(listOf("电影"), finished.searchHistory)
    }

    @Test
    fun searchHistoryPersistsAcrossRestartsAndClearsSetting() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sharedSettings = mutableMapOf<String, String>()
        val site = FfiSiteDescriptor(
            key = "s1", name = "站点1", rawType = 1, protocol = FfiSourceProtocol.CMS_JSON,
            api = "https://example.com/s1", playUrl = null, ext = null, searchable = true,
            quickSearch = false, filterable = false, changeable = true, enabled = true, supportReason = null,
            jar = null, playerType = null, timeoutSec = null, click = null,
        )
        val core1 = FakeIrisCore(initialSettings = sharedSettings, sites = listOf(site))
        val vm1 = IrisAppViewModel(core = core1, ioDispatcher = dispatcher)
        advanceUntilIdle()

        vm1.search("流浪地球")
        advanceUntilIdle()
        assertEquals(listOf("流浪地球"), vm1.uiState.value.searchHistory)
        assertEquals(listOf("流浪地球"), decodeStringListJson(sharedSettings[SETTING_SEARCH_HISTORY]))

        // New ViewModel instance restores from iris_search_history_v1
        val core2 = FakeIrisCore(initialSettings = sharedSettings, sites = listOf(site))
        val vm2 = IrisAppViewModel(core = core2, ioDispatcher = dispatcher)
        advanceUntilIdle()
        assertEquals(listOf("流浪地球"), vm2.uiState.value.searchHistory)

        vm2.clearSearchHistory()
        advanceUntilIdle()
        assertTrue(vm2.uiState.value.searchHistory.isEmpty())
        assertEquals("[]", sharedSettings[SETTING_SEARCH_HISTORY])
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
        val fakeCore = FakeIrisCore(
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
        val fakeCore = FakeIrisCore(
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
        val fakeCore = FakeIrisCore(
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

    @Test
    fun playbackProgressThrottlesRespectsIncognitoResumesAndDeletesHistory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 1_000L
        val line0 = FfiPlayLine(
            "line-0",
            "主线",
            listOf(
                FfiEpisodeItem("ep-1", "第1集", "https://cdn0/1.m3u8"),
                FfiEpisodeItem("ep-2", "第2集", "https://cdn0/2.m3u8"),
            ),
        )
        val line1 = FfiPlayLine(
            "line-1",
            "备线",
            listOf(
                FfiEpisodeItem("ep-b1", "第1集", "https://cdn1/1.m3u8"),
                FfiEpisodeItem("ep-b2", "第2集", "https://cdn1/2.m3u8"),
            ),
        )
        val detail = sampleDetail(listOf(line0, line1))
        val fakeCore = FakeIrisCore(detailByKey = mapOf("site-1::item-1" to detail))
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
            clockMs = { nowMs },
        )
        advanceUntilIdle()

        viewModel.playEpisode(detail, line1, line1.episodes[1])
        advanceUntilIdle()
        assertEquals(1, fakeCore.savedHistory.size)

        // Too soon (< 10_000ms) -> throttled
        nowMs = 5_000L
        viewModel.reportPlaybackProgress(positionMs = 12_000L, durationMs = 240_000L)
        advanceUntilIdle()
        assertEquals(0UL, fakeCore.savedHistory.first().positionMs)

        // Elapsed >= 10_000ms but delta < 2_000ms -> throttled
        nowMs = 15_000L
        viewModel.reportPlaybackProgress(positionMs = 1_500L, durationMs = 240_000L)
        advanceUntilIdle()
        assertEquals(0UL, fakeCore.savedHistory.first().positionMs)

        // Elapsed >= 10_000ms and delta >= 2_000ms -> persisted
        viewModel.reportPlaybackProgress(positionMs = 45_000L, durationMs = 240_000L)
        advanceUntilIdle()
        assertEquals(45_000UL, fakeCore.savedHistory.first().positionMs)
        assertEquals(240_000UL, fakeCore.savedHistory.first().durationMs)
        assertEquals("line-1", fakeCore.savedHistory.first().lineKey)
        assertEquals("ep-b2", fakeCore.savedHistory.first().episodeKey)
        assertEquals(45_000UL, viewModel.uiState.value.watchHistory.first().positionMs)

        // Force write bypasses throttle
        nowMs = 16_000L
        viewModel.reportPlaybackProgress(positionMs = 46_000L, durationMs = 240_000L, force = true)
        advanceUntilIdle()
        assertEquals(46_000UL, fakeCore.savedHistory.first().positionMs)

        // Incognito skips writing even with force = true
        viewModel.updatePlaybackPrefs { it.copy(incognitoMode = true) }
        nowMs = 50_000L
        viewModel.reportPlaybackProgress(positionMs = 90_000L, durationMs = 240_000L, force = true)
        advanceUntilIdle()
        assertEquals(46_000UL, fakeCore.savedHistory.first().positionMs)

        // Resume watch history restores line, episode, and startPositionMs
        val savedRecord = fakeCore.savedHistory.first()
        viewModel.closePlayback()
        viewModel.resumeWatchHistory(savedRecord)
        advanceUntilIdle()
        val resumed = requireNotNull(viewModel.uiState.value.activePlayback)
        assertEquals("https://cdn1/2.m3u8", resumed.url)
        assertEquals(46_000L, resumed.startPositionMs)
        assertEquals(46_000L, resumed.effectiveStartMs)
        assertEquals(1, viewModel.uiState.value.activePlayerLineIndex)

        // Delete single item removes it from core & UI state
        viewModel.deleteWatchHistoryItem("site-1", "item-1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.watchHistory.isEmpty())
        assertTrue(fakeCore.savedHistory.isEmpty())
    }
}
