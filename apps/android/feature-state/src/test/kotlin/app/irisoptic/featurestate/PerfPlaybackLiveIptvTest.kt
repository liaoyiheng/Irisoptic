package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.engine.SeekWindow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PerfPlaybackLiveIptvTest {
    @Test fun progressDoesNotInvalidateStablePlayback() = runTest {
        val playback = fixture().playback
        playback.playExternal(PlaybackScene.LIVE, obj(), obj("uri" to "preview:room"))
        val initial = playback.state.value.engine.copy(durationMs = 20_000L, seekWindow = SeekWindow(0, 20_000))
        playback.acceptSnapshot(initial)
        val progress = mutableListOf<PlaybackProgress>()
        val stable = mutableListOf<PlaybackState>()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(dispatcher) { playback.progress.drop(1).toList(progress) }
        backgroundScope.launch(dispatcher) { playback.stableState.drop(1).toList(stable) }

        for (tick in 1..10) {
            advanceTimeBy(250)
            val position = tick * 250L
            val snapshot = initial.copy(positionMs = position, stats = initial.stats.copy(bufferedDurationMs = position + 500))
            playback.acceptSnapshot(snapshot)
            assertEquals(snapshot, playback.state.value.engine)
            assertEquals(PlaybackProgress(position, 20_000L, position + 500), progress.last())
        }
        assertEquals(10, progress.size)
        assertTrue(stable.isEmpty())
        playback.setSpeed(1.5f)
        assertEquals(1.5f, stable.single().engine.playbackSpeed, 0f)
        assertEquals(0L, stable.single().engine.positionMs)
        assertEquals(0L, stable.single().engine.stats.bufferedDurationMs ?: -1L)
        assertEquals(20_000L, stable.single().engine.durationMs)
        playback.seek(12_000L)
        assertEquals(12_000L, playback.progress.value.positionMs)
        assertEquals(1, stable.size)
        playback.stop()
        assertEquals(PlaybackProgress(), playback.progress.value)
    }

    @Test fun leadingSuperChatIsImmediateAndTheRestAreBoundedAndBatched() = runTest {
        val live = fixture().live
        live.enterRoom(room("1"))
        runCurrent()
        val states = mutableListOf<LiveState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { live.state.drop(1).toList(states) }
        val chats = (1..90).map { obj("text" to it.toString()) }
        chats.forEach {
            live.acceptDanmaku(obj("generation" to 1, "items" to listOf(it), "superChats" to listOf(it)))
        }
        assertEquals(listOf(chats.first()), states.single().superChats)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(2, states.size)
        assertEquals(chats.takeLast(80), states.last().superChats)
        assertEquals(states.last().superChats, states.last().danmaku)
    }

    @Test fun danmakuFlushesOnceAndNeverCrossesRooms() = runTest {
        val live = fixture().live
        live.enterRoom(room("1"))
        runCurrent()
        val states = mutableListOf<LiveState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { live.state.drop(1).toList(states) }
        val items = (1..25).map { obj("text" to it.toString()) }
        items.forEach { live.acceptDanmaku(obj("generation" to 1, "items" to listOf(it))) }
        advanceTimeBy(99)
        runCurrent()
        assertTrue(states.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(items, states.single().danmaku)

        val pending = obj("generation" to 1, "items" to items)
        live.acceptDanmaku(pending)
        live.enterRoom(room("2"))
        runCurrent()
        advanceTimeBy(101)
        assertTrue(live.state.value.danmaku.isEmpty())
        live.acceptDanmaku(pending.with("generation" to 2))
        live.stopRoom()
        advanceTimeBy(101)
        assertTrue(live.state.value.danmaku.isEmpty())
        assertTrue(live.state.value.superChats.isEmpty())
    }

    @Test fun bothRoomListsAppendDistinctKeysAndSendThePage() = runTest {
        val fixture = fixture()
        val live = fixture.live
        live.loadRecommended("huya")
        runCurrent()
        live.loadRecommended("huya", page = 2, append = true)
        assertTrue(live.state.value.loadingMore)
        runCurrent()
        assertEquals(listOf("1", "2", "3"), live.state.value.rooms.map { it.text("roomId") })
        assertFalse(live.state.value.loadingMore)
        live.browseCategory("games")
        runCurrent()
        assertEquals(2, live.state.value.rooms.size)
        live.browseCategory("games", page = 2, append = true)
        runCurrent()
        assertEquals(listOf("1", "2", "3"), live.state.value.rooms.map { it.text("roomId") })
        for (method in listOf("live.category_rooms", "live.recommended")) {
            val requests = fixture.requests.getValue(method)
            assertEquals(listOf(1L, 2L), requests.map { it.number("page") })
            assertTrue(requests.all { it.text("platform") == "huya" })
        }
        assertTrue(fixture.requests.getValue("live.category_rooms").all { it.text("categoryId") == "games" })
        live.loadRecommended()
        runCurrent()
        live.loadRecommended(page = 2, append = true)
        runCurrent()
        assertEquals(listOf("huya", "huya", "huya", "douyu"), live.state.value.rooms.map { it.text("platform") })
    }

    @Test fun liveSharesOnlyActiveRequests() = runTest {
        val fixture = fixture(latency = 50)
        val live = fixture.live
        repeat(2) {
            live.loadHome(autoplay = false)
            live.loadPlatforms()
            live.refreshAccounts()
            live.syncFollowedAnchors()
            runCurrent()
        }
        assertEquals(3, fixture.count("live.recommended"))
        assertEquals(1, fixture.count("live.platforms"))
        assertEquals(1, fixture.count("live.accounts"))
        assertEquals(1, fixture.count("library.followed_anchors"))
        advanceTimeBy(51)
        repeat(2) {
            live.loadRecommended("huya")
            runCurrent()
        }
        assertEquals(4, fixture.count("live.recommended"))
        advanceTimeBy(51)
        repeat(2) {
            live.browseCategory("games")
            runCurrent()
        }
        assertEquals(1, fixture.count("live.category_rooms"))
        advanceTimeBy(51)
        live.browseCategory("games")
        runCurrent()
        assertEquals(2, fixture.count("live.category_rooms"))
    }

    @Test fun iptvSharesSourceChannelAndGuideReadsButReplacesForcedOrDifferentRequests() = runTest {
        val fixture = fixture(latency = 50)
        val iptv = fixture.iptv
        repeat(2) {
            iptv.load(restore = false)
            iptv.loadSources(restore = false)
            iptv.syncFavoriteChannels()
            runCurrent()
        }
        assertEquals(1, fixture.count("iptv.list_sources"))
        assertEquals(1, fixture.count("iptv.get_last_channel"))
        assertEquals(1, fixture.count("library.favorite_channels"))
        advanceTimeBy(51)
        iptv.selectSource("a")
        iptv.showSource("a")
        runCurrent()
        assertEquals(1, fixture.count("iptv.get_snapshot"))
        advanceTimeBy(51)
        repeat(2) {
            iptv.selectChannel("a", "news", "1")
            runCurrent()
        }
        assertEquals(1, fixture.count("iptv.select_channel"))
        advanceTimeBy(51)
        iptv.loadEpg("a", "news", "1")
        runCurrent()
        assertEquals(1, fixture.count("iptv.get_epg"))
        repeat(2) {
            iptv.loadEpgRange("a", "news", "1")
            runCurrent()
        }
        assertEquals(2, fixture.count("iptv.get_epg"))
        iptv.loadEpgRange("a", "news", "1", forceRefresh = true)
        runCurrent()
        iptv.loadEpgRange("a", "news", "2")
        runCurrent()
        assertEquals(4, fixture.count("iptv.get_epg"))
        advanceTimeBy(101)
        assertEquals("2", iptv.state.value.epg.text("channelId"))
    }

    private fun TestScope.fixture(latency: Long = 0) = Fixture(this, latency)

    private class Fixture(scope: TestScope, private val latency: Long) {
        val requests = mutableMapOf<String, MutableList<JsonObject>>()
        fun count(method: String) = requests[method].orEmpty().size

        private val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(scope.backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val params = Json.parseToJsonElement(paramsJson).asObject()
                requests.getOrPut(method) { mutableListOf() }.add(params)
                withContext(NonCancellable) {
                    delay(if (method == "iptv.get_epg" && params.text("channelId") == "1") latency * 2 else latency)
                }
                val data = when (method) {
                    "live.enter_room" -> obj("danmakuGeneration" to params.text("roomId").toLong())
                    "live.recommended", "live.category_rooms" -> {
                        val page = params.number("page")
                        val rooms = listOf(room(page.toString()), room((page + 1).toString()))
                        val mixed = params.text("platform") != "huya" && page == 2L
                        obj("rooms" to if (mixed) rooms + room("2").with("platform" to "douyu") else rooms)
                    }
                    "iptv.list_sources" -> obj("sources" to listOf(obj("sourceId" to "a")))
                    "iptv.get_snapshot" -> obj("snapshot" to obj("sourceId" to "a"))
                    "iptv.select_channel" -> obj("playRequest" to obj("uri" to "preview:channel"))
                    "iptv.get_epg" -> obj("channelId" to params["channelId"])
                    else -> obj()
                }
                return CoreCallResult.Success(data)
            }
        }
        private val runtime = FeatureRuntime(gateway, scope, onError = { error("Unexpected core error: $it") })
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)
        val live = LivePresenter(runtime, playback)
        val iptv = IptvPresenter(runtime, playback)
    }

    private companion object {
        fun room(id: String) = obj("platform" to "huya", "roomId" to id)
    }
}
