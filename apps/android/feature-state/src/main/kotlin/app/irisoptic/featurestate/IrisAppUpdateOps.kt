package app.irisoptic.featurestate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus
import uniffi.iris_ffi.FfiException
import uniffi.iris_ffi.FfiIrisCoreInterface

/**
 * Coordinates app self-update configuration, version checking, and APK download polling.
 */
internal class IrisAppUpdateOps(
    private val host: IrisViewModelHost,
) {
    private var versionName: String = ""
    private var versionCode: ULong = 0uL
    private var platform: String = ""
    private var arch: String = ""
    private var cacheDir: String = ""
    private var silentCheckTriggered: Boolean = false
    private var downloadPollJob: Job? = null
    private var downloadJob: Job? = null

    fun configureRuntime(
        versionName: String,
        versionCode: Long,
        platform: String,
        arch: String,
        cacheDir: String,
        triggerSilentCheck: Boolean = true,
    ) {
        this.versionName = versionName
        this.versionCode = versionCode.coerceAtLeast(0L).toULong()
        this.platform = platform
        this.arch = arch
        this.cacheDir = cacheDir
        host.updateState { it.copy(appUpdateVersionName = versionName) }

        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            val config = runCatching { activeCore.getAppUpdateConfig() }.getOrNull() ?: return@launch
            host.updateState { it.copy(appUpdateConfig = config) }
            if (triggerSilentCheck && !silentCheckTriggered && config.manifestUrl.isNotBlank()) {
                if (host.currentState.appUpdateChecking) return@launch
                silentCheckTriggered = true
                host.updateState { it.copy(appUpdateChecking = true) }
                performCheckAppUpdate(activeCore, includeIgnored = false)
            }
        }
    }

    fun refreshAppUpdateConfig() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            val config = runCatching { activeCore.getAppUpdateConfig() }.getOrNull()
            val status = runCatching { activeCore.getAppUpdateDownloadStatus() }.getOrNull()
            if (config == null && status == null) return@launch
            host.updateState { current ->
                current.copy(
                    appUpdateConfig = config ?: current.appUpdateConfig,
                    appUpdateDownloadStatus = status ?: current.appUpdateDownloadStatus,
                )
            }
        }
    }

    fun saveAppUpdateConfig(manifestUrl: String, mirrorUrls: List<String>) {
        val activeCore = host.core ?: return
        val trimmedManifest = manifestUrl.trim()
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.saveAppUpdateConfig(trimmedManifest, mirrorUrls)
            }.onSuccess { saved ->
                host.updateState {
                    it.copy(
                        appUpdateConfig = saved,
                        appUpdateMessage = "更新源配置已保存",
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                host.updateState {
                    it.copy(appUpdateMessage = "保存更新源配置失败：${formatError(err)}")
                }
            }
        }
    }

    fun checkAppUpdate(includeIgnored: Boolean) {
        val activeCore = host.core ?: return
        if (host.currentState.appUpdateChecking) return
        host.updateState {
            it.copy(
                appUpdateChecking = true,
                appUpdateMessage = if (includeIgnored) null else it.appUpdateMessage,
            )
        }
        host.scope.launch(host.ioDispatcher) {
            performCheckAppUpdate(activeCore, includeIgnored)
        }
    }

    fun ignoreAppUpdateVersion(version: String) {
        val activeCore = host.core ?: return
        val targetVersion = version.trim()
        if (targetVersion.isEmpty()) return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setIgnoredUpdateVersion(targetVersion)
                activeCore.getAppUpdateConfig()
            }.onSuccess { updatedConfig ->
                host.updateState {
                    it.copy(
                        appUpdateConfig = updatedConfig,
                        appUpdateHasAvailable = false,
                        appUpdateMessage = "已忽略版本 v$targetVersion",
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                host.updateState {
                    it.copy(appUpdateMessage = "忽略版本失败：${formatError(err)}")
                }
            }
        }
    }

    fun startAppUpdateDownload() {
        val result = host.currentState.appUpdateCheckResult
        val pkg = result?.`package`
        val version = result?.latestVersion?.trim().orEmpty()
        if (pkg == null || version.isEmpty()) {
            host.updateState { it.copy(appUpdateMessage = "当前无可下载安装包") }
            return
        }
        val activeCore = host.core ?: return
        if (downloadJob?.isActive == true) return

        downloadJob = host.scope.launch(host.ioDispatcher) {
            startDownloadPolling(activeCore)
            var downloaded: FfiAppUpdateDownloadStatus? = null
            var failure: Throwable? = null
            try {
                downloaded = activeCore.downloadAppUpdate(version, pkg, cacheDir)
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                failure = err
            } finally {
                stopDownloadPolling()
            }
            applyDownloadResult(activeCore, downloaded, failure)
        }
    }

    fun cancelAppUpdateDownload() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            val cancelled = runCatching { activeCore.cancelAppUpdateDownload() }.getOrDefault(false)
            val status = runCatching { activeCore.getAppUpdateDownloadStatus() }.getOrNull()
            host.updateState { current ->
                current.copy(
                    appUpdateDownloadStatus = status ?: current.appUpdateDownloadStatus,
                    appUpdateMessage = if (cancelled) "已取消下载" else current.appUpdateMessage,
                )
            }
        }
    }

    fun resetAppUpdateDownload() {
        clear()
        val activeCore = host.core
        if (activeCore == null) {
            host.updateState { it.copy(appUpdateDownloadStatus = null, appUpdateMessage = null) }
            return
        }
        host.scope.launch(host.ioDispatcher) {
            runCatching { activeCore.resetAppUpdateDownloadStatus() }
            host.updateState { it.copy(appUpdateDownloadStatus = null, appUpdateMessage = null) }
        }
    }

    fun reportInstallMessage(message: String) {
        host.updateState { it.copy(appUpdateMessage = message) }
    }

    fun clear() {
        stopDownloadPolling()
        downloadJob?.cancel()
        downloadJob = null
    }

    private suspend fun performCheckAppUpdate(
        activeCore: FfiIrisCoreInterface,
        includeIgnored: Boolean,
    ) {
        runCatching {
            activeCore.checkAppUpdate(versionName, versionCode, platform, arch, includeIgnored)
        }.onSuccess { res ->
            host.updateState { current ->
                val message = if (includeIgnored) {
                    if (res.hasUpdate) "发现新版本 v${res.latestVersion}" else "当前已是最新版本"
                } else {
                    current.appUpdateMessage
                }
                current.copy(
                    appUpdateChecking = false,
                    appUpdateCheckResult = res,
                    appUpdateHasAvailable = res.hasUpdate,
                    appUpdateMessage = message,
                )
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            host.updateState { current ->
                current.copy(
                    appUpdateChecking = false,
                    appUpdateMessage = if (includeIgnored) "检查更新失败：${formatError(err)}" else current.appUpdateMessage,
                )
            }
        }
    }

    private fun startDownloadPolling(activeCore: FfiIrisCoreInterface) {
        stopDownloadPolling()
        downloadPollJob = host.scope.launch(host.ioDispatcher) {
            while (currentCoroutineContext().isActive) {
                delay(DOWNLOAD_POLL_INTERVAL_MS)
                val status = runCatching { activeCore.getAppUpdateDownloadStatus() }.getOrNull()
                if (status != null) {
                    host.updateState { it.copy(appUpdateDownloadStatus = status) }
                }
            }
        }
    }

    private fun stopDownloadPolling() {
        downloadPollJob?.cancel()
        downloadPollJob = null
    }

    private fun applyDownloadResult(
        activeCore: FfiIrisCoreInterface,
        downloaded: FfiAppUpdateDownloadStatus?,
        failure: Throwable?,
    ) {
        val polledFinal = runCatching { activeCore.getAppUpdateDownloadStatus() }.getOrNull()
        val finalStatus = polledFinal?.takeIf { downloaded == null || it.state != "idle" } ?: downloaded
        val message = when {
            failure is FfiException.Cancelled || finalStatus?.state == "cancelled" -> "已取消下载"
            failure != null -> "下载失败：${formatError(failure)}"
            finalStatus?.state == "failed" -> "下载失败：${finalStatus.error ?: "未知错误"}"
            else -> "安装包校验通过，可立即安装"
        }
        host.updateState { current ->
            current.copy(
                appUpdateDownloadStatus = finalStatus ?: current.appUpdateDownloadStatus,
                appUpdateMessage = message,
            )
        }
    }

    private fun formatError(err: Throwable): String =
        err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName

    companion object {
        internal const val DOWNLOAD_POLL_INTERVAL_MS = 250L
    }
}
