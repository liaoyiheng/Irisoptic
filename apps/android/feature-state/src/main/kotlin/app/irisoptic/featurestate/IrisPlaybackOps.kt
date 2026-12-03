package app.irisoptic.featurestate

import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiHeaderEntry
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiWatchHistoryRecord
import uniffi.iris_ffi.InternalException

internal class IrisPlaybackOps(
    private val host: IrisViewModelHost,
    private val onFindDirectFallbackLine: suspend (
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        failedLine: FfiPlayLine,
        episode: FfiEpisodeItem,
    ) -> ResolvedFallbackLine?,
    private val onFetchDanmaku: (
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        episode: FfiEpisodeItem,
        requestId: Long,
    ) -> Unit,
    private val webSniffer: (suspend (rawUrl: String, headers: Map<String, String>) -> Pair<String, Map<String, String>>?)? = null,
) {
    fun reportPlaybackStarted(requestId: Long, candidateId: String?, startupLatencyMs: Long) {
        decodeCandidateKey(candidateId) ?: return
        val activeCore = host.core ?: return
        if (host.currentState.activePlayback?.matches(requestId, candidateId) != true) return
        val checkedCandidateId = candidateId ?: return
        val latencyMs = startupLatencyMs.coerceIn(0, UInt.MAX_VALUE.toLong()).toUInt()
        val checkedAtMs = host.clockMs()
        host.scope.launch(host.ioDispatcher) {
            try {
                activeCore.reportPlaybackVerified(checkedCandidateId, latencyMs, checkedAtMs)
                host.updateState { current ->
                    val playback = current.activePlayback
                    if (playback != null && playback.matches(requestId, checkedCandidateId)) {
                        current.copy(activePlayback = playback.copy(verifiedStartupLatencyMs = latencyMs))
                    } else {
                        current
                    }
                }
            } catch (exception: InternalException) {
                host.updateState { current ->
                    if (current.activePlayback?.matches(requestId, checkedCandidateId) == true) {
                        current.copy(lastError = exception.message ?: "起播上报失败")
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun playNextEpisode(): Boolean {
        val state = host.currentState
        if (state.activePlayback?.isLive == true) return false
        val lines = state.activePlayerLines
        val lineIndex = state.activePlayerLineIndex
        val line = lines.getOrNull(lineIndex) ?: return false
        val nextEpisodeIndex = host.activePlayerEpisodeIndex + 1
        if (nextEpisodeIndex !in line.episodes.indices) return false
        switchPlayerLineAndEpisode(lineIndex = lineIndex, episodeIndex = nextEpisodeIndex)
        return true
    }

    fun playEpisode(detail: FfiMediaDetail, line: FfiPlayLine, episode: FfiEpisodeItem) {
        val activeCore = host.core ?: return
        if (host.currentState.isResolvingEpisode) return
        val activeSite = host.currentState.activeSites.firstOrNull { it.key == detail.mediaKey.siteKey }
        if (activeSite?.isUnplayableSite() == true) {
            host.updateState {
                it.copy(
                    isResolvingEpisode = false,
                    statusMessage = "该站暂不可用",
                    playerSwitchNotice = "该站暂不可用",
                )
            }
            return
        }
        val initialLineIndex = detail.lines.indexOfFirst { it.key == line.key }.coerceAtLeast(0)
        val initialEpisodeIndex = line.episodes.indexOfFirst {
            it.key == episode.key || it.name == episode.name
        }.coerceAtLeast(0)
        host.activePlayerDetail = detail
        host.activePlayerEpisodeIndex = initialEpisodeIndex
        host.resetPlaybackRecoveryTracking(initialLineIndex, line.key)

        host.playbackJob?.cancel()
        host.playbackJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                it.copy(
                    isResolvingEpisode = true,
                    playerPanNotice = null,
                    playerQualityOptions = emptyList(),
                    playerFailedQualityUrls = emptySet(),
                    playerActivePanId = null,
                )
            }
            runCatching {
                activeCore.resolveEpisodeRich(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = line.key,
                    episode = episode,
                )
            }.onSuccess { richOutcome ->
                val panNotice = richOutcome.panNotice
                val qualityOptions = richOutcome.qualityOptions
                val pan = richOutcome.pan
                when (val outcome = richOutcome.outcome) {
                    is FfiResolveOutcome.Direct -> {
                        val resolvedReq = selectPreferredQualityRequest(
                            activeCore = activeCore,
                            req = outcome.request,
                            qualityOptions = qualityOptions,
                            pan = pan,
                        )
                        launchResolvedPlayback(
                            activeCore = activeCore,
                            detail = detail,
                            line = line,
                            lineIndex = initialLineIndex,
                            episode = episode,
                            episodeIndex = initialEpisodeIndex,
                            req = resolvedReq,
                            statusMessage = null,
                            playerSwitchNotice = null,
                            qualityOptions = qualityOptions,
                            panNotice = panNotice,
                            pan = pan,
                        )
                    }

                    is FfiResolveOutcome.NeedsParser -> handleNeedsParserOutcome(
                        activeCore = activeCore,
                        detail = detail,
                        line = line,
                        lineIndex = initialLineIndex,
                        episode = episode,
                        episodeIndex = initialEpisodeIndex,
                        outcome = outcome,
                        siteExt = activeSite?.ext,
                        qualityOptions = qualityOptions,
                        panNotice = panNotice,
                        pan = pan,
                    )

                    is FfiResolveOutcome.Unsupported -> handleUnsupportedOutcome(
                        activeCore = activeCore,
                        detail = detail,
                        line = line,
                        episode = episode,
                        outcome = outcome,
                        qualityOptions = qualityOptions,
                        panNotice = panNotice,
                        pan = pan,
                    )
                }
            }.onFailure { error ->
                host.sessionFailedSiteKeys.add(detail.mediaKey.siteKey)
                host.updateState {
                    it.copy(
                        isResolvingEpisode = false,
                        statusMessage = "解析失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    private suspend fun handleNeedsParserOutcome(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        line: FfiPlayLine,
        lineIndex: Int,
        episode: FfiEpisodeItem,
        episodeIndex: Int,
        outcome: FfiResolveOutcome.NeedsParser,
        siteExt: String?,
        qualityOptions: List<FfiQualityOption>,
        panNotice: FfiPanNotice?,
        pan: String?,
    ) {
        val fallback = onFindDirectFallbackLine(activeCore, detail, line, episode)
        if (fallback != null) {
            host.triedPlayerLineIndices.add(fallback.lineIndex)
            host.triedPlayerLineKeys.add(fallback.line.key)
            val fallbackNotice = "原线路需解析，已自动切换直连线路：${fallback.line.name}"
            launchResolvedPlayback(
                activeCore = activeCore,
                detail = detail,
                line = fallback.line,
                lineIndex = fallback.lineIndex,
                episode = fallback.episode,
                episodeIndex = fallback.episodeIndex,
                req = fallback.request,
                statusMessage = fallbackNotice,
                playerSwitchNotice = fallbackNotice,
            )
            return
        }
        val sniffer = webSniffer
        if (sniffer == null) {
            val hint = if (detail.lines.size > 1) {
                "该集需要解析器处理，其他线路暂无直连源：${outcome.rawUrl}"
            } else {
                "该集需要解析器处理：${outcome.rawUrl}"
            }
            finishResolveWithNotice(panNotice, qualityOptions, pan, hint)
            return
        }
        val rawUrl = outcome.rawUrl
        val headersMap = outcome.headers.associate { it.name to it.value }
        host.updateState { it.copy(statusMessage = "正在通过 WebView 嗅探解析播放源…") }
        val sniffed = runCatching { sniffer(rawUrl, headersMap) }.getOrNull()
        if (sniffed == null) {
            val hint = if (detail.lines.size > 1) {
                "该集需要解析器处理，且 WebView 嗅探无果，其他线路暂无直连源：$rawUrl"
            } else {
                "该集需要解析器处理，且 WebView 嗅探无果：$rawUrl"
            }
            finishResolveWithNotice(panNotice, qualityOptions, pan, hint)
            return
        }
        val (sniffedUrl, sniffedHeaders) = sniffed
        val finalSniffHeaders = ensurePlayRefererHeader(
            headers = sniffedHeaders,
            fallbackPageUrl = rawUrl,
            siteExt = siteExt,
            streamUrl = sniffedUrl,
        )
        val sniffedReq = FfiPlayRequest(
            mediaKey = detail.mediaKey,
            episodeKey = episode.key,
            lineKey = line.key,
            url = sniffedUrl,
            headers = finalSniffHeaders.map { (k, v) -> FfiHeaderEntry(name = k, value = v) },
            subtitles = emptyList(),
            startPositionMs = 0uL,
            formatHint = null,
            requestGeneration = host.nextPlaybackRequestId().toULong(),
            danmakuUrl = null,
            formatHintOverride = null,
        )
        host.updateState { it.copy(statusMessage = "WebView 嗅探成功，正在起播…") }
        launchResolvedPlayback(
            activeCore = activeCore,
            detail = detail,
            line = line,
            lineIndex = lineIndex,
            episode = episode,
            episodeIndex = episodeIndex,
            req = sniffedReq,
            statusMessage = null,
            playerSwitchNotice = null,
            qualityOptions = qualityOptions,
            panNotice = panNotice,
            pan = pan,
        )
    }

    private suspend fun handleUnsupportedOutcome(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        line: FfiPlayLine,
        episode: FfiEpisodeItem,
        outcome: FfiResolveOutcome.Unsupported,
        qualityOptions: List<FfiQualityOption>,
        panNotice: FfiPanNotice?,
        pan: String?,
    ) {
        if (panNotice?.errorCode != "SITE_UNAVAILABLE") {
            finishResolveWithNotice(panNotice, qualityOptions, pan, "暂不支持播放：${outcome.reason}")
            return
        }
        val fallback = onFindDirectFallbackLine(activeCore, detail, line, episode)
        if (fallback == null) {
            finishResolveWithNotice(panNotice, qualityOptions, pan, "该源暂不可用")
            return
        }
        host.triedPlayerLineIndices.add(fallback.lineIndex)
        host.triedPlayerLineKeys.add(fallback.line.key)
        val noticeText = "该源暂不可用，已切换"
        launchResolvedPlayback(
            activeCore = activeCore,
            detail = detail,
            line = fallback.line,
            lineIndex = fallback.lineIndex,
            episode = fallback.episode,
            episodeIndex = fallback.episodeIndex,
            req = fallback.request,
            statusMessage = noticeText,
            playerSwitchNotice = noticeText,
        )
    }

    private fun finishResolveWithNotice(
        panNotice: FfiPanNotice?,
        qualityOptions: List<FfiQualityOption>,
        pan: String?,
        statusMessage: String,
    ) {
        host.updateState {
            it.copy(
                isResolvingEpisode = false,
                playerPanNotice = panNotice,
                playerQualityOptions = qualityOptions,
                playerFailedQualityUrls = emptySet(),
                playerActivePanId = normalizePanId(pan),
                statusMessage = statusMessage,
            )
        }
    }

    fun switchPlayerLineAndEpisode(lineIndex: Int, episodeIndex: Int) {
        val activeCore = host.core ?: return
        val state = host.currentState
        val detail = host.activePlayerDetail ?: state.detail ?: return
        val lines = state.activePlayerLines.ifEmpty { detail.lines }
        val line = lines.getOrNull(lineIndex) ?: return
        val episode = line.episodes.getOrNull(episodeIndex) ?: return

        host.resetPlaybackRecoveryTracking(lineIndex, line.key)
        host.activePlayerEpisodeIndex = episodeIndex

        val lineLabel = line.name.ifBlank { "线路${lineIndex + 1}" }
        host.updateState {
            it.copy(
                isResolvingEpisode = true,
                playerPanNotice = null,
                playerQualityOptions = emptyList(),
                playerFailedQualityUrls = emptySet(),
                playerActivePanId = null,
                playerSwitchNotice = "正在切换至「$lineLabel」· ${episode.name}...",
            )
        }

        host.playbackJob?.cancel()
        host.playbackJob = host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.resolveEpisodeRich(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = line.key,
                    episode = episode,
                )
            }.onSuccess { richOutcome ->
                val panNotice = richOutcome.panNotice
                val qualityOptions = richOutcome.qualityOptions
                val pan = richOutcome.pan
                when (val outcome = richOutcome.outcome) {
                    is FfiResolveOutcome.Direct -> {
                        val resolvedReq = selectPreferredQualityRequest(
                            activeCore = activeCore,
                            req = outcome.request,
                            qualityOptions = qualityOptions,
                            pan = pan,
                        )
                        launchResolvedPlayback(
                            activeCore = activeCore,
                            detail = detail,
                            line = line,
                            lineIndex = lineIndex,
                            episode = episode,
                            episodeIndex = episodeIndex,
                            req = resolvedReq,
                            statusMessage = null,
                            playerSwitchNotice = null,
                            qualityOptions = qualityOptions,
                            panNotice = panNotice,
                            pan = pan,
                        )
                    }

                    is FfiResolveOutcome.NeedsParser -> {
                        host.updateState {
                            it.copy(
                                isResolvingEpisode = false,
                                playerPanNotice = panNotice,
                                playerQualityOptions = qualityOptions,
                                playerFailedQualityUrls = emptySet(),
                                playerActivePanId = normalizePanId(pan),
                                playerSwitchNotice = "线路「$lineLabel」需解析器处理，请切换其他线路",
                            )
                        }
                    }

                    is FfiResolveOutcome.Unsupported -> {
                        host.updateState {
                            it.copy(
                                isResolvingEpisode = false,
                                playerPanNotice = panNotice,
                                playerQualityOptions = qualityOptions,
                                playerFailedQualityUrls = emptySet(),
                                playerActivePanId = normalizePanId(pan),
                                playerSwitchNotice = "线路「$lineLabel」暂不支持播放：${outcome.reason}",
                            )
                        }
                    }
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isResolvingEpisode = false,
                        playerSwitchNotice = "切换线路失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun selectPlayerQuality(option: FfiQualityOption) {
        val state = host.currentState
        val currentPlayback = state.activePlayback ?: return
        if (option.url.isBlank()) return

        val panId = normalizePanId(state.playerActivePanId)
        val activeCore = host.core
        if (activeCore != null && panId != null && option.quality.isNotBlank() && !option.quality.equals("unknown", ignoreCase = true)) {
            val preferredQuality = option.quality.trim().lowercase()
            host.scope.launch(host.ioDispatcher) {
                runCatching {
                    activeCore.setSetting("android_preferred_quality_$panId", preferredQuality)
                }
            }
        }

        if (option.url == currentPlayback.url) return

        val resumeMs = if (!currentPlayback.isLive && host.lastObservedPlaybackPositionMs > 2_000L) {
            host.lastObservedPlaybackPositionMs
        } else {
            currentPlayback.startPositionMs
        }
        host.midPlaybackRefreshAttempts = 0
        val requestId = host.nextPlaybackRequestId()
        host.updateState { current ->
            val playback = current.activePlayback ?: return@updateState current
            current.copy(
                activePlayback = playback.copy(
                    url = option.url,
                    startPositionMs = resumeMs,
                    effectiveStartMs = resumeMs,
                    requestId = requestId,
                    verifiedStartupLatencyMs = null,
                ),
                playerSwitchNotice = "已切换至「${option.label}」",
            )
        }
    }

    fun clearPlayerSwitchNotice() {
        if (host.currentState.playerSwitchNotice != null) {
            host.updateState { it.copy(playerSwitchNotice = null) }
        }
    }

    fun launchResolvedPlayback(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        line: FfiPlayLine,
        lineIndex: Int,
        episode: FfiEpisodeItem,
        episodeIndex: Int,
        req: FfiPlayRequest,
        statusMessage: String?,
        playerSwitchNotice: String?,
        resumePositionMs: Long? = null,
        qualityOptions: List<FfiQualityOption> = emptyList(),
        panNotice: FfiPanNotice? = null,
        pan: String? = null,
    ) {
        host.activePlayerDetail = detail
        host.activePlayerEpisode = episode
        host.activePlayerEpisodeIndex = episodeIndex
        val requestId = host.nextPlaybackRequestId()
        host.danmakuJob?.cancel()
        val cachedProbe = synchronized(host.lineProbeCache) {
            host.lineProbeCache[IrisViewModelHelpers.buildLineProbeCacheKey(detail)]
        }
        val effectiveProbeMap = host.currentState.detailLineProbeMap.ifEmpty { cachedProbe.orEmpty() }

        val skipConfig = runCatching { activeCore.getSkipIntroOutro(detail.mediaKey) }.getOrNull()
        val skipIntroMs = skipConfig?.introMs?.toLong()?.coerceAtLeast(0L) ?: 0L
        val skipOutroMs = skipConfig?.outroMs?.toLong()?.coerceAtLeast(0L) ?: 0L
        val rawStartMs = (resumePositionMs ?: req.startPositionMs.toLong()).coerceAtLeast(0L)
        val isManualMidResume = resumePositionMs != null && resumePositionMs > 0L
        val prefs = host.currentState.playbackPrefs
        val effectiveStartMs = if (prefs.skipIntroOutro && !isManualMidResume) {
            runCatching {
                activeCore.computeEffectiveStartMs(rawStartMs.toULong(), skipConfig).toLong()
            }.getOrElse { maxOf(rawStartMs, skipIntroMs) }.coerceAtLeast(0L)
        } else {
            rawStartMs
        }
        host.lastObservedPlaybackPositionMs = effectiveStartMs

        val now = host.clockMs()
        val history = if (!prefs.incognitoMode) {
            val initialRecord = FfiWatchHistoryRecord(
                mediaKey = detail.mediaKey,
                title = detail.title,
                posterUrl = detail.posterUrl,
                lineKey = line.key,
                episodeKey = episode.key,
                episodeName = episode.name,
                positionMs = effectiveStartMs.toULong(),
                durationMs = null,
                updatedAtMs = now,
            )
            host.lastHistoryPersistRequestId = requestId
            host.lastHistoryPersistAtMs = now
            host.lastHistoryPersistPositionMs = effectiveStartMs
            runCatching { activeCore.saveWatchHistory(initialRecord) }
            val fromCore = runCatching {
                activeCore.listWatchHistory(IrisViewModelHelpers.WATCH_HISTORY_LIMIT)
            }.getOrNull()
            IrisViewModelHelpers.mergeSavedWatchHistory(fromCore, host.currentState.watchHistory, initialRecord)
        } else {
            host.lastHistoryPersistRequestId = -1L
            host.currentState.watchHistory
        }

        host.updateState {
            it.copy(
                isResolvingEpisode = false,
                watchHistory = history,
                statusMessage = statusMessage ?: it.statusMessage,
                activePlayerLines = detail.lines,
                activePlayerLineIndex = lineIndex.coerceAtLeast(0),
                activePlayerEpisodeName = episode.name,
                activePlayerLineProbeMap = effectiveProbeMap,
                playerSwitchNotice = playerSwitchNotice,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                castResult = null,
                playerPanNotice = panNotice,
                playerQualityOptions = qualityOptions,
                playerFailedQualityUrls = emptySet(),
                playerActivePanId = normalizePanId(pan),
                activePlayback = PlaybackLaunchSpec(
                    title = "${detail.title} · ${episode.name}",
                    url = req.url,
                    headers = ensurePlayRefererHeader(
                        headers = req.headers.associate { h -> h.name to h.value },
                        fallbackPageUrl = null,
                        siteExt = host.currentState.activeSites.firstOrNull { s -> s.key == detail.mediaKey.siteKey }?.ext,
                        streamUrl = req.url,
                    ),
                    startPositionMs = effectiveStartMs,
                    requestId = requestId,
                    candidateId = encodeCandidateId(
                        siteKey = detail.mediaKey.siteKey,
                        itemId = detail.mediaKey.itemId,
                        lineKey = line.key,
                        episodeKey = episode.key,
                    ),
                    isLive = false,
                    skipIntroMs = skipIntroMs,
                    skipOutroMs = skipOutroMs,
                    effectiveStartMs = effectiveStartMs,
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                ),
            )
        }
        if (host.currentState.danmakuEnabled) {
            onFetchDanmaku(activeCore, detail, episode, requestId)
        }
    }

    fun launchDirectPlayback(title: String, url: String) {
        host.clearActivePlaybackSession()
        val requestId = host.nextPlaybackRequestId()
        host.updateState {
            it.copy(
                activePlayback = PlaybackLaunchSpec(
                    title = title,
                    url = url,
                    requestId = requestId,
                ),
                castResult = null,
                activePlayerLines = emptyList(),
                activePlayerLineIndex = 0,
                activePlayerEpisodeName = "",
                activePlayerLineProbeMap = emptyMap(),
                playerSwitchNotice = null,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                isResolvingEpisode = false,
                playerPanNotice = null,
                playerQualityOptions = emptyList(),
                playerFailedQualityUrls = emptySet(),
                playerActivePanId = null,
            )
        }
    }

    fun closePlayback() {
        host.clearActivePlaybackSession()
        host.updateState {
            it.copy(
                activePlayback = null,
                castResult = null,
                activePlayerLines = emptyList(),
                activePlayerLineIndex = 0,
                activePlayerEpisodeName = "",
                activePlayerLineProbeMap = emptyMap(),
                playerSwitchNotice = null,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                isResolvingEpisode = false,
                playerPanNotice = null,
                playerQualityOptions = emptyList(),
                playerFailedQualityUrls = emptySet(),
                playerActivePanId = null,
            )
        }
    }
}

internal fun normalizePanId(pan: String?): String? =
    pan?.trim()?.lowercase()?.ifBlank { null }

internal fun selectPreferredQualityRequest(
    activeCore: FfiIrisCoreInterface,
    req: FfiPlayRequest,
    qualityOptions: List<FfiQualityOption>,
    pan: String?,
): FfiPlayRequest {
    if (qualityOptions.isEmpty()) return req
    val panId = normalizePanId(pan)
    val preferredQuality = panId?.let { id ->
        runCatching { activeCore.getSetting("android_preferred_quality_$id") }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
    val selectedOption = preferredQuality?.let { pref ->
        qualityOptions.firstOrNull { it.url.isNotBlank() && it.quality.equals(pref, ignoreCase = true) }
    } ?: qualityOptions.firstOrNull { it.url.isNotBlank() }
    return if (selectedOption != null && selectedOption.url != req.url) {
        req.copy(url = selectedOption.url)
    } else {
        req
    }
}
