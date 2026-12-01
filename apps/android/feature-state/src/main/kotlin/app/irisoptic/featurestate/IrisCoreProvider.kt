package app.irisoptic.featurestate

import android.content.Context
import app.irisoptic.platform.AndroidPlatformInfo
import app.irisoptic.platform.KeystoreSecureStore
import uniffi.iris_ffi.FfiIrisCore
import uniffi.iris_ffi.FfiIrisCoreInterface

object IrisCoreProvider {
    fun createAndroidCore(
        context: Context,
        isTv: Boolean,
    ): Result<FfiIrisCoreInterface> = runCatching {
        val platformInfo = AndroidPlatformInfo(isTv = isTv)
        val secureStore = KeystoreSecureStore(context = context.applicationContext)
        FfiIrisCore(platform = platformInfo, secureStore = secureStore)
    }
}
