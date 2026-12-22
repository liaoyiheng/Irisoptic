package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogLiveGenerationTest {
    @Test fun discoverSupersedesStaleRequestWhileDramaSharesInFlightRequest() = runTest {
        val latestDiscover = listOf(obj("id" to "latest-discover"))
        val latestDrama = listOf(obj("id" to "latest-drama"))
        val staleItems = obj("items" to listOf(obj("id" to "stale")))
        var dramaRequests = 0
        val runtime = runtime { method, params ->
            when (method) {
                "catalog.get_tmdb_config" -> CoreCallResult.Success(obj("configured" to true))
                "catalog.tmdb_home" -> {
                    dramaRequests++
                    responseAfter(100, obj("items" to latestDrama))
                }
                "catalog.tmdb_discover" -> if (params.text("kind") == "movie") {
                    responseAfter(100, staleItems)
                } else responseAfter(200, obj("items" to latestDiscover))
                else -> error("Unexpected request: $method")
            }
        }
        val catalog = CatalogPresenter(runtime)
        catalog.discover("movie")
        catalog.loadDrama()
        runCurrent()
        catalog.discover("tv")
        catalog.loadDrama()
        runCurrent()

        assertEquals(1, dramaRequests)
        assertTrue(catalog.state.value.loadingDrama)
        advanceTimeBy(100)
        runCurrent()
        with(catalog.state.value) {
            assertTrue(loadingDiscover)
            assertFalse(loadingDrama)
            assertTrue(discover.isEmpty())
            assertEquals(latestDrama, drama)
        }

        advanceTimeBy(100)
        runCurrent()
        with(catalog.state.value) {
            assertFalse(loadingDiscover)
            assertFalse(loadingDrama)
            assertEquals(latestDiscover, discover)
            assertEquals(latestDrama, drama)
        }
        assertEquals(1, dramaRequests)
    }

    @Test fun supersedingLiveBrowseKeepsLoadingRoomsTrueUntilLatestCompletes() = runTest {
        var huyaRequests = 0
        val runtime = runtime { method, params ->
            when (method) {
                "live.platforms", "live.categories" -> CoreCallResult.Success(obj())
                "live.recommended" -> if (params.text("platform") == "huya" && ++huyaRequests == 2) {
                    responseAfter(200, obj("rooms" to listOf(obj("platform" to "huya", "roomId" to "latest"))))
                } else {
                    responseAfter(100, obj("rooms" to listOf(obj("platform" to params.text("platform"), "roomId" to "stale"))))
                }
                else -> error("Unexpected request: $method")
            }
        }
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)
        val live = LivePresenter(runtime, playback)
        live.loadHome(autoplay = false)
        runCurrent()
        live.browsePlatform("huya")
        runCurrent()

        advanceTimeBy(100)
        runCurrent()
        with(live.state.value) {
            assertTrue(loadingRooms)
            assertEquals("huya", platform)
            assertTrue(rooms.isEmpty())
        }

        advanceTimeBy(100)
        runCurrent()
        with(live.state.value) {
            assertFalse(loadingRooms)
            assertEquals("huya", platform)
            assertEquals(listOf("latest"), rooms.map { it.text("roomId") })
        }
    }

    @Test fun rapidSuggestTitlesDebouncesToLatestPrefix() = runTest {
        val prefixes = mutableListOf<String>()
        val suggestions = listOf(obj("title" to "城南旧事"))
        val runtime = runtime { method, params ->
            assertEquals("catalog.suggest_titles", method)
            prefixes.add(params.text("prefix"))
            CoreCallResult.Success(obj("suggestions" to suggestions))
        }
        val catalog = CatalogPresenter(runtime)
        catalog.suggestTitles(SearchMode.TMDB, "c")
        advanceTimeBy(50)
        catalog.suggestTitles(SearchMode.TMDB, "cn")
        advanceTimeBy(50)
        catalog.suggestTitles(SearchMode.TMDB, "cnjs")

        advanceTimeBy(149)
        runCurrent()
        assertTrue(prefixes.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("cnjs"), prefixes)
        assertEquals(suggestions, catalog.state.value.suggestions)
    }

    private fun TestScope.runtime(respond: suspend (String, JsonObject) -> CoreCallResult): FeatureRuntime {
        val preview = PreviewIrisCoreGateway(backgroundScope)
        val gateway = object : IrisCoreGateway by preview {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                respond(method, Json.parseToJsonElement(paramsJson).jsonObject)
        }
        return FeatureRuntime(gateway, this, onError = { error("Unexpected core error: $it") })
    }

    private suspend fun responseAfter(millis: Long, response: JsonObject): CoreCallResult = withContext(NonCancellable) {
        delay(millis)
        CoreCallResult.Success(response)
    }
}
