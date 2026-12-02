package app.irisoptic.featurestate

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateConfig
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus
import uniffi.iris_ffi.FfiAppUpdatePackage

@OptIn(ExperimentalCoroutinesApi::class)
class IrisAppUpdateOpsTest {

    private fun samplePackage(version: String = "0.2.0"): FfiAppUpdatePackage = FfiAppUpdatePackage(
        platform = "android-mobile",
        arch = "arm64-v8a",
        packageType = "apk",
        url = "https://cdn.example.com/iris-$version.apk",
        mirrors = listOf("https://mirror.example.com/iris-$version.apk"),
        sha256 = "a".repeat(64),
        size = 1024uL,
    )

    private fun sampleCheckResult(
        version: String = "0.2.0",
        hasUpdate: Boolean = true,
        pkg: FfiAppUpdatePackage? = samplePackage(version),
    ): FfiAppUpdateCheckResult = FfiAppUpdateCheckResult(
        hasUpdate = hasUpdate,
        isIgnored = false,
        currentVersion = "0.1.0",
        latestVersion = version,
        versionCode = 200uL,
        channel = "stable",
        publishedAt = "2026-12-02T00:00:00Z",
        releaseNotes = "修复已知问题",
        mandatory = false,
        sourceUrl = "https://updates.example.com/manifest.json",
        `package` = pkg,
    )

    @Test
    fun saveConfigAndSilentStartupCheckRunsOnlyOnceWhenConfigured() = runTest {
        val core = FakeIrisCore().apply {
            currentAppUpdateConfig = FfiAppUpdateConfig(
                manifestUrl = "https://updates.example.com/manifest.json",
                mirrorUrls = listOf("https://mirror.example.com/manifest.json"),
                ignoredVersion = "",
            )
            appUpdateCheckResultProvider = { sampleCheckResult(hasUpdate = true) }
        }
        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.configureAppUpdateRuntime("0.1.0", 100L, "android-mobile", "arm64-v8a", "/tmp/cache")
        advanceUntilIdle()
        assertEquals(1, core.appUpdateCheckCallCount)
        assertEquals(listOf(false), core.appUpdateCheckIncludeIgnoredCalls)
        assertTrue(vm.uiState.value.appUpdateHasAvailable)
        assertNull(vm.uiState.value.appUpdateMessage)

        vm.configureAppUpdateRuntime("0.1.0", 100L, "android-mobile", "arm64-v8a", "/tmp/cache")
        advanceUntilIdle()
        assertEquals(1, core.appUpdateCheckCallCount)

        vm.saveAppUpdateConfig("  https://new.example.com/manifest.json  ", listOf("https://m2.example.com/manifest.json"))
        advanceUntilIdle()
        assertEquals("https://new.example.com/manifest.json", vm.uiState.value.appUpdateConfig?.manifestUrl)
        assertEquals("更新源配置已保存", vm.uiState.value.appUpdateMessage)
    }

    @Test
    fun unconfiguredManifestSkipsSilentCheckAndSilentErrorStaysQuiet() = runTest {
        val unconfiguredCore = FakeIrisCore()
        val vm1 = IrisAppViewModel(unconfiguredCore, ioDispatcher = StandardTestDispatcher(testScheduler))
        vm1.configureAppUpdateRuntime("0.1.0", 100L, "android-tv", "arm64-v8a", "/tmp/cache")
        advanceUntilIdle()
        assertEquals(0, unconfiguredCore.appUpdateCheckCallCount)

        val failingSilentCore = FakeIrisCore().apply {
            currentAppUpdateConfig = FfiAppUpdateConfig("https://updates.example.com/manifest.json", emptyList(), "")
            appUpdateCheckError = IllegalStateException("timeout")
        }
        val vm2 = IrisAppViewModel(failingSilentCore, ioDispatcher = StandardTestDispatcher(testScheduler))
        vm2.configureAppUpdateRuntime("0.1.0", 100L, "android-tv", "arm64-v8a", "/tmp/cache")
        advanceUntilIdle()
        assertEquals(1, failingSilentCore.appUpdateCheckCallCount)
        assertNull(vm2.uiState.value.appUpdateMessage)
        assertFalse(vm2.uiState.value.appUpdateChecking)
    }

