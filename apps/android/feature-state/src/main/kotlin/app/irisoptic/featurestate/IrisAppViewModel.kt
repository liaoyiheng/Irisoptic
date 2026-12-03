package app.irisoptic.featurestate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiWatchHistoryRecord

class IrisAppViewModel(
    core: FfiIrisCoreInterface?,
    initialError: String? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val httpGetText: suspend (String, Int) -> String = ::defaultHttpGetText,
    private val probeSiteLatencyMs: suspend (String, Int) -> Long? = ::defaultProbeUrlLatencyMs,
    private val lanIpDetector: () -> String = ::detectLocalLanIpv4Address,
    private val webSniffer: (suspend (rawUrl: String, headers: Map<String, String>) -> Pair<String, Map<String, String>>?)? = null,
    coreProvider: (() -> Result<FfiIrisCoreInterface>)? = null,
    private val onReleaseResources: (() -> Unit)? = null,
) : ViewModel() {

    private data class PendingAppUpdateRuntime(
        val versionName: String,
        val versionCode: Long,
        val platform: String,
        val arch: String,
        val cacheDir: String,
        val triggerSilentCheck: Boolean,
    )

    private val coreInitLock = Any()
    private var pendingUpdateRuntime: PendingAppUpdateRuntime? = null

    private val host = IrisViewModelHost(
        core = core,
        initialError = initialError,
        scope = viewModelScope,
        ioDispatcher = ioDispatcher,
        clockMs = clockMs,
        httpGetText = httpGetText,
        probeSiteLatencyMs = probeSiteLatencyMs,
        lanIpDetector = lanIpDetector,
    )

    val uiState: StateFlow<IrisUiState> = host.uiState

    private val searchDetailOps = IrisSearchDetailOps(host)
    private lateinit var tmdbOps: IrisTmdbOps
    private val catalogOps = IrisCatalogOps(
        host = host,
        onLoadTmdbHomeFeed = { tmdbOps.refreshTmdbHomeFeed() },
    )
    private val configBootstrapOps = IrisConfigBootstrapOps(
        host = host,
        onLoadTmdbHomeFeed = { tmdbOps.refreshTmdbHomeFeed() },
        onLoadTmdbCatalogHome = { catalogOps.loadTmdbCatalogHome() },
    )
    private val prefsBackupOps = IrisPrefsBackupOps(host)
    private val liveCastOps = IrisLiveCastOps(host)
    private val sourcePackOps = IrisSourcePackOps(host)
    private val appUpdateOps = IrisAppUpdateOps(host)

    private lateinit var playbackOps: IrisPlaybackOps
    private val playbackRecoveryOps = IrisPlaybackRecoveryOps(
        host = host,
        onLaunchResolvedPlayback = { activeCore, detail, line, lineIndex, episode, episodeIndex, req, statusMsg, switchNotice, resumePos, qualityOptions, panNotice, pan ->
            playbackOps.launchResolvedPlayback(
                activeCore = activeCore,
                detail = detail,
                line = line,
                lineIndex = lineIndex,
                episode = episode,
                episodeIndex = episodeIndex,
                req = req,
                statusMessage = statusMsg,
                playerSwitchNotice = switchNotice,
                resumePositionMs = resumePos,
                qualityOptions = qualityOptions,
                panNotice = panNotice,
                pan = pan,
            )
        },
    )

    init {
        tmdbOps = IrisTmdbOps(
            host = host,
            onRefreshTmdbCatalog = { catalogOps.refreshCatalogAfterConfigSave() },
            onSearch = { query -> searchDetailOps.search(query) },
        )
        playbackOps = IrisPlaybackOps(
            host = host,
            onFindDirectFallbackLine = { activeCore, detail, failedLine, episode ->
                playbackRecoveryOps.findDirectFallbackLine(activeCore, detail, failedLine, episode)
            },
            onFetchDanmaku = { activeCore, detail, episode, requestId ->
                prefsBackupOps.fetchDanmakuForPlayback(activeCore, detail, episode, requestId)
            },
            webSniffer = webSniffer,
        )
        if (core != null) {
            refreshCoreStatus()
            restoreCachedSourcePack()
        } else if (coreProvider != null) {
            viewModelScope.launch(ioDispatcher) {
                val result = coreProvider()
                val createdCore = result.getOrNull()
                if (!isActive) {
                    (createdCore as? AutoCloseable)?.let { runCatching { it.close() } }
                    return@launch
                }
                if (createdCore != null) {
                    val pendingRuntime = synchronized(coreInitLock) {
                        host.core = createdCore
                        pendingUpdateRuntime.also { pendingUpdateRuntime = null }
                    }
                    refreshCoreStatus()
                    restoreCachedSourcePack()
                    pendingRuntime?.let { runtime ->
                        appUpdateOps.configureRuntime(
                            versionName = runtime.versionName,
                            versionCode = runtime.versionCode,
                            platform = runtime.platform,
                            arch = runtime.arch,
                            cacheDir = runtime.cacheDir,
                            triggerSilentCheck = runtime.triggerSilentCheck,
                        )
                    }
                } else {
                    val error = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
                        ?: "Rust 核心未初始化"
                    host.initialError = error
                    host.updateState {
                        it.copy(
                            coreReady = false,
                            coreVersion = "未连接",
                            pingStatus = "不可用",
                            lastError = error,
                        )
                    }
                }
            }
        }
    }

    private val watchHistoryOps = IrisWatchHistoryOps(
        host = host,
        onFindDirectFallbackLine = { activeCore, detail, failedLine, episode ->
            playbackRecoveryOps.findDirectFallbackLine(activeCore, detail, failedLine, episode)
        },
        onLaunchResolvedPlayback = { activeCore, detail, line, lineIndex, episode, episodeIndex, req, statusMsg, switchNotice, resumePos ->
            playbackOps.launchResolvedPlayback(
                activeCore = activeCore,
                detail = detail,
                line = line,
                lineIndex = lineIndex,
                episode = episode,
                episodeIndex = episodeIndex,
                req = req,
                statusMessage = statusMsg,
                playerSwitchNotice = switchNotice,
                resumePositionMs = resumePos,
            )
        },
    )

    fun discoverCastDevices() = liveCastOps.discoverCastDevices()

    fun castCurrent(device: FfiDlnaDevice, playbackUrl: String? = null) =
        liveCastOps.castCurrent(device, playbackUrl)

    fun reportPlaybackStarted(requestId: Long, candidateId: String?, startupLatencyMs: Long) =
        playbackOps.reportPlaybackStarted(requestId, candidateId, startupLatencyMs)

    fun selectTab(tab: NavTab) {
        host.updateState { it.copy(selectedTab = tab) }
    }

    fun clearStatusMessage() {
        host.updateState { it.copy(statusMessage = null) }
    }

    fun refreshCoreStatus() = configBootstrapOps.refreshCoreStatus()

    fun updatePlaybackPrefs(transform: (IrisPlaybackPrefs) -> IrisPlaybackPrefs) =
        prefsBackupOps.updatePlaybackPrefs(transform)

    fun setDarkTheme(dark: Boolean) = prefsBackupOps.setDarkTheme(dark)

    fun toggleDarkTheme() = prefsBackupOps.toggleDarkTheme()

    fun refreshLocalLanAddress() = configBootstrapOps.refreshLocalLanAddress()

    fun setHomeRecommendMode(mode: String) = catalogOps.setHomeRecommendMode(mode)

    fun saveTmdbConfig(
        apiKey: String,
        region: String,
        apiBaseUrl: String,
        imageBaseUrl: String,
    ) = tmdbOps.saveTmdbConfig(apiKey, region, apiBaseUrl, imageBaseUrl)

    fun testTmdbConnection(
        apiKey: String,
        region: String,
        apiBaseUrl: String,
        imageBaseUrl: String,
    ) = tmdbOps.testTmdbConnection(apiKey, region, apiBaseUrl, imageBaseUrl)

    fun refreshTmdbHomeFeed() = tmdbOps.refreshTmdbHomeFeed()

    fun refreshTmdbCatalogHome() = catalogOps.loadTmdbCatalogHome()

    fun openTmdbCatalogPreset(categoryId: String, sortValue: String = "") =
        catalogOps.openTmdbCatalogPreset(categoryId, sortValue)

    fun openTmdbDetail(mediaType: String, tmdbId: Long) =
        tmdbOps.openTmdbDetail(mediaType, tmdbId)

    fun openTmdbDetailFromCard(card: FfiMediaCard) =
        tmdbOps.openTmdbDetailFromCard(card)

    fun selectTmdbSeason(seasonNumber: Int) = tmdbOps.selectTmdbSeason(seasonNumber)

    fun goBackOrCloseTmdbDetail(): Boolean = tmdbOps.goBackOrCloseTmdbDetail()

    fun closeTmdbDetail() = tmdbOps.closeTmdbDetail()

    fun searchFromTmdbDetail(query: String) = tmdbOps.searchFromTmdbDetail(query)

    fun selectCategory(categoryId: String) = catalogOps.selectCategory(categoryId)

    fun updateFilter(groupKey: String, optionValue: String) =
        catalogOps.updateFilter(groupKey, optionValue)

    fun clearFilters() = catalogOps.clearFilters()

    fun loadMoreCatalog() = catalogOps.loadMoreCatalog()

    fun updateSearchQuery(query: String) = searchDetailOps.updateSearchQuery(query)

    fun search(keyword: String) = searchDetailOps.search(keyword)

    fun clearSearchHistory() = searchDetailOps.clearSearchHistory()

    fun openDetail(siteKey: String, itemId: String) = searchDetailOps.openDetail(siteKey, itemId)

    fun selectDetailLine(lineIndex: Int) = searchDetailOps.selectDetailLine(lineIndex)

    fun reprobeActiveLines() = searchDetailOps.reprobeActiveLines()

    fun closeDetail() = searchDetailOps.closeDetail()

    fun setDanmakuEnabled(enabled: Boolean) = prefsBackupOps.setDanmakuEnabled(enabled)

    fun reloadActiveDanmaku() = prefsBackupOps.reloadActiveDanmaku()

    fun toggleFavorite(detail: FfiMediaDetail) = searchDetailOps.toggleFavorite(detail)

    fun removeFavorite(key: FfiMediaKey) = searchDetailOps.removeFavorite(key)

    fun clearWatchHistory() = watchHistoryOps.clearWatchHistory()

    fun reportPlaybackProgress(positionMs: Long, durationMs: Long, force: Boolean = false) =
        watchHistoryOps.reportPlaybackProgress(positionMs, durationMs, force)

    fun resumeWatchHistory(record: FfiWatchHistoryRecord) =
        watchHistoryOps.resumeWatchHistory(record)

    fun deleteWatchHistoryItem(siteKey: String, itemId: String) =
        watchHistoryOps.deleteWatchHistoryItem(siteKey, itemId)

    fun saveSkipIntroOutro(introMs: Long, outroMs: Long) =
        watchHistoryOps.saveSkipIntroOutro(introMs, outroMs)

    fun shouldSkipOutro(positionMs: Long, durationMs: Long): Boolean =
        watchHistoryOps.shouldSkipOutro(positionMs, durationMs)

    fun playNextEpisode(): Boolean = playbackOps.playNextEpisode()

    fun playEpisode(detail: FfiMediaDetail, line: FfiPlayLine, episode: FfiEpisodeItem) =
        playbackOps.playEpisode(detail, line, episode)

    fun tryAutoFallbackNextLine(errorDetail: String): Boolean =
        playbackRecoveryOps.tryAutoFallbackNextLine(errorDetail)

    fun tryRecoverPlaybackError(
        errorDetail: String,
        currentPositionMs: Long = host.lastObservedPlaybackPositionMs,
    ): Boolean = playbackRecoveryOps.tryRecoverPlaybackError(errorDetail, currentPositionMs)

    fun switchPlayerLineAndEpisode(lineIndex: Int, episodeIndex: Int) =
        playbackOps.switchPlayerLineAndEpisode(lineIndex, episodeIndex)

    fun selectPlayerQuality(option: FfiQualityOption) =
        playbackOps.selectPlayerQuality(option)

    fun clearPlayerSwitchNotice() = playbackOps.clearPlayerSwitchNotice()

    fun launchDirectPlayback(title: String, url: String) =
        playbackOps.launchDirectPlayback(title, url)

    fun closePlayback() = playbackOps.closePlayback()

    fun previewConfig(input: String) = configBootstrapOps.previewConfig(input)

    fun importAndActivateConfig(input: String, customName: String? = null) =
        configBootstrapOps.importAndActivateConfig(input, customName)

    fun switchConfig(configId: String) = configBootstrapOps.switchConfig(configId)

    fun loadLiveChannels(sourceUrl: String? = null) = liveCastOps.loadLiveChannels(sourceUrl)

    fun selectLiveGroup(index: Int) = liveCastOps.selectLiveGroup(index)

    fun addCustomLiveChannel(name: String, url: String) =
        liveCastOps.addCustomLiveChannel(name, url)

    fun removeCustomLiveChannel(url: String) = liveCastOps.removeCustomLiveChannel(url)

    fun playLiveChannel(
        name: String,
        url: String,
        group: String = "",
        headers: Map<String, String> = emptyMap(),
    ) = liveCastOps.playLiveChannel(name, url, group, headers)

    fun benchmarkAllSites() = prefsBackupOps.benchmarkAllSites()

    fun exportLocalBackup() = prefsBackupOps.exportLocalBackup()

    fun restoreLocalBackup(json: String, overwrite: Boolean = true) =
        prefsBackupOps.restoreLocalBackup(json, overwrite)

    fun addMount(entry: IrisMountEntry) = prefsBackupOps.addMount(entry)

    fun removeMount(id: String) = prefsBackupOps.removeMount(id)

    fun setSiteEnabled(siteKey: String, enabled: Boolean) =
        configBootstrapOps.setSiteEnabled(siteKey, enabled)

    fun restoreCachedSourcePack() = sourcePackOps.restoreCachedSourcePack()

    fun refreshSourcePackState() = sourcePackOps.refreshSourcePackState()

    fun installOrUpdateSourcePack(manifestUrl: String) =
        sourcePackOps.installOrUpdateSourcePack(manifestUrl)

    fun checkSourcePackUpdate() = sourcePackOps.checkSourcePackUpdate()

    fun uninstallSourcePack() = sourcePackOps.uninstallSourcePack()

    fun refreshPanAccountsAndCapabilities() = sourcePackOps.refreshPanAccountsAndCapabilities()

    fun savePanCreds(panId: String, creds: Map<String, String>) =
        sourcePackOps.savePanCreds(panId, creds)

    fun deletePanCreds(panId: String) = sourcePackOps.deletePanCreds(panId)

    fun verifyPanCreds(panId: String) = sourcePackOps.verifyPanCreds(panId)

    fun cleanupPanTemp(panId: String) = sourcePackOps.cleanupPanTemp(panId)

    fun dismissPanNotice() = sourcePackOps.dismissPanNotice()

    fun startPanQrLogin(panId: String) = sourcePackOps.startPanQrLogin(panId)

    fun cancelPanQrLogin() = sourcePackOps.cancelPanQrLogin()

    fun dismissPanQrDialog() = sourcePackOps.dismissPanQrDialog()

    fun runDemoResolvePlay(testUrl: String = DEFAULT_DEMO_PLAY_URL) =
        configBootstrapOps.runDemoResolvePlay(testUrl)

    fun configureAppUpdateRuntime(
        versionName: String,
        versionCode: Long,
        platform: String,
        arch: String,
        cacheDir: String,
        triggerSilentCheck: Boolean = true,
    ) {
        synchronized(coreInitLock) {
            if (host.core == null) {
                pendingUpdateRuntime = PendingAppUpdateRuntime(
                    versionName = versionName,
                    versionCode = versionCode,
                    platform = platform,
                    arch = arch,
                    cacheDir = cacheDir,
                    triggerSilentCheck = triggerSilentCheck,
                )
            }
        }
        appUpdateOps.configureRuntime(
            versionName = versionName,
            versionCode = versionCode,
            platform = platform,
            arch = arch,
            cacheDir = cacheDir,
            triggerSilentCheck = triggerSilentCheck,
        )
    }

    fun refreshAppUpdateConfig() = appUpdateOps.refreshAppUpdateConfig()

    fun saveAppUpdateConfig(manifestUrl: String, mirrorUrls: List<String>) =
        appUpdateOps.saveAppUpdateConfig(manifestUrl, mirrorUrls)

    fun checkAppUpdate(includeIgnored: Boolean = true) =
        appUpdateOps.checkAppUpdate(includeIgnored)

    fun ignoreAppUpdateVersion(version: String) =
        appUpdateOps.ignoreAppUpdateVersion(version)

    fun startAppUpdateDownload() = appUpdateOps.startAppUpdateDownload()

    fun cancelAppUpdateDownload() = appUpdateOps.cancelAppUpdateDownload()

    fun resetAppUpdateDownload() = appUpdateOps.resetAppUpdateDownload()

    fun reportAppUpdateInstallMessage(message: String) =
        appUpdateOps.reportInstallMessage(message)

    override fun onCleared() {
        super.onCleared()
        appUpdateOps.clear()
        host.onCleared()
        onReleaseResources?.invoke()
    }

    companion object {
        const val DEFAULT_DEMO_PLAY_URL = "https://example.com/irisoptic/demo/master.m3u8"
        const val MAX_AUTO_SWITCH_ATTEMPTS = 3
        val DEFAULT_LINE_PROBE_MAX_LINES: UInt = IrisViewModelHelpers.DEFAULT_LINE_PROBE_MAX_LINES

        internal fun buildLineProbeCacheKey(detail: FfiMediaDetail): String =
            IrisViewModelHelpers.buildLineProbeCacheKey(detail)

        internal fun selectPreferredLineIndex(
            lines: List<FfiPlayLine>,
            probeMap: Map<String, FfiLineProbeStatus>,
            currentIndex: Int = 0,
        ): Int = IrisViewModelHelpers.selectPreferredLineIndex(lines, probeMap, currentIndex)

        internal fun parseBooleanSetting(raw: String, default: Boolean): Boolean =
            IrisViewModelHelpers.parseBooleanSetting(raw, default)

        fun matchEpisodeIndexForLine(
            line: FfiPlayLine,
            targetEpisodeName: String,
            fallbackIndex: Int = 0,
        ): Int = IrisViewModelHelpers.matchEpisodeIndexForLine(line, targetEpisodeName, fallbackIndex)

        internal fun encodeFiltersJson(filters: Map<String, String>): String =
            IrisViewModelHelpers.encodeFiltersJson(filters)

        fun factory(
            webSnifferHandle: AndroidWebSnifferHandle? = null,
            coreProvider: () -> Result<FfiIrisCoreInterface>,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return IrisAppViewModel(
                    core = null,
                    webSniffer = webSnifferHandle?.let { handle ->
                        { rawUrl, headers -> handle.sniff(rawUrl, headers) }
                    },
                    coreProvider = coreProvider,
                    onReleaseResources = webSnifferHandle?.let { handle -> { handle.release() } },
                ) as T
            }
        }
    }
}
