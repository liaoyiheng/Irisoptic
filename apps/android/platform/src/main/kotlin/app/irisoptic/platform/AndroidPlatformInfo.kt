package app.irisoptic.platform

import uniffi.iris_ffi.FfiPlatformInfo

class AndroidPlatformInfo(
    private val isTv: Boolean = false,
) : FfiPlatformInfo {
    override fun platformName(): String = if (isTv) "android-tv" else "android-mobile"

    override fun supportsJarSpider(): Boolean = true
}