    @Test
    fun manualCheckAndIgnoreVersionUpdateStateAndMessages() = runTest {
        val core = FakeIrisCore().apply {
            appUpdateCheckResultProvider = { includeIgnored ->
                if (includeIgnored) sampleCheckResult(version = "0.2.0", hasUpdate = true)
                else sampleCheckResult(version = "0.1.0", hasUpdate = false, pkg = null)
            }
        }
        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        vm.configureAppUpdateRuntime("0.1.0", 100L, "android-mobile", "arm64-v8a", "/tmp/cache", triggerSilentCheck = false)
        advanceUntilIdle()

        vm.checkAppUpdate(includeIgnored = true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.appUpdateHasAvailable)
        assertEquals("发现新版本 v0.2.0", vm.uiState.value.appUpdateMessage)
        assertNotNull(vm.uiState.value.appUpdateCheckResult?.`package`)

        vm.ignoreAppUpdateVersion("0.2.0")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.appUpdateHasAvailable)
        assertEquals("0.2.0", vm.uiState.value.appUpdateConfig?.ignoredVersion)
        assertEquals("已忽略版本 v0.2.0", vm.uiState.value.appUpdateMessage)

        core.appUpdateCheckResultProvider = { sampleCheckResult(version = "0.1.0", hasUpdate = false, pkg = null) }
        vm.checkAppUpdate(includeIgnored = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.appUpdateHasAvailable)
        assertEquals("当前已是最新版本", vm.uiState.value.appUpdateMessage)
    }

    @Test
    fun downloadReachesReadyWithLocalPathAndSupportsCancelAndReset() = runTest {
        val core = FakeIrisCore()
        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        vm.configureAppUpdateRuntime("0.1.0", 100L, "android-mobile", "arm64-v8a", "/data/cache", triggerSilentCheck = false)
        advanceUntilIdle()

        vm.startAppUpdateDownload()
        assertEquals("当前无可下载安装包", vm.uiState.value.appUpdateMessage)

        core.appUpdateCheckResultProvider = { sampleCheckResult(version = "0.2.0", hasUpdate = true) }
        vm.checkAppUpdate(includeIgnored = true)
        advanceUntilIdle()

        val downloadGate = CompletableDeferred<FfiAppUpdateDownloadStatus>()
        core.appUpdateDownloadDeferred = downloadGate
        core.currentAppUpdateDownloadStatus = FfiAppUpdateDownloadStatus(
            state = "downloading",
            version = "0.2.0",
            packageType = "apk",
            downloadedBytes = 512uL,
            totalBytes = 1024uL,
            percent = 50u,
            speedBytesPerSec = 256uL,
            localPath = null,
            error = null,
        )

        vm.startAppUpdateDownload()
        advanceTimeBy(300)
        runCurrent()
        assertEquals("downloading", vm.uiState.value.appUpdateDownloadStatus?.state)
        assertEquals(50.toUByte(), vm.uiState.value.appUpdateDownloadStatus?.percent)

        val readyStatus = FfiAppUpdateDownloadStatus(
            state = "ready",
            version = "0.2.0",
            packageType = "apk",
            downloadedBytes = 1024uL,
            totalBytes = 1024uL,
            percent = 100u,
            speedBytesPerSec = 0uL,
            localPath = "/data/cache/updates/iris-0.2.0.apk",
            error = null,
        )
        core.currentAppUpdateDownloadStatus = readyStatus
        downloadGate.complete(readyStatus)
        advanceUntilIdle()
        assertEquals("ready", vm.uiState.value.appUpdateDownloadStatus?.state)
        assertEquals("/data/cache/updates/iris-0.2.0.apk", vm.uiState.value.appUpdateDownloadStatus?.localPath)
        assertEquals("安装包校验通过，可立即安装", vm.uiState.value.appUpdateMessage)

        val cancelGate = CompletableDeferred<FfiAppUpdateDownloadStatus>()
        core.appUpdateDownloadDeferred = cancelGate
        core.currentAppUpdateDownloadStatus = readyStatus.copy(state = "downloading", localPath = null, percent = 20u)
        vm.startAppUpdateDownload()
        advanceTimeBy(300)
        runCurrent()
        vm.cancelAppUpdateDownload()
        advanceUntilIdle()
        assertTrue(core.appUpdateDownloadCancelled)
        assertEquals("cancelled", vm.uiState.value.appUpdateDownloadStatus?.state)
        assertEquals("已取消下载", vm.uiState.value.appUpdateMessage)

        vm.resetAppUpdateDownload()
        advanceUntilIdle()
        assertNull(vm.uiState.value.appUpdateDownloadStatus)
        assertNull(vm.uiState.value.appUpdateMessage)
    }
}
