package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.asObject
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.player.engine.IrisPlayerEngine
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineEvent
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackOwnershipUnitTest {
    @Test fun replacementHistoryIgnoresLateFailureFromResolvedAcknowledgement() = runTest {
        val oldAck = CompletableDeferred<CoreCallResult>()
        val core = gateway { method, params ->
            when (method) {
                "playback.resume_history" -> {
                    val id = if (params.child("mediaKey").text("itemId") == "Old") 1L else 2L
                    historyReply(params, historyMedia(id))
                }
                "playback.engine_event" -> if (params.text("requestId") == "1") {
                    withContext(NonCancellable) { oldAck.await() }
                } else CoreCallResult.Success(obj())
                else -> null
            }
        }
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        app.library.resume(historyRecord("Old"))
        runCurrent()
        app.library.resume(historyRecord("New"))
        runCurrent()
        assertEquals("New", app.playback.state.value.target.text("title"))
        assertTrue(app.playback.state.value.engine.requestId > 0)
        oldAck.complete(CoreCallResult.Failure(CoreError("TIMEOUT", "旧请求失败")))
        runCurrent()
        assertNull(app.playback.state.value.error)
    }

    @Test fun staleHistoryFileChoiceCannotStartAnotherSelectionAfterReplacement() = runTest {
        val titles = mutableListOf<String>()
        val core = gateway { method, params ->
            when (method) {
                "playback.resume_history" -> {
                    val title = params.child("mediaKey").text("itemId")
                    titles += title
                    val result = if (title == "Old") obj("outcome" to "fileChoices",
                        "files" to listOf(obj("fileId" to "fixture-file"))) else historyMedia(2L)
                    historyReply(params, result)
                }
                "playback.engine_event" -> CoreCallResult.Success(obj())
                else -> null
            }
        }
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        assertTrue(app.library.resumeAndAwait(historyRecord("Old")) is LibraryResumeOutcome.FileChoices)
        val oldFile = app.sourceSearch.state.value.files.single()
        assertTrue(app.library.resumeAndAwait(historyRecord("New")) is LibraryResumeOutcome.Started)
        app.sourceSearch.chooseFile(oldFile)
        runCurrent()
        assertEquals(listOf("Old", "New"), titles)
        assertEquals("New", app.playback.state.value.target.text("title"))
    }

    @Test fun currentHistoryFileChoiceCanRetryAfterResolutionFails() = runTest {
        var fileSelections = 0
        val choice = obj("fileId" to "fixture-file")
        val core = gateway { method, params ->
            when (method) {
                "playback.resume_history" -> historyReply(params, obj("outcome" to "fileChoices", "files" to listOf(choice)))
                "playback.select" -> {
                    val result = if (++fileSelections == 1) {
                        obj("outcome" to "failed", "error" to obj("code" to "TIMEOUT", "message" to "请重试"))
                    } else historyMedia(2L)
                    CoreCallResult.Success(result)
                }
                "playback.engine_event" -> CoreCallResult.Success(obj())
                else -> null
            }
        }
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        assertTrue(app.library.resumeAndAwait(historyRecord("Current")) is LibraryResumeOutcome.FileChoices)
        app.sourceSearch.chooseFile(choice)
        runCurrent()
        assertEquals("TIMEOUT", app.playback.state.value.error?.code)
        app.sourceSearch.chooseFile(choice)
        runCurrent()
        assertEquals(2, fileSelections)
        assertNull(app.playback.state.value.error)
        assertTrue(app.playback.state.value.engine.requestId > 0)
    }

    @Test fun receiverRestartAcceptsGenerationOneAndTakesOverBeforeLoading() = runTest {
        val runtime = FeatureRuntime(PreviewIrisCoreGateway(backgroundScope), backgroundScope, onError = {
            error("Unexpected core error: $it")
        })
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)
        val previousScenes = mutableListOf<PlaybackScene?>()
        val cast = CastPresenter(runtime, playback, canSend = false, canReceive = true, onTakeover = {
            previousScenes.add(playback.state.value.scene)
        })

        cast.startReceiver("TV")
        runCurrent()
        cast.handleIncomingCastCommand(castUri(9, "Original"))
        assertEquals("Original", playback.state.value.target.text("title"))
        cast.stopReceiver()
        runCurrent()
        assertNull(playback.state.value.scene)

        cast.startReceiver("TV")
        runCurrent()
        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "preview:iptv"))
        cast.handleIncomingCastCommand(castUri(1, "After restart"))

        assertEquals(listOf(null, PlaybackScene.IPTV), previousScenes)
        assertEquals(PlaybackScene.RECEIVER, playback.state.value.scene)
        assertEquals("After restart", playback.state.value.target.text("title"))
    }

    @Test fun cancelResumeIgnoresLateHistoryReply() = runTest {
        val lateDetail = CompletableDeferred<CoreCallResult>()
        var detailRequested = false
        var detailReturned = false
        val selections = mutableListOf<JsonObject>()
        val core = gateway { method, params ->
            when (method) {
                "playback.resume_history" -> {
                    detailRequested = true
                    withContext(NonCancellable) { lateDetail.await() }.also { detailReturned = true }
                }
                "playback.select" -> CoreCallResult.Success(obj()).also { selections.add(params) }
                else -> null
            }
        }
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        val record = obj("mediaKey" to obj("configId" to "pack", "siteKey" to "site", "itemId" to "show"),
            "lineKey" to "line", "episodeKey" to "episode")
        val episode = obj("episodeKey" to "episode", "episodeToken" to "token")
        val line = obj("lineKey" to "line", "episodes" to listOf(episode))

        app.library.resume(record)
        runCurrent()
        assertTrue(detailRequested)
        app.library.cancelResume()
        lateDetail.complete(CoreCallResult.Success(obj("detail" to obj("lines" to listOf(line)))))
        runCurrent()

        assertTrue(detailReturned)
        assertTrue(selections.isEmpty())
        assertNull(app.playback.state.value.scene)
    }

    @Test fun leavingIptvSectionStopsCurrentChannelAndIgnoresLateSelection() = runTest {
        val lateSelection = CompletableDeferred<CoreCallResult>()
        val stops = mutableListOf<JsonObject>()
        var secondChannelRequested = false
        var secondChannelReturned = false
        val core = gateway { method, params ->
            when (method) {
                "iptv.select_channel" -> if (params.text("channelId") == "first") {
                    channelResponse(31)
                } else {
                    secondChannelRequested = true
                    withContext(NonCancellable) { lateSelection.await() }.also { secondChannelReturned = true }
                }
                "playback.stop" -> CoreCallResult.Success(obj()).also { stops.add(params) }
                else -> null
            }
        }
        val model = IrisAppViewModel(IrisAppContainer(core, backgroundScope, simulatePreview = false))
        model.openSection(IrisSection.IPTV)
        runCurrent()
        model.iptv.selectChannel("demo-1", "综合", "first")
        runCurrent()
        assertEquals(PlaybackScene.IPTV, model.playback.state.value.scene)
        model.iptv.selectChannel("demo-1", "综合", "second")
        runCurrent()
        assertTrue(secondChannelRequested)

        model.openSection(IrisSection.DRAMA)
        runCurrent()
        val sceneOnLeave = model.playback.state.value.scene
        lateSelection.complete(channelResponse(32))
        runCurrent()

        assertNull(sceneOnLeave)
        assertTrue(secondChannelReturned)
        assertNull(model.playback.state.value.scene)
        assertEquals(listOf(obj("scene" to "iptv", "requestId" to 31L)), stops)
    }

    @Test fun stopAndLocalReplacementSendThePreviousCoreRequestId() = runTest {
        val stops = mutableListOf<JsonObject>()
        val core = gateway { method, params ->
            when (method) {
                "playback.select" -> CoreCallResult.Success(obj(
                    "state" to obj("requestId" to 67L), "outcome" to "media", "playRequest" to obj("uri" to "preview:vod"),
                ))
                "playback.engine_event" -> CoreCallResult.Success(obj("state" to obj("requestId" to 67L)))
                "playback.stop" -> CoreCallResult.Success(obj()).also { stops.add(params) }
                else -> null
            }
        }
        val playback = IrisAppContainer(core, backgroundScope, simulatePreview = false).playback
        playback.select(obj("episodeKey" to "episode"))
        runCurrent()
        playback.stop()
        runCurrent()
        assertNull(playback.state.value.scene)

        playback.playExternal(PlaybackScene.IPTV, obj(), obj("requestId" to 83L, "uri" to "preview:iptv"))
        playback.openLocalFile("content://media/audio/123", "Local", audioOnly = true)
        runCurrent()
        assertEquals(PlaybackScene.VOD, playback.state.value.scene)
        playback.stop()
        runCurrent()

        assertEquals(listOf(obj("scene" to "vod", "requestId" to 67L), obj("scene" to "iptv", "requestId" to 83L)), stops)
    }

    @Test fun playbackMediaSpecIdentifiesAudioOnlyInputs() = runTest {
        val engine = RecordingEngine()
        val controller = UnifiedIrisPlayerController(engine, RecordingEngine(), backgroundScope)
        val app = IrisAppContainer(PreviewIrisCoreGateway(backgroundScope), backgroundScope,
            controllerFactory = { controller }, simulatePreview = false)
        val playback = app.playback

        playback.openLocalFile("content://media/audio/123", "Explicit audio", audioOnly = true)
        playback.retry()
        playback.openLocalFile("file:///music/Track.FLAC?version=1", "Audio extension")
        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "https://example.invalid/radio", "formatHint" to "audio"))
        playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "https://example.invalid/radio", "formatHint" to "Audio/AAC"))
        playback.openLocalFile("file:///movies/Clip.mp4", "Video")

        assertEquals(listOf(true, true, true, true, true, false), engine.specs.map { it.audioOnly })
    }

    private class RecordingEngine : IrisPlayerEngine {
        val specs = mutableListOf<PlaybackMediaSpec>()
        override val events = emptyFlow<PlayerEngineEvent>()
        override val snapshot = MutableStateFlow(PlayerSnapshot())
        override fun load(spec: PlaybackMediaSpec) { specs.add(spec) }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun selectVideoTrack(id: String?) = Unit
        override fun selectAudioTrack(id: String?) = Unit
        override fun selectSubtitleTrack(id: String?) = Unit
        override fun stop() = Unit
        override fun release() = Unit
    }

    private fun TestScope.gateway(response: suspend (String, JsonObject) -> CoreCallResult?): IrisCoreGateway {
        val preview = PreviewIrisCoreGateway(backgroundScope)
        return object : IrisCoreGateway by preview {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                response(method, Json.parseToJsonElement(paramsJson).asObject()) ?: preview.callJson(method, paramsJson)
        }
    }

    private fun castUri(generation: Long, title: String) = obj(
        "command" to "set_uri", "commandGeneration" to generation, "uri" to "preview:receiver", "title" to title,
    )

    private fun historyRecord(title: String) = obj(
        "mediaKey" to obj("configId" to "pack", "siteKey" to "site", "itemId" to title),
        "lineKey" to "line", "episodeKey" to "episode", "title" to title,
    )

    private fun historyReply(params: JsonObject, selection: JsonObject) = CoreCallResult.Success(obj(
        "outcome" to selection.text("outcome"), "playback" to selection,
        "matchedTarget" to obj("mediaKey" to params.child("mediaKey"), "lineKey" to "line",
            "episodeKey" to "episode", "episodeToken" to "fixture"),
    ))

    private fun historyMedia(id: Long) = obj(
        "outcome" to "media", "state" to obj("requestId" to id),
        "playRequest" to obj("requestId" to id, "uri" to "preview:fixture"),
    )

    private fun channelResponse(requestId: Long) = CoreCallResult.Success(obj(
        "channel" to obj("name" to "News"), "playRequest" to obj("requestId" to requestId, "uri" to "preview:iptv"),
    ))
}
