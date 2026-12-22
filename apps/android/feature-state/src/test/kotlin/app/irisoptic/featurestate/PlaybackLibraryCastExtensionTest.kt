package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.engine.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackLibraryCastExtensionTest {
    @Test fun localNativeTrackAndRuntimeSubtitleAreIndependent() = runTest {
        val engine = RecordingEngine()
        val playback = player(runtime(), engine)
        playback.openLocalFile("content://movies/1", "Movie", false)
        assertEquals(DeliveryMode.LOCAL_FILE, engine.spec.delivery)
        assertTrue(engine.spec.subtitles.isEmpty())
        playback.openLocalFile("file:///movies/2.mp4", "Second", subtitleUri = "file:///subs/2.vtt", subtitleLabel = "中文")
        playback.retry()
        val track = engine.spec.subtitles.single()
        assertEquals("file:///subs/2.vtt", track.uri)
        assertEquals("中文", track.label)
        assertEquals("text/vtt", track.mimeType)
        assertFalse(playback.attachExternalSubtitle("https://example.invalid/online.vtt"))
        assertFalse(playback.attachExternalSubtitle("file:///subs/2.srt"))
        assertTrue(playback.attachExternalSubtitle("content://documents/3"))
        runCurrent()
        assertEquals("外挂字幕", playback.state.value.engine.externalSubtitle?.label)
        assertTrue(playback.state.value.engine.externalSubtitleVisible)
        playback.setExternalSubtitleVisible(false)
        runCurrent()
        assertFalse(playback.state.value.engine.externalSubtitleVisible)
        playback.clearExternalSubtitles()
        runCurrent()
        assertNull(playback.state.value.engine.externalSubtitle)
    }

    @Test fun lineChangesKeepSpeedAndNewSelectionsResetIt() = runTest {
        val runtime = runtime { method, params ->
            val request = obj("uri" to "https://example.invalid/clip.mp4", "requestId" to 2)
            when (method) {
                "playback.select" -> obj("state" to obj("requestId" to 1), "playRequest" to request)
                "playback.line_switch" -> {
                    val match = obj("matchedEpisode" to obj("episodeKey" to "1"))
                    if (params.text("targetLineKey") == "direct") match.with("playRequest" to request) else match
                }
                "playback.engine_event", "playback.stop" -> obj()
                else -> error(method)
            }
        }
        val engine = RecordingEngine()
        val playback = player(runtime, engine)
        val target = obj("mediaKey" to obj("itemId" to "first"))
        playback.select(target)
        runCurrent()
        playback.setSpeed(1.75f)
        for (key in listOf("direct", "resolve")) {
            playback.switchLine(obj("lineKey" to key)) { _, _ -> target.with("lineKey" to key) }
            runCurrent()
            assertEquals(1.75f, engine.rate, 0f)
            assertEquals(1.75f, playback.state.value.engine.playbackSpeed, 0f)
        }
        assertEquals(3, engine.loads)
        playback.select(obj("mediaKey" to obj("itemId" to "second")))
        runCurrent()
        assertEquals(1f, engine.rate, 0f)
        playback.setSpeed(2f)
        playback.openLocalFile("file:///movie.mp4", "Local")
        runCurrent()
        assertEquals(1f, playback.state.value.engine.playbackSpeed, 0f)
    }

    @Test fun protectionFollowsEngineAndResumePointBelongsToOneLoad() = runTest {
        val engine = RecordingEngine()
        val playback = player(runtime(), engine)
        assertEquals(VideoSurfaceMode.SURFACE_VIEW, playback.state.value.surfaceMode)
        val request = obj("uri" to "https://example.invalid/test", "startPositionMs" to 5000L)
        playback.playExternal(PlaybackScene.RECEIVER, obj(), request)
        engine.events.emit(PlayerEngineEvent.ProgressUpdated(engine.spec.requestId, 5100, 8000, SeekWindow(0, 8000)))
        for ((reason, protection) in listOf("HDR10" to null, "DOLBY_VISION" to null, "DRM" to "DRM")) {
            engine.events.emit(PlayerEngineEvent.SurfaceChanged(engine.spec.requestId, reason))
            runCurrent()
            assertEquals(protection != null, playback.state.value.isHardwareProtectedSurface)
            assertEquals(protection, playback.state.value.surfaceProtectionReason)
        }
        assertEquals(5000L, playback.state.value.resumedFromMs)
        playback.seekBy(5000)
        playback.setAspectRatioMode(VideoAspectMode.FILL)
        playback.setVolume(0.3f)
        playback.setMuted(true)
        runCurrent()
        assertEquals(8000L, playback.state.value.engine.positionMs)
        assertEquals(VideoAspectMode.FILL, playback.state.value.engine.aspectMode)
        assertTrue(playback.state.value.engine.muted)
        assertEquals(0.3f, playback.state.value.engine.volume, 0f)
        playback.openLocalFile("content://movies/1", "New")
        runCurrent()
        assertNull(playback.state.value.resumedFromMs)
        assertFalse(playback.state.value.isHardwareProtectedSurface)
        assertEquals(VideoSurfaceMode.SURFACE_VIEW, playback.state.value.surfaceMode)
        playback.playExternal(PlaybackScene.RECEIVER, obj(), request)
        playback.stop()
        assertNull(playback.state.value.resumedFromMs)
    }

    @Test fun libraryMutationsReloadPersistedLists() = runTest {
        val anchors = mutableListOf<JsonObject>()
        val channels = mutableListOf<JsonObject>()
        val history = mutableListOf<JsonObject>()
        val runtime = runtime { method, params ->
            when (method) {
                "library.followed_anchors" -> obj("items" to anchors)
                "library.favorite_channels" -> obj("items" to channels)
                "library.search_history" -> obj("items" to history.take(params.number("limit", 30).toInt()))
                "library.follow_anchor" -> obj("followed" to anchors.add(params))
                "library.unfollow_anchor" -> obj("unfollowed" to anchors.removeAll {
                    it.text("platform") == params.text("platform") && it.text("roomId") == params.text("roomId")
                })
                "library.favorite_channel" -> obj("favorited" to channels.add(params))
                "library.unfavorite_channel" -> obj("unfavorited" to channels.removeAll { it.text("channelId") == params.text("channelId") })
                "library.add_search_history" -> obj("saved" to history.add(params))
                "library.remove_search_history" -> obj("deleted" to history.remove(params))
                "library.clear_search_history" -> obj("cleared" to true).also { history.clear() }
                else -> obj()
            }
        }
        val library = LibraryPresenter(runtime, player(runtime))
        library.followAnchor("huya", "42", "Anchor", "avatar", "Title")
        library.favoriteChannel("id", "News", "Group", "logo", "url")
        library.addSearchHistory("one")
        library.addSearchHistory("two")
        runCurrent()
        assertEquals("Anchor", library.state.value.followedAnchors.single().text("anchorName"))
        assertEquals("Group", library.state.value.favoriteChannels.single().text("group"))
        assertEquals(2, library.state.value.searchHistory.size)
        library.refreshSearchHistory(1)
        runCurrent()
        assertEquals(1, library.state.value.searchHistory.size)
        library.unfollowAnchor("huya", "42")
        library.unfavoriteChannel("id")
        library.removeSearchHistory("one")
        runCurrent()
        assertTrue(library.state.value.followedAnchors.isEmpty())
        assertTrue(library.state.value.favoriteChannels.isEmpty())
        assertEquals("two", library.state.value.searchHistory.single().text("keyword"))
        library.clearSearchHistory()
        runCurrent()
        assertTrue(library.state.value.searchHistory.isEmpty())
        anchors.add(obj("roomId" to "other"))
        library.refresh()
        runCurrent()
        assertEquals("other", library.state.value.followedAnchors.single().text("roomId"))
    }

    @Test fun discoveringEndsOnCompletionAndCancellation() = runTest {
        var devices = CompletableDeferred<JsonObject>()
        val runtime = runtime { method, _ ->
            assertEquals("cast.discover", method)
            devices.await()
        }
        val cast = CastPresenter(runtime, player(runtime), canSend = true, canReceive = false)
        cast.discover()
        runCurrent()
        assertTrue(cast.state.value.discovering)
        devices.complete(obj("devices" to listOf(obj("id" to "tv"))))
        runCurrent()
        assertEquals("tv", cast.state.value.devices.single().text("id"))
        assertFalse(cast.state.value.discovering)
        devices = CompletableDeferred()
        val job = cast.discover(1000L)
        runCurrent()
        assertTrue(cast.state.value.discovering)
        job.cancel()
        runCurrent()
        assertFalse(cast.state.value.discovering)
    }

    @Test fun castControlsRefreshAndTransferBackUseConfirmedPosition() = runTest {
        val controls = mutableListOf<String>()
        val runtime = runtime { method, params ->
            when (method) {
                "cast.start" -> obj("castState" to "playing")
                "cast.control" -> {
                    controls.add(params.text("action"))
                    obj("castState" to "paused", "positionMs" to params["positionMs"], "resumeLocalPositionMs" to 7200)
                }
                "cast.status" -> obj("castState" to "playing", "positionMs" to 6900)
                "playback.stop" -> obj()
                else -> error(method)
            }
        }
        val playback = player(runtime)
        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "https://example.invalid/tv"))
        val cast = CastPresenter(runtime, playback, canSend = true, canReceive = false)
        cast.start("tv")
        runCurrent()
        assertTrue(cast.state.value.remoteActive)
        cast.pause()
        runCurrent()
        cast.play()
        runCurrent()
        cast.seek(5500)
        runCurrent()
        assertEquals(5500L, cast.state.value.lastConfirmedPositionMs)
        cast.refreshStatus()
        runCurrent()
        assertEquals(6900L, cast.state.value.lastConfirmedPositionMs)
        cast.transferBack()
        runCurrent()
        assertFalse(cast.state.value.remoteActive)
        assertEquals(7200L, playback.state.value.resumedFromMs)
        cast.start("tv")
        runCurrent()
        cast.end()
        runCurrent()
        assertNull(playback.state.value.scene)
        assertEquals(listOf("pause", "play", "seek", "transfer_back", "stop"), controls)
    }

    @Test fun autoNextFallbackClearsThePreviousPanFile() = runTest {
        val targets = mutableListOf<JsonObject>()
        val runtime = runtime { method, params ->
            when (method) {
                "playback.select" -> {
                    targets += params.child("target")
                    obj("state" to obj("requestId" to targets.size), "playRequest" to obj("uri" to "preview:vod"))
                }
                "playback.engine_event" -> obj()
                else -> error(method)
            }
        }
        val playback = player(runtime)
        val next = obj("episodeKey" to "episode-2", "episodeName" to "Second", "episodeToken" to "token-2")
        playback.select(obj("episodeKey" to "episode-1", "fileId" to "file-1", "nextEpisode" to next))
        runCurrent()
        playback.acceptEngineEvent(PlayerEngineEvent.Ended(playback.state.value.engine.requestId))
        runCurrent()
        assertEquals(listOf("episode-1", "episode-2"), targets.map { it.text("episodeKey") })
        assertEquals("file-1", targets.first().text("fileId"))
        assertEquals(JsonNull, targets.last()["fileId"])
        assertEquals("token-2", targets.last().text("episodeToken"))
    }

    @Test fun firstFrameThumbnailUsesTheCommittedPositionAcrossProgressUpdates() = runTest {
        val committed = CompletableDeferred<JsonObject>()
        val key = obj("configId" to "pack", "siteKey" to "site", "itemId" to "show")
        val target = obj("mediaKey" to key, "lineKey" to "line", "episodeKey" to "episode", "startPositionMs" to 4_200L)
        val checkpoint = target.with("positionMs" to 4_200L, "checkpointId" to "first")
        var captured: PlaybackThumbnailCheckpoint? = null
        val runtime = runtime { method, params ->
            when (method) {
                "playback.select" -> obj("state" to obj("requestId" to 1), "playRequest" to obj("uri" to "https://example.invalid/clip"))
                "playback.engine_event" -> if (params.text("type") == "firstFrame") {
                    assertEquals(4_200L, params.number("positionMs"))
                    committed.await()
                } else obj()
                "library.watch_history" -> obj("items" to listOf(checkpoint))
                "playback.bind_thumb" -> obj("bound" to true)
                else -> error(method)
            }
        }
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = { captured = it; "thumb" })
        playback.select(target)
        runCurrent()
        val id = playback.state.value.engine.requestId
        val firstFrame = async { playback.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(id)) }
        runCurrent()
        playback.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(id, 5_000L, 10_000L, SeekWindow(0, 10_000L)))
        committed.complete(obj("commits" to listOf(obj("kind" to "history"))))
        firstFrame.await()
        runCurrent()
        assertEquals(4_200L, captured?.positionMs)
    }

    @Test fun preferencesRestoreBothEnginesAndStateReportsActualFallback() = runTest {
        var preference = "MPV"
        val runtime = runtime { method, params ->
            when {
                method == "settings.get_auto_next" -> obj("enabled" to true)
                params.text("key") == "default_player_engine" -> obj("value" to preference)
                else -> obj()
            }
        }
        val exo = RecordingEngine()
        val mpv = RecordingEngine()
        val controller = UnifiedIrisPlayerController(exo, mpv, backgroundScope)
        val playback = PlaybackPresenter(runtime, controller, simulatePreview = false, thumbnailCapture = null)
        playback.loadPreferences().join()
        assertEquals(PlayerEngineKind.MPV, playback.state.value.engine.engineKind)
        preference = "EXO"
        playback.loadPreferences().join()
        assertEquals(PlayerEngineKind.EXO, playback.state.value.engine.engineKind)
        assertFalse(playback.state.value.autoFallbackToMpv)
        assertNull(playback.state.value.diagnosticDetail)

        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "https://example.invalid/tv"))
        exo.events.emit(PlayerEngineEvent.Failed(exo.spec.requestId, "DECODE_FAILED", "Decoder rejected the stream"))
        runCurrent()
        assertEquals(PlayerEngineKind.MPV, playback.state.value.engine.engineKind)
        assertTrue(playback.state.value.autoFallbackToMpv)
        assertEquals("Decoder rejected the stream", playback.state.value.diagnosticDetail)
        assertEquals(1, mpv.loads)
    }

    @Test fun resumeCachesNormalizedDetailBeforeAwaitingPlaybackResolution() = runTest {
        val record = obj("mediaKey" to obj("configId" to "pack", "siteKey" to "site", "itemId" to "show"),
            "lineKey" to "line", "episodeKey" to "episode", "positionMs" to 4_200L)
        val episode = obj("key" to "episode", "token" to "token")
        val detail = obj("card" to obj("title" to "Show"), "lines" to listOf(obj("key" to "line", "episodes" to listOf(episode))))
        val resolution = CompletableDeferred<JsonObject>()
        var callback: Pair<String, JsonObject>? = null
        val runtime = runtime { method, params ->
            when (method) {
                "playback.resume_history" -> obj("detail" to detail, "outcome" to "media",
                    "matchedTarget" to obj("mediaKey" to params.child("mediaKey"), "lineKey" to "line",
                        "episodeKey" to "episode", "episodeToken" to "token", "startPositionMs" to 4200L),
                    "playback" to obj("outcome" to "media", "playRequest" to obj("uri" to "preview:vod")))
                "playback.engine_event" -> {
                    assertEquals("pack:site:show", callback?.first)
                    resolution.await()
                }
                else -> error(method)
            }
        }
        val playback = player(runtime)
        val library = LibraryPresenter(runtime, playback) { key, data -> callback = key to data }
        val resumed = async { library.resumeAndAwait(record) }
        runCurrent()
        assertFalse(resumed.isCompleted)
        val cached = checkNotNull(callback).second
        assertEquals("Show", cached.text("title"))
        assertEquals("show", cached.child("mediaKey").text("itemId"))
        assertEquals("token", cached.items("lines").single().items("episodes").single().text("episodeToken"))
        resolution.complete(obj())
        assertEquals(LibraryResumeOutcome.Started(playback.state.value.target), resumed.await())
        assertEquals(4_200L, playback.state.value.resumedFromMs)
    }

    @Test fun resumeReturnsAuthFileChoicesAndResolutionFailure() = runTest {
        val record = obj("mediaKey" to obj("configId" to "pack", "siteKey" to "site", "itemId" to "show"),
            "lineKey" to "line", "episodeKey" to "episode")
        val detail = obj("lines" to listOf(obj("key" to "line", "episodes" to listOf(obj("key" to "episode")))))
        val requirement = obj("requirementId" to "auth", "panId" to "pan")
        var response = obj("outcome" to "needsAuth", "authRequirement" to requirement)
        val runtime = runtime { method, _ ->
            when (method) {
                "playback.resume_history" -> obj("detail" to detail, "outcome" to response.text("outcome"),
                    "matchedTarget" to obj("mediaKey" to record.child("mediaKey"), "lineKey" to "line",
                        "episodeKey" to "episode", "episodeToken" to "token"), "playback" to response)
                "playback.engine_event" -> obj()
                else -> error(method)
            }
        }
        val playback = player(runtime)
        val handedOff = mutableListOf<JsonObject>()
        playback.onSourceResolution = { _, outcome -> handedOff += outcome }
        val library = LibraryPresenter(runtime, playback)
        assertEquals(LibraryResumeOutcome.NeedsAuth(requirement), library.resumeAndAwait(record))
        val choices = obj("outcome" to "fileChoices", "files" to listOf(obj("fileId" to "file-1")))
        response = choices
        assertEquals(LibraryResumeOutcome.FileChoices(choices), library.resumeAndAwait(record))
        assertEquals(listOf("needsAuth", "fileChoices"), handedOff.map { it.text("outcome") })
        response = obj("outcome" to "failed", "error" to obj("code" to "NO_STREAM", "message" to "Stream unavailable"))
        assertEquals(LibraryResumeOutcome.Failed("续播信息不完整，请重新选择片源", "INVALID_INPUT"), library.resumeAndAwait(record))
    }

    @Test fun authorizedResumePublishesCoreFailureToPlaybackState() = runTest {
        val failure = CoreError("MEDIA_UNAVAILABLE", "所选文件暂不可播放")
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                assertEquals("playback.engine_event", method)
                return CoreCallResult.Failure(failure)
            }
        }
        val reported = mutableListOf<CoreError>()
        val runtime = FeatureRuntime(gateway, backgroundScope, onError = { reported += it })
        val engine = RecordingEngine()
        val playback = player(runtime, engine)
        playback.resumeAuthorized(obj("requestId" to 3L, "uri" to "preview:local-test"), null)
        runCurrent()
        assertEquals(failure, playback.state.value.error)
        assertEquals(listOf(failure), reported)
        assertEquals(0, engine.loads)
    }

    @Test fun lateCastStartStopsRemoteAndKeepsTheReplacementSelected() = runTest {
        val castResponse = CompletableDeferred<JsonObject>()
        val controls = mutableListOf<String>()
        val runtime = runtime { method, params ->
            when (method) {
                "cast.start" -> castResponse.await()
                "cast.control" -> obj().also { controls += params.text("action") }
                else -> error(method)
            }
        }
        val playback = player(runtime)
        val media = obj("uri" to "https://example.invalid/tv")
        playback.playExternal(PlaybackScene.IPTV, obj("title" to "First"), media)
        val cast = CastPresenter(runtime, playback, canSend = true, canReceive = false)
        cast.start("tv")
        runCurrent()
        playback.playExternal(PlaybackScene.IPTV, obj("title" to "Second"), media)
        castResponse.complete(obj("castState" to "playing"))
        runCurrent()
        assertEquals("Second", playback.state.value.target.text("title"))
        assertFalse(cast.state.value.remoteActive)
        assertFalse(cast.state.value.remoteVisible)
        assertEquals(listOf("stop"), controls)
    }

    @Test fun remoteSeekSendsTheLatestPositionAfterAnInFlightSeek() = runTest {
        val firstSeek = CompletableDeferred<Unit>()
        val seeks = mutableListOf<Long>()
        val runtime = runtime { method, params ->
            when (method) {
                "cast.start" -> obj("castState" to "playing")
                "cast.control" -> {
                    val position = params.number("positionMs")
                    seeks += position
                    if (seeks.size == 1) firstSeek.await()
                    obj("positionMs" to position)
                }
                else -> error(method)
            }
        }
        val playback = player(runtime)
        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "https://example.invalid/tv"))
        val cast = CastPresenter(runtime, playback, canSend = true, canReceive = false)
        cast.start("tv")
        runCurrent()
        cast.seek(1_000L)
        runCurrent()
        cast.seek(2_000L)
        cast.seek(3_000L)
        firstSeek.complete(Unit)
        runCurrent()
        assertEquals(listOf(1_000L, 3_000L), seeks)
        assertEquals(3_000L, cast.state.value.lastConfirmedPositionMs)
    }

    @Test fun castingSearchTextSendsTheSessionOriginAndUniqueSubmissionId() = runTest {
        val runtime = runtime()
        val cast = CastPresenter(runtime, player(runtime), canSend = true, canReceive = false)
        val origin = "http://127.0.0.1:35213"
        val inputUrl = "$origin/search-input#session-token"
        val ids = List(2) {
            lateinit var connection: RecordingConnection
            val result = cast.postSearchText(inputUrl, "试播") { endpoint ->
                assertEquals(URI("$origin/api/search-input"), endpoint)
                RecordingConnection(endpoint.toURL()).also { connection = it }
            }
            assertTrue(result.first)
            assertEquals("POST", connection.requestMethod)
            assertEquals(origin, connection.headers["Origin"])
            val body = Json.parseToJsonElement(connection.body.toString("UTF-8")).asObject()
            assertEquals("session-token", body.text("token"))
            assertEquals("试播", body.text("text"))
            UUID.fromString(body.text("submissionId"))
        }
        assertNotEquals(ids.first(), ids.last())
    }

    private class RecordingConnection(url: URL) : HttpURLConnection(url) {
        val headers = mutableMapOf<String, String>()
        val body = ByteArrayOutputStream()
        override fun setRequestProperty(key: String, value: String) { headers[key] = value }
        override fun getOutputStream() = body
        override fun getResponseCode() = 200
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    private fun TestScope.runtime(response: suspend (String, JsonObject) -> JsonObject = { _, _ -> obj() }): FeatureRuntime {
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                CoreCallResult.Success(response(method, Json.parseToJsonElement(paramsJson).asObject()))
        }
        return FeatureRuntime(gateway, backgroundScope, onError = { error("Unexpected core error: $it") })
    }

    private fun TestScope.player(runtime: FeatureRuntime, engine: RecordingEngine = RecordingEngine()): PlaybackPresenter {
        val controller = UnifiedIrisPlayerController(engine, RecordingEngine(), backgroundScope)
        return PlaybackPresenter(runtime, controller, simulatePreview = false, thumbnailCapture = null)
    }

    private class RecordingEngine : IrisPlayerEngine {
        override val events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 8)
        override val snapshot = MutableStateFlow(PlayerSnapshot())
        lateinit var spec: PlaybackMediaSpec
        var loads = 0
        var rate = 1f
        override fun load(spec: PlaybackMediaSpec) { this.spec = spec; loads++ }
        override fun setSpeed(speed: Float) { rate = speed }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun selectVideoTrack(id: String?) = Unit
        override fun selectAudioTrack(id: String?) = Unit
        override fun selectSubtitleTrack(id: String?) = Unit
        override fun stop() = Unit
        override fun release() = Unit
    }
}
