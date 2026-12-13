package app.irisoptic.platform

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build

class AndroidPlatformInfo(context: Context) {
    val deviceName: String = Build.MODEL
    val appVersion: String = readVersionName(context)
    val filesDirPath: String = context.filesDir.absolutePath
    val cacheDirPath: String = context.cacheDir.absolutePath
    val isTv: Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val abiList: List<String> = Build.SUPPORTED_ABIS.toList()

    @Suppress("DEPRECATION")
    private fun readVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}
