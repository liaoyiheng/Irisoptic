package app.irisoptic.corebridge

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiEventListener
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaKey

class NativeGatewayTest {
    @Test
    fun cleanupReturnsBeforeNativeJoinAndReleasesOnceInOrder() {
        val caller = Thread.currentThread()
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val released = CountDownLatch(1)
        val calls = CopyOnWriteArrayList<Pair<String, Thread>>()
        val core = RecordingCore { operation ->
            calls.add(operation to Thread.currentThread())
            if (operation == "cancel:7") {
                entered.countDown()
                if (!resume.await(5, SECONDS)) calls.add("timeout" to Thread.currentThread())
            }
        }
        val gateway = NativeGateway(core) {
            calls.add("close" to Thread.currentThread())
            released.countDown()
        }
        try {
            val first = gateway.subscribeEvents { error("late callback") }
            gateway.subscribeEvents { error("late callback") }
            gateway.cancelRequest(7)
            assertTrue(entered.await(5, SECONDS))
            gateway.unsubscribeEvents(first)
            core.listeners.first().onEvent("late")
            gateway.close()
            gateway.close()
            core.listeners.last().onEvent("late")
            gateway.cancelRequest(9)
            gateway.unsubscribeEvents(2)
            assertEquals(0L, gateway.subscribeEvents {})
            assertEquals(0L, gateway.startSourceSearch("{}") {})
            assertEquals(listOf("cancel:7"), calls.map { it.first })
        } finally {
            resume.countDown()
            gateway.close()
        }
        assertTrue(released.await(5, SECONDS))
        assertEquals(listOf("cancel:7", "unsubscribe:1", "unsubscribe:2", "close"), calls.map { it.first })
        assertTrue(calls.all { it.second !== caller })
    }

    @Test
    fun retryPassesRequestAndSiteAndClosedGatewayRejectsCalls() = runBlocking {
        val core = RecordingCore { error(it) }
        val gateway = NativeGateway(core) {}
        try {
            assertTrue(gateway.retrySiteSearch(19L, "site") is CoreCallResult.Success)
            assertEquals("source_pack.retry_site_search", core.method)
            assertEquals(obj("requestId" to 19L, "siteKey" to "site"), Json.parseToJsonElement(core.params))
        } finally {
            gateway.close()
        }
        assertTrue(gateway.callJson("after.close") is CoreCallResult.Failure)
        assertEquals("source_pack.retry_site_search", core.method)
    }

    private class RecordingCore(private val record: (String) -> Unit) : FfiIrisCoreInterface {
        val listeners = mutableListOf<FfiEventListener>()
        var method = ""
        var params = ""

        override fun callJson(method: String, paramsJson: String): String {
            this.method = method
            params = paramsJson
            return """{"ok":true}"""
        }
        override fun subscribeEvents(listener: FfiEventListener): ULong {
            listeners.add(listener)
            return listeners.size.toULong()
        }
        override fun cancelRequest(requestId: ULong) = record("cancel:$requestId")
        override fun unsubscribeEvents(subId: ULong) = record("unsubscribe:$subId")
        override fun startSourceSearch(paramsJson: String, listener: FfiEventListener): ULong = error("unexpected search")
        override fun clearWatchHistory() = error("unexpected clear")
        override fun removeWatchHistory(key: FfiMediaKey) = error("unexpected removal")
        override fun playbackContractReplay(fixtureJson: String): String = error("unexpected replay")
    }
}
