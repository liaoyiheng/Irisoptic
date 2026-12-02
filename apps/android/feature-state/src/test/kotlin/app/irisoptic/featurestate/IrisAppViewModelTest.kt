package app.irisoptic.featurestate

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
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiSkipIntroOutro

@OptIn(ExperimentalCoroutinesApi::class)
class IrisAppViewModelTest {

    @Test
    fun missingCandidateFieldsSkipPlaybackReport() = runTest {
        val core = FakeIrisCore()
        val viewModel = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler), clockMs = { 500L })
        val episode = FfiEpisodeItem("ep", "第1集", "https://example.com/1.m3u8")
        val line = FfiPlayLine("line", "主线", listOf(episode))
        val detail = sampleDetail(listOf(line))
        viewModel.playEpisode(detail, line, episode)
        runCurrent()
        val playback = requireNotNull(viewModel.uiState.value.activePlayback)

        for (id in listOf(null, "/item/line/ep", "site//line/ep", "site/item/ /ep", "site/item/line/", "site/item/line/ep")) {
            viewModel.reportPlaybackStarted(playback.requestId, id, 80L)
        }
        runCurrent()
        assertTrue(core.playbackReports.isEmpty())

        viewModel.reportPlaybackStarted(playback.requestId, playback.candidateId, 80L)
        runCurrent()
        assertEquals(listOf(Triple("site-1/item-1/line/ep", 80u, 500L)), core.playbackReports)
        assertEquals(80u, viewModel.uiState.value.activePlayback?.verifiedStartupLatencyMs)
    }

    @Test
    fun restartingSameCandidateRequiresNewStartupEvidence() = runTest {
        val core = FakeIrisCore()
        val viewModel = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        val episode = FfiEpisodeItem("ep", "第1集", "https://example.com/1.m3u8")
        val line = FfiPlayLine("line", "主线", listOf(episode))
        val detail = sampleDetail(listOf(line))
        viewModel.playEpisode(detail, line, episode)
        runCurrent()
        val first = requireNotNull(viewModel.uiState.value.activePlayback)
        viewModel.reportPlaybackStarted(first.requestId, first.candidateId, 80L)
        runCurrent()

        viewModel.playEpisode(detail, line, episode)
        runCurrent()
        val restarted = requireNotNull(viewModel.uiState.value.activePlayback)
        assertEquals(first.candidateId, restarted.candidateId)
        assertTrue(first.requestId != restarted.requestId)
        assertNull(restarted.verifiedStartupLatencyMs)

        viewModel.reportPlaybackStarted(first.requestId, first.candidateId, 120L)
        runCurrent()
        assertEquals(listOf(80u), core.playbackReports.map { it.second })
        assertNull(viewModel.uiState.value.activePlayback?.verifiedStartupLatencyMs)

        viewModel.reportPlaybackStarted(restarted.requestId, restarted.candidateId, 95L)
        runCurrent()
        assertEquals(95u, viewModel.uiState.value.activePlayback?.verifiedStartupLatencyMs)
    }

    @Test
    fun candidateIdWithSlashesEncodesSafelyAndReportsVerification() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher, clockMs = { 999L })
        advanceUntilIdle()

        val episode = FfiEpisodeItem("ep/1%a", "第1集", "https://example.com/1.m3u8")
        val line = FfiPlayLine("line/hd", "高清/主线", listOf(episode))
        val detail = FfiMediaDetail(
            mediaKey = FfiMediaKey("cfg", "site/cn", "vod/2026/01"),
            title = "测试",
            posterUrl = null,
            remarks = null,
            year = null,
            area = null,
            actors = null,
            director = null,
            description = null,
            lines = listOf(line),
        )

        viewModel.playEpisode(detail, line, episode)
        advanceUntilIdle()
        val playback = requireNotNull(viewModel.uiState.value.activePlayback)
        val decoded = requireNotNull(decodeCandidateKey(playback.candidateId))
        assertEquals(CandidateKey("site/cn", "vod/2026/01", "line/hd", "ep/1%a"), decoded)

        viewModel.reportPlaybackStarted(playback.requestId, playback.candidateId, 120L)
        advanceUntilIdle()
        assertEquals(1, fakeCore.playbackReports.size)
        assertEquals(playback.candidateId, fakeCore.playbackReports.first().first)
        assertEquals(120u, viewModel.uiState.value.activePlayback?.verifiedStartupLatencyMs)
    }

    @Test
    fun autoFallbackSwitchesUpToThreeLinesMatchesEpisodeAndResetsOnManualSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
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
        val fakeCore = FakeIrisCore(parserLineKeys = setOf("line-parser"))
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
        val fakeCore = FakeIrisCore()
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
    fun midPlaybackErrorFallbackPreservesPositionAndStopsOnDrmOrDisabledPref() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore()
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        val lines = listOf(
            FfiPlayLine("line-0", "线路A", listOf(FfiEpisodeItem("e0", "第1集", "https://cdn0/1.m3u8"))),
            FfiPlayLine("line-1", "线路B", listOf(FfiEpisodeItem("e1", "第1集", "https://cdn1/1.m3u8"))),
        )
        val detail = sampleDetail(lines)
        viewModel.playEpisode(detail, lines[0], lines[0].episodes[0])
        advanceUntilIdle()

        // Simulate playback already started and progressed to 75_000ms
        val first = requireNotNull(viewModel.uiState.value.activePlayback)
        viewModel.reportPlaybackStarted(first.requestId, first.candidateId, 80L)
        viewModel.reportPlaybackProgress(75_000L, 300_000L)
        advanceUntilIdle()

        // DRM error -> ManualIntervention, no switch
        assertFalse(viewModel.tryAutoFallbackNextLine("DRM Widevine error"))
        assertEquals(0, viewModel.uiState.value.activePlayerLineIndex)

        // Network error mid-playback -> switches to line-1 and preserves 75_000ms
        assertTrue(viewModel.tryAutoFallbackNextLine("Socket timeout"))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.activePlayerLineIndex)
        assertEquals("https://cdn1/1.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertEquals(75_000L, viewModel.uiState.value.activePlayback?.startPositionMs)

        // All lines exhausted -> does not loop back to line-0
        assertFalse(viewModel.tryAutoFallbackNextLine("HTTP 502"))

        // Auto fallback disabled -> rejected immediately
        viewModel.switchPlayerLineAndEpisode(0, 0)
        advanceUntilIdle()
        viewModel.updatePlaybackPrefs { it.copy(autoFallbackLine = false) }
        assertFalse(viewModel.tryAutoFallbackNextLine("HTTP 502"))
    }

    @Test
    fun skipIntroOutroAppliesEffectiveStartSavesConfigAndChecksOutro() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val line = FfiPlayLine(
            "line-0",
            "主线",
            listOf(
                FfiEpisodeItem("ep-1", "第1集", "https://cdn0/1.m3u8"),
                FfiEpisodeItem("ep-2", "第2集", "https://cdn0/2.m3u8"),
            ),
        )
        val detail = sampleDetail(listOf(line))
        val fakeCore = FakeIrisCore(
            skipByKey = mutableMapOf(detail.mediaKey to FfiSkipIntroOutro(90_000UL, 60_000UL)),
        )
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher)
        advanceUntilIdle()

        viewModel.playEpisode(detail, line, line.episodes[0])
        advanceUntilIdle()

        val playback = requireNotNull(viewModel.uiState.value.activePlayback)
        assertEquals(90_000L, playback.skipIntroMs)
        assertEquals(60_000L, playback.skipOutroMs)
        assertEquals(90_000L, playback.effectiveStartMs)
        assertEquals(90_000L, playback.startPositionMs)

        // Outro check calls FFI
        assertFalse(viewModel.shouldSkipOutro(positionMs = 100_000L, durationMs = 300_000L))
        assertTrue(viewModel.shouldSkipOutro(positionMs = 245_000L, durationMs = 300_000L))

        // Save updated skip config updates core & activePlayback
        viewModel.saveSkipIntroOutro(introMs = 120_000L, outroMs = 45_000L)
        advanceUntilIdle()
        assertEquals(120_000L, viewModel.uiState.value.activePlayback?.skipIntroMs)
        assertEquals(45_000L, viewModel.uiState.value.activePlayback?.skipOutroMs)
        assertEquals(FfiSkipIntroOutro(120_000UL, 45_000UL), fakeCore.skipByKey[detail.mediaKey])

        // Auto next episode advances to ep-2
        assertTrue(viewModel.playNextEpisode())
        advanceUntilIdle()
        assertEquals("https://cdn0/2.m3u8", viewModel.uiState.value.activePlayback?.url)
        assertFalse(viewModel.playNextEpisode())
    }
}
