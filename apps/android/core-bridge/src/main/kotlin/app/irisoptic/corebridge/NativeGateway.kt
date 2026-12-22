package app.irisoptic.corebridge

import java.util.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.iris_ffi.FfiEventListener
import uniffi.iris_ffi.FfiException
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaKey

internal class NativeGateway(
    private val core: FfiIrisCoreInterface,
    private val releaseHandle: () -> Unit,
) : IrisCoreGateway {
    // Never hold this lock across FFI. A native join can itself wait for a callback.
    private val lock = Any()
    private var inFlight = 0
    @Volatile private var closed = false
    private val subscriptions = mutableMapOf<Long, Listener>()
    private val cleanup = Channel<() -> Unit>(Channel.UNLIMITED)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                for (action in cleanup) runCleanup(action)
                // Once drained, no in-flight registration can still mutate the map.
                for (id in subscriptions.keys) runCleanup { core.unsubscribeEvents(id.toULong()) }
                subscriptions.clear()
            } finally {
                runCleanup(releaseHandle)
            }
        }
    }

    private fun runCleanup(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            Logger.getLogger("NativeGateway").warning("Core cleanup failed: ${error.javaClass.simpleName}")
        }
    }

    private inline fun <T> whileOpen(fallback: T, action: () -> T): T {
        synchronized(lock) {
            if (closed) return fallback
            inFlight++
        }
        try {
            return action()
        } finally {
            synchronized(lock) {
                inFlight--
                if (closed && inFlight == 0) cleanup.close()
            }
        }
    }

    private suspend fun request(message: String, action: () -> CoreCallResult): CoreCallResult =
        withContext(Dispatchers.IO) {
            whileOpen<CoreCallResult>(CoreCallResult.Failure(CoreError("CORE_UNAVAILABLE", "应用核心已关闭"))) {
                try {
                    action()
                } catch (_: FfiException) {
                    CoreCallResult.Failure(CoreError("BRIDGE_ERROR", message, true))
                } catch (_: RuntimeException) {
                    CoreCallResult.Failure(CoreError("BRIDGE_ERROR", message, true))
                }
            }
        }

    override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
        request("请求处理失败，请稍后重试") { CoreCallResult.parse(core.callJson(method, paramsJson)) }

    override suspend fun removeWatchHistory(configId: String, siteKey: String, itemId: String): CoreCallResult =
        request("删除历史记录失败，请稍后重试") {
            core.removeWatchHistory(FfiMediaKey(configId, siteKey, itemId))
            CoreCallResult.Success(obj("deleted" to true))
        }

    override suspend fun clearWatchHistory(): CoreCallResult = request("清空历史记录失败，请稍后重试") {
        core.clearWatchHistory()
        CoreCallResult.Success(obj("cleared" to true))
    }

    private inner class Listener(private val callback: (String) -> Unit) : FfiEventListener {
        @Volatile var active = true
        override fun onEvent(eventJson: String) {
            if (!closed && active) callback(eventJson)
        }
    }

    override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long = whileOpen(0L) {
        core.startSourceSearch(paramsJson, Listener(onEvent)).toLong()
    }

    override fun cancelRequest(requestId: Long) {
        synchronized(lock) {
            if (!closed) cleanup.trySend { core.cancelRequest(requestId.toULong()) }
        }
    }

    override fun subscribeEvents(onEvent: (String) -> Unit): Long = whileOpen(0L) {
        val listener = Listener(onEvent)
        val id = core.subscribeEvents(listener).toLong()
        synchronized(lock) { subscriptions[id] = listener }
        id
    }

    override fun unsubscribeEvents(subId: Long) {
        synchronized(lock) {
            if (closed) return
            subscriptions.remove(subId)?.active = false
            cleanup.trySend { core.unsubscribeEvents(subId.toULong()) }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            if (inFlight == 0) cleanup.close()
        }
    }
}
