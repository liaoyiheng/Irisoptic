package app.irisoptic.featurestate

import android.content.Context
import app.irisoptic.platform.AndroidPlatformInfo
import app.irisoptic.platform.KeystoreSecureStore
import java.io.File
import uniffi.iris_ffi.FfiIrisCore
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiJarSpiderHost

object IrisCoreProvider {
    private const val DEFAULT_JAR_SPIDER_TIMEOUT_MS: ULong = 15_000UL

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
