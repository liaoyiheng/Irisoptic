package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PerfCatalogAndSearchTest {
    @Test fun artworkSkipsDuplicatesInFlightAndCachedIds() = runTest {
        val art = obj("status" to "matched")
        val requests = mutableListOf<JsonObject>()
        val reply = CompletableDeferred<CoreCallResult>()
        val catalog = CatalogPresenter(runtime { method, params ->
            assertEquals("catalog.bangumi_art_batch", method)
            requests += params
            reply.await()
        })

        catalog.loadBangumiArtBatch(listOf(101L, 202L))
        runCurrent()
        catalog.loadBangumiArtBatch(listOf(202L, 101L, 101L))
        runCurrent()
        reply.complete(CoreCallResult.Success(obj("items" to obj("101" to art, "202" to null))))
        runCurrent()
        assertEquals(mapOf(101L to art), catalog.state.value.bangumiArtMap)
        catalog.loadBangumiArtBatch(listOf(101L))
        runCurrent()
        assertEquals(listOf(obj("subjectIds" to listOf(101L, 202L), "includeEpisodeStills" to false)), requests)
    }

    @Test fun overlappingArtworkBatchesCompleteIndependentlyAndOnlyFetchMissingIds() = runTest {
        val requests = mutableListOf<JsonObject>()
        val first = CompletableDeferred<CoreCallResult>()
        val a = obj("subjectId" to 101L)
        val b = obj("subjectId" to 202L)
        val c = obj("subjectId" to 303L)
        val catalog = CatalogPresenter(runtime { method, params ->
            assertEquals("catalog.bangumi_art_batch", method)
            requests += params
            if (requests.size == 1) first.await() else CoreCallResult.Success(obj("items" to obj("303" to c)))
        })
        catalog.loadBangumiArtBatch(listOf(101L, 202L, 101L))
        runCurrent()
        catalog.loadBangumiArtBatch(listOf(202L, 303L))
        runCurrent()
        assertEquals(mapOf(303L to c), catalog.state.value.bangumiArtMap)
        first.complete(CoreCallResult.Success(obj("items" to obj("101" to a, "202" to b))))
        runCurrent()
        assertEquals(mapOf(101L to a, 202L to b, 303L to c), catalog.state.value.bangumiArtMap)
        assertEquals(listOf(
            obj("subjectIds" to listOf(101L, 202L), "includeEpisodeStills" to false),
            obj("subjectIds" to listOf(303L), "includeEpisodeStills" to false),
        ), requests)
    }

    @Test fun bangumiSeedIsReadyBeforeCoreStarts() = runTest {
        val seed = obj("title" to "Seed")
        val key = obj("provider" to "bangumi", "kind" to "subject", "id" to "101")
        var calls = 0
        val catalog = CatalogPresenter(runtime { method, _ ->
            assertEquals("catalog.bangumi_detail_core", method)
            calls++
            CoreCallResult.Success(obj("cached" to true, "complete" to true, "title" to "Core"))
        })
        catalog.openDetail(key, seed)
        catalog.openDetail(key)
        with(catalog.state.value) {
            assertFalse(loadingDetail)
            assertTrue(detailLoadingCore)
            assertEquals(seed, detailSeed)
        }
        runCurrent()
        assertEquals(1, calls)
        assertEquals("Core", catalog.state.value.detail?.text("title"))
    }

    @Test fun cachedSeedAndLateSeedBothReleaseTheLoadingIndicator() = runTest {
        val catalog = CatalogPresenter(runtime { method, _ ->
            assertEquals("catalog.bangumi_detail_core", method)
            CoreCallResult.Success(obj("cached" to true, "complete" to true))
        })
        val seed = obj("title" to "Cached")
        val key = obj("provider" to "bangumi", "kind" to "subject", "id" to "101")
        catalog.rememberDetailSeed(key, seed)
        catalog.openDetail(key)
        assertFalse(catalog.state.value.loadingDetail)
        val other = obj("provider" to "bangumi", "kind" to "subject", "id" to "202")
        catalog.openDetail(other)
        assertTrue(catalog.state.value.loadingDetail)
        catalog.openDetail(other, obj("title" to "Late"))
        assertFalse(catalog.state.value.loadingDetail)
        assertTrue(catalog.state.value.detailLoadingCore)
        runCurrent()
        assertFalse(catalog.state.value.detailLoadingCore)
    }

    @Test fun identicalRequestsReuseActiveJobsAndNewPageSupersedesOldPage() = runTest {
        val first = CompletableDeferred<CoreCallResult>()
        val pages = mutableListOf<Long>()
        var statuses = 0
        val runtime = runtime { method, params ->
            when (method) {
                "catalog.tmdb_movie_shelves" -> {
                    pages += params.number("page")
                    if (params.number("page") == 1L) first.await()
                    else CoreCallResult.Success(JsonArray(listOf(obj("id" to "new"))))
                }
                "source_pack.status" -> {
                    statuses++
                    first.await()
                }
                else -> error(method)
            }
        }
        val catalog = CatalogPresenter(runtime)
        val source = source(runtime)
        val pack = source.loadPack()
        repeat(3) {
            catalog.loadMovieShelves()
            assertSame(pack, source.loadPack())
            runCurrent()
        }
        assertEquals(listOf(1L), pages)
        assertEquals(1, statuses)
        catalog.loadMovieShelves(2)
        runCurrent()
        first.complete(CoreCallResult.Success(obj("installed" to true)))
        runCurrent()
        assertEquals(listOf(1L, 2L), pages)
        assertEquals("new", catalog.state.value.movieShelves.single().text("id"))
        assertTrue(pack.isCompleted)
    }

    @Test fun burstPublishesNineFullBatchesAndOneTerminalTail() = runTest {
        val stream = Stream(this)
        val source = stream.presenter
        val sizes = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            source.state.collect { sizes += it.siteResults.size }
        }
        source.search("Title")
        runCurrent()
        val sites = (1..156).map { obj("siteKey" to "s$it", "hits" to listOf(obj("title" to "Title $it"))) }
        sites.forEach { stream.emit(it) }
        runCurrent()
        assertEquals(sites.take(144), source.state.value.siteResults)
        stream.finish()
        runCurrent()
        assertFalse(source.state.value.searching)
        assertEquals(sites, source.state.value.siteResults)
        assertEquals((1..9).map { it * 16 } + 156, sizes.filter { it > 0 })
        assertTrue("Emissions: $sizes", sizes.size <= 15)
    }

    @Test fun timeoutStartsAtFirstSiteAndRetryAndCancelFlushImmediately() = runTest {
        val stream = Stream(this)
        val source = stream.presenter
        source.search("Title")
        runCurrent()
        stream.emit(obj("siteKey" to "foreign"), id = 99L)
        stream.emit(obj("siteKey" to "a"))
        advanceTimeBy(119)
        stream.emit(obj("siteKey" to "b"))
        runCurrent()
        assertTrue(source.state.value.siteResults.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, source.state.value.siteResults.size)
        stream.emit(obj("siteKey" to "c"))
        source.retrySite("a")
        runCurrent()
        assertEquals(3, source.state.value.siteResults.size)
        assertEquals("retry", source.state.value.siteResults.first().text("status"))
        stream.emit(obj("siteKey" to "d"))
        source.cancelSearch()
        stream.emit(obj("siteKey" to "late"))
        runCurrent()
        assertFalse(source.state.value.searching)
        assertEquals(listOf("a", "b", "c", "d"), source.state.value.siteResults.map { it.text("siteKey") })
    }

    @Test fun replacingSearchDiscardsOldTimerAndLateCallbacksEvenWhenIdIsReused() = runTest {
        val stream = Stream(this)
        val source = stream.presenter
        source.search("first")
        runCurrent()
        stream.emit(obj("siteKey" to "old"))
        runCurrent()
        val oldCallback = stream.callback()
        source.search("second")
        runCurrent()
        oldCallback(obj("kind" to "search_finished", "requestId" to 71L).toString())
        advanceTimeBy(121)
        assertTrue(source.state.value.searching)
        assertTrue(source.state.value.siteResults.isEmpty())
        val fresh = obj("siteKey" to "new")
        stream.emit(fresh)
        stream.finish()
        runCurrent()
        assertEquals(listOf(fresh), source.state.value.siteResults)
        assertFalse(source.state.value.searching)
    }

    @Test fun failedRetryPublishesPendingSitesAndRepeatedCancelStopsTheRequestOnce() = runTest {
        val stream = Stream(this, failRetry = true)
        val source = stream.presenter
        source.search("Title")
        runCurrent()
        val first = obj("siteKey" to "a")
        stream.emit(first)
        runCurrent()
        assertTrue(source.state.value.siteResults.isEmpty())
        source.retrySite("a")
        runCurrent()
        assertEquals(listOf(first), source.state.value.siteResults)
        assertEquals(listOf("RETRY_FAILED"), stream.errors)
        source.cancelSearch()
        source.cancelSearch()
        runCurrent()
        assertEquals(listOf(71L), stream.cancelled)
        assertFalse(source.state.value.searching)
    }

    private inner class Stream(scope: TestScope, failRetry: Boolean = false) {
        private lateinit var send: (String) -> Unit
        val cancelled = mutableListOf<Long>()
        val errors = mutableListOf<String>()
        private val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(scope.backgroundScope) {
            override fun cancelRequest(requestId: Long) { cancelled += requestId }

            override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
                send = onEvent
                return 71L
            }

            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
                if (failRetry && method == "source_pack.retry_site_search") {
                    return CoreCallResult.Failure(CoreError("RETRY_FAILED", "offline"))
                }
                return CoreCallResult.Success(when (method) {
                    "source_pack.status" -> obj("installed" to true)
                    "library.add_search_history" -> obj()
                    "source_pack.retry_site_search" -> obj("event" to obj("siteKey" to "a", "status" to "retry"))
                    else -> error(method)
                })
            }
        }
        val presenter = source(FeatureRuntime(gateway, scope.backgroundScope, onError = { errors += it.code }))

        fun callback() = send

        fun emit(site: JsonObject, id: Long = 71L) {
            send(obj("kind" to "search_site_finished", "requestId" to id, "event" to site).toString())
        }

        fun finish() = send(obj("kind" to "search_finished", "requestId" to 71L).toString())
    }

    private fun TestScope.runtime(reply: suspend (String, JsonObject) -> CoreCallResult): FeatureRuntime {
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String) =
                reply(method, Json.parseToJsonElement(paramsJson).jsonObject)
        }
        return FeatureRuntime(gateway, backgroundScope, onError = { error(it.message) })
    }

    private fun source(runtime: FeatureRuntime) =
        SourceSearchPresenter(runtime, PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null))
}
