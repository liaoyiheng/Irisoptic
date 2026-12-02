package app.irisoptic.featurestate

import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSourcePackStatus

internal class IrisConfigBootstrapOps(
    private val host: IrisViewModelHost,
    private val onLoadTmdbHomeFeed: () -> Unit,
    private val onLoadTmdbCatalogHome: () -> Unit,
) {
    private sealed interface ImportUrlOrTextOutcome {
        data class SourcePack(
            val status: FfiSourcePackStatus,
            val sites: List<FfiSiteDescriptor>?,
            val capabilities: List<FfiPanCapability>,
            val accounts: List<FfiPanAccountSummary>,
            val supportedPanQrIds: List<String>,
        ) : ImportUrlOrTextOutcome

        data class TvboxConfig(val bundle: ImportedConfigBundle) : ImportUrlOrTextOutcome
    }
    fun refreshCoreStatus() {
        val activeCore = host.core
        if (activeCore == null) {
            host.updateState {
                it.copy(
                    coreReady = false,
                    coreVersion = "未连接",
                    pingStatus = "不可用",
                    lastError = host.initialError ?: "Rust 核心未初始化",
                )
            }
            return
        }
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                val version = activeCore.coreVersion()
                val pong = activeCore.ping()
                val mode = normalizeHomeRecommendMode(activeCore.getHomeRecommendMode())
                val tmdbConfig = runCatching { activeCore.getTmdbConfig().toState() }
                    .getOrDefault(TmdbConfigState())
                val configs = activeCore.listConfigs()
                val sites = activeCore.activeSites()
                val history = activeCore.listWatchHistory(IrisViewModelHelpers.WATCH_HISTORY_LIMIT)
                val favorites = activeCore.listFavorites(100u)
                val persistedSearch = decodeStringListJson(
                    runCatching { activeCore.getSetting(SETTING_SEARCH_HISTORY) }.getOrNull(),
                )
                val coreSearch = activeCore.listSearchHistory(12u)
                val searchHistory = IrisViewModelHelpers.mergeSearchHistory(persistedSearch, coreSearch)
                val playbackPrefs = IrisViewModelHelpers.loadPersistedPlaybackPrefs(activeCore)
                val darkTheme = IrisViewModelHelpers.loadPersistedDarkTheme(activeCore)
                val customLiveChannels = decodeCustomLiveChannelsJson(
                    runCatching { activeCore.getSetting(SETTING_CUSTOM_LIVES) }.getOrNull(),
                )
                val userMounts = decodeMountsJson(
                    runCatching { activeCore.getSetting(SETTING_USER_MOUNTS) }.getOrNull(),
                )
                val activeConfigId = configs.firstOrNull { it.active }?.id ?: configs.firstOrNull()?.id
                val liveSources = activeConfigId?.let { id ->
                    decodeLiveSourcesJson(
                        runCatching { activeCore.getSetting("$SETTING_CONFIG_LIVES_PREFIX$id") }.getOrNull(),
                    )
                }.orEmpty()
                val localLanAddress = runCatching { host.lanIpDetector() }.getOrDefault("")
                BootstrapSnapshot(
                    version = version,
                    pong = pong,
                    mode = mode,
                    tmdbConfig = tmdbConfig,
                    configs = configs,
                    sites = sites,
                    history = history,
                    favorites = favorites,
                    searchHistory = searchHistory,
                    playbackPrefs = playbackPrefs,
                    darkTheme = darkTheme,
                    customLiveChannels = customLiveChannels,
                    liveSources = liveSources,
                    userMounts = userMounts,
                    localLanAddress = localLanAddress,
                )
            }.onSuccess { snap ->
                host.updateState {
                    it.copy(
                        coreReady = true,
                        coreVersion = snap.version,
                        pingStatus = snap.pong,
                        homeRecommendMode = snap.mode,
                        tmdbConfig = snap.tmdbConfig,
                        tmdbMissingKey = !snap.tmdbConfig.isConfigured,
                        configs = snap.configs,
                        activeSites = snap.sites,
                        watchHistory = snap.history,
                        favorites = snap.favorites,
                        searchHistory = snap.searchHistory,
                        danmakuEnabled = snap.playbackPrefs.danmakuEnabled,
                        playbackPrefs = snap.playbackPrefs,
                        darkTheme = snap.darkTheme,
                        customLiveChannels = snap.customLiveChannels,
                        liveSources = snap.liveSources,
                        userMounts = snap.userMounts,
                        localLanAddress = snap.localLanAddress,
                        lastError = null,
                    )
                }
                if (snap.mode == IrisUiState.HOME_MODE_TMDB) {
                    onLoadTmdbHomeFeed()
                }
                onLoadTmdbCatalogHome()
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        coreReady = false,
                        pingStatus = "异常",
                        lastError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun refreshLocalLanAddress() {
        host.scope.launch(host.ioDispatcher) {
            val detected = runCatching { host.lanIpDetector() }.getOrDefault("")
            host.updateState { it.copy(localLanAddress = detected) }
        }
    }

    fun previewConfig(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            host.updateState { it.copy(configImportError = "请输入有效的配置 URL 或 JSON 文本") }
            return
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(isImportingConfig = true, configImportError = null) }
            runCatching {
                if (trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    activeCore.previewConfigUrl(trimmed)
                } else {
                    activeCore.previewConfigText("local://manual", trimmed)
                }
            }.onSuccess { candidate ->
                host.updateState {
                    it.copy(
                        isImportingConfig = false,
                        configCandidatePreview = candidate,
                        configImportError = null,
                    )
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isImportingConfig = false,
                        configCandidatePreview = null,
                        configImportError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun importAndActivateConfig(input: String, customName: String? = null) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            host.updateState { it.copy(configImportError = "请输入有效的配置 URL 或 JSON 文本") }
            return
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(isImportingConfig = true, configImportError = null) }
            runCatching {
                val now = host.clockMs()
                val configId = "cfg-$now"
                val isHttpUrl = trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                val resolvedName = customName?.takeIf { it.isNotBlank() }
                    ?: if (isHttpUrl) {
                        trimmed.substringAfter("://").substringBefore("/").ifBlank { "自定义配置" }
                    } else {
                        "本地导入配置"
                    }
                if (isHttpUrl) {
                    val outcome = activeCore.importConfigOrSourcePackUrl(configId, resolvedName, trimmed, now)
                    if (outcome.isSourcePack) {
                        val status = outcome.sourcePackStatus ?: activeCore.sourcePackStatus()
                        val sites = runCatching { activeCore.activeSites() }.getOrNull()
                        val caps = if (status.installed) {
                            runCatching { activeCore.getPanCapabilities() }.getOrDefault(emptyList())
                        } else {
                            emptyList()
                        }
                        val accounts = runCatching { activeCore.listPanAccountSummaries() }.getOrDefault(emptyList())
                        val qrIds = runCatching { activeCore.supportedPanQrIds() }.getOrDefault(emptyList())
                        return@runCatching ImportUrlOrTextOutcome.SourcePack(status, sites, caps, accounts, qrIds)
                    }
                    val lives = outcome.configCandidate?.lives.orEmpty()
                        .map { IrisLiveSourceEntry(it.name, it.url, it.epg) }
                    val persistedId = outcome.configRecord?.id ?: configId
                    val persistedName = outcome.configRecord?.name?.takeIf { it.isNotBlank() } ?: resolvedName
                    persistLivesAndBuildBundle(activeCore, persistedId, persistedName, lives)
                } else {
                    val candidate = activeCore.previewConfigText("local://manual", trimmed)
                    activeCore.activateConfig(configId, resolvedName, candidate, now)
                    val lives = candidate.lives.map { IrisLiveSourceEntry(it.name, it.url, it.epg) }
                    persistLivesAndBuildBundle(activeCore, configId, resolvedName, lives)
                }
            }.onSuccess { outcome ->
                when (outcome) {
                    is ImportUrlOrTextOutcome.SourcePack -> {
                        val label = outcome.status.name.ifBlank { outcome.status.packId.ifBlank { "源包" } }
                        val ver = outcome.status.version.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                        val warn = outcome.status.hostVersionWarning?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                        host.updateState {
                            it.copy(
                                isImportingConfig = false,
                                configCandidatePreview = null,
                                configImportError = null,
                                sourcePackStatus = outcome.status,
                                sourcePackMessage = "已导入源包：$label$ver$warn",
                                activeSites = outcome.sites ?: it.activeSites,
                                panCapabilities = outcome.capabilities,
                                panAccounts = outcome.accounts,
                                supportedPanQrIds = outcome.supportedPanQrIds,
                            )
                        }
                    }
                    is ImportUrlOrTextOutcome.TvboxConfig -> {
                        val bundle = outcome.bundle
                        host.updateState {
                            it.copy(
                                isImportingConfig = false,
                                configCandidatePreview = null,
                                configImportError = null,
                                configs = bundle.configs,
                                activeSites = bundle.sites,
                                liveSources = bundle.lives,
                                liveGroups = emptyList(),
                                selectedLiveGroupIndex = 0,
                                liveEpgGuide = null,
                                liveError = null,
                                statusMessage = "已导入并启用配置：${bundle.configName}",
                            )
                        }
                    }
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isImportingConfig = false,
                        configImportError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    private fun persistLivesAndBuildBundle(
        activeCore: FfiIrisCoreInterface,
        configId: String,
        configName: String,
        lives: List<IrisLiveSourceEntry>,
    ): ImportUrlOrTextOutcome.TvboxConfig {
        runCatching {
            activeCore.setSetting(
                "$SETTING_CONFIG_LIVES_PREFIX$configId",
                encodeLiveSourcesJson(lives),
            )
        }
        val configs = activeCore.listConfigs()
        val sites = activeCore.activeSites()
        return ImportUrlOrTextOutcome.TvboxConfig(ImportedConfigBundle(configName, configs, sites, lives))
    }

    fun switchConfig(configId: String) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.switchActiveConfig(configId)
                val configs = activeCore.listConfigs()
                val sites = activeCore.activeSites()
                val lives = decodeLiveSourcesJson(
                    runCatching { activeCore.getSetting("$SETTING_CONFIG_LIVES_PREFIX$configId") }.getOrNull(),
                )
                Triple(configs, sites, lives)
            }.onSuccess { (configs, sites, lives) ->
                host.updateState {
                    it.copy(
                        configs = configs,
                        activeSites = sites,
                        liveSources = lives,
                        liveGroups = emptyList(),
                        selectedLiveGroupIndex = 0,
                        liveEpgGuide = null,
                        liveError = null,
                        statusMessage = "已切换配置",
                    )
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun setSiteEnabled(siteKey: String, enabled: Boolean) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSiteEnabled(siteKey, enabled)
                activeCore.activeSites()
            }.onSuccess { sites ->
                host.updateState { it.copy(activeSites = sites) }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun runDemoResolvePlay(testUrl: String) {
        val activeCore = host.core
        if (activeCore == null) {
            host.updateState {
                it.copy(lastError = host.initialError ?: "Rust 核心未初始化，无法执行 demoResolvePlay")
            }
            return
        }
        if (host.currentState.isResolvingDemo) return
        host.updateState { it.copy(isResolvingDemo = true, lastError = null) }
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                val mediaKey = FfiMediaKey(
                    configId = "demo-config",
                    siteKey = "demo-site",
                    itemId = "demo-item",
                )
                activeCore.demoResolvePlay(
                    mediaKey = mediaKey,
                    episodeKey = "ep-1",
                    lineKey = "line-default",
                    testUrl = testUrl,
                )
            }.onSuccess { req ->
                host.updateState {
                    it.copy(
                        isResolvingDemo = false,
                        demoPlayResult = DemoPlayResult(
                            url = req.url,
                            episodeKey = req.episodeKey,
                            lineKey = req.lineKey,
                            formatHint = req.formatHint,
                            requestGeneration = req.requestGeneration,
                        ),
                        lastError = null,
                    )
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isResolvingDemo = false,
                        lastError = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }
}
