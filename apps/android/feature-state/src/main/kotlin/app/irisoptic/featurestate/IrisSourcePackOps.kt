package app.irisoptic.featurestate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPanQrPollResult
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSourcePackStatus

internal class IrisSourcePackOps(
    private val host: IrisViewModelHost,
) {
    private var panQrPollJob: Job? = null

    private data class SourcePackSnapshot(
        val status: FfiSourcePackStatus,
        val sites: List<FfiSiteDescriptor>?,
        val capabilities: List<FfiPanCapability>,
        val accounts: List<FfiPanAccountSummary>,
        val supportedPanQrIds: List<String>,
    )

    fun restoreCachedSourcePack() {
        runSourcePackAction(refreshSitesOnlyWhenInstalled = true, clearMessageOnStart = false, onSuccessMessage = null) {
            it.restoreCachedSourcePack()
        }
    }

    fun refreshSourcePackState() {
        runSourcePackAction(refreshSitesOnlyWhenInstalled = true, clearMessageOnStart = false, onSuccessMessage = null) { core ->
            val current = core.sourcePackStatus()
            if (current.installed) current else core.restoreCachedSourcePack()
        }
    }

    fun installOrUpdateSourcePack(manifestUrl: String) {
        val trimmed = manifestUrl.trim()
        if (trimmed.isEmpty()) {
            host.updateState { it.copy(sourcePackMessage = "请输入有效的源包 Manifest URL") }
            return
        }
        runSourcePackAction(
            refreshSitesOnlyWhenInstalled = false,
            clearMessageOnStart = true,
            onSuccessMessage = { status -> buildSourcePackMessage("源包已更新", status) },
        ) { it.installOrUpdateSourcePack(trimmed) }
    }

    fun checkSourcePackUpdate() {
        runSourcePackAction(
            refreshSitesOnlyWhenInstalled = false,
            clearMessageOnStart = true,
            onSuccessMessage = { status ->
                if (status.installed) buildSourcePackMessage("已检查更新", status) else "当前未安装源包"
            },
        ) { it.checkSourcePackUpdate() }
    }

    fun uninstallSourcePack() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(sourcePackBusy = true, sourcePackMessage = null) }
            runCatching {
                activeCore.uninstallSourcePack()
                val status = activeCore.sourcePackStatus()
                val sites = activeCore.activeSites()
                val capabilities = runCatching { activeCore.getPanCapabilities() }.getOrDefault(emptyList())
                val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrDefault(emptyList())
                val qrIds = runCatching { activeCore.supportedPanQrIds() }.getOrDefault(emptyList())
                SourcePackSnapshot(status, sites, capabilities, accounts, qrIds)
            }.onSuccess { snap ->
                host.updateState {
                    it.copy(
                        sourcePackStatus = snap.status,
                        sourcePackBusy = false,
                        sourcePackMessage = "已卸载源包",
                        activeSites = snap.sites ?: it.activeSites,
                        panCapabilities = snap.capabilities,
                        panAccounts = snap.accounts,
                        supportedPanQrIds = snap.supportedPanQrIds,
                        panVerifyResults = emptyMap(),
                        detailPanNotice = null,
                        playerPanNotice = null,
                        playerQualityOptions = emptyList(),
                    )
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(sourcePackBusy = false, sourcePackMessage = error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    fun refreshPanAccountsAndCapabilities() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                val caps = runCatching { activeCore.getPanCapabilities() }.getOrDefault(emptyList())
                val accounts = activeCore.listPanAccountSummaries()
                val qrIds = runCatching { activeCore.supportedPanQrIds() }.getOrDefault(emptyList())
                Triple(caps, accounts, qrIds)
            }.onSuccess { (caps, accounts, qrIds) ->
                host.updateState {
                    it.copy(panCapabilities = caps, panAccounts = accounts, supportedPanQrIds = qrIds)
                }
            }.onFailure { error ->
                host.updateState { it.copy(panMessage = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun savePanCreds(panId: String, creds: Map<String, String>) {
        val normalizedId = panId.trim()
        if (normalizedId.isEmpty()) return
        val cleanCreds = creds.filterKeys { it.isNotBlank() }
        if (cleanCreds.isEmpty()) {
            host.updateState { it.copy(panMessage = "请填写有效的网盘凭证字段") }
            return
        }
        // Serialize without logging or surfacing plaintext credentials in UI state.
        val credsJson = IrisViewModelHelpers.encodeFiltersJson(cleanCreds)
        runPanAction(normalizedId) { activeCore ->
            val summary = activeCore.savePanCredsJson(normalizedId, credsJson)
            val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrNull()
            host.updateState { current ->
                val updatedAccounts = accounts ?: upsertAccountSummary(current.panAccounts, summary)
                val hint = summary.maskedHint.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                current.copy(
                    panAccounts = updatedAccounts,
                    panVerifyResults = current.panVerifyResults - normalizedId,
                    panMessage = "已保存 ${summary.panId} 凭证$hint，正在登录校验…",
                )
            }
            val result = activeCore.verifyPanCreds(normalizedId)
            val refreshedAccounts = runCatching { activeCore.listPanAccountSummaries() }.getOrNull()
            val message = formatVerifyMessage(normalizedId, result)
            return@runPanAction { current ->
                current.copy(
                    panBusyIds = current.panBusyIds - normalizedId,
                    panAccounts = refreshedAccounts ?: current.panAccounts,
                    panVerifyResults = current.panVerifyResults + (normalizedId to result),
                    panMessage = message,
                )
            }
        }
    }

    fun deletePanCreds(panId: String) {
        val normalizedId = panId.trim()
        if (normalizedId.isEmpty()) return
        runPanAction(normalizedId) { activeCore ->
            activeCore.deletePanCreds(normalizedId)
            val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrNull()
            return@runPanAction { current ->
                current.copy(
                    panBusyIds = current.panBusyIds - normalizedId,
                    panAccounts = accounts ?: current.panAccounts.filterNot { it.panId == normalizedId },
                    panVerifyResults = current.panVerifyResults - normalizedId,
                    panMessage = "已删除 $normalizedId 凭证",
                )
            }
        }
    }

    fun verifyPanCreds(panId: String) {
        val normalizedId = panId.trim()
        if (normalizedId.isEmpty()) return
        runPanAction(normalizedId) { activeCore ->
            val result = activeCore.verifyPanCreds(normalizedId)
            val refreshedAccounts = runCatching { activeCore.listPanAccountSummaries() }.getOrNull()
            val message = formatVerifyMessage(normalizedId, result)
            return@runPanAction { current ->
                current.copy(
                    panBusyIds = current.panBusyIds - normalizedId,
                    panAccounts = refreshedAccounts ?: current.panAccounts,
                    panVerifyResults = current.panVerifyResults + (normalizedId to result),
                    panMessage = message,
                )
            }
        }
    }

    private fun formatVerifyMessage(normalizedId: String, result: uniffi.iris_ffi.FfiPanVerifyResult): String =
        if (result.valid) {
            val label = result.nickname?.takeIf { it.isNotBlank() } ?: normalizedId
            "校验通过：$label"
        } else {
            result.message?.takeIf { it.isNotBlank() } ?: "校验失败（${result.errorCode ?: "INVALID"}）"
        }

    fun cleanupPanTemp(panId: String) {
        val normalizedId = panId.trim()
        if (normalizedId.isEmpty()) return
        runPanAction(normalizedId) { activeCore ->
            val result = activeCore.cleanupPanTemp(normalizedId)
            val succeeded = result.errorCode.isNullOrBlank()
            val message = if (succeeded) {
                result.message?.takeIf { it.isNotBlank() } ?: "已清理 $normalizedId 临时文件 ${result.deletedCount} 项"
            } else {
                result.message?.takeIf { it.isNotBlank() } ?: "清理失败（${result.errorCode}）"
            }
            val quotaCodes = setOf(IrisUiState.PAN_ERROR_QUOTA_FULL)
            return@runPanAction { current ->
                current.copy(
                    panBusyIds = current.panBusyIds - normalizedId,
                    panMessage = message,
                    detailPanNotice = if (succeeded && isMatchingPanNotice(current.detailPanNotice, normalizedId, quotaCodes)) null else current.detailPanNotice,
                    playerPanNotice = if (succeeded && isMatchingPanNotice(current.playerPanNotice, normalizedId, quotaCodes)) null else current.playerPanNotice,
                )
            }
        }
    }

    fun dismissPanNotice() {
        host.updateState { it.copy(detailPanNotice = null, playerPanNotice = null) }
    }

    fun startPanQrLogin(panId: String) {
        val normalizedId = panId.trim()
        if (normalizedId.isEmpty()) return
        val activeCore = host.core ?: return
        panQrPollJob?.cancel()
        panQrPollJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                it.copy(activePanQrSession = null, panQrState = "loading", panQrMessage = null, panQrNickname = null, panQrBusy = true)
            }
            val session = try {
                activeCore.startPanQrLogin(normalizedId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failPanQr(error)
                return@launch
            }
            host.updateState {
                it.copy(
                    activePanQrSession = session,
                    panQrState = "waiting",
                    panQrMessage = session.tip.takeIf { tip -> tip.isNotBlank() },
                    panQrNickname = null,
                    panQrBusy = false,
                )
            }
            pollPanQrLoop(activeCore, normalizedId, session.sessionId)
        }
    }

    fun cancelPanQrLogin() {
        panQrPollJob?.cancel()
        panQrPollJob = null
        val sessionId = host.currentState.activePanQrSession?.sessionId
        val activeCore = host.core
        clearPanQrUiState()
        if (!sessionId.isNullOrBlank() && activeCore != null) {
            host.scope.launch(host.ioDispatcher) { runCatching { activeCore.cancelPanQrLogin(sessionId) } }
        }
    }

    fun dismissPanQrDialog() {
        val current = host.currentState
        if (current.activePanQrSession != null && current.panQrState in ACTIVE_PAN_QR_STATES) {
            cancelPanQrLogin()
        } else {
            panQrPollJob?.cancel()
            panQrPollJob = null
            clearPanQrUiState()
        }
    }

    private suspend fun pollPanQrLoop(activeCore: FfiIrisCoreInterface, panId: String, sessionId: String) {
        while (currentCoroutineContext().isActive) {
            delay(PAN_QR_POLL_INTERVAL_MS)
            val result = try {
                activeCore.pollPanQrLogin(sessionId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failPanQr(error)
                return
            }
            if (handlePanQrPollResult(activeCore, panId, result)) return
        }
    }

    private fun handlePanQrPollResult(activeCore: FfiIrisCoreInterface, panId: String, result: FfiPanQrPollResult): Boolean {
        return when (result.state) {
            "confirmed" -> {
                val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrNull()
                host.updateState { current ->
                    val updatedAccounts = accounts
                        ?: result.accountSummary?.let { upsertAccountSummary(current.panAccounts, it) }
                        ?: current.panAccounts
                    current.copy(
                        panQrState = "confirmed",
                        panQrNickname = result.nickname,
                        panQrMessage = result.message?.takeIf { it.isNotBlank() } ?: "扫码登录成功",
                        panQrBusy = false,
                        panMessage = "扫码登录成功",
                        panAccounts = updatedAccounts,
                        panVerifyResults = current.panVerifyResults - panId,
                        detailPanNotice = if (isMatchingPanNotice(current.detailPanNotice, panId, AUTH_NOTICE_CODES)) null else current.detailPanNotice,
                        playerPanNotice = if (isMatchingPanNotice(current.playerPanNotice, panId, AUTH_NOTICE_CODES)) null else current.playerPanNotice,
                    )
                }
                verifyPanCreds(panId)
                true
            }
            "expired", "cancelled", "failed" -> {
                val fallback = when (result.state) {
                    "expired" -> "二维码已过期，请刷新重试"
                    "cancelled" -> "已取消扫码登录"
                    else -> "扫码登录失败"
                }
                host.updateState {
                    it.copy(panQrState = result.state, panQrMessage = result.message?.takeIf { m -> m.isNotBlank() } ?: fallback, panQrBusy = false)
                }
                true
            }
            else -> {
                host.updateState { current ->
                    val nextState = if (current.panQrState == "scanned" && result.state == "waiting" && result.message.isNullOrBlank()) {
                        "scanned"
                    } else {
                        result.state
                    }
                    current.copy(
                        panQrState = nextState,
                        panQrMessage = result.message?.takeIf { m -> m.isNotBlank() } ?: current.panQrMessage,
                        panQrNickname = result.nickname ?: current.panQrNickname,
                    )
                }
                false
            }
        }
    }

    private fun failPanQr(error: Throwable) {
        host.updateState {
            it.copy(panQrState = "failed", panQrMessage = error.message ?: error.javaClass.simpleName, panQrBusy = false)
        }
    }

    private fun clearPanQrUiState() {
        host.updateState {
            it.copy(activePanQrSession = null, panQrState = "", panQrMessage = null, panQrNickname = null, panQrBusy = false)
        }
    }

    private fun runSourcePackAction(
        refreshSitesOnlyWhenInstalled: Boolean,
        clearMessageOnStart: Boolean,
        onSuccessMessage: ((FfiSourcePackStatus) -> String?)?,
        block: suspend (FfiIrisCoreInterface) -> FfiSourcePackStatus,
    ) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            host.updateState {
                it.copy(
                    sourcePackBusy = true,
                    sourcePackMessage = if (clearMessageOnStart) null else it.sourcePackMessage,
                )
            }
            runCatching {
                val status = block(activeCore)
                val sites = if (!refreshSitesOnlyWhenInstalled || status.installed) {
                    runCatching { activeCore.activeSites() }.getOrNull()
                } else {
                    null
                }
                val caps = if (status.installed) {
                    runCatching { activeCore.getPanCapabilities() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrDefault(emptyList())
                val qrIds = runCatching { activeCore.supportedPanQrIds() }.getOrDefault(emptyList())
                SourcePackSnapshot(status, sites, caps, accounts, qrIds)
            }.onSuccess { snap ->
                val message = onSuccessMessage?.invoke(snap.status)
                host.updateState {
                    it.copy(
                        sourcePackStatus = snap.status,
                        sourcePackBusy = false,
                        sourcePackMessage = message ?: it.sourcePackMessage,
                        activeSites = snap.sites ?: it.activeSites,
                        panCapabilities = snap.capabilities,
                        panAccounts = snap.accounts,
                        supportedPanQrIds = snap.supportedPanQrIds,
                    )
                }
            }.onFailure { error ->
                val fallbackAccounts = runCatching { activeCore.listPanAccountSummaries() }.getOrDefault(emptyList())
                host.updateState {
                    it.copy(
                        sourcePackBusy = false,
                        panAccounts = fallbackAccounts.ifEmpty { it.panAccounts },
                        sourcePackMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    private fun runPanAction(
        normalizedId: String,
        action: suspend (FfiIrisCoreInterface) -> (IrisUiState) -> IrisUiState,
    ) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(panBusyIds = it.panBusyIds + normalizedId, panMessage = null) }
            runCatching { action(activeCore) }
                .onSuccess { reducer -> host.updateState(reducer) }
                .onFailure { error ->
                    host.updateState {
                        it.copy(
                            panBusyIds = it.panBusyIds - normalizedId,
                            panMessage = error.message ?: error.javaClass.simpleName,
                        )
                    }
                }
        }
    }

    private fun buildSourcePackMessage(prefix: String, status: FfiSourcePackStatus): String {
        val label = status.name.ifBlank { status.packId.ifBlank { "源包" } }
        val versionSuffix = status.version.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        val warning = status.hostVersionWarning?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
        return "$prefix：$label$versionSuffix$warning"
    }

    private fun upsertAccountSummary(
        existing: List<FfiPanAccountSummary>,
        summary: FfiPanAccountSummary,
    ): List<FfiPanAccountSummary> = (existing.filterNot { it.panId == summary.panId } + summary).sortedBy { it.panId }

    private fun isMatchingPanNotice(notice: FfiPanNotice?, panId: String, errorCodes: Set<String>): Boolean =
        notice != null && notice.errorCode in errorCodes && (notice.pan == null || notice.pan == panId)

    companion object {
        internal const val PAN_QR_POLL_INTERVAL_MS = 2_000L
        private val ACTIVE_PAN_QR_STATES = setOf("loading", "waiting", "scanned")
        private val AUTH_NOTICE_CODES = setOf(IrisUiState.PAN_ERROR_AUTH_REQUIRED, IrisUiState.PAN_ERROR_AUTH_EXPIRED)
    }
}
