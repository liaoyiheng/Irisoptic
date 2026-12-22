package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.PlayerEngineEvent
import app.irisoptic.player.engine.SeekWindow
import app.irisoptic.player.engine.VideoAspectMode
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeatureStateUnitTest {
    @Test fun coldStartAndMissingTmdbKeyKeepAnimeAvailable() = runTest {
        val app = app()
        val model = IrisAppViewModel(app)
        runCurrent()
        assertEquals(IrisSection.DRAMA, model.section.value)
        assertTrue(model.catalog.state.value.tmdbKeyMissing)
        model.openSection(IrisSection.ANIME)
        runCurrent()
        assertTrue(model.catalog.state.value.calendar.isNotEmpty())
        assertTrue(model.catalog.state.value.anime.isNotEmpty())
    }

    @Test fun installingMissingPackRunsTheOriginalQueryOnce() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        var calls = 0
        val app = app(object : IrisCoreGateway by core {
            override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
                calls++
                assertEquals("样本剧", Json.parseToJsonElement(paramsJson).asObject().text("query"))
                return core.startSourceSearch(paramsJson, onEvent)
            }
        })
        app.sourceSearch.search("样本剧")
        runCurrent()
        assertEquals("样本剧", app.sourceSearch.state.value.pendingQuery)
        app.sourceSearch.installPack("", fixture = true)
        advanceTimeBy(50)
        runCurrent()
        assertNull(app.sourceSearch.state.value.pendingQuery)
        assertEquals(1, calls)
        assertEquals(listOf("sample", "mirror"), app.sourceSearch.state.value.siteResults.map { it.text("siteKey") })
        assertTrue(app.sourceSearch.state.value.siteResults.all { it.items("hits").single().text("title") == "样本剧" })
    }

    @Test fun rollbackRestoresVersionAndDiscardsPreviousSearch() = runTest {
        val app = app()
        val source = app.sourceSearch
        source.installPack("", fixture = true)
        runCurrent()
        val originalPack = source.state.value.pack
        source.installPack("", fixture = true)
        runCurrent()
        assertNotEquals(originalPack, source.state.value.pack)
        source.search("样本剧")
        advanceTimeBy(50)
        runCurrent()
        assertTrue(source.state.value.siteResults.isNotEmpty())
        source.rollbackPack()
        runCurrent()
        assertEquals(originalPack, source.state.value.pack)
        assertTrue(source.state.value.siteResults.isEmpty())
        assertNull(source.state.value.requestId)
    }

    @Test fun choosingFileResolvesOriginalEpisodeOrResumesAuthorizedRequest() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val targets = mutableListOf<JsonObject>()
        val file = obj("id" to "file-2")
        var offerAuthorizedRequest = false
        val app = app(object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val params = Json.parseToJsonElement(paramsJson).asObject()
                if (method == "playback.select") targets += params.child("target")
                if (method == "source_pack.resolve_episode" && params.text("fileId").isEmpty()) {
                    val choice = if (offerAuthorizedRequest) file.with("playRequest" to obj("uri" to "preview://authorized")) else file
                    return CoreCallResult.Success(obj("outcome" to "fileChoices", "files" to listOf(choice)))
                }
                return core.callJson(method, paramsJson)
            }
        })
        val original = obj("episodeKey" to "ep2", "episodeToken" to "original-token", "startPositionMs" to 2500)
        app.playback.select(original)
        runCurrent()
        app.sourceSearch.chooseFile(app.sourceSearch.state.value.files.single())
        runCurrent()
        assertEquals(original.with("fileId" to "file-2"), targets.last())
        assertTrue(app.sourceSearch.state.value.files.isEmpty())
        offerAuthorizedRequest = true
        app.playback.select(original)
        runCurrent()
        app.sourceSearch.chooseFile(app.sourceSearch.state.value.files.single())
        runCurrent()
        assertEquals(3, targets.size)
        assertEquals("waitingFirstFrame", app.playback.state.value.coreState.text("phase"))
        assertTrue(app.sourceSearch.state.value.files.isEmpty())
    }

    @Test fun authorizationCanReturnFileChoicesForThePendingEpisode() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val choice = obj("fileId" to "file-7", "name" to "episode.mp4")
        val app = app(object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val response = core.callJson(method, paramsJson)
                if (method == "pan.advance_auth" && response is CoreCallResult.Success) {
                    return CoreCallResult.Success(response.data.asObject().with("continuationResult" to "select_episode", "files" to listOf(choice)))
                }
                return response
            }
        })
        val target = obj("episodeKey" to "p1", "episodeToken" to "p1-token", "lineKey" to "pan")
        app.playback.select(target)
        runCurrent()
        app.sourceSearch.startAuth("manual")
        runCurrent()
        app.sourceSearch.confirmAuth()
        runCurrent()
        assertNull(app.sourceSearch.state.value.auth)
        assertEquals(target, app.sourceSearch.state.value.selection)
        assertEquals(listOf(choice), app.sourceSearch.state.value.files)
        app.sourceSearch.chooseFile(choice)
        runCurrent()
        assertEquals(target.with("fileId" to "file-7"), app.playback.state.value.target)
        assertEquals("waitingFirstFrame", app.playback.state.value.coreState.text("phase"))
    }
    @Test fun unifiedSearchLegacyFallbackKeepsLatestHitsAndResetsSilently() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val app = app(object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                if (method in setOf("catalog.tmdb_search", "catalog.bangumi_search")) return CoreCallResult.Failure(CoreError("UNKNOWN_METHOD", method))
                if (method == "catalog.unified_search") {
                    val params = Json.parseToJsonElement(paramsJson).asObject()
                    assertEquals(8L, params.number("limit"))
                    when (params.text("query")) {
                        "样本剧" -> kotlinx.coroutines.delay(100)
                        "故障" -> return CoreCallResult.Failure(CoreError("NETWORK_ERROR", "连接失败"))
                    }
                }
                return core.callJson(method, paramsJson)
            }
        })
        app.catalog.unifiedSearch("样本剧")
        runCurrent()
        app.catalog.unifiedSearch("样本动画")
        advanceTimeBy(100)
        runCurrent()
        assertEquals("样本动画", app.catalog.state.value.unifiedHits.single().text("title"))
        app.catalog.resetSearch()
        assertTrue(app.catalog.state.value.unifiedHits.isEmpty())
        app.catalog.unifiedSearch("故障")
        runCurrent()
        assertNull(app.error.value)
    }

    @Test fun bangumiDetailPassesPersonAndCharacterKinds() = runTest {
        val app = app()
        for ((kind, id) in listOf("person" to "12", "character" to "11")) {
            val key = obj("provider" to "bangumi", "kind" to kind, "id" to id)
            app.catalog.openDetail(key)
            runCurrent()
            val detail = checkNotNull(app.catalog.state.value.detail)
            assertEquals(key, detail.child("person").child("key"))
            assertEquals("样本动画", detail.items("appearances").single().text("title"))
        }
    }

    @Test fun playbackFixtureCommitsOnlyMatchingFirstFrame() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val fixture = playbackFixture()
        assertEquals(fixture.child("initial"), core.data("playback.state"))
        fixture.items("steps").forEach { step ->
            val input = step.child("input")
            val response = when (input.text("type")) {
                "select" -> core.data("playback.select", obj("target" to input))
                "retry" -> core.data("playback.retry")
                else -> core.data("playback.engine_event", input)
            }
            assertEquals(step.child("expected"), response.child("state"))
            assertEquals(step.items("commits"), response.items("commits"))
            if (input.text("type") == "failed" && input.number("requestId") == 2L) {
                assertEquals("ep1", core.data("library.watch_history").items("items").single().text("episodeKey"))
            }
        }
        assertEquals("ep2", core.data("library.watch_history").items("items").single().text("episodeKey"))
    }

    @Test fun switchLineClampsResumeAndFallsBackWithoutASeekWindow() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val app = app(core)
        playbackFixture().items("lineSwitchCases").forEach { scenario ->
            val target = obj("episodeKey" to "ep2", "episodeName" to "第2集", "lineKey" to "main", "title" to "样本剧")
            val playback = app.playback
            playback.select(target)
            runCurrent()
            val original = playback.state.value.engine.requestId
            val position = scenario.child("from").number("positionMs")
            playback.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(original, position, 1_440_000, SeekWindow(0, 1_440_000)))
            playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(original))
            val line = scenario.child("to")
            playback.switchLine(line) { episode, _ -> target.with("lineKey" to "backup", "episodeKey" to episode.text("episodeKey")) }
            runCurrent()
            val replacement = playback.state.value.engine.requestId
            val window = scenario.child("seekWindow").takeIf { it.isNotEmpty() }?.let { SeekWindow(it.number("startMs"), it.number("endMs")) }
            playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(original))
            assertFalse(playback.state.value.engine.hasConfirmedFirstFrame)
            playback.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(replacement, 0, 1_440_000, window))
            playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(replacement))
            assertEquals(scenario.child("expected").text("episodeKey"), playback.state.value.coreState.text("confirmedEpisode"))
            assertEquals(if (window == null) 0L else position, playback.state.value.engine.positionMs)
        }
    }

    @Test fun deletingFullKeyAndClearingHistoryPreserveBothFavoriteCollections() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val app = app(core)
        val key = MediaKey("config", "site", "item")
        val otherKey = key.copy(siteKey = "other")
        for (media in listOf(key, otherKey)) {
            app.playback.select(obj("mediaKey" to media.toJson(), "episodeKey" to "ep1", "title" to "样本剧"))
            runCurrent()
            app.playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(app.playback.state.value.engine.requestId))
        }
        app.library.setCatalogFavorite(obj("key" to obj("provider" to "tmdb", "id" to "7", "kind" to "tv"), "title" to "样本剧"), true)
        app.library.setSourceFavorite(obj("mediaKey" to key.toJson(), "title" to "样本剧"), true)
        app.library.removeHistory(key)
        runCurrent()
        assertEquals(otherKey.toJson(), app.library.state.value.history.single().child("mediaKey"))
        app.library.confirmClearHistory()
        runCurrent()
        assertEquals(1, app.library.state.value.history.size)
        app.library.requestClearHistory()
        app.library.confirmClearHistory()
        runCurrent()
        assertTrue(app.library.state.value.history.isEmpty())
        assertEquals(1, app.library.state.value.catalogFavorites.size)
        assertEquals(1, app.library.state.value.sourceFavorites.size)
    }

    @Test fun liveRoomSwitchStopsOldGenerationAndDropsLateDanmaku() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val stopped = mutableListOf<Long>()
        var previousGeneration = 0L
        val app = app(object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val response = core.callJson(method, paramsJson)
                if (method == "live.stop_room") stopped += Json.parseToJsonElement(paramsJson).asObject().number("generation")
                if (method == "live.enter_room" && previousGeneration == 0L) previousGeneration = (response as CoreCallResult.Success).data.asObject().number("danmakuGeneration")
                return response
            }
        })
        app.live.enterRoom(obj("platform" to "bilibili", "roomId" to "1"))
        runCurrent()
        app.live.enterRoom(obj("platform" to "huya", "roomId" to "2"))
        runCurrent()
        app.live.acceptDanmaku(obj("generation" to previousGeneration, "items" to listOf(obj("text" to "旧房间"))))
        assertEquals(listOf(previousGeneration), stopped)
        assertTrue(app.live.state.value.danmaku.isEmpty())
        assertEquals("huya", app.live.state.value.room?.text("platform"))
    }

    @Test fun iptvFailedRefreshPreservesChannelsAndOnlyFramesCommitRestoration() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val gateway = object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val response = core.callJson(method, paramsJson)
                if (method == "iptv.refresh_source" && response is CoreCallResult.Success && !response.data.asObject().bool("refreshed")) {
                    return CoreCallResult.Success(response.data.asObject().with("snapshot" to obj("groups" to emptyList<JsonObject>())))
                }
                return response
            }
        }
        val app = app(gateway)
        app.iptv.load()
        runCurrent()
        app.iptv.showSource("demo-2")
        runCurrent()
        val oldGroups = app.iptv.state.value.groups
        app.iptv.selectChannel("demo-2", "综合", "1")
        runCurrent()
        assertNull(app.iptv.state.value.lastConfirmed)
        val requestId = app.playback.state.value.engine.requestId
        app.playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(requestId))
        app.iptv.refreshSource("demo-2")
        runCurrent()
        assertEquals("NETWORK_ERROR", app.iptv.state.value.refreshError?.code)
        assertEquals("NETWORK_ERROR", app.iptv.state.value.refreshErrors["demo-2"]?.code)
        assertEquals(oldGroups, app.iptv.state.value.groups)
        app.iptv.showSource("demo-1")
        app.iptv.refreshSource("demo-1")
        runCurrent()
        assertNull(app.iptv.state.value.refreshError)
        assertTrue((app.iptv.state.value.lastRefreshedAt["demo-1"] ?: 0L) > 0L)
        assertEquals(setOf("demo-2"), app.iptv.state.value.refreshErrors.keys)
        assertEquals(requestId, app.playback.state.value.engine.requestId)
        val restored = app(core)
        restored.iptv.load()
        runCurrent()
        assertEquals("demo-2", restored.iptv.state.value.selection?.text("sourceId"))
        assertEquals("1", restored.iptv.state.value.selection?.text("channelId"))
    }

    @Test fun previewPanAuthorizationCancelsOrRetriesOnlyTheOriginalEpisode() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        var resolutions = 0
        val app = app(object : IrisCoreGateway by core {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                if (method == "source_pack.resolve_episode") resolutions++
                return core.callJson(method, paramsJson)
            }
        })
        app.sourceSearch.installPack("", fixture = true)
        runCurrent()
        app.sourceSearch.openDetail(MediaKey("fixture", "sample", "series-7"))
        runCurrent()
        val line = app.sourceSearch.state.value.detail!!.items("lines").single { it.text("lineKey") == "pan" }
        val episode = line.items("episodes").last()
        app.sourceSearch.selectEpisode(line, episode)
        runCurrent()
        app.sourceSearch.startAuth("manual")
        runCurrent()
        app.sourceSearch.cancelAuth()
        runCurrent()
        assertNull(app.sourceSearch.state.value.auth)
        assertEquals("p2", app.sourceSearch.state.value.selection?.text("episodeKey"))
        assertEquals(1, resolutions)
        app.sourceSearch.selectEpisode(line, episode)
        runCurrent()
        app.sourceSearch.startAuth("manual")
        runCurrent()
        app.sourceSearch.confirmAuth()
        app.sourceSearch.confirmAuth()
        runCurrent()
        assertNull(app.sourceSearch.state.value.auth)
        assertEquals(3, resolutions)
        assertEquals("p2", app.playback.state.value.coreState.text("activeEpisode"))
        assertEquals("waitingFirstFrame", app.playback.state.value.coreState.text("phase"))
    }

    @Test fun castRejectsLiveAndLeavingRemoteKeepsPlaybackActive() = runTest {
        val app = app()
        app.live.enterRoom(obj("platform" to "douyu", "roomId" to "1"))
        runCurrent()
        app.cast.start("preview-tv")
        assertEquals("UNSUPPORTED_SCENE", app.cast.state.value.error?.code)
        app.playback.select(obj("episodeKey" to "ep1", "title" to "样本剧"))
        runCurrent()
        app.cast.start("preview-tv")
        runCurrent()
        assertTrue(app.cast.state.value.remoteActive)
        app.cast.leaveRemote()
        assertTrue(app.cast.state.value.remoteActive)
        assertFalse(app.cast.state.value.remoteVisible)
        app.cast.openRemote()
        assertTrue(app.cast.state.value.remoteVisible)
        app.cast.transferBack()
        runCurrent()
        assertFalse(app.cast.state.value.remoteActive)
        assertEquals(PlaybackScene.VOD, app.playback.state.value.scene)
    }

    @Test fun missingPreferencesDefaultToCinemaAndExplicitValuesPersist() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val app = app(core)
        runCurrent()
        assertTrue(app.settings.state.value.darkTheme)
        assertTrue(core.data("core.status").bool("darkTheme"))
        assertTrue(app.settings.state.value.soundFxEnabled)
        assertFalse(app.settings.state.value.reducedMotion)

        app.settings.setDarkTheme(false)
        app.settings.setReducedMotion(true)
        app.settings.setSoundFxEnabled(false)
        runCurrent()
        val restored = app(core)
        runCurrent()
        assertFalse(restored.settings.state.value.darkTheme)
        assertTrue(restored.settings.state.value.reducedMotion)
        assertFalse(restored.settings.state.value.soundFxEnabled)
    }

    @Test fun iptvNumberSelectsThePlayingSourceInsteadOfTheBrowsedSource() = runTest {
        val app = app()
        app.iptv.load(restore = false)
        runCurrent()
        app.iptv.showSource("demo-2")
        app.iptv.selectChannel("demo-2", "综合", "1")
        runCurrent()
        app.iptv.showSource("demo-1")
        runCurrent()
        assertEquals("demo-1", app.iptv.state.value.sourceId)
        app.iptv.selectNumber(2)
        runCurrent()
        assertEquals("demo-2", app.iptv.state.value.selection?.text("sourceId"))
        assertEquals("2", app.iptv.state.value.selection?.text("channelId"))
    }

    @Test fun replacementToastHasItsOwnDeadlineAndCanBeDismissed() = runTest {
        val app = app()
        app.showToast("first")
        val firstId = app.toast.value!!.id
        advanceTimeBy(2000)
        var acted = false
        app.showToast("next", "success", "undo") { acted = true }
        assertTrue(app.toast.value!!.id > firstId)
        advanceTimeBy(1800)
        runCurrent()
        val next = app.toast.value!!
        assertEquals("next", next.message)
        next.onAction?.invoke()
        assertTrue(acted)
        advanceTimeBy(2000)
        runCurrent()
        assertNull(app.toast.value)
        app.showToast("dismiss me")
        app.dismissToast()
        assertNull(app.toast.value)
    }

    @Test fun localPlaybackKeepsHudSettingsAndNeverReportsCoreHistory() = runTest {
        val core = PreviewIrisCoreGateway(backgroundScope)
        val app = app(core)
        val style = DanmakuStyleConfig(fontSizeSp = 22f, opacity = 0.55f, areaRatio = 0.4f, speedFactor = 1.5f)
        app.playback.setAspectMode(VideoAspectMode.RATIO_239)
        app.playback.updateDanmakuStyle(style)
        app.playback.setVolume(0.4f)
        app.playback.setMuted(true)
        app.playback.setBrightness(0.6f)
        app.playback.openLocalFile("content://media/external/video/media/12", "Local sample")
        val state = app.playback.state.value
        assertEquals(PlaybackScene.VOD, state.scene)
        assertEquals("local_file", state.target.text("delivery"))
        assertEquals(VideoAspectMode.RATIO_239, state.engine.aspectMode)
        assertEquals(style, state.danmakuStyle)
        assertTrue(state.muted)
        assertEquals(0.4f, state.volume, 0f)
        assertEquals(0.6f, state.brightness, 0f)
        app.playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(state.engine.requestId))
        app.playback.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(state.engine.requestId, 1000, 2000, SeekWindow(0, 2000)))
        app.playback.acceptEngineEvent(PlayerEngineEvent.Ended(state.engine.requestId))
        app.playback.stop()
        runCurrent()
        assertTrue(core.data("library.watch_history").items("items").isEmpty())
        assertNull(app.error.value)
    }

    @Test fun startupPackCheckIsEligibleOnceAndSilentWithoutAnUpdate() = runTest {
        val saved = obj("installed" to true, "canCheckUpdate" to true, "version" to "1")
        for (version in listOf(null, "1", "2")) {
            val updated = saved.with("version" to (version ?: "1"))
            val statuses = ArrayDeque(listOf(saved.with("installed" to false), saved.with("canCheckUpdate" to false), saved))
            var calls = 0
            val result = if (version == null) CoreCallResult.Failure(CoreError("NETWORK_ERROR", "连接失败"))
                else CoreCallResult.Success(obj("status" to updated, "unchanged304" to (version == "1")))
            val app = packApp { method ->
                when (method) {
                    "source_pack.status" -> CoreCallResult.Success(statuses.removeFirstOrNull() ?: saved)
                    "source_pack.check_update" -> result.also { calls++ }
                    "sources.list_packs" -> {
                        assertEquals("2", version)
                        CoreCallResult.Success(obj("packs" to listOf(updated)))
                    }
                    else -> error("Unexpected request: $method")
                }
            }
            repeat(4) { index ->
                app.sourceSearch.loadPack(autoCheckUpdate = true).also { runCurrent() }
                assertEquals(if (index < 2) 0 else 1, calls)
                if (index == 2) assertEquals(updated, app.sourceSearch.state.value.pack)
            }
            assertNull(app.error.value)
            assertEquals(if (version == "2") "点播源包已自动更新（2）" else null, app.toast.value?.message)
        }
    }

    @Test fun manualPackCheckReports304AndUpdatesPack() = runTest {
        var checks = 0
        val app = packApp {
            val pack = obj("installed" to true, "name" to "示例", "version" to (++checks).toString())
            CoreCallResult.Success(obj("status" to pack, "unchanged304" to (checks == 1)))
        }
        for (message in listOf("当前已是最新版本", "点播源包已更新（示例 2）")) {
            app.sourceSearch.checkPackUpdate().also { runCurrent() }
            assertEquals(message, app.toast.value?.message)
        }
        assertEquals("2", app.sourceSearch.state.value.pack.text("version"))
    }

    private fun TestScope.packApp(reply: (String) -> CoreCallResult) = IrisAppContainer(
        object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String) = reply(method)
        }, backgroundScope, simulatePreview = false,
    )

    private fun TestScope.app(core: IrisCoreGateway = PreviewIrisCoreGateway(backgroundScope)) =
        IrisAppContainer(core, backgroundScope, simulatePreview = false).also { it.initialize() }
    private fun playbackFixture() = Json.parseToJsonElement(File(checkNotNull(System.getProperty("iris.playbackFixture"))).readText()).asObject()
    private suspend fun IrisCoreGateway.data(method: String, params: JsonObject = obj()) = (callJson(method, params.toString()) as CoreCallResult.Success).data.asObject()
}
