package app.irisoptic.player

import android.content.Context
import app.irisoptic.spiderhost.SpiderJsonProtocol
import app.irisoptic.spiderhost.SpiderSandboxClient
import java.io.Closeable
import uniffi.iris_ffi.FfiJarSpiderHost
import uniffi.iris_ffi.FfiJarSpiderRequest
import uniffi.iris_ffi.FfiJarSpiderResponse

/**
 * Bridges Rust UniFFI [FfiJarSpiderHost] callbacks to the isolated `:spider-host` IPC client.
 */
class AndroidJarSpiderHostBridge(
    context: Context,
) : FfiJarSpiderHost, Closeable {

    private val appContext = context.applicationContext
    private val clientDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SpiderSandboxClient(appContext)
    }
    private val client: SpiderSandboxClient by clientDelegate

    override fun execute(request: FfiJarSpiderRequest): FfiJarSpiderResponse {
        return try {
            val timeoutMs = request.timeoutMs
                .coerceAtMost(Long.MAX_VALUE.toULong())
                .toLong()
                .coerceAtLeast(1000L)
            val parsedCall = SpiderJsonProtocol.parseRequest(
                action = request.action,
                paramsJson = request.paramsJson,
                timeoutMs = timeoutMs,
            )
            val callReq = parsedCall.getOrElse { err ->
                return FfiJarSpiderResponse(
                    ok = false,
                    payloadJson = null,
                    error = err.message ?: err::class.java.simpleName,
                )
            }
            val result = client.execute(
                jarPath = request.pluginPath,
                className = request.className,
                call = callReq,
                initExtend = request.ext,
                siteKey = request.siteKey,
            )
            FfiJarSpiderResponse(
                ok = result.ok,
                payloadJson = result.payloadJson,
                error = result.error,
            )
        } catch (t: Throwable) {
            FfiJarSpiderResponse(
                ok = false,
                payloadJson = null,
                error = t.message ?: t::class.java.simpleName,
            )
        }
    }

    override fun close() {
        if (clientDelegate.isInitialized()) {
            runCatching { client.close() }
        }
        synchronized(Companion) {
            if (instance === this) {
                instance = null
            }
        }
    }

    companion object {
        @Volatile
        private var instance: AndroidJarSpiderHostBridge? = null

        fun get(context: Context): AndroidJarSpiderHostBridge {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: AndroidJarSpiderHostBridge(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
