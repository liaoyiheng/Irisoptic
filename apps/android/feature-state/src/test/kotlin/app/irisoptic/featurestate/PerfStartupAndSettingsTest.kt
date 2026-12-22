package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PerfStartupAndSettingsTest {
    private val ready = obj(
        "coreReady" to true, "darkTheme" to false, "reducedMotion" to true, "tvSoundFxEnabled" to false,
    )
    private val warmMethods = setOf(
        "catalog.tmdb_tv_shelves", "catalog.bangumi_calendar", "catalog.bangumi_browse",
        "live.platforms", "live.recommended", "live.accounts", "iptv.list_sources",
        "library.watch_history", "library.list_catalog_favorites", "source_pack.status",
    )

    @Test fun mergedCoreStatusNeedsOnlyOneRequest() = runTest {
        val core = gateway()
        val settings = IrisAppContainer(core, backgroundScope).settings
        assertTrue(settings.refreshCore())
        assertEquals(listOf("core.status"), core.calls)
        with(settings.state.value) {
            assertEquals(true, coreReady)
            assertFalse(darkTheme)
            assertTrue(reducedMotion)
            assertFalse(soundFxEnabled)
        }
    }

    @Test fun legacyStatusReadsOnlyMissingPreferencesWhenReady() = runTest {
        val core = gateway { method, _ ->
            when (method) {
                "core.status" -> obj("coreReady" to true, "darkTheme" to false, "tvSoundFxEnabled" to false)
                "settings.get" -> obj("value" to "true")
                else -> null
            }
        }
        val settings = IrisAppContainer(core, backgroundScope).settings
        assertTrue(settings.refreshCore())
        assertEquals(listOf("core.status", "settings.get"), core.calls)
        assertEquals(listOf("reduced_motion"), core.keys)
        assertFalse(settings.state.value.darkTheme)
        assertTrue(settings.state.value.reducedMotion)
        assertFalse(settings.state.value.soundFxEnabled)
    }

    @Test fun unavailableCoreSkipsFallbackAndStartup() = runTest {
        val core = gateway { _, _ -> obj("coreReady" to false) }
        val app = IrisAppContainer(core, backgroundScope)
        app.initialize()
        advanceTimeBy(500)
        runCurrent()
        assertEquals(false, app.settings.state.value.coreReady)
        assertEquals(listOf("core.status"), core.calls)
    }

    @Test fun overlappingRefreshesShareAllTenConcurrentReads() = runTest {
        val gate = CompletableDeferred<Unit>()
        val core = gateway { method, params ->
            gate.await()
            when (method) {
                "catalog.get_tmdb_config", "catalog.get_bangumi_config" -> obj("configured" to true)
                "pan.capabilities" -> obj("capabilities" to listOf(obj("id" to "pan")))
                "pan.accounts" -> obj("accounts" to listOf(obj("id" to "account")))
                "torrent.get_cache_status" -> obj("usageBytes" to 123L, "limitBytes" to 4_294_967_296L)
                "settings.get" -> when (params.text("key")) {
                    "glassTransparency" -> obj("value" to "0.25")
                    "appearance.renderTierOverride" -> obj("value" to "high")
                    else -> obj()
                }
                else -> null
            }
        }
        val settings = IrisAppContainer(core, backgroundScope).settings
        val first = settings.refresh()
        assertSame(first, settings.refresh())
        runCurrent()
        assertSame(first, settings.refresh())
        runCurrent()
        assertEquals(
            mapOf("catalog.get_tmdb_config" to 1, "catalog.get_bangumi_config" to 1,
                "pan.capabilities" to 1, "pan.accounts" to 1, "settings.get" to 5, "torrent.get_cache_status" to 1),
            core.calls.groupingBy { it }.eachCount(),
        )
        assertEquals(5, core.keys.distinct().size)
        assertTrue("default_player_engine" in core.keys)
        gate.complete(Unit)
        runCurrent()
        assertTrue(first.isCompleted)
        assertEquals(10, core.calls.size)
        with(settings.state.value) {
            assertTrue(tmdb.bool("configured"))
            assertTrue(bangumi.bool("configured"))
            assertEquals("pan", panCapabilities.single().text("id"))
            assertEquals("account", panAccounts.single().text("id"))
            assertEquals(0.25f, glassTransparency, 0f)
            assertEquals("high", renderTierOverride)
            assertEquals(123L, torrentCacheUsageBytes)
            assertEquals(4_294_967_296L, torrentCacheLimitBytes)
        }
        settings.refresh()
        runCurrent()
        assertEquals(20, core.calls.size)
    }

    @Test fun startupWarmsOtherTabsAt250msEvenWhileMovieShelvesArePending() = runTest {
        val preferences = gateway()
        IrisAppContainer(preferences, backgroundScope).playback.loadPreferences()
        runCurrent()
        assertTrue(preferences.calls.isNotEmpty())

        val shelves = CompletableDeferred<Unit>()
        val core = gateway { method, _ ->
            if (method == "catalog.tmdb_movie_shelves" || method == "catalog.tmdb_tv_shelves") {
                shelves.await()
                JsonArray(emptyList())
            } else null
        }
        val app = IrisAppContainer(core, backgroundScope)
        app.initialize()
        app.initialize()
        runCurrent()
        val immediate = listOf("core.status", "catalog.tmdb_movie_shelves") + preferences.calls
        assertEquals(immediate.sorted(), core.calls.sorted())
        assertEquals(preferences.keys, core.keys)
        advanceTimeBy(249)
        runCurrent()
        assertEquals(immediate.sorted(), core.calls.sorted())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(emptySet<String>(), warmMethods - core.calls.toSet())
        shelves.complete(Unit)
        runCurrent()
    }

    @Test fun closeCancelsDelayedPrewarm() = runTest {
        val core = gateway()
        val lifetime = SupervisorJob()
        val app = IrisAppContainer(core, CoroutineScope(backgroundScope.coroutineContext + lifetime))
        try {
            app.initialize()
            advanceTimeBy(249)
            runCurrent()
            assertTrue("catalog.tmdb_movie_shelves" in core.calls)
            app.close()
            advanceTimeBy(500)
            runCurrent()
            assertTrue(lifetime.isCompleted)
            assertTrue(core.calls.none { it in warmMethods })
        } finally {
            lifetime.cancel()
        }
    }

    private fun TestScope.gateway(
        respond: suspend (String, JsonObject) -> JsonElement? = { _, _ -> null },
    ) = RecordingGateway(PreviewIrisCoreGateway(backgroundScope), ready, respond)

    private class RecordingGateway(
        private val delegate: IrisCoreGateway,
        private val status: JsonObject,
        private val respond: suspend (String, JsonObject) -> JsonElement?,
    ) : IrisCoreGateway by delegate {
        val calls = mutableListOf<String>()
        val keys = mutableListOf<String>()

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            val params = Json.parseToJsonElement(paramsJson).jsonObject
            calls += method
            if (method == "settings.get") keys += params.text("key")
            val result = respond(method, params) ?: when (method) {
                "core.status" -> status
                "catalog.tmdb_movie_shelves", "catalog.tmdb_tv_shelves" -> JsonArray(emptyList())
                else -> return delegate.callJson(method, paramsJson)
            }
            return CoreCallResult.Success(result)
        }
    }
}
