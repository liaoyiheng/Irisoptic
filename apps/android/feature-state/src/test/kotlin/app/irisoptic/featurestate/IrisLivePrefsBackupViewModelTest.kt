package app.irisoptic.featurestate

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpgChannel
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveChannel
import uniffi.iris_ffi.FfiLiveGroup
import uniffi.iris_ffi.FfiLiveStreamCandidate
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiRestoreSummary
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSourceProtocol

@OptIn(ExperimentalCoroutinesApi::class)
class IrisLivePrefsBackupViewModelTest {

    @Test
    fun successfulCastSendsOriginalUrlAndUpdatesState() = runTest {
        val device = FfiDlnaDevice("客厅电视", "MediaRenderer", "http://192.0.2.1/device.xml", null, "AVTransport")
        val url = "https://example.com/video.m3u8?token=a%2Bb&quality=hd"
        val core = FakeIrisCore(castDevices = listOf(device))
        val viewModel = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        viewModel.launchDirectPlayback("视频", url)

        viewModel.discoverCastDevices()
        assertTrue(viewModel.uiState.value.castDiscovering)
        runCurrent()
        assertFalse(viewModel.uiState.value.castDiscovering)
        assertEquals(listOf(device), viewModel.uiState.value.castDevices)

        viewModel.castCurrent(device)
        assertTrue(viewModel.uiState.value.castSending)
        runCurrent()
        assertFalse(viewModel.uiState.value.castSending)
        assertEquals(CastResult.Success(device.friendlyName), viewModel.uiState.value.castResult)
        assertEquals(listOf(Triple(device.location, url, null)), core.castCalls)
    }

