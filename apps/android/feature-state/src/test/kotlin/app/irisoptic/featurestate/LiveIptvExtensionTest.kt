package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveIptvExtensionTest {
    @Test fun superChatsFollowOnlyTheActiveDanmakuGeneration() = runTest {
        val (app, gateway) = fixture()
        val live = app.live
        val message = obj("text" to "一般弹幕")
        val superChat = obj("text" to "醒目留言", "superChat" to obj("priceCny" to 30, "message" to "醒目留言"))
        val messages = listOf(message, superChat)
        val event = obj("kind" to "live_danmaku", "items" to messages, "superChats" to listOf(superChat))
        val room = obj("platform" to "bilibili", "roomId" to "1")
        live.enterRoom(room)
        runCurrent()
        val first = gateway.liveGeneration
        gateway.emit(event)
        gateway.emit(event.with("generation" to (first - 1)))
        runCurrent()
        assertTrue(live.state.value.danmaku.isEmpty())
        assertTrue(live.state.value.superChats.isEmpty())
        gateway.emit(event.with("generation" to first))
        runCurrent()
        assertEquals(messages, live.state.value.danmaku)
        assertEquals(listOf(superChat), live.state.value.superChats)

        live.enterRoom(room.with("roomId" to "2"))
        assertTrue(live.state.value.superChats.isEmpty())
        runCurrent()
        gateway.emit(event.with("generation" to first))
        runCurrent()
        assertTrue(live.state.value.superChats.isEmpty())
        gateway.emit(event.with("generation" to gateway.liveGeneration))
        runCurrent()
        assertEquals(listOf(superChat), live.state.value.superChats)
        live.stopRoom()
        gateway.emit(event.with("generation" to gateway.liveGeneration))
        runCurrent()
        assertTrue(live.state.value.superChats.isEmpty())
    }

    @Test fun douyuReportsReplayAndLineSwitchPreservesQuality() = runTest {
        val (app, gateway) = fixture()
        val live = app.live
        live.enterRoom(obj("platform" to "douyu", "roomId" to "10"), qualityId = "high")
        runCurrent()
        val initialPlaybackId = app.playback.state.value.engine.requestId
        val state = live.state.value
        assertTrue(state.isReplay)
        assertEquals("heat", state.popularityKind)
        assertEquals("热度", state.popularityLabel)
        assertEquals("high", state.room?.items("qualities")?.single()?.text("id"))

        live.switchLine(2)
        runCurrent()
        assertEquals(listOf("high", "high"), gateway.connections.map { it.text("qualityId") })
        assertEquals(listOf(0L, 2L), gateway.connections.map { it.number("lineIndex") })
        assertEquals("10", gateway.connections.last().text("roomId"))
        assertEquals(2, live.state.value.currentLineIndex)
        assertEquals(PlaybackScene.LIVE, app.playback.state.value.scene)
        assertTrue(app.playback.state.value.engine.requestId > initialPlaybackId)
        live.stopRoom()
        assertFalse(live.state.value.isReplay)
        assertEquals("unknown", live.state.value.popularityKind)
        assertNull(live.state.value.popularityLabel)
    }

    @Test fun followedAnchorsMutateAndRefreshOnTheirLibraryEvent() = runTest {
        val (app, gateway) = fixture()
        val live = app.live
        val anchor = obj("platform" to "bilibili", "roomId" to "1", "anchorName" to "主播", "avatar" to "avatar", "title" to "直播")
        live.enterRoom(anchor)
        live.followAnchor("bilibili", "1", "主播", avatar = "avatar", title = "直播")
        runCurrent()
        assertEquals(listOf(anchor), live.state.value.followedAnchors)
        assertTrue(live.state.value.isCurrentAnchorFollowed)

        live.unfollowAnchor("bilibili", "1")
        runCurrent()
        assertTrue(live.state.value.followedAnchors.isEmpty())
        assertFalse(live.state.value.isCurrentAnchorFollowed)
        gateway.followed = listOf(anchor)
        gateway.libraryChanged("favorite_channels")
        runCurrent()
        assertTrue(live.state.value.followedAnchors.isEmpty())
        gateway.libraryChanged("followed_anchors")
        runCurrent()
        assertEquals(listOf(anchor), live.state.value.followedAnchors)
        gateway.followed = emptyList()
        live.refreshFollowedAnchors()
        runCurrent()
        assertFalse(live.state.value.isCurrentAnchorFollowed)
    }

    @Test fun iptvSelectionAndExplicitRangeExposeCatchupProgrammes() = runTest {
        val (app, gateway) = fixture()
        val iptv = app.iptv
        iptv.selectChannel("demo-1", "综合", "1")
        runCurrent()
        assertEquals(listOf(gateway.today), iptv.state.value.epgProgrammes)
        assertEquals(gateway.today, iptv.state.value.epg.child("now"))

        iptv.loadEpgRange("demo-1", "综合", "1", 86_400_000L, 259_200_000L, days = 2, forceRefresh = true)
        runCurrent()
        val range = gateway.epgRequests.last()
        assertEquals("demo-1", range.text("sourceId"))
        assertEquals("综合", range.text("groupName"))
        assertEquals("1", range.text("channelId"))
        assertEquals(86_400_000L, range.number("startAtMs"))
        assertEquals(259_200_000L, range.number("endAtMs"))
        assertEquals(2L, range.number("days"))
        assertTrue(range.bool("forceRefresh"))
        assertEquals(listOf(gateway.today, gateway.tomorrow), iptv.state.value.epgProgrammes)
        assertEquals(gateway.tomorrow, iptv.state.value.epg.child("next"))
        assertTrue(iptv.state.value.epgProgrammes.first().bool("canCatchup"))
        assertEquals("https://example.invalid/catchup", iptv.state.value.epgProgrammes.first().text("catchupUrl"))
    }

    @Test fun iptvImportsPlaylistContentAndFileAndPreservesChannelsOnHlsRejection() = runTest {
        val (app, gateway) = fixture()
        val iptv = app.iptv
        val playlist = "#EXTM3U\n#EXTINF:-1,本地频道\nhttps://example.invalid/live.m3u8"
        iptv.importLocalContent("正文来源", playlist, "https://example.invalid/guide.xml")
        runCurrent()
        val content = gateway.importRequests.single()
        assertEquals(playlist, content.text("content"))
        assertTrue(content["path"] == null || content["path"] == JsonNull)
        assertEquals("https://example.invalid/guide.xml", content.text("epgUrl"))
        assertEquals("local-content", iptv.state.value.sourceId)
        assertEquals("本地频道", iptv.state.value.groups.single().items("channels").single().text("name"))

        iptv.importLocalFile("文件来源", "/playlists/guide.m3u")
        runCurrent()
        val file = gateway.importRequests.last()
        assertEquals("/playlists/guide.m3u", file.text("path"))
        assertTrue(file["content"] == null || file["content"] == JsonNull)
        assertEquals("local-file", iptv.state.value.sourceId)
        assertEquals(setOf("local-content", "local-file"), iptv.state.value.snapshots.keys)
        val previous = iptv.state.value

        iptv.importLocalContent("单路流", "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts")
        runCurrent()
        assertEquals(previous.copy(importError = gateway.hlsError), iptv.state.value)
        assertEquals(gateway.hlsError, app.error.value)
    }

    @Test fun channelFavoritesMutateAndRefreshOnTheirLibraryEvent() = runTest {
        val (app, gateway) = fixture()
        val iptv = app.iptv
        val channel = obj("channelId" to "1", "name" to "新闻", "group" to "综合", "logo" to "logo", "url" to "url")
        iptv.favoriteChannel("1", "新闻", group = "综合", logo = "logo", url = "url")
        runCurrent()
        assertEquals(listOf(channel), iptv.state.value.favoriteChannels)
        assertTrue(iptv.isChannelFavorite("1"))

        iptv.unfavoriteChannel("1")
        runCurrent()
        assertFalse(iptv.isChannelFavorite("1"))
        gateway.favorites = listOf(channel)
        gateway.libraryChanged("followed_anchors")
        runCurrent()
        assertFalse(iptv.isChannelFavorite("1"))
        gateway.libraryChanged("favorite_channels")
        runCurrent()
        assertTrue(iptv.isChannelFavorite("1"))
        gateway.favorites = emptyList()
        iptv.refreshFavoriteChannels()
        runCurrent()
        assertTrue(iptv.state.value.favoriteChannels.isEmpty())
    }

    private fun TestScope.fixture(): Pair<IrisAppContainer, FixtureGateway> {
        val gateway = FixtureGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(gateway, backgroundScope, simulatePreview = false)
        app.initialize()
        runCurrent()
        return app to gateway
    }

    private class FixtureGateway(private val preview: IrisCoreGateway) : IrisCoreGateway by preview {
        private val listeners = mutableMapOf<Long, (String) -> Unit>()
        val connections = mutableListOf<JsonObject>()
        val epgRequests = mutableListOf<JsonObject>()
        val importRequests = mutableListOf<JsonObject>()
        var liveGeneration = 100L
            private set
        var followed = emptyList<JsonObject>()
        var favorites = emptyList<JsonObject>()
        val hlsError = CoreError("INVALID_INPUT", "这是单路 HLS 媒体流，不能作为频道清单导入")
        val today = obj("channelId" to "1", "title" to "今日新闻", "startAtMs" to 86_400_000L, "endAtMs" to 90_000_000L,
            "canCatchup" to true, "catchupUrl" to "https://example.invalid/catchup")
        val tomorrow = obj("channelId" to "1", "title" to "明日节目", "startAtMs" to 172_800_000L, "endAtMs" to 176_400_000L,
            "canCatchup" to false)

        override fun subscribeEvents(onEvent: (String) -> Unit): Long = preview.subscribeEvents(onEvent).also { listeners[it] = onEvent }
        override fun unsubscribeEvents(subId: Long) {
            listeners.remove(subId)
            preview.unsubscribeEvents(subId)
        }

        fun emit(event: JsonObject) {
            val raw = event.toString()
            listeners.values.forEach { it(raw) }
        }

        fun libraryChanged(collection: String) = emit(obj("kind" to "library_changed", "collection" to collection))

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            val params = Json.parseToJsonElement(paramsJson).asObject()
            return when (method) {
                "live.enter_room" -> enterRoom(params)
                "iptv.get_epg" -> epg(params)
                "iptv.import_local" -> importLocal(params)
                "library.followed_anchors" -> ok("items" to followed)
                "library.follow_anchor" -> {
                    followed = followed.filterNot { sameAnchor(it, params) } + params
                    ok("followed" to true)
                }
                "library.unfollow_anchor" -> {
                    followed = followed.filterNot { sameAnchor(it, params) }
                    ok("unfollowed" to true)
                }
                "library.favorite_channels" -> ok("items" to favorites)
                "library.favorite_channel" -> {
                    favorites = favorites.filterNot { it.text("channelId") == params.text("channelId") } + params
                    ok("favorited" to true)
                }
                "library.unfavorite_channel" -> {
                    favorites = favorites.filterNot { it.text("channelId") == params.text("channelId") }
                    ok("unfavorited" to true)
                }
                else -> preview.callJson(method, paramsJson)
            }
        }

        private fun enterRoom(params: JsonObject): CoreCallResult {
            connections += params
            val generation = ++liveGeneration
            val replay = params.text("platform") == "douyu"
            val summary = obj("key" to obj("platform" to params["platform"], "roomId" to params["roomId"]), "isReplay" to replay,
                "popularityKind" to if (replay) "heat" else "onlineViewers", "popularityLabel" to if (replay) "热度" else "在线人数")
            val request = obj("requestId" to generation, "uri" to "https://example.invalid/line-${params.number("lineIndex")}.m3u8")
            return ok("room" to obj("room" to summary, "qualities" to listOf(obj("id" to "high"))),
                "danmakuGeneration" to generation, "lineIndex" to params.number("lineIndex"), "playRequest" to request)
        }

        private fun epg(params: JsonObject): CoreCallResult {
            epgRequests += params
            return ok("programmes" to if (params.bool("forceRefresh")) listOf(today, tomorrow) else listOf(today),
                "now" to today, "current" to today, "next" to tomorrow)
        }

        private fun importLocal(params: JsonObject): CoreCallResult {
            importRequests += params
            if ("#EXT-X-TARGETDURATION:" in params.text("content")) return CoreCallResult.Failure(hlsError)
            val id = if (params.text("path").isBlank()) "local-content" else "local-file"
            val channel = obj("key" to obj("sourceId" to id, "groupName" to "综合", "channelId" to "1"), "name" to "本地频道")
            return ok("source" to obj("sourceId" to id, "name" to params["name"]),
                "snapshot" to obj("sourceId" to id, "channels" to listOf(channel)), "imported" to true)
        }

        private fun sameAnchor(first: JsonObject, second: JsonObject) =
            first.text("platform") == second.text("platform") && first.text("roomId") == second.text("roomId")

        private fun ok(vararg fields: Pair<String, Any?>) = CoreCallResult.Success(obj(*fields))
    }
}
