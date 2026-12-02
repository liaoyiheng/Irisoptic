package app.irisoptic.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

data class AppBuildInfo(
    val versionName: String,
    val versionCode: Long,
    val primaryAbi: String,
)

enum class ApkInstallOutcome {
    LAUNCHED,
    NEEDS_UNKNOWN_SOURCE_PERMISSION,
    FILE_NOT_FOUND,
    INVALID_APK,
    FAILED,
}

data class ApkInstallResult(
    val outcome: ApkInstallOutcome,
    val message: String,
)

object AndroidApkInstaller {
    private const val TAG = "AndroidApkInstaller"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val UNKNOWN_SOURCES_PROMPT =
        "请先在系统设置中允许 Irisoptic 安装未知应用，授权后返回再点安装"

    fun readAppBuildInfo(@Suppress("UNUSED_PARAMETER") context: Context): AppBuildInfo {
        val rawAbi = Build.SUPPORTED_ABIS.firstOrNull()
        val primaryAbi = normalizeAbi(rawAbi)
        return AppBuildInfo(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            primaryAbi = primaryAbi,
        )
    }

    fun installApk(context: Context, apkPath: String): ApkInstallResult {
        val file = validateApkFile(apkPath)
            ?: return if (apkPath.isBlank() || !File(apkPath).exists()) {
                ApkInstallResult(
                    outcome = ApkInstallOutcome.FILE_NOT_FOUND,
                    message = "安装包不存在",
                )
            } else {
                ApkInstallResult(
                    outcome = ApkInstallOutcome.INVALID_APK,
                    message = "无效的安装包文件: ${File(apkPath).name}",
                )
            }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            launchUnknownSourcesSettings(context)
            return ApkInstallResult(
                outcome = ApkInstallOutcome.NEEDS_UNKNOWN_SOURCE_PERMISSION,
                message = UNKNOWN_SOURCES_PROMPT,
            )
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ApkInstallResult(
                outcome = ApkInstallOutcome.LAUNCHED,
                message = "已拉起系统安装器",
            )
        }.getOrElse { error ->
            ApkInstallResult(
                outcome = ApkInstallOutcome.FAILED,
                message = "拉起系统安装器失败: ${error.localizedMessage ?: error.javaClass.simpleName}",
            )
        }
    }

    private fun validateApkFile(apkPath: String): File? {
        if (apkPath.isBlank()) return null
        val file = File(apkPath)
        if (!file.exists() || !file.isFile) return null
        if (!file.name.endsWith(".apk", ignoreCase = true)) return null
        return file
    }

    private fun launchUnknownSourcesSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(intent)
        }.onFailure { error ->
            Log.w(TAG, "Unable to open unknown app sources settings", error)
        }
    }

    private fun normalizeAbi(abi: String?): String = when (abi) {
        "arm64-v8a", "armeabi-v7a", "x86_64" -> abi
        else -> "universal"
    }
}
