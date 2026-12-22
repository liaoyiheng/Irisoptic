package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.engine.*
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSniffContractTest {
    @Test fun sharedSniffV1() = runTest {
        val fixturePath = System.getenv("IRIS_SNIFF_FIXTURE")
        assumeNotNull(fixturePath)
        val fixture = Json.parseToJsonElement(File(requireNotNull(fixturePath)).readText()).jsonObject
        check(fixture.text("version") == "sniff-v1" && fixture.text("method") == "playback.sniff_result")
        val cases = fixture.items("cases")
        check(cases.map { it.text("id") } == listOf("H1", "M1", "M2", "S1", "S2", "D1", "F1", "C1", "C2", "E1", "S3"))
        for (case in cases) {
            val id = case.text("id")
            val trial = Trial(this)
            val old = trial.select()
            val values = bindings(old)
            val params = substitute(case.child("params"), values).jsonObject
            val expected = substitute(case.child("expected"), values).jsonObject
            val sampleReply = if (id == "H1") {
                val data = expected.child("data")
                expected.with("data" to data.with("playRequest" to
                    data.child("playRequest").with("engineHeaders" to obj("X-Engine-Fixture" to "synthetic"))))
            } else expected
            trial.reply = CoreCallResult.parse(sampleReply.toString())
            if (id == "S3") trial.inFlight = CompletableDeferred()
            val offered = result(params)
            when (id) {
                "S1" -> trial.switchLine()
                "S2" -> trial.select(token = "second")
                "C2" -> {
                    trial.playback.stop()
                    runCurrent()
                }
                "D1" -> {
                    trial.reply = mediaReply(old, PlaybackSniffFormat.HLS, DeliveryMode.LOOPBACK_PROXY)
                    trial.playback.completeSniff(old, offered)
                }
            }
            val previous = trial.playback.state.value.sniffRequest
            trial.playback.completeSniff(old, offered)
            runCurrent()
            if (id == "S3") {
                trial.switchLine()
                trial.inFlight!!.complete(trial.reply)
                runCurrent()
            }
            val forwarded = id !in setOf("S1", "S2", "C2")
            check(trial.submissions.size == if (forwarded) 1 else 0) { "$id submissions" }
            if (forwarded) check(trial.submissions.single() == params) { "$id wire parameters" }
            val loads = if (id in setOf("H1", "M1", "M2", "D1")) 1 else 0
            check(trial.engine.loads.size == loads) { "$id load count" }
            check(trial.events.isEmpty() && !trial.playback.state.value.engine.hasConfirmedFirstFrame) { "$id before first frame" }
            when (id) {
                "S1", "S2" -> check(trial.playback.state.value.sniffRequest === previous) { "$id retained replacement" }
                "S3" -> check(trial.playback.state.value.sniffRequest?.requestId == 52L) { "$id retained replacement" }
                "F1" -> check(trial.playback.state.value.error?.code == "SNIFF_NO_MEDIA") { "$id failure feedback" }
                "C1" -> check(trial.playback.state.value.error == null && trial.playback.state.value.sniffCancelled) { "$id cancellation" }
                "E1" -> check(trial.playback.state.value.error?.code == "SNIFF_HANDOFF_FAILED") { "$id handoff error" }
            }
            if (loads == 1) {
                val load = trial.engine.loads.single()
                val playRequest = checkNotNull(trial.playback.prepareTransfer()).request
                check(load.uri == playRequest.text("engineUri") && load.uri != params.text("url")) { "$id core-delivered URI" }
                check(load.startPositionMs == 1_250L) { "$id resume position" }
                check(load.formatHint == if (id.startsWith("M")) MediaFormatHint.MP4 else MediaFormatHint.HLS) { "$id format" }
                check(load.delivery == if (id == "M1") DeliveryMode.DIRECT else DeliveryMode.LOOPBACK_PROXY) { "$id delivery" }
                check((load.delivery == DeliveryMode.LOOPBACK_PROXY) == playRequest.text("proxyTaskId").isNotBlank()) { "$id proxy task" }
                check(load.headers.keys == if (id == "H1") setOf("X-Engine-Fixture") else emptySet<String>()) {
                    "$id engine headers"
                }
                trial.playback.completeSniff(old, offered)
                runCurrent()
                check(trial.engine.loads.size == 1 && trial.submissions.size == 1) { "$id duplicate" }
                val firstFrame = PlayerEngineEvent.FirstFrameRendered(load.requestId)
                trial.engine.feedback.emit(firstFrame)
                trial.engine.feedback.emit(firstFrame)
                runCurrent()
                val event = trial.events.single()
                check(event.text("type") == "firstFrame" && event["requestId"] == params["requestId"] &&
                    event["loadToken"] == params["loadToken"]) { "$id first-frame identity" }
            }
            val frames = trial.events.count { it.text("type") == "firstFrame" }
            println("$id submissions=${trial.submissions.size} loads=$loads firstFrameBeforeEngine=0 firstFrameFromFakeEngine=$frames")
        }
    }

    @Test fun lateAcceptedOrFailedHandoffDoesNotAffectReplacementOrCancellation() = runTest {
        for (cancel in listOf(false, true)) {
            for (success in listOf(false, true)) {
                val trial = Trial(this)
                val old = trial.select()
                val response = if (success) mediaReply(old, PlaybackSniffFormat.HLS, DeliveryMode.LOOPBACK_PROXY)
                    else CoreCallResult.Failure(CoreError("FIXTURE_ERROR", "synthetic detail"))
                trial.inFlight = CompletableDeferred()
                trial.playback.completeSniff(old, confirmedHls)
                runCurrent()
                check(trial.submissions.size == 1)
                val replacement = if (cancel) {
                    trial.playback.completeSniff(old, PlaybackSniffResult.Cancelled)
                    null
                } else trial.switchLine()
                trial.playback.completeSniff(old, PlaybackSniffResult.Failure.PAGE_LOAD)
                trial.inFlight!!.complete(response)
                runCurrent()
                check(trial.playback.state.value.sniffRequest === replacement)
                check(trial.playback.state.value.error == null && trial.engine.loads.isEmpty() && trial.events.isEmpty())
                check(trial.submissions.size == if (cancel) 2 else 1)
            }
        }
    }

    @Test fun rejectsUnusableHlsAndMismatchedCoreIdentityEvenWhenCoreSaysMedia() = runTest {
        val variants = listOf("delivery" to JsonPrimitive("direct"), "proxyTaskId" to JsonNull,
            "requestId" to JsonPrimitive(59), "loadToken" to JsonPrimitive("stale"))
        for ((field, value) in variants) {
            val trial = Trial(this)
            val request = trial.select()
            val reply = mediaReply(request, PlaybackSniffFormat.HLS, DeliveryMode.LOOPBACK_PROXY).data.jsonObject
            val modified = if (field == "loadToken") reply.with(field to value)
                else reply.with("playRequest" to reply.child("playRequest").with(field to value))
            trial.reply = CoreCallResult.Success(modified)
            trial.playback.completeSniff(request, confirmedHls)
            runCurrent()
            check(trial.playback.state.value.error?.code == "SNIFF_HANDOFF_FAILED") { field }
            check(trial.engine.loads.isEmpty() && trial.events.isEmpty()) { field }
        }
    }

    @Test fun abandonsRejectedConfirmationOnceWithOriginalIdentityAndKeepsOriginalError() = runTest {
        val trial = Trial(this)
        val request = trial.select()
        trial.reply = rejectedConfirmation
        trial.cancelInFlight = CompletableDeferred()
        trial.playback.completeSniff(request, confirmedHls)
        runCurrent()
        check(trial.playback.state.value.error?.code == "SNIFF_HANDOFF_FAILED")
        check(trial.playback.state.value.sniffRequest == null)
        check(trial.submissions.size == 2) { "Abandoned confirmation must send one cancellation" }
        check(trial.submissions.last() == PlaybackSniffResult.Cancelled.params(request))
        val originalError = trial.playback.state.value.error
        trial.playback.completeSniff(request, PlaybackSniffResult.Cancelled)
        trial.cancelInFlight!!.complete(CoreCallResult.Failure(CoreError("STORAGE", "synthetic")))
        runCurrent()
        check(trial.submissions.size == 2 && trial.playback.state.value.error === originalError)
        check(trial.events.isEmpty() && trial.engine.loads.isEmpty())
        println("Abandoned rejection submissions=2 cancellations=1 engineLoads=0 engineEvents=0")
    }

    @Test fun replacementIgnoresLateRejectionAndLateCleanup() = runTest {
        for (switchLine in listOf(false, true)) {
            for (cleanupStarted in listOf(false, true)) {
                val trial = Trial(this)
                val old = trial.select()
                trial.reply = rejectedConfirmation
                val late = CompletableDeferred<CoreCallResult>()
                if (cleanupStarted) trial.cancelInFlight = late else trial.inFlight = late
                trial.playback.completeSniff(old, confirmedHls)
                runCurrent()
                val replacement = if (switchLine) trial.switchLine() else trial.select(token = "second")
                val before = trial.playback.state.value
                val response = if (cleanupStarted) CoreCallResult.Failure(CoreError("STORAGE", "synthetic"))
                    else rejectedConfirmation
                late.complete(response)
                runCurrent()
                check(trial.playback.state.value === before && before.sniffRequest === replacement)
                check(trial.submissions.size == if (cleanupStarted) 2 else 1)
                if (cleanupStarted) check(trial.submissions.last() == PlaybackSniffResult.Cancelled.params(old))
                check(trial.events.isEmpty() && trial.engine.loads.isEmpty())
            }
        }
        println("Replacement races=4 newStateMutations=0 engineLoads=0 engineEvents=0")
    }

    @Test fun ignoresTerminalAndRetryableRepliesForAbandonment() = runTest {
        val replies = listOf(
            CoreCallResult.Success(obj("outcome" to "ignored")),
            CoreCallResult.Failure(CoreError("RATE_LIMITED", "synthetic", retryable = true)),
            CoreCallResult.Failure(CoreError("INVALID_INPUT", "synthetic", retryable = true)),
        )
        for (reply in replies) {
            val trial = Trial(this)
            val request = trial.select()
            trial.reply = reply
            trial.playback.completeSniff(request, confirmedHls)
            runCurrent()
            check(trial.submissions.single().text("outcome") == "success")
            check(trial.events.isEmpty() && trial.engine.loads.isEmpty())
        }
        println("Excluded responses=3 additionalCancellations=0 engineLoads=0 engineEvents=0")
    }

    @Test fun separatesPageFailureFromRealEngineFailureAndKeepsHistoryGated() = runTest {
        val trial = Trial(this)
        val old = trial.select()
        trial.reply = CoreCallResult.Success(obj("outcome" to "failed"))
        trial.playback.completeSniff(old, PlaybackSniffResult.Failure.PAGE_LOAD)
        runCurrent()
        check(trial.playback.state.value.error?.code == "SNIFF_PAGE_LOAD_FAILED")
        trial.playback.completeSniff(old, confirmedHls)
        check(trial.engine.loads.isEmpty() && trial.events.isEmpty())
        val request = trial.select(token = "retry")
        trial.reply = mediaReply(request, PlaybackSniffFormat.HLS, DeliveryMode.LOOPBACK_PROXY)
        trial.playback.completeSniff(request, confirmedHls)
        runCurrent()
        val id = trial.engine.loads.single().requestId
        trial.engine.feedback.emit(PlayerEngineEvent.Failed(id, "MEDIA_FIXTURE_ERROR", "synthetic"))
        trial.engine.feedback.emit(PlayerEngineEvent.FirstFrameRendered(id))
        runCurrent()
        check(trial.playback.state.value.error?.code == "MEDIA_FIXTURE_ERROR")
        check(!trial.playback.state.value.engine.hasConfirmedFirstFrame)
        check(trial.events.single().text("type") == "failed")
    }

    private class Trial(private val scope: TestScope) {
        var reply: CoreCallResult = CoreCallResult.Success(obj("outcome" to "ignored"))
        var inFlight: CompletableDeferred<CoreCallResult>? = null
        var cancelInFlight: CompletableDeferred<CoreCallResult>? = null
        val submissions = mutableListOf<JsonObject>()
        val events = mutableListOf<JsonObject>()
        val engine = RecordingEngine()
        private val preview = PreviewIrisCoreGateway(scope.backgroundScope)
        private val core = object : IrisCoreGateway by preview {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val params = Json.parseToJsonElement(paramsJson).jsonObject
                return when (method) {
                    "playback.select" -> selectReply(51L, params.child("target").text("episodeKey"))
                    "playback.line_switch" -> selectReply(52L, "line-switch")
                    "playback.stop" -> CoreCallResult.Success(obj())
                    "playback.sniff_result" -> {
                        submissions += params
                        when {
                            params.text("outcome") == "cancelled" -> cancelInFlight?.let {
                                withContext(NonCancellable) { it.await() }
                            } ?: CoreCallResult.Success(obj("outcome" to "cancelled"))
                            inFlight != null -> withContext(NonCancellable) { inFlight!!.await() }
                            else -> reply
                        }
                    }
                    "playback.engine_event" -> CoreCallResult.Success(obj()).also { events += params }
                    else -> preview.callJson(method, paramsJson)
                }
            }
        }
        private val runtime = FeatureRuntime(core, scope.backgroundScope, {})
        private val controller = UnifiedIrisPlayerController(engine, RecordingEngine(), scope.backgroundScope)
        val playback = PlaybackPresenter(runtime, controller, simulatePreview = false, thumbnailCapture = null)

        fun select(token: String = "first"): PlaybackSniffRequest {
            playback.select(obj("episodeKey" to token, "startPositionMs" to 1_250L))
            scope.runCurrent()
            return checkNotNull(playback.state.value.sniffRequest)
        }

        fun switchLine(): PlaybackSniffRequest {
            playback.switchLine(obj("lineKey" to "other")) { _, _ -> obj("episodeKey" to "different") }
            scope.runCurrent()
            return checkNotNull(playback.state.value.sniffRequest)
        }

        private fun selectReply(id: Long, token: String) = CoreCallResult.Success(obj(
            "status" to "needsSniff", "state" to obj("requestId" to id), "loadToken" to token,
            "sniffUrl" to "http://127.0.0.1/synthetic-page", "headers" to obj("X-Page" to "synthetic"),
            "matchedEpisode" to obj("key" to "different"),
        ))
    }

    private class RecordingEngine : IrisPlayerEngine {
        val loads = mutableListOf<PlaybackMediaSpec>()
        val feedback = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 4)
        override val events = feedback
        override val snapshot = MutableStateFlow(PlayerSnapshot())
        override fun load(spec: PlaybackMediaSpec) { loads += spec }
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

    private val confirmedHls = PlaybackSniffResult.Confirmed(
        "http://127.0.0.1/confirmed", PlaybackSniffFormat.HLS, emptyMap())

    private val rejectedConfirmation = CoreCallResult.Failure(CoreError("INVALID_INPUT", "synthetic"))

    private fun result(params: JsonObject): PlaybackSniffResult = when (params.text("outcome")) {
        "success" -> PlaybackSniffResult.Confirmed(params.text("url"),
            PlaybackSniffFormat.entries.single { it.wireName == params.text("format") },
            params.child("headers").let { headers -> headers.keys.associateWith { headers.text(it) } })
        "failed" -> PlaybackSniffResult.Failure.NO_MEDIA
        "cancelled" -> PlaybackSniffResult.Cancelled
        else -> error("Unknown fixture outcome")
    }

    private fun bindings(request: PlaybackSniffRequest) = mapOf(
        "<R:u64>" to JsonPrimitive(request.requestId),
        "<L:string>" to request.loadToken,
        "<local-confirmed-extensionless-hls>" to JsonPrimitive(confirmedHls.url),
        "<local-confirmed-mp4>" to JsonPrimitive("http://127.0.0.1/confirmed.mp4"),
        "<media-headers-map>" to obj("Accept" to "application/vnd.apple.mpegurl"),
        "<returned-uri>" to JsonPrimitive("http://127.0.0.1/core-delivery"),
        "<nonempty>" to JsonPrimitive("synthetic-registration"),
        "<existing-redacted-error>" to obj("code" to "RATE_LIMITED", "message" to "synthetic detail"),
    )

    private fun substitute(value: JsonElement, bindings: Map<String, JsonElement>): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.mapValues { substitute(it.value, bindings) })
        is JsonPrimitive -> bindings[value.content] ?: value
        else -> value
    }

    private fun mediaReply(request: PlaybackSniffRequest, format: PlaybackSniffFormat, delivery: DeliveryMode) =
        CoreCallResult.Success(obj("outcome" to "media", "loadToken" to request.loadToken, "playRequest" to obj(
            "requestId" to request.requestId, "engineUri" to "http://127.0.0.1/engine",
            "formatHint" to format.wireName, "delivery" to if (delivery == DeliveryMode.DIRECT) "direct" else "loopbackProxy",
            "proxyTaskId" to if (delivery == DeliveryMode.DIRECT) "" else "fixture-registration",
            "headers" to obj("X-Upstream" to "synthetic"), "engineHeaders" to obj(),
        )))
}
