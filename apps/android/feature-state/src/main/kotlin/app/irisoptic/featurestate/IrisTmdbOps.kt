package app.irisoptic.featurestate

import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiTmdbConfig

internal class IrisTmdbOps(
    private val host: IrisViewModelHost,
    private val onRefreshTmdbCatalog: () -> Unit,
    private val onSearch: (String) -> Unit,
) {
    fun saveTmdbConfig(
        apiKey: String,
        region: String,
        apiBaseUrl: String,
        imageBaseUrl: String,
    ) {
        val activeCore = host.core ?: return
        val language = host.currentState.tmdbConfig.language.ifBlank { TMDB_DEFAULT_LANGUAGE }
        val requestConfig = FfiTmdbConfig(
            apiKey = apiKey.trim(),
            region = region.trim(),
            language = language,
            apiBaseUrl = apiBaseUrl.trim(),
            imageBaseUrl = imageBaseUrl.trim(),
        )
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setTmdbConfig(requestConfig)
                runCatching { activeCore.getTmdbConfig().toState() }
                    .getOrDefault(requestConfig.toState())
            }.onSuccess { saved ->
                val configured = saved.isConfigured
                host.updateState { current ->
                    current.copy(
                        tmdbConfig = saved,
                        tmdbMissingKey = !configured,
                        tmdbTestResult = null,
                        tmdbHomeFeed = if (configured) current.tmdbHomeFeed else TmdbHomeFeedState(),
                        tmdbHomeError = if (configured) current.tmdbHomeError else null,
                        catalogItems = if (configured) current.catalogItems else emptyList(),
                        catalogError = if (configured) current.catalogError else null,
                        statusMessage = if (configured) "已保存 TMDB 配置" else "已清除 TMDB API Key",
                    )
                }
                if (configured) {
                    if (host.currentState.homeRecommendMode == IrisUiState.HOME_MODE_TMDB) {
                        refreshTmdbHomeFeed()
                    }
                    onRefreshTmdbCatalog()
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = cleanTmdbErrorMessage(error)) }
            }
        }
    }

    fun testTmdbConnection(
        apiKey: String,
        region: String,
        apiBaseUrl: String,
        imageBaseUrl: String,
    ) {
        val activeCore = host.core ?: return
        val language = host.currentState.tmdbConfig.language.ifBlank { TMDB_DEFAULT_LANGUAGE }
        val overrideConfig = FfiTmdbConfig(
            apiKey = apiKey.trim(),
            region = region.trim(),
            language = language,
            apiBaseUrl = apiBaseUrl.trim(),
            imageBaseUrl = imageBaseUrl.trim(),
        )
        host.tmdbTestJob?.cancel()
        host.tmdbTestJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(tmdbTesting = true, tmdbTestResult = null) }
            runCatching {
                activeCore.testTmdbConnection(overrideConfig)
            }.onSuccess { result ->
                host.updateState {
                    it.copy(
                        tmdbTesting = false,
                        tmdbTestResult = result.toUi(),
                    )
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        tmdbTesting = false,
                        tmdbTestResult = TmdbTestUiResult(
                            ok = false,
                            message = cleanTmdbErrorMessage(error),
                            latencyMs = 0L,
                        ),
                    )
                }
            }
        }
    }

    fun refreshTmdbHomeFeed() {
        val activeCore = host.core ?: return
        host.tmdbHomeJob?.cancel()
        host.tmdbHomeJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(tmdbHomeLoading = true, tmdbHomeError = null) }
            runCatching {
                parseTmdbHomeFeedJson(activeCore.tmdbHomeFeedJson())
            }.onSuccess { feed ->
                host.updateState {
                    it.copy(
                        tmdbHomeLoading = false,
                        tmdbHomeFeed = feed,
                        tmdbHomeError = null,
                        tmdbMissingKey = false,
                    )
                }
            }.onFailure { error ->
                val missing = isTmdbKeyMissingError(error)
                host.updateState {
                    it.copy(
                        tmdbHomeLoading = false,
                        tmdbHomeError = cleanTmdbErrorMessage(error),
                        tmdbMissingKey = missing,
                    )
                }
            }
        }
    }

    fun openTmdbDetail(mediaType: String, tmdbId: Long) {
        val cleanType = mediaType.trim().lowercase()
        if ((cleanType != "movie" && cleanType != "tv") || tmdbId <= 0L) {
            host.updateState { it.copy(lastError = "无效的 TMDB 作品标识：$mediaType:$tmdbId") }
            return
        }
        loadTmdbDetailInternal(mediaType = cleanType, tmdbId = tmdbId, pushToHistory = true)
    }

    fun openTmdbDetailFromCard(card: FfiMediaCard) {
        val parsed = parseTmdbItemId(card.mediaKey.itemId)
        if (parsed == null) {
            host.updateState { it.copy(lastError = "无法解析 TMDB 作品标识：${card.mediaKey.itemId}") }
            return
        }
        openTmdbDetail(parsed.first, parsed.second)
    }

    fun selectTmdbSeason(seasonNumber: Int) {
        val detail = host.currentState.tmdbDetail ?: return
        if (detail.mediaType != "tv") return
        host.updateState { it.copy(selectedTmdbSeasonNumber = seasonNumber) }
        loadTmdbSeasonDetail(detail.tmdbId, seasonNumber)
    }

    fun goBackOrCloseTmdbDetail(): Boolean {
        val current = host.currentState
        if (!current.tmdbDetailOpen) return false
        val previous = current.tmdbDetailHistory.lastOrNull()
        if (previous == null) {
            closeTmdbDetail()
            return true
        }
        host.updateState { it.copy(tmdbDetailHistory = current.tmdbDetailHistory.dropLast(1)) }
        loadTmdbDetailInternal(
            mediaType = previous.first,
            tmdbId = previous.second,
            pushToHistory = false,
        )
        return true
    }

    fun closeTmdbDetail() {
        host.tmdbDetailJob?.cancel()
        host.tmdbSeasonJob?.cancel()
        host.tmdbCollectionJob?.cancel()
        host.updateState {
            it.copy(
                tmdbDetailOpen = false,
                tmdbDetailLoading = false,
                tmdbDetailError = null,
                tmdbDetail = null,
                tmdbDetailHistory = emptyList(),
                selectedTmdbSeasonNumber = null,
                tmdbSeasonLoading = false,
                tmdbSeasonDetail = null,
                tmdbCollectionDetail = null,
            )
        }
    }

    fun searchFromTmdbDetail(query: String) {
        val trimmed = query.trim()
        closeTmdbDetail()
        host.updateState { it.copy(selectedTab = NavTab.Search, searchQuery = trimmed) }
        onSearch(trimmed)
    }

    private fun loadTmdbDetailInternal(
        mediaType: String,
        tmdbId: Long,
        pushToHistory: Boolean,
    ) {
        val activeCore = host.core ?: return
        host.tmdbDetailJob?.cancel()
        host.tmdbSeasonJob?.cancel()
        host.tmdbCollectionJob?.cancel()

        val current = host.currentState
        val previous = current.tmdbDetail
        val nextHistory = if (
            pushToHistory &&
            current.tmdbDetailOpen &&
            previous != null &&
            (previous.mediaType != mediaType || previous.tmdbId != tmdbId)
        ) {
            current.tmdbDetailHistory + (previous.mediaType to previous.tmdbId)
        } else {
            current.tmdbDetailHistory
        }

        host.updateState {
            it.copy(
                tmdbDetailOpen = true,
                tmdbDetailLoading = true,
                tmdbDetailError = null,
                tmdbDetail = null,
                tmdbDetailHistory = nextHistory,
                selectedTmdbSeasonNumber = null,
                tmdbSeasonLoading = false,
                tmdbSeasonDetail = null,
                tmdbCollectionDetail = null,
            )
        }

        host.tmdbDetailJob = host.scope.launch(host.ioDispatcher) {
            runCatching {
                parseTmdbDetailJson(activeCore.tmdbDetailJson(mediaType, tmdbId.toULong()))
            }.onSuccess { detail ->
                val defaultSeason = if (detail.mediaType == "tv") {
                    (detail.seasons.firstOrNull { it.seasonNumber > 0 } ?: detail.seasons.firstOrNull())?.seasonNumber
                } else {
                    null
                }
                host.updateState {
                    it.copy(
                        tmdbDetailLoading = false,
                        tmdbDetail = detail,
                        tmdbDetailError = null,
                        tmdbMissingKey = false,
                        selectedTmdbSeasonNumber = defaultSeason,
                    )
                }
                if (defaultSeason != null) {
                    loadTmdbSeasonDetail(detail.tmdbId, defaultSeason)
                }
                val collectionId = detail.collectionId
                if (collectionId != null && collectionId > 0L) {
                    loadTmdbCollectionDetail(collectionId)
                }
            }.onFailure { error ->
                val missing = isTmdbKeyMissingError(error)
                host.updateState {
                    it.copy(
                        tmdbDetailLoading = false,
                        tmdbDetailError = cleanTmdbErrorMessage(error),
                        tmdbMissingKey = missing || it.tmdbMissingKey,
                    )
                }
            }
        }
    }

    private fun loadTmdbSeasonDetail(seriesId: Long, seasonNumber: Int) {
        val activeCore = host.core ?: return
        host.tmdbSeasonJob?.cancel()
        host.tmdbSeasonJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(tmdbSeasonLoading = true, tmdbSeasonDetail = null) }
            runCatching {
                parseTmdbSeasonDetailJson(
                    activeCore.tmdbSeasonDetailJson(seriesId.toULong(), seasonNumber.toUInt()),
                )
            }.onSuccess { season ->
                host.updateState { current ->
                    val activeDetail = current.tmdbDetail
                    if (
                        current.tmdbDetailOpen &&
                        activeDetail?.tmdbId == seriesId &&
                        current.selectedTmdbSeasonNumber == seasonNumber
                    ) {
                        current.copy(tmdbSeasonLoading = false, tmdbSeasonDetail = season)
                    } else {
                        current.copy(tmdbSeasonLoading = false)
                    }
                }
            }.onFailure {
                host.updateState { it.copy(tmdbSeasonLoading = false) }
            }
        }
    }

    private fun loadTmdbCollectionDetail(collectionId: Long) {
        val activeCore = host.core ?: return
        host.tmdbCollectionJob?.cancel()
        host.tmdbCollectionJob = host.scope.launch(host.ioDispatcher) {
            runCatching {
                parseTmdbCollectionDetailJson(
                    activeCore.tmdbCollectionDetailJson(collectionId.toULong()),
                )
            }.onSuccess { collection ->
                host.updateState { current ->
                    if (current.tmdbDetailOpen && current.tmdbDetail?.collectionId == collectionId) {
                        current.copy(tmdbCollectionDetail = collection)
                    } else {
                        current
                    }
                }
            }
        }
    }
}
