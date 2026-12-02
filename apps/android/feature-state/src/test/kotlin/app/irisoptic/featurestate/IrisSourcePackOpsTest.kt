package app.irisoptic.featurestate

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
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiImportUrlOutcome
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanCleanupResult
import uniffi.iris_ffi.FfiPanFieldSchema
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPanQrPollResult
import uniffi.iris_ffi.FfiPanQrSession
import uniffi.iris_ffi.FfiPanVerifyResult
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSourcePackDetailOutcome
import uniffi.iris_ffi.FfiSourcePackPlayOutcome
import uniffi.iris_ffi.FfiSourcePackStatus
import uniffi.iris_ffi.FfiSourceProtocol

@OptIn(ExperimentalCoroutinesApi::class)
class IrisSourcePackOpsTest {

    private fun testSite(key: String, name: String): FfiSiteDescriptor = FfiSiteDescriptor(
        key = key,
        name = name,
        rawType = 1,
        protocol = FfiSourceProtocol.CMS_JSON,
        api = "https://example.com/$key",
        playUrl = null,
        ext = null,
        searchable = true,
        quickSearch = true,
        filterable = false,
        changeable = true,
        enabled = true,
        supportReason = null,
        jar = null,
        playerType = null,
        timeoutSec = null,
        click = null,
    )

    private fun testPanCapability(id: String, name: String): FfiPanCapability = FfiPanCapability(
        id = id,
        name = name,
        fields = listOf(
            FfiPanFieldSchema(
                key = "cookie",
                label = "Cookie",
                fieldType = "secret",
                required = true,
                placeholder = "请输入 Cookie",
                helpText = "仅加密保存在本地",
            ),
        ),
        supportsCleanup = true,
    )

