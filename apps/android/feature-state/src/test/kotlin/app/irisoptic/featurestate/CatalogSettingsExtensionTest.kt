package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.corebridge.with
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogSettingsExtensionTest {
    @Test fun tmdbShelvesLoadIndependentlyAndReplaceOneShelf() = runTest {
        val movie = obj("id" to "movie.popular", "kind" to "movie", "title" to "Popular movies")
        val top = obj("id" to "movie.top_rated", "kind" to "movie", "title" to "Top movies")
        val tv = obj("id" to "tv.popular", "kind" to "tv", "title" to "Popular TV")
        val nextTv = tv.with("items" to listOf(obj("title" to "Next show")), "totalPages" to 2)
        val gateway = gateway { method, _ ->
            when (method) {
                "catalog.tmdb_movie_shelves" -> JsonArray(listOf(movie, top))
                "catalog.tmdb_tv_shelves" -> JsonArray(listOf(tv))
                "catalog.tmdb_shelf" -> nextTv
                else -> null
            }
        }
        val catalog = app(gateway).catalog

        catalog.loadMovieShelves(2)
        catalog.loadTvShelves()
        runCurrent()
        assertEquals(obj("page" to 2), gateway.params("catalog.tmdb_movie_shelves"))
        assertEquals(obj("page" to 1), gateway.params("catalog.tmdb_tv_shelves"))
        assertEquals(listOf(movie, top), catalog.state.value.movieShelves)
        assertEquals(listOf(tv), catalog.state.value.tvShelves)

        catalog.loadTmdbShelf("tv_popular", page = 2)
        runCurrent()
        assertEquals(obj("kind" to "tv_popular", "page" to 2), gateway.params("catalog.tmdb_shelf"))
        assertEquals(listOf(movie, top), catalog.state.value.movieShelves)
        assertEquals(listOf(nextTv), catalog.state.value.tvShelves)
        assertTrue(catalog.state.value.drama.isEmpty())
    }

    @Test fun catalogEntitiesAndNullableArtHaveSeparateState() = runTest {
        val person = obj("id" to 11, "name" to "Person")
        val collection = obj("id" to 22, "parts" to emptyList<JsonObject>())
        val episode = obj("id" to 33, "seasonNumber" to 2, "episodeNumber" to 3)
        val art = obj("subjectId" to 44, "status" to "matched", "episodeStills" to obj("1" to "still"))
        val gateway = gateway { method, params ->
            when (method) {
                "catalog.tmdb_person" -> person
                "catalog.tmdb_collection" -> collection
                "catalog.tmdb_episode" -> episode
                "catalog.bangumi_art" -> if (params.number("subjectId") == 44L) art else JsonNull
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        catalog.openTmdbPerson(11)
        catalog.openTmdbCollection(22)
        catalog.openTmdbEpisode(99, 2, 3)
        catalog.loadBangumiArt(44, includeEpisodeStills = true)
        runCurrent()

        assertEquals(obj("id" to 11), gateway.params("catalog.tmdb_person"))
        assertEquals(obj("id" to 22), gateway.params("catalog.tmdb_collection"))
        assertEquals(obj("id" to 99, "seasonNumber" to 2, "episodeNumber" to 3), gateway.params("catalog.tmdb_episode"))
        assertEquals(obj("subjectId" to 44, "includeEpisodeStills" to true), gateway.params("catalog.bangumi_art"))
        with(catalog.state.value) {
            assertEquals(person, tmdbPerson)
            assertEquals(collection, tmdbCollection)
            assertEquals(episode, tmdbEpisode)
            assertEquals(art, bangumiArt)
        }

        catalog.loadBangumiArt(55)
        runCurrent()
        assertEquals(obj("subjectId" to 55, "includeEpisodeStills" to false), gateway.params("catalog.bangumi_art"))
        assertNull(catalog.state.value.bangumiArt)
    }

    @Test fun discoverAndBangumiFilterForwardExtendedFieldsIndependently() = runTest {
        val tv = listOf(obj("title" to "TV"))
        val anime = listOf(obj("title" to "Anime"))
        val gateway = gateway { method, _ ->
            when (method) {
                "catalog.tmdb_discover" -> obj("items" to tv, "page" to 2, "totalPages" to 3)
                "catalog.bangumi_filter" -> obj("items" to anime, "offset" to 5, "limit" to 10, "total" to 40)
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        val extra = obj("with_status" to "0|1", "with_type" to 4, "vote_average.gte" to 7.5, "include_null_first_air_dates" to false)
        val filter = obj("region" to "JP", "language" to "ja-JP", "year" to 2026, "withGenres" to "16",
            "withoutGenres" to "99", "sortBy" to "popularity.desc", "extra" to extra)
        catalog.discoverTmdb("tv", 2, "JP", "ja-JP", 2026, "16", "99", "popularity.desc", extra)
        catalog.filterBangumi("anime", "rank", listOf("科幻"), listOf("TV"), listOf(">=2026-01-01"),
            listOf(">=7"), listOf(">=100"), listOf("<=200"), 2026, 3, null, 2, 10, 5)
        runCurrent()

        assertEquals(obj("kind" to "tv", "page" to 2, "filter" to filter), gateway.params("catalog.tmdb_discover"))
        assertEquals(obj("keyword" to "anime", "sort" to "rank", "tags" to listOf("科幻"), "metaTags" to listOf("TV"),
            "airDate" to listOf(">=2026-01-01"), "rating" to listOf(">=7"), "ratingCount" to listOf(">=100"),
            "rank" to listOf("<=200"), "year" to 2026, "month" to 3, "quarter" to null, "page" to 2,
            "limit" to 10, "offset" to 5), gateway.params("catalog.bangumi_filter"))
        with(catalog.state.value) {
            assertEquals(filter, discoverFilters["tv"])
            assertEquals(2, discoverPage)
            assertEquals(3, discoverTotalPages)
            assertEquals(tv, discover)
            assertEquals(anime, this.anime)
        }
    }

    @Test fun tmdbDetailPublishesCoreWhileFullDetailIsPending() = runTest {
        val key = obj("provider" to "tmdb", "kind" to "movie", "id" to "42")
        val seed = obj("title" to "Seed")
        val core = CompletableDeferred<JsonObject>()
        val full = CompletableDeferred<JsonObject>()
        val gateway = gateway { method, _ ->
            when (method) {
                "catalog.tmdb_detail_core" -> core.await()
                "catalog.tmdb_detail" -> full.await()
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        catalog.openDetail(key, seed)
        with(catalog.state.value) {
            assertEquals(seed, detailSeed)
            assertFalse(loadingDetail)
            assertTrue(detailLoadingCore)
            assertEquals(setOf("details"), detailLoadingSections)
        }
        runCurrent()
        assertEquals(obj("key" to key), gateway.params("catalog.tmdb_detail_core"))
        assertEquals(obj("id" to "42", "kind" to "movie"), gateway.params("catalog.tmdb_detail"))

        val first = obj("overview" to "First screen")
        core.complete(first)
        runCurrent()
        with(catalog.state.value) {
            assertEquals(first, detail)
            assertFalse(loadingDetail)
            assertFalse(detailLoadingCore)
            assertEquals(setOf("details"), detailLoadingSections)
        }

        val sections = obj("reviews" to listOf(obj("id" to 1)), "images" to obj("backdrop" to "backdrop.jpg"))
        full.complete(sections)
        runCurrent()
        with(catalog.state.value) {
            assertEquals(JsonObject(first + sections), detail)
            assertTrue(detailLoadingSections.isEmpty())
        }
    }

    @Test fun bangumiArtBackfillsWithoutBlockingDetailCore() = runTest {
        val key = obj("provider" to "bangumi", "kind" to "subject", "id" to "42")
        val art = obj("subjectId" to 42, "status" to "matched")
        val episodes = listOf(obj("name" to "Episode 1"))
        val core = CompletableDeferred<JsonObject>()
        val artResponse = CompletableDeferred<JsonObject>()
        val gateway = gateway { method, params ->
            when (method) {
                "catalog.bangumi_detail_core" -> if (params.bool("cacheOnly")) obj("cached" to false) else core.await()
                "catalog.bangumi_detail_section" -> when (params.text("section")) {
                    "episodes" -> obj("episodes" to episodes)
                    "tmdbArt" -> artResponse.await()
                    else -> obj()
                }
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        catalog.openDetail(key)
        runCurrent()
        assertTrue(catalog.state.value.detailLoadingCore)
        assertFalse("tmdbArt" in catalog.state.value.detailLoadingSections)

        core.complete(obj("overview" to "Anime", "tmdbArt" to JsonNull))
        runCurrent()
        assertEquals(obj("id" to "42", "kind" to "subject", "section" to "tmdbArt"),
            gateway.params("catalog.bangumi_detail_section"))
        with(catalog.state.value) {
            assertEquals("Anime", detail?.text("overview"))
            assertFalse(loadingDetail)
            assertFalse(detailLoadingCore)
            assertEquals(setOf("tmdbArt"), detailLoadingSections)
            assertNull(bangumiArt)
        }

        artResponse.complete(obj("tmdbArt" to art))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(obj("overview" to "Anime", "episodes" to episodes, "tmdbArt" to art), detail)
            assertEquals(art, bangumiArt)
            assertTrue(detailLoadingSections.isEmpty())
        }
    }

    @Test fun switchingDetailIgnoresLateOldResponsesAndKeepsFullDetail() = runTest {
        val oldKey = obj("provider" to "tmdb", "kind" to "movie", "id" to "1")
        val newKey = obj("provider" to "tmdb", "kind" to "tv", "id" to "2")
        val newFull = obj("overview" to "New full", "reviews" to listOf(obj("id" to 1)))
        val oldResponses = mutableMapOf<String, Continuation<JsonObject?>>()
        val newCore = CompletableDeferred<JsonObject>()
        val gateway = gateway { method, params ->
            val request = params["key"] as? JsonObject ?: params
            when (request.text("id")) {
                "1" -> suspendCoroutine { oldResponses[method] = it }
                "2" -> if (method == "catalog.tmdb_detail_core") newCore.await() else newFull
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        catalog.openDetail(oldKey)
        runCurrent()
        assertEquals(setOf("catalog.tmdb_detail", "catalog.tmdb_detail_core"), oldResponses.keys)

        catalog.openDetail(newKey)
        runCurrent()
        assertEquals(newFull, catalog.state.value.detail)
        assertFalse(catalog.state.value.detailLoadingCore)
        assertTrue(catalog.state.value.detailLoadingSections.isEmpty())

        oldResponses.values.forEach { it.resume(obj("overview" to "Old response")) }
        newCore.complete(obj("overview" to "Late new core"))
        runCurrent()
        with(catalog.state.value) {
            assertEquals(newKey, detailKey)
            assertEquals(newFull, detail)
            assertFalse(loadingDetail)
            assertFalse(detailLoadingCore)
            assertTrue(detailLoadingSections.isEmpty())
        }
    }

    @Test fun searchHistoryReadsBackAddRemoveAndClear() = runTest {
        val persisted = mutableListOf("older")
        val gateway = gateway { method, params ->
            val keyword = params.text("keyword")
            when (method) {
                "library.search_history" -> obj("items" to persisted.take(params.number("limit", 30).toInt())
                    .map { obj("keyword" to it, "updated_at_ms" to 1) })
                "library.add_search_history" -> obj("saved" to true).also { persisted.add(0, keyword) }
                "library.remove_search_history" -> obj("deleted" to persisted.remove(keyword))
                "library.clear_search_history" -> obj("cleared" to true).also { persisted.clear() }
                else -> null
            }
        }
        val catalog = app(gateway).catalog
        fun keywords() = catalog.state.value.searchHistory.map { it.text("keyword") }

        catalog.refreshSearchHistory(1)
        runCurrent()
        assertEquals(obj("limit" to 1), gateway.params("library.search_history"))
        assertEquals(listOf("older"), keywords())
        catalog.addSearchHistory("new")
        runCurrent()
        assertEquals(listOf("new", "older"), keywords())
        catalog.removeSearchHistory("older")
        runCurrent()
        assertEquals(listOf("new"), keywords())
        catalog.clearSearchHistory()
        runCurrent()
        assertTrue(persisted.isEmpty())
        assertTrue(keywords().isEmpty())
    }

    @Test fun glassTransparencyClampsBothBoundsAndReloadsStoredValue() = runTest {
        val gateway = gateway()
        val settings = app(gateway).settings

        settings.setGlassTransparency(-2f)
        runCurrent()
        assertEquals(0f, settings.state.value.glassTransparency, 0f)
        assertEquals(obj("key" to "glassTransparency", "value" to "0.0"), gateway.params("settings.set"))
        settings.setGlassTransparency(2f)
        runCurrent()
        assertEquals(1f, settings.state.value.glassTransparency, 0f)
        assertEquals(obj("key" to "glassTransparency", "value" to "1.0"), gateway.params("settings.set"))

        val reopened = app(gateway).settings
        reopened.refresh()
        runCurrent()
        assertEquals(1f, reopened.state.value.glassTransparency, 0f)
    }

    @Test fun preferencesPersistAndReloadFromSettings() = runTest {
        val gateway = gateway()
        val settings = app(gateway).settings
        val expected = obj("language" to "ja-JP", "region" to "JP", "certification" to "PG12", "includeAdult" to true)
        val blocked = listOf("spam", "広告")

        settings.setCatalogPreferences("ja-JP", "JP", "PG12", includeAdult = true)
        settings.setLiveDanmakuBlocklist(blocked)
        settings.setRenderTierOverride("high")
        runCurrent()
        with(settings.state.value) {
            assertEquals(expected, catalogPreferences)
            assertEquals(blocked, liveDanmakuBlocklist)
            assertEquals("high", renderTierOverride)
        }
        assertEquals(obj("key" to "appearance.renderTierOverride", "value" to "high"), gateway.params("settings.set"))

        val reopened = app(gateway).settings
        reopened.refresh()
        runCurrent()
        with(reopened.state.value) {
            assertEquals(expected, catalogPreferences)
            assertEquals(blocked, liveDanmakuBlocklist)
            assertEquals("high", renderTierOverride)
        }
    }

    @Test fun sourcePacksReloadAfterImportSwitchUpdateAndRemove() = runTest {
        val versions = linkedMapOf("existing" to "1.0")
        var active = "existing"
        val update = obj("packId" to "existing", "status" to obj("state" to "updated", "previousVersion" to "1.0", "newVersion" to "2.0"))
        val gateway = gateway { method, params ->
            when (method) {
                "sources.list_packs" -> obj("packs" to versions.map { (id, version) ->
                    obj("packId" to id, "version" to version, "isActive" to (id == active))
                })
                "sources.import_local" -> {
                    versions["local"] = "1.0"
                    if (params.bool("activate")) active = "local"
                    obj("imported" to true, "active" to (active == "local"))
                }
                "sources.switch_pack" -> obj("switched" to true).also { active = params.text("packId") }
                "sources.remove_pack" -> obj("removed" to (versions.remove(params.text("packId")) != null))
                "sources.check_updates" -> obj("results" to listOf(update), "autoApply" to params.bool("autoApply"))
                    .also { if (params.bool("autoApply")) versions[params.text("packId")] = "2.0" }
                else -> null
            }
        }
        val settings = app(gateway).settings
        fun pack(id: String) = settings.state.value.sourcePacks.single { it.text("packId") == id }

        settings.refreshSourcePacks()
        runCurrent()
        assertTrue(pack("existing").bool("isActive"))
        settings.importLocalSourcePack("/test/local.irispack")
        runCurrent()
        assertEquals(obj("path" to "/test/local.irispack", "activate" to true), gateway.params("sources.import_local"))
        assertTrue(pack("local").bool("isActive"))
        assertFalse(pack("existing").bool("isActive"))
        settings.switchSourcePack("existing")
        runCurrent()
        assertTrue(pack("existing").bool("isActive"))
        assertFalse(pack("local").bool("isActive"))
        settings.checkSourcePackUpdates("existing", autoApply = true)
        runCurrent()
        assertEquals(obj("packId" to "existing", "autoApply" to true), gateway.params("sources.check_updates"))
        assertEquals(listOf(update), settings.state.value.packUpdateResults)
        assertEquals("2.0", pack("existing").text("version"))
        settings.removeSourcePack("local")
        runCurrent()
        assertEquals(listOf("existing"), settings.state.value.sourcePacks.map { it.text("packId") })
    }

    private fun TestScope.app(gateway: IrisCoreGateway) = IrisAppContainer(gateway, backgroundScope)

    private fun TestScope.gateway(response: suspend (String, JsonObject) -> JsonElement? = { _, _ -> null }) =
        RecordingGateway(PreviewIrisCoreGateway(backgroundScope), response)

    private class RecordingGateway(
        private val delegate: IrisCoreGateway,
        private val response: suspend (String, JsonObject) -> JsonElement?,
    ) : IrisCoreGateway by delegate {
        private val requests = mutableMapOf<String, JsonObject>()

        fun params(method: String) = requests.getValue(method)

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            val params = Json.parseToJsonElement(paramsJson).jsonObject
            requests[method] = params
            return response(method, params)?.let { CoreCallResult.Success(it) } ?: delegate.callJson(method, paramsJson)
        }
    }
}