    @Test
    fun playbackPrefsLoadPersistAndSyncDanmaku() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val initialSettings = mutableMapOf(
            SETTING_PLAYBACK_PREFS to encodePlaybackPrefsJson(
                IrisPlaybackPrefs(
                    engineName = "MPV",
                    softDecodePreferred = true,
                    skipIntroOutro = false,
                    autoEnterPip = true,
                    danmakuEnabled = false,
                    incognitoMode = true,
                    autoFallbackLine = false,
                ),
            ),
        )
        val fakeCore = FakeIrisCore(initialSettings = initialSettings)
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
            lanIpDetector = { "10.0.0.42" },
        )
        advanceUntilIdle()

        val loaded = viewModel.uiState.value.playbackPrefs
        assertEquals("MPV", loaded.engineName)
        assertTrue(loaded.softDecodePreferred)
        assertFalse(loaded.skipIntroOutro)
        assertTrue(loaded.autoEnterPip)
        assertFalse(loaded.danmakuEnabled)
        assertTrue(loaded.incognitoMode)
        assertFalse(loaded.autoFallbackLine)
        assertFalse(viewModel.uiState.value.danmakuEnabled)
        assertEquals("10.0.0.42", viewModel.uiState.value.localLanAddress)

        viewModel.updatePlaybackPrefs {
            it.copy(engineName = "EXO", danmakuEnabled = true, incognitoMode = false)
        }
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.danmakuEnabled)
        assertEquals("true", fakeCore.settings[IrisUiState.SETTING_DANMAKU_ENABLED])
        val persisted = decodePlaybackPrefsJson(fakeCore.settings[SETTING_PLAYBACK_PREFS])
        assertNotNull(persisted)
        assertEquals("EXO", persisted?.engineName)
        assertTrue(persisted?.danmakuEnabled == true)
        assertFalse(persisted?.incognitoMode == true)
    }

    @Test
    fun localBackupExportsAndRestoresState() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeCore = FakeIrisCore(
            backupJsonToExport = """{"version":1,"favorites":[]}""",
            restoreSummary = FfiRestoreSummary(favoritesRestored = 2u, historyRestored = 3u, searchHistoryRestored = 4u),
        )
        val viewModel = IrisAppViewModel(core = fakeCore, ioDispatcher = dispatcher, clockMs = { 7_000L })
        advanceUntilIdle()

        viewModel.exportLocalBackup()
        advanceUntilIdle()
        assertEquals("""{"version":1,"favorites":[]}""", viewModel.uiState.value.lastExportedBackupJson)
        assertTrue(viewModel.uiState.value.backupStatusMessage.orEmpty().contains("成功"))

        viewModel.restoreLocalBackup("""{"version":1}""", overwrite = true)
        advanceUntilIdle()
        assertEquals(1, fakeCore.restoreCalls.size)
        assertTrue(viewModel.uiState.value.backupStatusMessage.orEmpty().contains("收藏 2"))
        assertTrue(viewModel.uiState.value.backupStatusMessage.orEmpty().contains("历史 3"))
    }

    @Test
    fun liveChannelsCustomChannelsEpgAndLivePlaybackSkipHistory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val parsedGroups = listOf(
            FfiLiveGroup(
                name = "央视",
                channels = listOf(
                    FfiLiveChannel(
                        name = "CCTV-1",
                        tvgId = "cctv1",
                        logoUrl = null,
                        streams = listOf(FfiLiveStreamCandidate("https://live.example.com/cctv1.m3u8", emptyList())),
                    ),
                ),
            ),
            FfiLiveGroup(name = "卫视", channels = emptyList()),
        )
        val parsedEpg = FfiEpgGuide(
            channels = listOf(FfiEpgChannel("cctv1", listOf("CCTV-1"))),
            programs = emptyList(),
        )
        val fakeCore = FakeIrisCore(
            parsedLiveGroups = parsedGroups,
            parsedEpgGuide = parsedEpg,
        )
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
            httpGetText = { url, _ ->
                if (url.endsWith(".xml")) "<tv></tv>" else "#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://live.example.com/cctv1.m3u8"
            },
        )
        advanceUntilIdle()

        viewModel.addCustomLiveChannel("自定义新闻", "https://live.example.com/news.m3u8")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.customLiveChannels.size)
        assertEquals(1, decodeCustomLiveChannelsJson(fakeCore.settings[SETTING_CUSTOM_LIVES]).size)

        viewModel.loadLiveChannels("https://example.com/live.m3u8")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.liveLoading)
        assertEquals(2, viewModel.uiState.value.liveGroups.size)

        viewModel.selectLiveGroup(1)
        assertEquals(1, viewModel.uiState.value.selectedLiveGroupIndex)

        viewModel.playLiveChannel("CCTV-1", "https://live.example.com/cctv1.m3u8", group = "央视")
        val livePb = requireNotNull(viewModel.uiState.value.activePlayback)
        assertTrue(livePb.isLive)
        assertEquals("CCTV-1", livePb.title)

        // Live playback never writes watch history
        viewModel.reportPlaybackProgress(positionMs = 60_000L, durationMs = 0L, force = true)
        advanceUntilIdle()
        assertTrue(fakeCore.savedHistory.isEmpty())

        viewModel.removeCustomLiveChannel("https://live.example.com/news.m3u8")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.customLiveChannels.isEmpty())
    }

    @Test
    fun benchmarkAllSitesReprobeLinesAndMountsPersistCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sites = listOf(
            FfiSiteDescriptor("s1", "快站", 1, FfiSourceProtocol.CMS_JSON, "https://fast.example.com", null, null, true, false, false, true, true, null, null, null, null, null),
            FfiSiteDescriptor("s2", "超时站", 1, FfiSourceProtocol.CMS_JSON, "https://dead.example.com", null, null, true, false, false, true, true, null, null, null, null, null),
        )
        val lines = listOf(FfiPlayLine("l1", "线路1", listOf(FfiEpisodeItem("e1", "第1集", "https://cdn/1.m3u8"))))
        val detail = sampleDetail(lines)
        val fakeCore = FakeIrisCore(
            sites = sites,
            detailByKey = mapOf("site-1::item-1" to detail),
            probeResults = listOf(FfiLineProbeStatus("l1", "线路1", IrisUiState.LINE_PROBE_STATUS_OK, 120UL, null)),
        )
        val viewModel = IrisAppViewModel(
            core = fakeCore,
            ioDispatcher = dispatcher,
            probeSiteLatencyMs = { url, _ -> if (url.contains("fast")) 88L else null },
        )
        advanceUntilIdle()

        viewModel.benchmarkAllSites()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.siteBenchmarking)
        assertEquals(88L, viewModel.uiState.value.siteLatenciesMs["s1"])
        assertEquals(-1L, viewModel.uiState.value.siteLatenciesMs["s2"])

        viewModel.openDetail("site-1", "item-1")
        advanceUntilIdle()
        assertEquals(1, fakeCore.probeCallCount)
        viewModel.reprobeActiveLines()
        advanceUntilIdle()
        assertEquals(2, fakeCore.probeCallCount)

        viewModel.addMount(IrisMountEntry(id = "m1", name = "NAS", protocol = "webdav", url = "https://nas.local/dav"))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.userMounts.size)
        assertEquals(1, decodeMountsJson(fakeCore.settings[SETTING_USER_MOUNTS]).size)

        viewModel.removeMount("m1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.userMounts.isEmpty())
    }
}
