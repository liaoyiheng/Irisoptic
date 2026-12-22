package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.PlayerEngineEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CrossPageSyncTest {
    private class Gateway(scope: TestScope) : IrisCoreGateway by PreviewIrisCoreGateway(scope.backgroundScope) {
        val calls = mutableListOf<String>()
        val settings = mutableMapOf<String, String>()
        lateinit var emit: (String) -> Unit
        var intercept: suspend (String, JsonObject) -> CoreCallResult? = { _, _ -> null }

        override fun subscribeEvents(onEvent: (String) -> Unit): Long {
            emit = onEvent
            return 1
        }

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            calls += method
            val params = Json.parseToJsonElement(paramsJson).jsonObject
            intercept(method, params)?.let { return it }
            return CoreCallResult.Success(when (method) {
                "core.status" -> obj("coreReady" to true)
                "settings.get" -> obj("value" to settings[params.text("key")])
                "settings.set" -> params.also { settings[it.text("key")] = it.text("value") }
                "source_pack.status" -> obj("installed" to true)
                "source_pack.check_update" -> obj("status" to obj("installed" to true, "version" to "2"))
                "sources.check_updates" -> obj("results" to listOf(obj("status" to
                    obj("state" to if (params.bool("autoApply")) "updated" else "upToDate"))))
                "pan.open_auth" -> obj("requestId" to "a")
                "catalog.tmdb_movie_shelves", "catalog.tmdb_tv_shelves" -> JsonArray(emptyList())
                "playback.select" -> obj("state" to obj("requestId" to 7),
                    "playRequest" to obj("uri" to "preview:sample"), "loadToken" to "load")
                else -> obj()
            })
        }
    }

    @Test fun eventsReplaceBothStaleCollectionReads() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        app.initialize()
        runCurrent()
        val stale = CompletableDeferred<CoreCallResult>()
        val latest = obj("id" to "new")
        val names = listOf("followed_anchors", "favorite_channels")
        core.intercept = { method, _ ->
            if (method.removePrefix("library.") !in names) null
            else if (core.calls.count { it == method } <= 2) stale.await()
            else CoreCallResult.Success(obj("items" to listOf(latest)))
        }
        repeat(2) {
            names.forEach { core.emit(obj("kind" to "library_changed", "collection" to it).toString()) }
            runCurrent()
        }
        stale.complete(CoreCallResult.Success(obj()))
        runCurrent()
        assertEquals(listOf(latest), app.live.state.value.followedAnchors)
        assertEquals(listOf(latest), app.library.state.value.followedAnchors)
        assertEquals(listOf(latest), app.iptv.state.value.favoriteChannels)
        assertEquals(listOf(latest), app.library.state.value.favoriteChannels)
        core.emit(obj("kind" to "library_changed", "collection" to "watch_history").toString())
        runCurrent()
        assertTrue("library.watch_history" in core.calls)
    }

    @Test fun packWritesInvalidateAndSynchronizeBothPagesOnce() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val source = app.sourceSearch
        val settings = app.settings
        val writes = listOf<() -> Unit>(
            { settings.switchSourcePack("p") }, { settings.removeSourcePack("p") },
            { settings.importLocalSourcePack("path") }, { settings.checkSourcePackUpdates(autoApply = true) },
            { source.installPack("", true) }, { source.checkPackUpdate() },
            { source.rollbackPack() }, { source.setSiteEnabled("a", false) }, { source.uninstallPack() },
        )
        writes.forEachIndexed { index, write ->
            source.cacheDetail("key", obj())
            write()
            runCurrent()
            assertEquals(index + 1L, source.state.value.packRevision)
            assertNull(source.sourceDetailFor("key"))
            val statusReads = index + 1 - listOf(5, 8).count { it <= index }
            assertEquals(statusReads, core.calls.count { it == "source_pack.status" })
            assertEquals(index + 1, core.calls.count { it == "sources.list_packs" })
            assertEquals(index != writes.lastIndex, source.state.value.pack.bool("installed"))
            if (index == 5) assertEquals("2", source.state.value.pack.text("version"))
        }
    }

    @Test fun unchangedPackChecksKeepCachedDetailsAndAvoidReloads() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val detail = obj("title" to "Cached")
        app.sourceSearch.cacheDetail("key", detail)
        core.intercept = { method, _ ->
            if (method == "source_pack.check_update") CoreCallResult.Success(
                obj("status" to obj("installed" to true, "version" to "1"), "unchanged304" to true)
            ) else null
        }
        app.sourceSearch.checkPackUpdate()
        app.settings.checkSourcePackUpdates()
        runCurrent()
        assertEquals(detail, app.sourceSearch.sourceDetailFor("key"))
        assertEquals(0L, app.sourceSearch.state.value.packRevision)
        assertEquals("1", app.sourceSearch.state.value.pack.text("version"))
        assertEquals("upToDate", app.settings.state.value.packUpdateResults.single().child("status").text("state"))
        assertEquals(listOf("source_pack.check_update", "sources.check_updates"), core.calls)
    }

    @Test fun configUpdatesReloadActiveShelvesAndFinishOnEmptyOrFailure() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        core.intercept = { method, _ ->
            if (method == "catalog.tmdb_tv_shelves") CoreCallResult.Failure(CoreError("NETWORK", "offline")) else null
        }
        val catalog = app.catalog
        catalog.loadMovieShelves()
        catalog.loadTvShelves()
        catalog.loadAnime()
        assertTrue(catalog.state.value.loadingMovieShelves && catalog.state.value.loadingTvShelves)
        runCurrent()
        val settings = app.settings
        val writes = listOf<() -> Unit>(
            { settings.setTmdb("", "") }, { settings.clearTmdb() },
            { settings.setBangumi("") }, { settings.clearBangumi() },
            { settings.setCatalogPreferences("zh-CN", "CN", "", false) },
        )
        writes.forEachIndexed { i, write ->
            write()
            runCurrent()
            assertEquals(i + 1L, catalog.state.value.configRevision)
            assertTrue(catalog.state.value.tmdbKeyMissing)
            assertFalse(catalog.state.value.loadingMovieShelves)
            assertFalse(catalog.state.value.loadingTvShelves)
            assertEquals(i + 2, core.calls.count { it == "catalog.tmdb_movie_shelves" })
            assertEquals(i + 2, core.calls.count { it == "catalog.bangumi_calendar" })
        }
    }

    @Test fun finalProgressCompletesBeforeStopAndPreferencesSurvive() = runTest {
        val core = Gateway(this)
        val player = IrisAppContainer(core, backgroundScope, simulatePreview = false).playback
        val style = DanmakuStyleConfig(21f, 0.4f, 0.5f, 1.4f)
        player.setDanmaku(false)
        player.updateDanmakuStyle(style)
        player.select(obj("title" to "series"))
        runCurrent()
        val id = player.state.value.engine.requestId
        player.acceptEngineEvent(PlayerEngineEvent.FirstFrameRendered(id))
        player.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(id, 100, 9000, null))
        player.acceptEngineEvent(PlayerEngineEvent.ProgressUpdated(id, 1800, 9000, null))
        val gate = CompletableDeferred<CoreCallResult>()
        var last: JsonObject? = null
        core.intercept = { method, params ->
            if (method != "playback.engine_event") null else {
                last = params
                gate.await()
            }
        }
        player.stop()
        assertEquals(1800L, last?.number("positionMs"))
        assertEquals("progress", last?.text("type"))
        assertFalse("playback.stop" in core.calls)
        gate.complete(CoreCallResult.Success(obj()))
        runCurrent()
        assertEquals("playback.stop", core.calls.last())
        val restored = IrisAppContainer(core, backgroundScope).playback
        restored.loadPreferences()
        runCurrent()
        assertFalse(restored.state.value.danmaku)
        assertEquals(style, restored.state.value.danmakuStyle)
    }

    @Test fun panBackupAndCacheChangesReachConsumers() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        app.sourceSearch.openSettingsAuth("quark")
        runCurrent()
        assertNotNull(app.sourceSearch.state.value.auth)
        app.settings.clearPan("quark")
        runCurrent()
        assertNull(app.sourceSearch.state.value.auth)
        app.sourceSearch.cacheDetail("key", obj())
        app.settings.clearAllCaches()
        assertTrue(app.sourceSearch.state.value.detailCache.isEmpty())
        assertEquals(1L, app.catalog.state.value.configRevision)
        app.settings.restoreBackup("{}")
        runCurrent()
        assertEquals(2L, app.catalog.state.value.configRevision)
        assertEquals(1L, app.sourceSearch.state.value.packRevision)
        assertTrue(app.library.state.value.libraryRevision > 0)
        assertTrue(core.calls.containsAll(listOf("settings.get_auto_next", "library.watch_history",
            "library.followed_anchors", "iptv.list_sources", "pan.capabilities")))
        assertEquals(2, core.calls.count { it == "library.favorite_channels" })
    }

    @Test fun libraryWritesAreSerialized() = runTest {
        val core = Gateway(this)
        val library = IrisAppContainer(core, backgroundScope).library
        val first = CompletableDeferred<CoreCallResult>()
        val writes = mutableListOf<String>()
        core.intercept = { method, _ ->
            if (method.startsWith("library.set_")) writes += method
            if (method == "library.set_catalog_favorite") first.await() else null
        }
        library.setCatalogFavorite(obj(), true)
        library.setSourceFavorite(obj(), true)
        runCurrent()
        assertEquals(1, writes.size)
        first.complete(CoreCallResult.Success(obj()))
        runCurrent()
        assertEquals(2, writes.size)
        assertTrue(library.state.value.libraryRevision >= 2)
    }
}
