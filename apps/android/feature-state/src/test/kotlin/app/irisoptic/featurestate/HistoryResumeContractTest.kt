package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class HistoryResumeContractTest {
    private val key = obj("configId" to "pack", "siteKey" to "site", "itemId" to "show")
    private val catalog = obj("provider" to "tmdb", "kind" to "tv", "id" to "77")
    private val record = obj("mediaKey" to key, "title" to "title", "positionMs" to 9010,
        "fileId" to "f", "fileName" to "chosen", "seasonNumber" to 2, "episodeNumber" to 4,
        "catalogKey" to catalog, "siteName" to "site name", "packName" to "pack name")
    private fun episode(line: String) = obj("lineKey" to line, "lineName" to "line $line",
        "episodeKey" to "e$line", "episodeName" to "第四集", "episodeToken" to "fixture$line")
    private val media = obj("outcome" to "media", "state" to obj("requestId" to 9),
        "loadToken" to "test", "playRequest" to obj("uri" to "preview:test"))
    private var reply: CoreCallResult = CoreCallResult.Success(obj())
    private val selected = mutableListOf<JsonObject>()
    private fun TestScope.app(): IrisAppContainer {
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                val params = Json.parseToJsonElement(paramsJson).asObject()
                return when (method) {
                    "playback.resume_history" -> {
                        assertEquals(obj("mediaKey" to key), params)
                        reply
                    }
                    "playback.select" -> CoreCallResult.Success(media).also { selected += params.child("target") }
                    "playback.engine_event" -> CoreCallResult.Success(obj())
                    else -> error(method)
                }
            }
        }
        return IrisAppContainer(gateway, backgroundScope, simulatePreview = false)
    }

    @Test fun allFourTiersUseCoreTargetWithoutSelectingAgain() = runTest {
        val app = app()
        for (tier in listOf("exact", "line_episode_name", "line_name_episode_name", "cross_line_candidates")) {
            val target = episode(tier).with("mediaKey" to key, "startPositionMs" to 1234,
                "fileId" to "new", "fileName" to "new name", "nextEpisode" to episode("next"))
            reply = CoreCallResult.Success(obj("outcome" to "media", "matchTier" to tier,
                "matchedTarget" to target, "playback" to media))
            val started = app.library.resumeAndAwait(record) as LibraryResumeOutcome.Started
            target.forEach { (k, v) -> assertEquals(v, started.target[k]) }
            assertEquals(1234L, app.playback.state.value.resumedFromMs)
        }
        assertTrue(selected.isEmpty())
    }

    @Test fun ambiguousChoiceIsSingleUseAndKeepsHistoryMetadata() = runTest {
        val app = app()
        reply = CoreCallResult.Success(obj("outcome" to "episodeChoices",
            "candidates" to listOf(episode("a"), episode("b"))))
        val first = app.library.resumeAndAwait(record) as LibraryResumeOutcome.EpisodeChoices
        app.library.cancelResume()
        assertTrue(app.library.chooseEpisodeAndAwait(first, first.candidates[0]) is LibraryResumeOutcome.Failed)
        val choices = app.library.resumeAndAwait(record) as LibraryResumeOutcome.EpisodeChoices
        assertTrue(app.library.chooseEpisodeAndAwait(choices, choices.candidates[1]) is LibraryResumeOutcome.Started)
        assertTrue(app.library.chooseEpisodeAndAwait(choices, choices.candidates[0]) is LibraryResumeOutcome.Failed)
        val target = selected.single()
        episode("b").forEach { (k, v) -> assertEquals(v, target[k]) }
        (record - "positionMs").forEach { (k, v) -> assertEquals(v, target[k]) }
        assertEquals(9010L, target.number("startPositionMs"))
    }

    @Test fun parserHandoffUsesOriginalIdentity() = runTest {
        val app = app()
        reply = CoreCallResult.Success(obj("outcome" to "needsParser",
            "matchedTarget" to episode("a").with("mediaKey" to key),
            "playback" to obj("needsSniff" to true, "state" to obj("requestId" to 42),
                "sniffUrl" to "preview:fixture", "loadToken" to "test")))
        assertTrue(app.library.resumeAndAwait(record) is LibraryResumeOutcome.Started)
        val sniff = checkNotNull(app.playback.state.value.sniffRequest)
        assertEquals(42L, sniff.requestId)
        val headers = mapOf("Cookie" to "fixture", "Referer" to "preview:ref")
        val params = PlaybackSniffResult.Confirmed("preview:response", PlaybackSniffFormat.MP4, headers).params(sniff)
        headers.forEach { (key, value) -> assertEquals(value, params.child("headers").text(key)) }
        assertTrue(PlaybackSniffResult.Cancelled.params(sniff).child("headers").isEmpty())
        assertTrue(selected.isEmpty())
    }

    @Test fun authorizationAndFileSelectionRetainAttemptAndResumeOffset() = runTest {
        val file = obj("fileId" to "other", "name" to "replacement")
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String) = CoreCallResult.Success(when (method) {
                "playback.resume_history" -> obj("outcome" to "needsAuth",
                    "matchedTarget" to episode("b").with("mediaKey" to key),
                    "playback" to obj("authRequirement" to obj("panId" to "test")))
                "pan.open_auth" -> obj("requestId" to 9)
                "pan.start_auth" -> obj("state" to "authorized", "continuationResult" to "select_episode",
                    "files" to listOf(file))
                "playback.select" -> media.also { selected += Json.parseToJsonElement(paramsJson).asObject().child("target") }
                else -> obj()
            })
        }
        val app = IrisAppContainer(gateway, backgroundScope, simulatePreview = false)
        assertTrue(app.library.resumeAndAwait(record) is LibraryResumeOutcome.NeedsAuth)
        val owner = checkNotNull(app.playback.state.value.historyAttempt)
        app.sourceSearch.startAuth("fixture")
        testScheduler.runCurrent()
        app.sourceSearch.chooseFile(app.sourceSearch.state.value.files.single())
        testScheduler.runCurrent()
        assertEquals(owner, app.playback.state.value.historyAttempt)
        assertEquals("other", selected.single().text("fileId"))
        assertEquals("replacement", selected.single().text("fileName"))
        assertEquals(9010L, app.playback.state.value.resumedFromMs)
        app.playback.dismissHistoryPrompt()
        assertNull(app.playback.state.value.historyAttempt)
    }

    @Test fun recoverableFailuresRetainHistory() = runTest {
        val app = app()
        for (code in listOf("SITE_UNAVAILABLE", "SHARE_INVALID", "EPISODE_UNAVAILABLE", "DETAIL_UNAVAILABLE")) {
            reply = CoreCallResult.Failure(CoreError(code, "已失效"))
            val failure = app.library.resumeAndAwait(record) as LibraryResumeOutcome.Failed
            assertEquals(code, failure.code)
            assertTrue(failure.canSearchAgain)
            assertEquals("已失效", failure.message)
        }
        assertTrue(selected.isEmpty())
    }
}