    @Test
    fun installUpdateCheckAndUninstallSourcePackUpdatesSitesAndPanCapabilities() = runTest {
        val core = FakeIrisCore(sites = listOf(testSite("legacy", "旧站点")))
        val v2Site = testSite("sp-quark-1", "源包站1")
        core.updatedSourcePackSites = listOf(v2Site)
        core.panCapabilitiesList = listOf(testPanCapability("quark", "夸克网盘"))
        core.installedSourcePackStatus = FfiSourcePackStatus(
            installed = true,
            manifestUrl = "https://example.com/manifest.json",
            packId = "irisoptic-sources",
            name = "Irisoptic Sources",
            version = "2.1.0",
            sitesVersion = "2026.12.02",
            enabledSiteCount = 1u,
            hostApiVersion = 2u,
            minHostVersion = "0.1.0",
            hostVersionWarning = null,
            updatedAtMs = 2000L,
            lastError = null,
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertEquals(1, core.restoreCachedCallCount)
        assertFalse(vm.uiState.value.sourcePackStatus?.installed ?: true)

        vm.installOrUpdateSourcePack("https://example.com/manifest.json")
        advanceUntilIdle()
        val installedState = vm.uiState.value
        assertFalse(installedState.sourcePackBusy)
        assertEquals("2.1.0", installedState.sourcePackStatus?.version)
        assertEquals(listOf("sp-quark-1"), installedState.activeSites.map { it.key })
        assertEquals(listOf("quark"), installedState.panCapabilities.map { it.id })
        assertTrue(installedState.sourcePackMessage?.contains("2.1.0") == true)

        core.installedSourcePackStatus = installedState.sourcePackStatus?.copy(version = "2.2.0")
        vm.checkSourcePackUpdate()
        advanceUntilIdle()
        assertEquals(1, core.checkUpdateCallCount)
        assertEquals("2.2.0", vm.uiState.value.sourcePackStatus?.version)

        vm.uninstallSourcePack()
        advanceUntilIdle()
        val uninstalledState = vm.uiState.value
        assertEquals(1, core.uninstallCallCount)
        assertFalse(uninstalledState.sourcePackStatus?.installed ?: true)
        assertEquals(listOf("quark"), uninstalledState.panCapabilities.map { it.id })
        assertEquals(listOf("legacy"), uninstalledState.activeSites.map { it.key })
    }

    @Test
    fun restoreCachedSourcePackOnStartupRefreshesSitesAndPanState() = runTest {
        val core = FakeIrisCore()
        val restoredSite = testSite("sp-cached", "缓存站点")
        core.updatedSourcePackSites = listOf(restoredSite)
        core.panCapabilitiesList = listOf(testPanCapability("uc", "UC网盘"))
        core.panCredsStore["uc"] = "{\"cookie\":\"secret-token\"}"
        core.cachedSourcePackStatus = FfiSourcePackStatus(
            installed = true,
            manifestUrl = "https://example.com/manifest.json",
            packId = "irisoptic-sources",
            name = "Irisoptic Sources",
            version = "2.0.1",
            sitesVersion = "2026.12.01",
            enabledSiteCount = 1u,
            hostApiVersion = 2u,
            minHostVersion = "0.1.0",
            hostVersionWarning = null,
            updatedAtMs = 1500L,
            lastError = null,
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.sourcePackStatus?.installed == true)
        assertEquals(listOf("sp-cached"), state.activeSites.map { it.key })
        assertEquals(listOf("uc"), state.panCapabilities.map { it.id })
        assertEquals(listOf("uc"), state.panAccounts.map { it.panId })
    }

    @Test
    fun panCredentialSaveVerifyDeleteAndCleanupWorkWithoutLeakingPlaintext() = runTest {
        val core = FakeIrisCore()
        core.verifyResultsByPan["quark"] = FfiPanVerifyResult(
            valid = true,
            nickname = "影迷用户",
            isVip = true,
            vipExpireAt = "2027-01-01",
            usedBytes = 1024uL,
            totalBytes = 10240uL,
            errorCode = null,
            message = null,
        )
        core.cleanupResultsByPan["quark"] = FfiPanCleanupResult(
            deletedCount = 5uL,
            freedBytes = 4096uL,
            errorCode = null,
            message = "已清理 5 个临时文件",
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        val secretValue = "very-secret-cookie-value-9988"
        vm.savePanCreds("quark", mapOf("cookie" to secretValue))
        advanceUntilIdle()

        assertEquals(1, core.savedPanCredsCalls.size)
        assertEquals("quark", core.savedPanCredsCalls[0].first)
        assertEquals("{\"cookie\":\"$secretValue\"}", core.savedPanCredsCalls[0].second)
        val afterSave = vm.uiState.value
        assertFalse("quark" in afterSave.panBusyIds)
        assertEquals(1, afterSave.panAccounts.size)
        assertEquals("quark", afterSave.panAccounts[0].panId)
        assertFalse(afterSave.panMessage.orEmpty().contains(secretValue))
        assertFalse(afterSave.statusMessage.orEmpty().contains(secretValue))
        assertFalse(afterSave.lastError.orEmpty().contains(secretValue))

        vm.verifyPanCreds("quark")
        advanceUntilIdle()
        val afterVerify = vm.uiState.value
        assertEquals(true, afterVerify.panVerifyResults["quark"]?.valid)
        assertEquals("影迷用户", afterVerify.panVerifyResults["quark"]?.nickname)

        vm.deletePanCreds("quark")
        advanceUntilIdle()
        val afterDelete = vm.uiState.value
        assertEquals(listOf("quark"), core.deletedPanIds)
        assertTrue(afterDelete.panAccounts.isEmpty())
        assertNull(afterDelete.panVerifyResults["quark"])
    }

    @Test
    fun siteDetailRichCarriesPartialLinesAndPanAuthRequiredNotice() = runTest {
        val core = FakeIrisCore()
        val normalLine = FfiPlayLine(
            key = "line-http",
            name = "直连线路",
            episodes = listOf(FfiEpisodeItem("ep-1", "第1集", "https://example.com/1.m3u8")),
        )
        val detail = FfiMediaDetail(
            mediaKey = FfiMediaKey("cfg", "sp-site", "item-pan"),
            title = "云盘测试影片",
            posterUrl = null,
            remarks = "4K",
            year = "2026",
            area = "CN",
            actors = null,
            director = null,
            description = "desc",
            lines = listOf(normalLine),
        )
        val authNotice = FfiPanNotice(
            errorCode = IrisUiState.PAN_ERROR_AUTH_REQUIRED,
            pan = "quark",
            message = "请先配置夸克网盘 Cookie",
        )
        core.detailRichByKey["sp-site::item-pan"] = FfiSourcePackDetailOutcome(
            detail = detail,
            panNotice = authNotice,
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.openDetail("sp-site", "item-pan")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("云盘测试影片", state.detail?.title)
        assertEquals(1, state.detail?.lines?.size)
        assertEquals(authNotice, state.detailPanNotice)

        vm.dismissPanNotice()
        assertNull(vm.uiState.value.detailPanNotice)
    }

    @Test
    fun resolveEpisodeRichPropagatesMultiQualityOptionsAndQuotaFullCleanup() = runTest {
        val core = FakeIrisCore()
        val ep = FfiEpisodeItem("ep-1", "第1集", "token-1")
        val directLine = FfiPlayLine("line-direct-4k", "夸克原画", listOf(ep))
        val quotaLine = FfiPlayLine("line-quota", "夸克备用", listOf(ep))
        val detail = sampleDetail(listOf(directLine, quotaLine))

        val qualityOptions = listOf(
            FfiQualityOption(
                quality = "4k",
                label = "4K 原画",
                url = "https://cdn.example.com/4k.mp4",
                format = "mp4",
                adaptive = false,
            ),
            FfiQualityOption(
                quality = "1080",
                label = "1080P 超清",
                url = "https://cdn.example.com/1080p.mp4",
                format = "mp4",
                adaptive = false,
            ),
        )
        core.playRichByLineKey["line-direct-4k"] = FfiSourcePackPlayOutcome(
            outcome = FfiResolveOutcome.Direct(
                FfiPlayRequest(
                    mediaKey = detail.mediaKey,
                    episodeKey = ep.key,
                    lineKey = directLine.key,
                    url = "https://cdn.example.com/4k.mp4",
                    headers = emptyList(),
                    subtitles = emptyList(),
                    startPositionMs = 0uL,
                    formatHint = "mp4",
                    requestGeneration = 1uL,
                    danmakuUrl = null,
                    formatHintOverride = null,
                ),
            ),
            qualityOptions = qualityOptions,
            panNotice = null,
            pan = "quark",
        )

        val quotaNotice = FfiPanNotice(
            errorCode = IrisUiState.PAN_ERROR_QUOTA_FULL,
            pan = "quark",
            message = "网盘空间已满，请清理临时转存目录",
        )
        core.playRichByLineKey["line-quota"] = FfiSourcePackPlayOutcome(
            outcome = FfiResolveOutcome.Unsupported("网盘容量不足"),
            qualityOptions = emptyList(),
            panNotice = quotaNotice,
            pan = "quark",
        )
        core.cleanupResultsByPan["quark"] = FfiPanCleanupResult(
            deletedCount = 4uL,
            freedBytes = 2048uL,
            errorCode = null,
            message = "清理完成，释放 2KB",
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.playEpisode(detail, directLine, ep)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.activePlayback)
        assertEquals(qualityOptions, vm.uiState.value.playerQualityOptions)
        assertNull(vm.uiState.value.playerPanNotice)

        vm.playEpisode(detail, quotaLine, ep)
        advanceUntilIdle()
        assertEquals(quotaNotice, vm.uiState.value.playerPanNotice)
        assertTrue(vm.uiState.value.playerQualityOptions.isEmpty())

        vm.cleanupPanTemp("quark")
        advanceUntilIdle()
        assertNull(vm.uiState.value.playerPanNotice)
        assertEquals("清理完成，释放 2KB", vm.uiState.value.panMessage)
    }

    @Test
    fun importAndActivateConfigAutoDetectsSourcePackManifestUrl() = runTest {
        val core = FakeIrisCore()
        val manifestUrl = "https://example.com/manifest.json"
        val packStatus = FfiSourcePackStatus(
            installed = true, manifestUrl = manifestUrl, packId = "irisoptic-sources",
            name = "Irisoptic Sources", version = "2.3.0", sitesVersion = "2026.12.02",
            enabledSiteCount = 1u, hostApiVersion = 2u, minHostVersion = "0.1.0",
            hostVersionWarning = null, updatedAtMs = 3000L, lastError = null,
        )
        core.updatedSourcePackSites = listOf(testSite("sp-auto", "自动识别站点"))
        core.panCapabilitiesList = listOf(testPanCapability("quark", "夸克网盘"))
        core.panCredsStore["quark"] = "{\"cookie\":\"k\"}"
        core.supportedPanQrIdsList = listOf("quark", "uc")
        core.importUrlOutcomesByUrl[manifestUrl] = FfiImportUrlOutcome(
            isSourcePack = true, configRecord = null, configCandidate = null, sourcePackStatus = packStatus,
        )

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.importAndActivateConfig(manifestUrl)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, core.importUrlCalls.size)
        assertTrue(state.configs.isEmpty())
        assertEquals("2.3.0", state.sourcePackStatus?.version)
        assertEquals(listOf("sp-auto"), state.activeSites.map { it.key })
        assertEquals(listOf("quark"), state.panCapabilities.map { it.id })
        assertEquals(listOf("quark"), state.panAccounts.map { it.panId })
        assertEquals(listOf("quark", "uc"), state.supportedPanQrIds)
        assertNull(state.configImportError)
        assertTrue(state.sourcePackMessage?.contains("2.3.0") == true)
    }

    @Test
    fun panQrLoginPollsEvery2sUntilConfirmedAndClearsAuthNotices() = runTest {
        val core = FakeIrisCore()
        core.supportedPanQrIdsList = listOf("quark")
        core.qrSessionByPan["quark"] = FfiPanQrSession("qr-1", "quark", "https://qr.test/1", 21u, "10".repeat(220) + "1", 180uL, "请用夸克扫码")
        core.qrPollQueueBySession["qr-1"] = ArrayDeque(
            listOf(
                FfiPanQrPollResult("qr-1", "quark", "waiting", null, "等待扫码", null),
                FfiPanQrPollResult("qr-1", "quark", "confirmed", "扫码影迷", "登录成功", FfiPanAccountSummary("quark", true, listOf("cookie"), "qr****ok")),
            ),
        )
        core.detailRichByKey["sp::item-1"] = FfiSourcePackDetailOutcome(
            detail = sampleDetail(emptyList()),
            panNotice = FfiPanNotice(IrisUiState.PAN_ERROR_AUTH_REQUIRED, "quark", "请先扫码登录"),
        )
        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.openDetail("sp", "item-1")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.detailPanNotice)

        vm.startPanQrLogin("quark")
        runCurrent()
        assertEquals("waiting", vm.uiState.value.panQrState)
        assertEquals("qr-1", vm.uiState.value.activePanQrSession?.sessionId)

        advanceTimeBy(2_000L); runCurrent()
        assertEquals("waiting", vm.uiState.value.panQrState)

        advanceTimeBy(2_000L); runCurrent()
        val state = vm.uiState.value
        assertEquals("confirmed", state.panQrState)
        assertEquals("扫码影迷", state.panQrNickname)
        assertEquals("登录成功", state.panQrMessage)
        assertEquals(true, state.panVerifyResults["quark"]?.valid)
        assertEquals("校验通过：测试用户", state.panMessage)
        assertEquals(listOf("quark"), state.panAccounts.map { it.panId })
        assertNull(state.detailPanNotice)
    }

    @Test
    fun cancelPanQrLoginStopsPollingAndClearsSession() = runTest {
        val core = FakeIrisCore()
        core.qrSessionByPan["uc"] = FfiPanQrSession("qr-uc", "uc", "https://qr.test/uc", 21u, "1".repeat(441), 180uL, "请用UC扫码")
        core.qrPollQueueBySession["qr-uc"] = ArrayDeque(listOf(FfiPanQrPollResult("qr-uc", "uc", "waiting", null, null, null)))

        val vm = IrisAppViewModel(core, ioDispatcher = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.startPanQrLogin("uc")
        runCurrent()
        assertEquals("waiting", vm.uiState.value.panQrState)

        vm.cancelPanQrLogin()
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals(listOf("qr-uc"), core.cancelledQrSessionIds)
        assertNull(state.activePanQrSession)
        assertEquals("", state.panQrState)
        assertNull(state.panQrMessage)
        assertNull(state.panQrNickname)
        assertFalse(state.panQrBusy)
    }
}
