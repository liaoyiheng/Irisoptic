package app.irisoptic.featurestate

import android.content.Context
import app.irisoptic.platform.AndroidPlatformInfo
import app.irisoptic.platform.KeystoreSecureStore
import app.irisoptic.platform.WebViewSniffer
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import uniffi.iris_ffi.FfiIrisCore
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiJarSpiderHost

class AndroidWebSnifferHandle internal constructor(
    private val sniffer: WebViewSniffer,
) {
    suspend fun sniff(
        rawUrl: String,
        headers: Map<String, String>,
    ): Pair<String, Map<String, String>>? = suspendCancellableCoroutine { cont ->
        val cancel = sniffer.sniff(rawUrl, headers) { result ->
            if (!cont.isActive) return@sniff
            val media = result.getOrNull()
            cont.resume(media?.let { it.url to it.headers })
        }
        cont.invokeOnCancellation { cancel() }
    }

    fun release() {
        sniffer.release()
    }
}

object IrisCoreProvider {
    private const val DEFAULT_JAR_SPIDER_TIMEOUT_MS: ULong = 15_000UL

    fun createAndroidWebSniffer(context: Context): AndroidWebSnifferHandle =
        AndroidWebSnifferHandle(WebViewSniffer(context.applicationContext))

    fun createAndroidCore(
        context: Context,
        isTv: Boolean,
        jarSpiderHost: FfiJarSpiderHost? = null,
    ): Result<FfiIrisCoreInterface> = runCatching {
        val appContext = context.applicationContext
        val platformInfo = AndroidPlatformInfo(isTv = isTv)
        val secureStore = KeystoreSecureStore(context = appContext)
        val dbDir = appContext.filesDir.apply { mkdirs() }
        val dbPath = File(dbDir, "irisoptic.db").absolutePath
        FfiIrisCore.open(dbPath = dbPath, platform = platformInfo, secureStore = secureStore).also { core ->
            if (jarSpiderHost != null) {
                val cacheDir = File(appContext.cacheDir, "iris-spiders").apply { mkdirs() }
                core.setJarSpiderHost(jarSpiderHost, cacheDir.absolutePath, DEFAULT_JAR_SPIDER_TIMEOUT_MS)
            }
        }
    }
}
