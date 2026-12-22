package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogSourceIsolationTest {
    @Test fun personsAndCharactersShareNeitherTheSubjectSlotNorEachOthersKeys() = runTest {
        val subject = obj("provider" to "bangumi", "kind" to "subject", "id" to "7")
        val show = obj("provider" to "tmdb", "kind" to "tv", "id" to "7")
        val kinds = mutableListOf<String>()
        var probes = 0
        val catalog = CatalogPresenter(runtime { method, params ->
            when (method) {
                "catalog.bangumi_detail_core" -> {
                    probes++
                    success("cached" to true, "complete" to true, "title" to "Subject", "tmdbArtChecked" to true, "tmdbArt" to null)
                }
                "catalog.bangumi_detail" -> {
                    kinds += params.text("kind")
                    success("name" to params.text("kind"))
                }
                "catalog.tmdb_person" -> success("name" to "Actor")
                "catalog.tmdb_episode" -> success("episode" to params.number("episodeNumber"))
                "catalog.tmdb_detail_core", "catalog.tmdb_detail" -> success("title" to "TV")
                else -> error("Unexpected request: $method")
            }
        })
        catalog.openDetail(subject)
        runCurrent()
        val before = catalog.state.value
        assertEquals("Subject", before.detailCache["bangumi:subject:7"]?.text("title"))
        catalog.openPerson("bangumi", "character", "7")
        assertEquals(before.detail, catalog.state.value.detail)
        runCurrent()
        assertEquals("character", catalog.state.value.tmdbPerson?.text("name"))
        catalog.openPerson("bangumi", "person", "7")
        catalog.openTmdbEpisode(7, 1, 1)
        runCurrent()
        catalog.openTmdbPerson(7)
        catalog.openTmdbEpisode(7, 1, 2)
        runCurrent()
        assertEquals(listOf("character", "person"), kinds)
        with(catalog.state.value) {
            assertEquals(before.detailKey, detailKey)
            assertEquals(before.detail, detail)
            assertEquals(before.detailCache, detailCache)
            assertEquals("character", personFor("Bangumi", "CHARACTER", "7")?.text("name"))
            assertEquals("person", personFor("bangumi", "person", "7")?.text("name"))
            assertEquals("Actor", catalog.personFor("tmdb", "person", "7")?.text("name"))
            assertEquals(1L, episodeFor(7, 1, 1)?.number("episode"))
            assertEquals(2L, catalog.episodeFor(7, 1, 2)?.number("episode"))
            assertNull(episodeFor(7, 2, 2))
        }
        catalog.openDetail(show)
        runCurrent()
        assertEquals("TV", catalog.detailFor("TMDB", "TV", "7")?.text("title"))
        assertEquals(before.detail, catalog.state.value.detailFor("bangumi", "subject", "7"))
        catalog.openDetail(subject)
        assertEquals(before.detail, catalog.state.value.detail)
        runCurrent()
        assertEquals(1, probes)
    }

    @Test fun failedFullDetailKeepsCoreWithoutGlobalError() = runTest {
        val full = CompletableDeferred<CoreCallResult>()
        val catalog = CatalogPresenter(runtime { method, _ ->
            when (method) {
                "catalog.tmdb_detail_core" -> success("title" to "Core")
                "catalog.tmdb_detail" -> full.await()
                else -> error("Unexpected request: $method")
            }
        })
        catalog.openDetail(obj("provider" to "tmdb", "kind" to "movie", "id" to "8"))
        runCurrent()
        assertEquals("Core", catalog.detailFor("tmdb", "movie", "8")?.text("title"))
        full.complete(CoreCallResult.Failure(CoreError("NETWORK_ERROR", "offline")))
        runCurrent()
        with(catalog.state.value) {
            assertNull(detailError)
            assertEquals("Core", detail?.text("title"))
            assertEquals(detail, detailCache["tmdb:movie:8"])
            assertTrue(detailLoadingSections.isEmpty())
        }
    }

    @Test fun discoverShelfAndAnimeAppendUniqueItemsAndRefreshFromPageOne() = runTest {
        val first = obj("id" to 1)
        val key = obj("provider" to "tmdb", "kind" to "movie", "id" to "2")
        val second = obj("key" to key, "title" to "Original")
        val third = obj("id" to 3)
        val pageOne = listOf(first, second)
        val pageTwo = listOf(obj("key" to key, "title" to "Duplicate"), third, obj("id" to 3, "title" to "Duplicate"))
        val catalog = CatalogPresenter(runtime { method, params ->
            val page = params.number("page")
            val items = if (page == 2L || params.number("offset") > 0L) pageTwo else pageOne
            when (method) {
                "catalog.tmdb_shelf" -> success("id" to "movie.popular", "items" to items, "totalPages" to page + 1)
                "catalog.tmdb_discover", "catalog.bangumi_filter" -> success("page" to page, "items" to items)
                else -> error("Unexpected request: $method")
            }
        })
        fun request(page: Int) {
            catalog.discover("movie", page = page)
            catalog.loadTmdbShelf("movie.popular", page)
            catalog.filterBangumi(page = page)
        }
        request(1)
        runCurrent()
        request(2)
        runCurrent()
        with(catalog.state.value) {
            assertEquals(pageOne + third, discover)
            assertEquals(pageOne + third, anime)
            assertEquals(pageOne + third, movieShelves.single().items("items"))
            assertEquals(3L, movieShelves.single().number("totalPages"))
        }
        request(1)
        runCurrent()
        assertEquals(pageOne, catalog.state.value.discover)
        assertEquals(pageOne, catalog.state.value.anime)
        assertEquals(pageOne, catalog.state.value.movieShelves.single().items("items"))
        catalog.filterBangumi(offset = 20)
        runCurrent()
        assertEquals(pageOne + third, catalog.state.value.anime)
    }

    @Test fun filterReplacesBrowseWithoutCancellingPendingCalendar() = runTest {
        val pending = CompletableDeferred<CoreCallResult>()
        val browse = CompletableDeferred<CoreCallResult>()
        val filtered = listOf(obj("id" to 4))
        val catalog = CatalogPresenter(runtime { method, _ ->
            when (method) {
                "catalog.bangumi_calendar" -> pending.await()
                "catalog.bangumi_browse" -> browse.await()
                "catalog.bangumi_filter" -> success("items" to filtered)
                else -> error("Unexpected request: $method")
            }
        })
        catalog.loadAnime()
        runCurrent()
        catalog.filterBangumi()
        runCurrent()
        assertTrue(catalog.state.value.loadingCalendar)
        assertTrue(catalog.state.value.loadingAnime)
        assertFalse(catalog.state.value.loadingAnimeBrowse)
        pending.complete(success("days" to listOf(obj("weekday" to 5)), "todayWeekday" to 5))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(5, weekday)
            assertEquals(filtered, anime)
            assertFalse(loadingCalendar)
            assertFalse(loadingAnime)
        }
    }

    @Test fun resumePublishesCurrentDetailAndRetainsOtherCachedSourcesWithReadBasedEviction() = runTest {
        val source = source(runtime { method, _ ->
            when (method) {
                "source_pack.site_detail" -> success("detail" to obj("title" to "Original"))
                "source_pack.uninstall" -> success()
                else -> error("Unexpected request: $method")
            }
        })
        source.openDetail(MediaKey("pack", "a", "1"))
        runCurrent()
        val resumed = obj("mediaKey" to MediaKey("pack", "b", "1").toJson(), "title" to "Resume")
        source.cacheDetail("pack:b:1", resumed)
        assertEquals(resumed, source.state.value.detail)
        assertEquals(resumed, source.sourceDetailFor("pack:b:1"))
        repeat(22) { source.cacheDetail("other-$it", obj("title" to it)) }
        assertEquals("Original", source.state.value.sourceDetailFor("pack:a:1")?.text("title"))
        source.cacheDetail("last", obj("title" to "Last"))
        assertNull(source.sourceDetailFor("pack:b:1"))
        assertEquals(24, source.state.value.detailCache.size)
        source.openDetail(MediaKey("pack", "a", "1"))
        assertEquals("Original", source.state.value.detail?.text("title"))
        source.uninstallPack()
        runCurrent()
        assertTrue(source.state.value.detailCache.isEmpty())
    }

    @Test fun retryDuringSearchPreservesStreamOrderAndTiersWhileHistoryIsPending() = runTest {
        val history = CompletableDeferred<CoreCallResult>()
        val calls = mutableListOf<JsonObject>()
        val hit = obj("title" to "Title", "titleTier" to "exact")
        val first = obj("siteKey" to "a", "hits" to emptyList<JsonObject>())
        val second = obj("siteKey" to "b", "siteGroup" to "video", "bestTier" to "exact", "hits" to listOf(hit))
        val retried = obj("siteKey" to "a", "hits" to listOf(hit))
        lateinit var emit: (String) -> Unit
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = when (method) {
                "source_pack.status" -> success("installed" to true)
                "library.add_search_history" -> history.await()
                "source_pack.retry_site_search" -> {
                    calls += Json.parseToJsonElement(paramsJson).jsonObject
                    success("event" to retried)
                }
                else -> error("Unexpected request: $method")
            }

            override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
                emit = onEvent
                return 71L
            }
        }
        val source = source(FeatureRuntime(gateway, backgroundScope, onError = { error(it.message) }))
        source.search("Title")
        runCurrent()
        assertEquals(71L, source.state.value.requestId)
        for (site in listOf(first, second)) {
            emit(obj("kind" to "search_site_finished", "requestId" to 71, "event" to site).toString())
        }
        runCurrent()
        advanceTimeBy(119)
        runCurrent()
        assertTrue(source.state.value.siteResults.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(first, second), source.state.value.siteResults)
        assertTrue(source.state.value.searching)
        source.retrySite("a")
        runCurrent()
        assertEquals(listOf(obj("requestId" to 71, "siteKey" to "a")), calls)
        assertEquals(listOf(retried, second), source.state.value.siteResults)
        history.complete(CoreCallResult.Failure(CoreError("WRITE_FAILED", "busy")))
        emit(obj("kind" to "search_finished", "requestId" to 71).toString())
        runCurrent()
        assertFalse(source.state.value.searching)
    }

    @Test fun pollFailureStopsWaitingAndExposesErrorMessage() = runTest {
        val errors = mutableListOf<CoreError>()
        val failure = CoreError("NETWORK_ERROR", "offline")
        val source = source(runtime(onError = { errors += it }) { method, _ ->
            when (method) {
                "pan.open_auth" -> success("requestId" to "1")
                "pan.start_auth" -> success("authAttemptId" to "2", "state" to "awaitingUser",
                    "challenge" to obj("type" to "qr"), "retryAfterMs" to 1000)
                "pan.advance_auth" -> CoreCallResult.Failure(failure)
                else -> error("Unexpected request: $method")
            }
        })
        source.openSettingsAuth("test")
        runCurrent()
        source.startAuth("qr")
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals("failed", source.state.value.auth?.text("state"))
        assertEquals("offline", source.state.value.auth?.text("message"))
        assertEquals(listOf(failure), errors)
    }

    private fun source(runtime: FeatureRuntime): SourceSearchPresenter {
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)
        return SourceSearchPresenter(runtime, playback)
    }

    private fun TestScope.runtime(
        onError: (CoreError) -> Unit = { error("Unexpected error: $it") },
        respond: suspend (String, JsonObject) -> CoreCallResult,
    ): FeatureRuntime {
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                respond(method, Json.parseToJsonElement(paramsJson).jsonObject)
        }
        return FeatureRuntime(gateway, backgroundScope, onError)
    }

    private fun success(vararg fields: Pair<String, Any?>) = CoreCallResult.Success(obj(*fields))
}
