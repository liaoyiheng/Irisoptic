package app.irisoptic.featurestate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiSourcePackPlayOutcome

@OptIn(ExperimentalCoroutinesApi::class)
class IrisPlaybackQualityAndRefreshTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun playRequest(
        mediaKey: FfiMediaKey,
        lineKey: String,
        episodeKey: String,
        url: String,
    ): FfiPlayRequest = FfiPlayRequest(
        mediaKey = mediaKey,
        episodeKey = episodeKey,
        lineKey = lineKey,
        url = url,
        headers = emptyList(),
        subtitles = emptyList(),
        startPositionMs = 0uL,
        formatHint = "mp4",
        requestGeneration = 1uL,
        danmakuUrl = null,
        formatHintOverride = null,
    )

    @Test
    fun qualityPreferenceSelectionDirectSwitchAndAdaptiveFlag() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ep = FfiEpisodeItem("ep-1", "第1集", "quark://1")
        val line = FfiPlayLine("line-quark", "夸克原画", listOf(ep))
        val detail = sampleDetail(listOf(line))
        val opt4k = FfiQualityOption("4k", "4K 原画", "https://cdn.example.com/4k.mp4", "mp4", false)
        val opt1080 = FfiQualityOption("1080", "1080P 超清", "https://cdn.example.com/1080.mp4", "mp4", false)
        val adaptiveOpt = FfiQualityOption("auto", "自动", "https://cdn.example.com/master.m3u8", "m3u8", true)

        val core = FakeIrisCore(
            initialSettings = mutableMapOf("android_preferred_quality_quark" to "1080"),
        )
        core.playRichByLineKey[line.key] = FfiSourcePackPlayOutcome(
            outcome = FfiResolveOutcome.Direct(playRequest(detail.mediaKey, line.key, ep.key, opt4k.url)),
            qualityOptions = listOf(opt4k, opt1080),
            panNotice = null,
            pan = " Quark ",
        )

        val vm = IrisAppViewModel(core = core, ioDispatcher = dispatcher)
        advanceUntilIdle()

        vm.playEpisode(detail, line, ep)
        advanceUntilIdle()

        val initialPlayback = requireNotNull(vm.uiState.value.activePlayback)
        assertEquals(opt1080.url, initialPlayback.url)
        assertEquals("quark", vm.uiState.value.playerActivePanId)
        assertEquals(1, vm.uiState.value.activePlayerQualityIndex)
        assertEquals("1080P 超清", vm.uiState.value.activePlayerQualityLabel)
        assertFalse(vm.uiState.value.isAdaptiveSingleQualityStream)
        assertEquals(1, core.resolveEpisodeRichCallCount)

        // Advance progress past 2s and manually switch quality without re-resolving
        vm.reportPlaybackStarted(initialPlayback.requestId, initialPlayback.candidateId, 120L)
        vm.reportPlaybackProgress(45_000L, 180_000L)
        advanceUntilIdle()

        vm.selectPlayerQuality(opt4k)
        advanceUntilIdle()

        val switchedPlayback = requireNotNull(vm.uiState.value.activePlayback)
        assertEquals(1, core.resolveEpisodeRichCallCount)
        assertEquals(opt4k.url, switchedPlayback.url)
        assertEquals(45_000L, switchedPlayback.startPositionMs)
        assertEquals(45_000L, switchedPlayback.effectiveStartMs)
        assertNotEquals(initialPlayback.requestId, switchedPlayback.requestId)
        assertNull(switchedPlayback.verifiedStartupLatencyMs)
        assertEquals("已切换至「4K 原画」", vm.uiState.value.playerSwitchNotice)
        assertEquals("4k", core.settings["android_preferred_quality_quark"])
        assertEquals(0, vm.uiState.value.activePlayerQualityIndex)

        // Adaptive single-stream detection
        val adaptiveLine = FfiPlayLine("line-adaptive", "HLS 自适应", listOf(ep))
        val adaptiveDetail = sampleDetail(listOf(adaptiveLine))
        core.playRichByLineKey[adaptiveLine.key] = FfiSourcePackPlayOutcome(
            outcome = FfiResolveOutcome.Direct(playRequest(adaptiveDetail.mediaKey, adaptiveLine.key, ep.key, adaptiveOpt.url)),
            qualityOptions = listOf(adaptiveOpt),
            panNotice = null,
            pan = null,
        )
        vm.playEpisode(adaptiveDetail, adaptiveLine, ep)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isAdaptiveSingleQualityStream)
        assertNull(vm.uiState.value.playerActivePanId)
    }

    @Test
    fun startupFailureFallsBackThroughQualitiesEvenOnSingleLine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ep = FfiEpisodeItem("ep-1", "第1集", "quark://1")
        val line = FfiPlayLine("line-single", "单线路网盘", listOf(ep))
        val detail = sampleDetail(listOf(line))
        val opt4k = FfiQualityOption("4k", "4K", "https://cdn.example.com/4k.mp4", "mp4", false)
        val opt1080 = FfiQualityOption("1080", "1080P", "https://cdn.example.com/1080.mp4", "mp4", false)
        val opt720 = FfiQualityOption("720", "720P", "https://cdn.example.com/720.mp4", "mp4", false)

        val core = FakeIrisCore()
        core.playRichByLineKey[line.key] = FfiSourcePackPlayOutcome(
            outcome = FfiResolveOutcome.Direct(playRequest(detail.mediaKey, line.key, ep.key, opt4k.url)),
            qualityOptions = listOf(opt4k, opt1080, opt720),
            panNotice = null,
            pan = "quark",
        )

        val vm = IrisAppViewModel(core = core, ioDispatcher = dispatcher)
        advanceUntilIdle()
        vm.playEpisode(detail, line, ep)
        advanceUntilIdle()

        val firstReqId = requireNotNull(vm.uiState.value.activePlayback).requestId
        assertTrue(vm.tryRecoverPlaybackError("HTTP 502", currentPositionMs = 500L))
        assertEquals(opt1080.url, vm.uiState.value.activePlayback?.url)
        assertNotEquals(firstReqId, vm.uiState.value.activePlayback?.requestId)
        assertEquals(setOf(opt4k.url), vm.uiState.value.playerFailedQualityUrls)
        assertEquals(listOf(opt1080, opt720), vm.uiState.value.visiblePlayerQualityOptions)
        assertEquals("清晰度不可用，已自动回退至「1080P」", vm.uiState.value.playerSwitchNotice)

        assertTrue(vm.tryRecoverPlaybackError("HTTP 502", currentPositionMs = 500L))
        assertEquals(opt720.url, vm.uiState.value.activePlayback?.url)
        assertEquals(listOf(opt720), vm.uiState.value.visiblePlayerQualityOptions)

        // Only one visible quality remains on single line -> cannot fall back further
        assertFalse(vm.tryRecoverPlaybackError("HTTP 502", currentPositionMs = 500L))
    }

    @Test
    fun midPlayback403RefreshesDirectUrlUpToTwiceAndSkipsLocalFiles() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ep = FfiEpisodeItem("ep-1", "第1集", "quark://1")
        val line = FfiPlayLine("line-pan", "夸克网盘", listOf(ep))
        val detail = sampleDetail(listOf(line))
        val q1 = listOf(FfiQualityOption("1080", "1080P", "https://cdn.example.com/v1.mp4", "mp4", false))
        val q2 = listOf(FfiQualityOption("1080", "1080P", "https://cdn.example.com/v2.mp4", "mp4", false))
        val q3 = listOf(FfiQualityOption("1080", "1080P", "https://cdn.example.com/v3.mp4", "mp4", false))

        val core = FakeIrisCore()
        core.playRichQueueByLineKey[line.key] = ArrayDeque(
            listOf(
                FfiSourcePackPlayOutcome(
                    outcome = FfiResolveOutcome.Direct(playRequest(detail.mediaKey, line.key, ep.key, q1[0].url)),
                    qualityOptions = q1,
                    panNotice = null,
                    pan = "quark",
                ),
                FfiSourcePackPlayOutcome(
                    outcome = FfiResolveOutcome.Direct(playRequest(detail.mediaKey, line.key, ep.key, q2[0].url)),
                    qualityOptions = q2,
                    panNotice = null,
                    pan = "quark",
                ),
                FfiSourcePackPlayOutcome(
                    outcome = FfiResolveOutcome.Direct(playRequest(detail.mediaKey, line.key, ep.key, q3[0].url)),
                    qualityOptions = q3,
                    panNotice = null,
                    pan = "quark",
                ),
            ),
        )

        val vm = IrisAppViewModel(core = core, ioDispatcher = dispatcher)
        advanceUntilIdle()
        vm.playEpisode(detail, line, ep)
        advanceUntilIdle()
        assertEquals(q1[0].url, vm.uiState.value.activePlayback?.url)

        // 1st mid-playback 403 at 120s -> refreshes and resumes at 120s
        assertTrue(vm.tryRecoverPlaybackError("HTTP 403 Forbidden", currentPositionMs = 120_000L))
        assertTrue(vm.uiState.value.isResolvingEpisode)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isResolvingEpisode)
        assertEquals(q2[0].url, vm.uiState.value.activePlayback?.url)
        assertEquals(120_000L, vm.uiState.value.activePlayback?.startPositionMs)
        assertEquals("直链已刷新，正在续播...", vm.uiState.value.playerSwitchNotice)

        // 2nd mid-playback 403 at 180s -> refreshes and resumes at 180s
        assertTrue(vm.tryRecoverPlaybackError("Response code: 403", currentPositionMs = 180_000L))
        advanceUntilIdle()
        assertEquals(q3[0].url, vm.uiState.value.activePlayback?.url)
        assertEquals(180_000L, vm.uiState.value.activePlayback?.startPositionMs)

        // 3rd mid-playback 403 -> capped at 2 attempts, single line returns false
        assertFalse(vm.tryRecoverPlaybackError("HTTP 403", currentPositionMs = 200_000L))
        assertEquals(3, core.resolveEpisodeRichCallCount)

        // Local file:// playback should never trigger mid-playback refresh
        val localEp = FfiEpisodeItem("ep-local", "本地", "file:///storage/emulated/0/movie.mp4")
        val localLine = FfiPlayLine("line-local", "本地挂载", listOf(localEp))
        val localDetail = sampleDetail(listOf(localLine))
        vm.playEpisode(localDetail, localLine, localEp)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.activePlayback)
        assertFalse(vm.tryRecoverPlaybackError("HTTP 403", currentPositionMs = 30_000L))
    }
}
