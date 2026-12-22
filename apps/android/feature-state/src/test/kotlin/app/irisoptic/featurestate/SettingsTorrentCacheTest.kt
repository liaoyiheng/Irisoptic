package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.asObject
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsTorrentCacheTest {
    @Test fun refreshReadsUsageAndSetLimitAppliesAllSupportedValues() = runTest {
        val core = CacheGateway(PreviewIrisCoreGateway(backgroundScope))
        val settings = IrisAppContainer(core, backgroundScope).settings
        assertEquals(2 * gib, settings.state.value.torrentCacheLimitBytes)
        assertEquals(0L, settings.state.value.torrentCacheUsageBytes)

        settings.refreshTorrentCacheStatus()
        runCurrent()
        assertEquals(64L, settings.state.value.torrentCacheUsageBytes)
        assertEquals(4 * gib, settings.state.value.torrentCacheLimitBytes)

        core.usage = 80L
        settings.refresh().join()
        assertEquals(80L, settings.state.value.torrentCacheUsageBytes)
        assertEquals(2, core.calls.count { it == "torrent.get_cache_status" })

        for (limit in listOf(gib, 2 * gib, 4 * gib)) {
            core.usage++
            settings.setTorrentCacheLimit(limit)
            runCurrent()
            assertEquals(limit, settings.state.value.torrentCacheLimitBytes)
            assertEquals(core.usage, settings.state.value.torrentCacheUsageBytes)
            assertEquals("已更新磁力缓存上限", settings.state.value.message)
        }
        settings.setTorrentCacheLimit(3 * gib)
        runCurrent()
        assertEquals(listOf(gib, 2 * gib, 4 * gib), core.limits)
        assertEquals(4 * gib, settings.state.value.torrentCacheLimitBytes)
    }

    @Test fun refreshAndClearAreSingleFlightAndClearRemainsRetryable() = runTest {
        val core = CacheGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(core, backgroundScope)
        val settings = app.settings
        val read = CompletableDeferred<Unit>()
        core.readGate = read
        settings.refreshTorrentCacheStatus()
        settings.refreshTorrentCacheStatus()
        runCurrent()
        assertEquals(listOf("torrent.get_cache_status"), core.calls)
        read.complete(Unit)
        runCurrent()

        settings.clearAllCaches()
        runCurrent()
        assertEquals(listOf("torrent.get_cache_status"), core.calls)

        val clear = CompletableDeferred<Boolean>()
        core.clearGate = clear
        settings.clearTorrentCache()
        runCurrent()
        assertTrue(settings.state.value.clearingTorrentCache)
        assertEquals(64L, settings.state.value.torrentCacheUsageBytes)
        settings.clearTorrentCache()
        settings.setTorrentCacheLimit(gib)
        settings.refreshTorrentCacheStatus()
        runCurrent()
        assertEquals(listOf("torrent.get_cache_status", "torrent.clear_cache"), core.calls)
        clear.complete(false)
        runCurrent()
        assertFalse(settings.state.value.clearingTorrentCache)
        assertEquals(64L, settings.state.value.torrentCacheUsageBytes)
        assertEquals("CACHE_CLEAR_FAILED", app.error.value?.code)

        core.clearGate = CompletableDeferred(true)
        settings.clearTorrentCache()
        runCurrent()
        assertFalse(settings.state.value.clearingTorrentCache)
        assertEquals(0L, settings.state.value.torrentCacheUsageBytes)
        assertEquals(4 * gib, settings.state.value.torrentCacheLimitBytes)
        assertEquals("已清理磁力缓存", settings.state.value.message)
        assertEquals(2, core.calls.count { it == "torrent.clear_cache" })
    }

    private class CacheGateway(private val delegate: IrisCoreGateway) : IrisCoreGateway by delegate {
        val calls = mutableListOf<String>()
        val limits = mutableListOf<Long>()
        var usage = 64L
        var readGate: CompletableDeferred<Unit>? = null
        var clearGate: CompletableDeferred<Boolean>? = null
        private var limit = 4 * gib

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            if (!method.startsWith("torrent.")) return delegate.callJson(method, paramsJson)
            calls += method
            return when (method) {
                "torrent.get_cache_status" -> {
                    readGate?.await()
                    status()
                }
                "torrent.set_cache_limit" -> {
                    limit = Json.parseToJsonElement(paramsJson).asObject().number("limitBytes")
                    limits += limit
                    status()
                }
                "torrent.clear_cache" -> {
                    if (clearGate?.await() == false) {
                        return CoreCallResult.Failure(CoreError("CACHE_CLEAR_FAILED", "清理失败"))
                    }
                    val cleared = usage
                    usage = 0L
                    CoreCallResult.Success(obj("clearedBytes" to cleared, "usageBytes" to usage))
                }
                else -> error("Unexpected torrent RPC: $method")
            }
        }

        private fun status() = CoreCallResult.Success(obj("usageBytes" to usage, "limitBytes" to limit, "active" to false))
    }

    private companion object {
        const val gib = 1024L * 1024 * 1024
    }
}
