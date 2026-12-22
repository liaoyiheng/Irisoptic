package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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
class ProgressiveLoadingTest {
    @Test fun detailPublishesSeedAndMergesSectionsBeforeAndAfterCore() = runTest {
        val sections = setOf("episodes", "characters", "persons", "related")
        val core = CompletableDeferred<CoreCallResult>()
        val replies = sections.associateWith { CompletableDeferred<CoreCallResult>() }
        val started = mutableSetOf<String>()
        val catalog = CatalogPresenter(runtime { method, params ->
            when (method) {
                "catalog.bangumi_detail_core" -> if (params.bool("cacheOnly")) {
                    success("cached" to false, "complete" to false)
                } else {
                    started += "core"
                    core.await()
                }
                "catalog.bangumi_detail_section" -> {
                    val section = params.text("section")
                    started += section
                    replies.getValue(section).await()
                }
                else -> error("Unexpected request: $method")
            }
        })
        val seed = obj("title" to "Seed")
        val episode = obj("name" to "Episode 1")
        catalog.rememberDetailSeed(bangumiKey, seed)
        assertTrue(started.isEmpty())
        catalog.openDetail(bangumiKey)
        with(catalog.state.value) {
            assertEquals(bangumiKey, detailKey)
            assertEquals(seed, detailSeed)
            assertNull(detail)
            assertFalse(loadingDetail)
            assertEquals(sections, loadingDetailSections)
        }
        runCurrent()
        assertEquals(sections + "core", started)

        replies.getValue("episodes").complete(success("episodes" to listOf(episode), "overview" to "wrong"))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(listOf(episode), detail?.items("episodes"))
            assertFalse(checkNotNull(detail).containsKey("overview"))
            assertFalse(loadingDetail)
            assertEquals(sections - "episodes", loadingDetailSections)
        }
        core.complete(success("overview" to "Core", "episodes" to emptyList<JsonObject>()))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(listOf(episode), detail?.items("episodes"))
            assertEquals("Core", detail?.text("overview"))
            assertFalse(loadingDetail)
            assertEquals(sections - "episodes", loadingDetailSections)
        }
        val related = listOf(obj("title" to "Related"))
        replies.getValue("related").complete(success("relatedSubjects" to related, "related" to related))
        replies.getValue("characters").complete(success("characters" to emptyList<JsonObject>()))
        replies.getValue("persons").complete(CoreCallResult.Failure(CoreError("NETWORK_ERROR", "offline")))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(listOf(episode), detail?.items("episodes"))
            assertEquals(related, detail?.items("relatedSubjects"))
            assertEquals(related, detail?.items("related"))
            assertTrue(loadingDetailSections.isEmpty())
            assertNull(detailError)
        }
    }

    @Test fun completeDetailCacheSkipsFanOutAndSameKeySkipsAnotherRequest() = runTest {
        val requests = mutableListOf<Pair<String, JsonObject>>()
        val cached = success("cached" to true, "complete" to true, "overview" to "Cached")
        val catalog = CatalogPresenter(runtime { method, params ->
            requests += method to params
            cached
        })
        catalog.openDetail(bangumiKey)
        runCurrent()
        val seed = obj("title" to "Late seed")
        catalog.openDetail(bangumiKey, seed)
        runCurrent()
        val probe = "catalog.bangumi_detail_core" to obj("id" to "42", "kind" to "subject", "cacheOnly" to true)
        assertEquals(listOf(probe), requests)
        with(catalog.state.value) {
            assertEquals(cached.data, detail)
            assertEquals(seed, detailSeed)
            assertFalse(loadingDetail)
            assertTrue(loadingDetailSections.isEmpty())
        }
        catalog.retryDetail()
        assertEquals(seed, catalog.state.value.detailSeed)
        runCurrent()
        assertEquals(listOf(probe, probe), requests)
    }

    @Test fun unifiedSearchPublishesFirstProviderThenOrdersAndDeduplicatesResults() = runTest {
        val tmdb = CompletableDeferred<CoreCallResult>()
        val bangumi = CompletableDeferred<CoreCallResult>()
        val requests = linkedMapOf<String, JsonObject>()
        val catalog = CatalogPresenter(runtime { method, params ->
            requests[method] = params
            when (method) {
                "catalog.tmdb_search" -> tmdb.await()
                "catalog.bangumi_search" -> bangumi.await()
                else -> error("Unexpected request: $method")
            }
        })
        catalog.unifiedSearch("title", limit = 4)
        assertTrue(catalog.state.value.searchingUnified)
        runCurrent()
        assertEquals(mapOf(
            "catalog.tmdb_search" to obj("query" to "title", "scope" to "multi", "page" to 1),
            "catalog.bangumi_search" to obj("keyword" to "title", "offset" to 0, "limit" to 4),
        ), requests)
        val anime = obj("key" to bangumiKey, "title" to "Anime")
        val drama = obj("key" to obj("provider" to "tmdb", "kind" to "tv", "id" to "42"), "title" to "Drama")
        bangumi.complete(success("items" to listOf(anime, anime)))
        runCurrent()
        assertEquals(listOf(anime), catalog.state.value.unifiedHits)
        assertTrue(catalog.state.value.searchingUnified)
        tmdb.complete(success("items" to listOf(drama, drama)))
        runCurrent()
        assertEquals(listOf(drama, anime), catalog.state.value.unifiedHits)
        assertFalse(catalog.state.value.searchingUnified)
    }

    @Test fun liveHomePublishesInArrivalOrderAndAutoplaysOnlyOnce() = runTest {
        val platforms = listOf("bilibili", "huya", "douyu")
        val replies = platforms.associateWith { CompletableDeferred<CoreCallResult>() }
        val requested = mutableSetOf<String>()
        val entered = mutableListOf<JsonObject>()
        val runtime = runtime { method, params ->
            when (method) {
                "live.platforms" -> success("platforms" to platforms.map { obj("id" to it) })
                "live.recommended" -> {
                    val platform = params.text("platform")
                    requested += platform
                    replies.getValue(platform).await()
                }
                "live.enter_room" -> success().also { entered += params }
                else -> error("Unexpected request: $method")
            }
        }
        val playback = playback(runtime)
        val live = LivePresenter(runtime, playback)
        live.loadHome()
        runCurrent()
        assertEquals(platforms.toSet(), requested)
        assertEquals(platforms, live.state.value.platforms.map { it.text("id") })
        assertEquals(platforms.toSet(), live.state.value.loadingPlatforms)
        val first = room("douyu")
        replies.getValue("douyu").complete(success("rooms" to listOf(first, first)))
        runCurrent()
        assertEquals(listOf(first), live.state.value.rooms)
        assertEquals(setOf("bilibili", "huya"), live.state.value.loadingPlatforms)
        assertEquals("douyu", entered.single().text("platform"))
        assertFalse(live.state.value.connecting)
        assertNull(playback.state.value.scene)

        replies.getValue("huya").complete(success("rooms" to listOf(room("huya"))))
        runCurrent()
        assertEquals(listOf("huya", "douyu"), live.state.value.rooms.map { it.text("platform") })
        assertTrue(live.state.value.loadingRooms)
        replies.getValue("bilibili").complete(success("rooms" to listOf(room("bilibili"))))
        runCurrent()
        assertEquals(platforms, live.state.value.rooms.map { it.text("platform") })
        assertFalse(live.state.value.loadingRooms)
        assertTrue(live.state.value.loadingPlatforms.isEmpty())
        assertEquals(1, entered.size)
    }

    @Test fun platformRoomsSettleWhileCategoriesArePending() = runTest {
        val categories = CompletableDeferred<CoreCallResult>()
        var categoryStarted = false
        val huya = room("huya")
        val runtime = runtime { method, _ ->
            when (method) {
                "live.categories" -> {
                    categoryStarted = true
                    categories.await()
                }
                "live.recommended" -> success("rooms" to listOf(huya))
                else -> error("Unexpected request: $method")
            }
        }
        val live = LivePresenter(runtime, playback(runtime))
        live.browsePlatform("huya")
        assertEquals(setOf("huya"), live.state.value.loadingPlatforms)
        runCurrent()
        assertTrue(categoryStarted)
        assertEquals(listOf(huya), live.state.value.rooms)
        assertFalse(live.state.value.loadingRooms)
        assertTrue(live.state.value.categories.isEmpty())
        assertTrue(live.state.value.loadingPlatforms.isEmpty())
        val category = obj("id" to "news")
        categories.complete(success("categories" to listOf(category)))
        runCurrent()
        assertEquals(listOf(category), live.state.value.categories)
        assertEquals(listOf(huya), live.state.value.rooms)
    }

    @Test fun iptvLoadsSourcesAndLastChannelBeforeLoadingSnapshot() = runTest {
        val sources = CompletableDeferred<CoreCallResult>()
        val lastChannel = CompletableDeferred<CoreCallResult>()
        val requests = mutableSetOf<String>()
        val runtime = runtime { method, _ ->
            requests += method
            when (method) {
                "iptv.list_sources" -> sources.await()
                "iptv.get_last_channel" -> lastChannel.await()
                "iptv.get_snapshot" -> success()
                else -> error("Unexpected request: $method")
            }
        }
        val iptv = IptvPresenter(runtime, playback(runtime))
        iptv.load(restore = false)
        runCurrent()
        val initial = setOf("iptv.list_sources", "iptv.get_last_channel")
        assertEquals(initial, requests)
        sources.complete(success("sources" to listOf(obj("id" to "example"))))
        runCurrent()
        assertEquals(initial, requests)
        assertTrue(iptv.state.value.loading)
        lastChannel.complete(success())
        runCurrent()
        assertEquals(initial + "iptv.get_snapshot", requests)
        assertEquals("example", iptv.state.value.sourceId)
        assertFalse(iptv.state.value.loading)
    }

    @Test fun sourceDetailSeedSurvivesRetryAndClearsWhenPackIsUninstalled() = runTest {
        val retry = CompletableDeferred<CoreCallResult>()
        val failure = CoreError("NETWORK_ERROR", "offline")
        val errors = mutableListOf<CoreError>()
        var calls = 0
        val runtime = runtime(onError = { errors += it }) { method, _ ->
            when (method) {
                "source_pack.site_detail" -> if (++calls == 1) CoreCallResult.Failure(failure) else retry.await()
                "source_pack.uninstall" -> success()
                "source_pack.status" -> success("installed" to false)
                else -> error("Unexpected request: $method")
            }
        }
        val source = SourceSearchPresenter(runtime, playback(runtime))
        val key = MediaKey("pack", "site", "item")
        val seed = obj("title" to "Seed")
        source.openDetail(key, seed)
        assertEquals(seed, source.state.value.detailSeed)
        assertEquals(key, source.state.value.detailKey)
        assertTrue(source.state.value.loadingDetail)
        runCurrent()
        assertEquals(listOf(failure), errors)
        assertEquals(failure, source.state.value.detailError)
        source.retryDetail()
        assertEquals(seed, source.state.value.detailSeed)
        assertTrue(source.state.value.loadingDetail)
        assertNull(source.state.value.detailError)
        runCurrent()
        retry.complete(success("detail" to obj("title" to "Full")))
        runCurrent()
        assertEquals("Full", source.state.value.detail?.text("title"))
        assertEquals(seed, source.state.value.detailSeed)
        source.uninstallPack()
        runCurrent()
        assertNull(source.state.value.detail)
        assertNull(source.state.value.detailSeed)
    }

    private fun TestScope.runtime(
        onError: (CoreError) -> Unit = { error("Unexpected core error: $it") },
        respond: suspend (String, JsonObject) -> CoreCallResult,
    ): FeatureRuntime {
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(backgroundScope) {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                respond(method, Json.parseToJsonElement(paramsJson).jsonObject)
        }
        return FeatureRuntime(gateway, this, onError)
    }

    private fun playback(runtime: FeatureRuntime) = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)

    private fun room(platform: String) = obj("platform" to platform, "roomId" to "1", "isLive" to true)

    private fun success(vararg fields: Pair<String, Any?>) = CoreCallResult.Success(obj(*fields))

    private val bangumiKey = obj("provider" to "bangumi", "kind" to "subject", "id" to "42")
}
