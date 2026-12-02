package app.irisoptic.featurestate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiSiteDescriptor

internal class IrisPrefsBackupOps(
    private val host: IrisViewModelHost,
) {
    fun updatePlaybackPrefs(transform: (IrisPlaybackPrefs) -> IrisPlaybackPrefs) {
        val prev = host.currentState.playbackPrefs
        val updated = transform(prev).normalized()
        val wasDanmaku = host.currentState.danmakuEnabled
        host.updateState {
            it.copy(
                playbackPrefs = updated,
                danmakuEnabled = updated.danmakuEnabled,
                isLoadingDanmaku = if (!updated.danmakuEnabled) false else it.isLoadingDanmaku,
            )
        }
        val activeCore = host.core
        if (activeCore != null) {
            host.scope.launch(host.ioDispatcher) {
                runCatching {
                    activeCore.setSetting(SETTING_PLAYBACK_PREFS, encodePlaybackPrefsJson(updated))
                    activeCore.setSetting(IrisUiState.SETTING_DANMAKU_ENABLED, updated.danmakuEnabled.toString())
                }
            }
        }
        if (!updated.danmakuEnabled) {
            host.danmakuJob?.cancel()
            return
        }
        val playback = host.currentState.activePlayback
        val detail = host.activePlayerDetail
        val episode = host.activePlayerEpisode
        if (!wasDanmaku && activeCore != null && playback != null && !playback.isLive && detail != null && episode != null && host.currentState.activeDanmakuItems.isEmpty()) {
            fetchDanmakuForPlayback(
                activeCore = activeCore,
                detail = detail,
                episode = episode,
                requestId = playback.requestId,
            )
        }
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        updatePlaybackPrefs { it.copy(danmakuEnabled = enabled) }
    }

    fun setDarkTheme(dark: Boolean) {
        host.updateState {
            it.copy(
                darkTheme = dark,
                statusMessage = if (dark) "已切换至深色影院主题" else "已切换至浅色陶瓷主题",
            )
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSetting(
                    IrisUiState.SETTING_UI_THEME_MODE,
                    if (dark) IrisUiState.THEME_MODE_DARK else IrisUiState.THEME_MODE_LIGHT,
                )
            }
        }
    }

    fun toggleDarkTheme() {
        setDarkTheme(!host.currentState.darkTheme)
    }

    fun reloadActiveDanmaku() {
        val activeCore = host.core ?: return
        val playback = host.currentState.activePlayback ?: return
        val detail = host.activePlayerDetail ?: return
        val episode = host.activePlayerEpisode ?: return
        if (!host.currentState.danmakuEnabled) return
        fetchDanmakuForPlayback(
            activeCore = activeCore,
            detail = detail,
            episode = episode,
            requestId = playback.requestId,
        )
    }

    fun fetchDanmakuForPlayback(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        episode: FfiEpisodeItem,
        requestId: Long,
    ) {
        host.danmakuJob?.cancel()
        if (!host.currentState.danmakuEnabled || detail.title.isBlank()) {
            host.updateState {
                if (it.activePlayback?.requestId == requestId) {
                    it.copy(activeDanmakuItems = emptyList(), isLoadingDanmaku = false)
                } else {
                    it
                }
            }
            return
        }
        host.danmakuJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                if (it.activePlayback?.requestId == requestId) {
                    it.copy(isLoadingDanmaku = true)
                } else {
                    it
                }
            }
            val items = runCatching {
                activeCore.fetchDanmakuByTitle(
                    title = detail.title,
                    episodeName = episode.name,
                    year = detail.year?.takeIf { it.isNotBlank() },
                    directUrl = null,
                )
            }.getOrDefault(emptyList())

            host.updateState { current ->
                if (current.activePlayback?.requestId == requestId && current.danmakuEnabled) {
                    current.copy(
                        activeDanmakuItems = items,
                        isLoadingDanmaku = false,
                    )
                } else if (current.activePlayback?.requestId == requestId) {
                    current.copy(isLoadingDanmaku = false)
                } else {
                    current
                }
            }
        }
    }

    fun benchmarkAllSites() {
        if (host.currentState.siteBenchmarking) return
        val enabledSites = host.currentState.activeSites.filter { it.enabled }
        if (enabledSites.isEmpty()) {
            host.updateState {
                it.copy(
                    siteLatenciesMs = emptyMap(),
                    siteBenchmarking = false,
                    statusMessage = "暂无已启用站点可测速",
                )
            }
            return
        }
        host.benchmarkJob?.cancel()
        host.updateState { it.copy(siteBenchmarking = true, siteLatenciesMs = emptyMap()) }
        host.benchmarkJob = host.scope.launch(host.ioDispatcher) {
            val semaphore = Semaphore(IrisViewModelHelpers.SITE_BENCHMARK_CONCURRENCY)
            try {
                coroutineScope {
                    for (site in enabledSites) {
                        launch {
                            val latency = semaphore.withPermit {
                                measureSiteLatencyMs(site)
                            }
                            host.updateState { current ->
                                current.copy(siteLatenciesMs = current.siteLatenciesMs + (site.key to latency))
                            }
                        }
                    }
                }
                host.updateState {
                    it.copy(
                        siteBenchmarking = false,
                        statusMessage = "已完成 ${enabledSites.size} 个站点测速",
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                host.updateState {
                    it.copy(
                        siteBenchmarking = false,
                        lastError = exception.message ?: "全站测速失败",
                    )
                }
            }
        }
    }

    private suspend fun measureSiteLatencyMs(site: FfiSiteDescriptor): Long {
        val api = site.api.trim()
        if (api.startsWith("http://", ignoreCase = true) || api.startsWith("https://", ignoreCase = true)) {
            val probed = withTimeoutOrNull(IrisViewModelHelpers.SITE_BENCHMARK_TIMEOUT_MS) {
                runCatching {
                    host.probeSiteLatencyMs(api, IrisViewModelHelpers.SITE_BENCHMARK_TIMEOUT_MS.toInt())
                }.getOrNull()
            }
            if (probed != null) return probed.coerceAtLeast(0L)
            return -1L
        }
        val activeCore = host.core ?: return -1L
        val started = host.clockMs()
        val ok = withTimeoutOrNull(IrisViewModelHelpers.SITE_BENCHMARK_TIMEOUT_MS) {
            runCatching { activeCore.siteHome(site.key) }.isSuccess
        } ?: false
        return if (ok) (host.clockMs() - started).coerceAtLeast(1L) else -1L
    }

    fun exportLocalBackup() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.exportLocalBackupJson(host.clockMs())
            }.onSuccess { json ->
                host.updateState {
                    it.copy(
                        lastExportedBackupJson = json,
                        backupStatusMessage = "备份导出成功（${json.length} 字符）",
                        statusMessage = "已导出本地备份",
                    )
                }
            }.onFailure { error ->
                val msg = error.message ?: error.javaClass.simpleName
                host.updateState {
                    it.copy(
                        backupStatusMessage = "导出失败：$msg",
                        lastError = msg,
                    )
                }
            }
        }
    }

    fun restoreLocalBackup(json: String, overwrite: Boolean = true) {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            host.updateState { it.copy(backupStatusMessage = "备份内容不能为空") }
            return
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                val summary = activeCore.restoreLocalBackupJson(trimmed, overwrite)
                val favorites = activeCore.listFavorites(100u)
                val history = activeCore.listWatchHistory(IrisViewModelHelpers.WATCH_HISTORY_LIMIT)
                val persistedSearch = decodeStringListJson(
                    runCatching { activeCore.getSetting(SETTING_SEARCH_HISTORY) }.getOrNull(),
                )
                val coreSearch = activeCore.listSearchHistory(12u)
                val searchHistory = IrisViewModelHelpers.mergeSearchHistory(persistedSearch, coreSearch)
                val playbackPrefs = IrisViewModelHelpers.loadPersistedPlaybackPrefs(activeCore)
                val darkTheme = IrisViewModelHelpers.loadPersistedDarkTheme(activeCore)
                val customLives = decodeCustomLiveChannelsJson(
                    runCatching { activeCore.getSetting(SETTING_CUSTOM_LIVES) }.getOrNull(),
                )
                val mounts = decodeMountsJson(
                    runCatching { activeCore.getSetting(SETTING_USER_MOUNTS) }.getOrNull(),
                )
                val mode = normalizeHomeRecommendMode(activeCore.getHomeRecommendMode())
                RestoredBackupBundle(
                    summary = summary,
                    favorites = favorites,
                    history = history,
                    searchHistory = searchHistory,
                    playbackPrefs = playbackPrefs,
                    darkTheme = darkTheme,
                    customLiveChannels = customLives,
                    userMounts = mounts,
                    homeRecommendMode = mode,
                )
            }.onSuccess { restored ->
                val msg = "恢复成功：收藏 ${restored.summary.favoritesRestored}，历史 ${restored.summary.historyRestored}，搜索 ${restored.summary.searchHistoryRestored}"
                host.updateState {
                    it.copy(
                        favorites = restored.favorites,
                        watchHistory = restored.history,
                        searchHistory = restored.searchHistory,
                        playbackPrefs = restored.playbackPrefs,
                        darkTheme = restored.darkTheme,
                        danmakuEnabled = restored.playbackPrefs.danmakuEnabled,
                        customLiveChannels = restored.customLiveChannels,
                        userMounts = restored.userMounts,
                        homeRecommendMode = restored.homeRecommendMode,
                        backupStatusMessage = msg,
                        statusMessage = msg,
                    )
                }
            }.onFailure { error ->
                val msg = error.message ?: error.javaClass.simpleName
                host.updateState {
                    it.copy(
                        backupStatusMessage = "恢复失败：$msg",
                        lastError = msg,
                    )
                }
            }
        }
    }

    fun addMount(entry: IrisMountEntry) {
        val cleanUrl = entry.url.trim()
        if (cleanUrl.isEmpty()) {
            host.updateState { it.copy(lastError = "挂载地址不能为空") }
            return
        }
        val normalized = entry.copy(
            id = entry.id.trim().ifEmpty { "mount-${host.clockMs()}" },
            name = entry.name.trim().ifEmpty { cleanUrl },
            protocol = entry.protocol.trim().ifEmpty { "webdav" },
            url = cleanUrl,
        )
        val updated = host.currentState.userMounts.filterNot { it.id == normalized.id } + normalized
        host.updateState {
            it.copy(
                userMounts = updated,
                statusMessage = "已保存挂载：${normalized.name}",
            )
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSetting(SETTING_USER_MOUNTS, encodeMountsJson(updated))
            }
        }
    }

    fun removeMount(id: String) {
        val updated = host.currentState.userMounts.filterNot { it.id == id }
        host.updateState {
            it.copy(
                userMounts = updated,
                statusMessage = "已移除挂载",
            )
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSetting(SETTING_USER_MOUNTS, encodeMountsJson(updated))
            }
        }
    }
}
