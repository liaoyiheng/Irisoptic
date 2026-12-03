package app.irisoptic.featurestate

import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiPlaybackRecoveryAction
import uniffi.iris_ffi.FfiPlayerErrorKind
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiResolveOutcome

internal class IrisPlaybackRecoveryOps(
    private val host: IrisViewModelHost,
    private val onLaunchResolvedPlayback: (
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        line: FfiPlayLine,
        lineIndex: Int,
        episode: FfiEpisodeItem,
        episodeIndex: Int,
        req: FfiPlayRequest,
        statusMessage: String?,
        playerSwitchNotice: String?,
        resumePositionMs: Long?,
        qualityOptions: List<FfiQualityOption>,
        panNotice: FfiPanNotice?,
        pan: String?,
    ) -> Unit,
) {
    fun tryAutoFallbackNextLine(errorDetail: String): Boolean =
        tryRecoverPlaybackError(
            errorDetail = errorDetail,
            currentPositionMs = host.lastObservedPlaybackPositionMs,
        )

    fun tryRecoverPlaybackError(
        errorDetail: String,
        currentPositionMs: Long = host.lastObservedPlaybackPositionMs,
    ): Boolean {
        val activeCore = host.core ?: return false
        val state = host.currentState
        val activePlayback = state.activePlayback ?: return false
        if (activePlayback.isLive) return false
        if (state.isResolvingEpisode) return true

        val safePositionMs = currentPositionMs.coerceAtLeast(0L)
        if (tryStartupQualityFallback(state, activePlayback, safePositionMs)) {
            return true
        }

        val errorKind = classifyPlayerErrorKind(errorDetail)
        val detail = host.activePlayerDetail ?: state.detail ?: return false
        val lines = state.activePlayerLines.ifEmpty { detail.lines }

        if (tryMidPlaybackRefresh(activeCore, state, activePlayback, detail, lines, errorDetail, errorKind, safePositionMs)) {
            return true
        }

        if (!state.playbackPrefs.autoFallbackLine || lines.size <= 1 || host.autoSwitchAttempts >= IrisAppViewModel.MAX_AUTO_SWITCH_ATTEMPTS) {
            if (!state.playbackPrefs.autoFallbackLine || host.autoSwitchAttempts >= IrisAppViewModel.MAX_AUTO_SWITCH_ATTEMPTS) {
                host.updateState { it.copy(playerSwitchNotice = null) }
            }
            return false
        }

        val currentLineIndex = state.activePlayerLineIndex.coerceIn(0, lines.lastIndex)
        val currentLine = lines[currentLineIndex]
        host.triedPlayerLineIndices.add(currentLineIndex)
        host.triedPlayerLineKeys.add(currentLine.key)

        val firstCandidate = selectRecoveryCandidate(
            activeCore = activeCore,
            lines = lines,
            currentLineIndex = currentLineIndex,
            targetEpisodeName = state.activePlayerEpisodeName,
            fallbackEpisodeIndex = host.activePlayerEpisodeIndex,
            errorKind = errorKind,
            autoSwitchEnabled = state.playbackPrefs.autoFallbackLine,
        ) ?: run {
            host.updateState { it.copy(playerSwitchNotice = null) }
            return false
        }

        val prevLineName = currentLine.name.ifBlank { "线路${currentLineIndex + 1}" }
        val firstLineName = firstCandidate.line.name.ifBlank { "线路${firstCandidate.lineIndex + 1}" }
        host.autoSwitchAttempts += 1
        host.triedPlayerLineIndices.add(firstCandidate.lineIndex)
        host.triedPlayerLineKeys.add(firstCandidate.line.key)
        val firstNotice = IrisViewModelHelpers.buildAutoSwitchNotice(prevLineName, firstLineName)
        host.updateState {
            it.copy(
                isResolvingEpisode = true,
                playerSwitchNotice = firstNotice,
            )
        }

        launchFallbackLineSequence(
            activeCore = activeCore,
            detail = detail,
            lines = lines,
            targetEpisodeName = state.activePlayerEpisodeName,
            autoFallbackEnabled = state.playbackPrefs.autoFallbackLine,
            errorKind = errorKind,
            safePositionMs = safePositionMs,
            firstCandidate = firstCandidate,
            firstNotice = firstNotice,
        )
        return true
    }

    private fun launchFallbackLineSequence(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        lines: List<FfiPlayLine>,
        targetEpisodeName: String,
        autoFallbackEnabled: Boolean,
        errorKind: FfiPlayerErrorKind,
        safePositionMs: Long,
        firstCandidate: LineEpisodeCandidate,
        firstNotice: String,
    ) {
        host.playbackJob?.cancel()
        host.playbackJob = host.scope.launch(host.ioDispatcher) {
            var candidate = firstCandidate
            var notice = firstNotice

            while (true) {
                val richOutcome = runCatching {
                    activeCore.resolveEpisodeRich(
                        siteKey = detail.mediaKey.siteKey,
                        itemId = detail.mediaKey.itemId,
                        lineKey = candidate.line.key,
                        episode = candidate.episode,
                    )
                }.getOrNull()
                val outcome = richOutcome?.outcome

                if (outcome is FfiResolveOutcome.Direct) {
                    val resolvedReq = selectPreferredQualityRequest(
                        activeCore = activeCore,
                        req = outcome.request,
                        qualityOptions = richOutcome.qualityOptions,
                        pan = richOutcome.pan,
                    )
                    onLaunchResolvedPlayback(
                        activeCore,
                        detail,
                        candidate.line,
                        candidate.lineIndex,
                        candidate.episode,
                        candidate.episodeIndex,
                        resolvedReq,
                        null,
                        notice,
                        safePositionMs.takeIf { it > 0L },
                        richOutcome.qualityOptions,
                        richOutcome.panNotice,
                        richOutcome.pan,
                    )
                    return@launch
                }

                if (host.autoSwitchAttempts >= IrisAppViewModel.MAX_AUTO_SWITCH_ATTEMPTS) {
                    clearResolvingNotice()
                    return@launch
                }

                val next = selectRecoveryCandidate(
                    activeCore = activeCore,
                    lines = lines,
                    currentLineIndex = candidate.lineIndex,
                    targetEpisodeName = targetEpisodeName,
                    fallbackEpisodeIndex = host.activePlayerEpisodeIndex,
                    errorKind = errorKind,
                    autoSwitchEnabled = autoFallbackEnabled,
                )
                if (next == null) {
                    clearResolvingNotice()
                    return@launch
                }

                val failedName = candidate.line.name.ifBlank { "线路${candidate.lineIndex + 1}" }
                val nextName = next.line.name.ifBlank { "线路${next.lineIndex + 1}" }
                candidate = next
                host.autoSwitchAttempts += 1
                host.triedPlayerLineIndices.add(candidate.lineIndex)
                host.triedPlayerLineKeys.add(candidate.line.key)
                notice = IrisViewModelHelpers.buildAutoSwitchNotice(failedName, nextName)
                host.updateState { it.copy(playerSwitchNotice = notice) }
            }
        }
    }

    private fun clearResolvingNotice() {
        host.updateState {
            it.copy(
                isResolvingEpisode = false,
                playerSwitchNotice = null,
            )
        }
    }

    private fun tryStartupQualityFallback(
        state: IrisUiState,
        activePlayback: PlaybackLaunchSpec,
        currentPositionMs: Long,
    ): Boolean {
        val visibleOptions = state.visiblePlayerQualityOptions
        if (currentPositionMs > STARTUP_POSITION_THRESHOLD_MS || visibleOptions.size <= 1) {
            return false
        }
        val currentUrl = activePlayback.url
        val updatedFailedUrls = state.playerFailedQualityUrls + currentUrl
        val currentIdx = visibleOptions.indexOfFirst { it.url == currentUrl }
        val nextOpt = if (currentIdx >= 0) {
            (1 until visibleOptions.size)
                .map { offset -> visibleOptions[(currentIdx + offset) % visibleOptions.size] }
                .firstOrNull { it.url !in updatedFailedUrls }
        } else {
            visibleOptions.firstOrNull { it.url !in updatedFailedUrls }
        } ?: return false

        val nextRequestId = host.nextPlaybackRequestId()
        host.updateState { current ->
            val playback = current.activePlayback ?: return@updateState current
            current.copy(
                playerFailedQualityUrls = updatedFailedUrls,
                activePlayback = playback.copy(
                    url = nextOpt.url,
                    requestId = nextRequestId,
                    verifiedStartupLatencyMs = null,
                ),
                playerSwitchNotice = "清晰度不可用，已自动回退至「${nextOpt.label}」",
            )
        }
        return true
    }

    private fun tryMidPlaybackRefresh(
        activeCore: FfiIrisCoreInterface,
        state: IrisUiState,
        activePlayback: PlaybackLaunchSpec,
        detail: FfiMediaDetail,
        lines: List<FfiPlayLine>,
        errorDetail: String,
        errorKind: FfiPlayerErrorKind,
        currentPositionMs: Long,
    ): Boolean {
        if (currentPositionMs <= STARTUP_POSITION_THRESHOLD_MS) return false
        if (host.midPlaybackRefreshAttempts >= MAX_MID_PLAYBACK_REFRESH_ATTEMPTS) return false
        if (lines.isEmpty() || activePlayback.url.isBlank() || isLocalMediaUrl(activePlayback.url)) return false
        if (!isMidPlaybackRefreshError(errorDetail, errorKind, lines.size)) return false

        val currentLineIndex = state.activePlayerLineIndex.coerceIn(0, lines.lastIndex)
        val currentLine = lines.getOrNull(currentLineIndex) ?: return false
        val currentEpisode = host.activePlayerEpisode ?: run {
            val matchedIdx = IrisViewModelHelpers.matchEpisodeIndexForLine(
                line = currentLine,
                targetEpisodeName = state.activePlayerEpisodeName,
                fallbackIndex = host.activePlayerEpisodeIndex,
            )
            currentLine.episodes.getOrNull(matchedIdx)
        } ?: return false
        if (isLocalMediaUrl(currentEpisode.token)) return false

        val currentEpisodeIndex = currentLine.episodes
            .indexOfFirst { it.key == currentEpisode.key || it.name == currentEpisode.name }
            .takeIf { it >= 0 }
            ?: host.activePlayerEpisodeIndex

        host.midPlaybackRefreshAttempts += 1
        host.updateState {
            it.copy(
                isResolvingEpisode = true,
                playerSwitchNotice = "直链已过期或中断，正在无感刷新并续播...",
            )
        }

        host.playbackJob?.cancel()
        host.playbackJob = host.scope.launch(host.ioDispatcher) {
            val richOutcome = runCatching {
                activeCore.resolveEpisodeRich(
                    siteKey = detail.mediaKey.siteKey,
                    itemId = detail.mediaKey.itemId,
                    lineKey = currentLine.key,
                    episode = currentEpisode,
                )
            }.getOrNull()

            val directOutcome = richOutcome?.outcome as? FfiResolveOutcome.Direct
            if (directOutcome != null) {
                val resolvedReq = selectPreferredQualityRequest(
                    activeCore = activeCore,
                    req = directOutcome.request,
                    qualityOptions = richOutcome.qualityOptions,
                    pan = richOutcome.pan,
                )
                onLaunchResolvedPlayback(
                    activeCore,
                    detail,
                    currentLine,
                    currentLineIndex,
                    currentEpisode,
                    currentEpisodeIndex,
                    resolvedReq,
                    null,
                    "直链已刷新，正在续播...",
                    currentPositionMs,
                    richOutcome.qualityOptions,
                    richOutcome.panNotice,
                    richOutcome.pan,
                )
            } else {
                host.updateState {
                    it.copy(
                        isResolvingEpisode = false,
                        playerPanNotice = richOutcome?.panNotice ?: it.playerPanNotice,
                        playerSwitchNotice = null,
                    )
                }
            }
        }
        return true
    }

    private fun isMidPlaybackRefreshError(
        errorDetail: String,
        errorKind: FfiPlayerErrorKind,
        lineCount: Int,
    ): Boolean {
        if (errorKind is FfiPlayerErrorKind.Drm || errorKind is FfiPlayerErrorKind.Unauthorized) {
            return false
        }
        val lower = errorDetail.trim().lowercase()
        if (lower.isEmpty()) return false
        if ("file not found" in lower || "no such file" in lower || "本地文件不存在" in lower) {
            return false
        }
        if (lineCount <= 1) return true
        if (errorKind is FfiPlayerErrorKind.Http && errorKind.statusCode.toInt() in EXPIRED_LINK_HTTP_CODES) {
            return true
        }
        return EXPIRED_LINK_ERROR_KEYWORDS.any { it in lower }
    }

    private fun isLocalMediaUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("file://", ignoreCase = true)) return true
        if (trimmed.startsWith("/") || trimmed.startsWith("\\\\")) return true
        return trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')
    }

    private companion object {
        const val STARTUP_POSITION_THRESHOLD_MS = 2_000L
        const val MAX_MID_PLAYBACK_REFRESH_ATTEMPTS = 2
        const val MAX_FALLBACK_LINE_PROBES = 4
        const val FALLBACK_LINE_RESOLVE_TIMEOUT_MS = 4_000L
        val EXPIRED_LINK_HTTP_CODES = setOf(403, 404, 410)
        val EXPIRED_LINK_ERROR_KEYWORDS = listOf(
            "403", "410", "forbidden", "expired", "expire", "过期", "失效", "签名", "token", "source error", "unexpectedendofinput",
        )
    }

    private fun selectRecoveryCandidate(
        activeCore: FfiIrisCoreInterface,
        lines: List<FfiPlayLine>,
        currentLineIndex: Int,
        targetEpisodeName: String,
        fallbackEpisodeIndex: Int,
        errorKind: FfiPlayerErrorKind,
        autoSwitchEnabled: Boolean,
    ): LineEpisodeCandidate? {
        val currentLine = lines.getOrNull(currentLineIndex) ?: return null
        val action = runCatching {
            activeCore.decidePlaybackRecovery(
                lines = lines,
                currentLineKey = currentLine.key,
                currentEpisodeName = targetEpisodeName,
                triedLineKeys = host.triedPlayerLineKeys.toList(),
                errorKind = errorKind,
                autoSwitchEnabled = autoSwitchEnabled,
            )
        }.getOrNull()

        return when (action) {
            is FfiPlaybackRecoveryAction.SwitchLine -> {
                val idx = lines.indexOfFirst { it.key == action.lineKey }
                if (idx >= 0 && idx !in host.triedPlayerLineIndices && action.lineKey !in host.triedPlayerLineKeys) {
                    val targetLine = lines[idx]
                    val epIdx = targetLine.episodes.indexOfFirst {
                        it.key == action.episode.key || it.name == action.episode.name
                    }.takeIf { it >= 0 }
                        ?: IrisViewModelHelpers.matchEpisodeIndexForLine(targetLine, targetEpisodeName, fallbackEpisodeIndex)
                    val ep = targetLine.episodes.getOrNull(epIdx) ?: action.episode
                    LineEpisodeCandidate(idx, targetLine, epIdx.coerceAtLeast(0), ep)
                } else {
                    findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
                }
            }
            is FfiPlaybackRecoveryAction.PromptSelectEpisode -> {
                val idx = lines.indexOfFirst { it.key == action.lineKey }
                if (idx >= 0 && idx !in host.triedPlayerLineIndices && action.lineKey !in host.triedPlayerLineKeys) {
                    val targetLine = lines[idx]
                    val epIdx = IrisViewModelHelpers.matchEpisodeIndexForLine(targetLine, targetEpisodeName, fallbackEpisodeIndex)
                    val ep = targetLine.episodes.getOrNull(epIdx)
                    if (ep != null) {
                        LineEpisodeCandidate(idx, targetLine, epIdx, ep)
                    } else {
                        findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
                    }
                } else {
                    findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
                }
            }
            is FfiPlaybackRecoveryAction.RetryCurrent -> {
                if (currentLine.key !in host.retriedPlayerLineKeys) {
                    host.retriedPlayerLineKeys.add(currentLine.key)
                    val epIdx = IrisViewModelHelpers.matchEpisodeIndexForLine(currentLine, targetEpisodeName, fallbackEpisodeIndex)
                    val ep = currentLine.episodes.getOrNull(epIdx)
                    if (ep != null) {
                        LineEpisodeCandidate(currentLineIndex, currentLine, epIdx, ep)
                    } else {
                        findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
                    }
                } else {
                    findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
                }
            }
            is FfiPlaybackRecoveryAction.ManualIntervention -> null
            null -> findNextUntriedLineCandidate(lines, currentLineIndex, targetEpisodeName, fallbackEpisodeIndex)
        }
    }

    private fun findNextUntriedLineCandidate(
        lines: List<FfiPlayLine>,
        startAfterIndex: Int,
        targetEpisodeName: String,
        fallbackEpisodeIndex: Int,
    ): LineEpisodeCandidate? {
        if (lines.isEmpty()) return null
        for (offset in 1..lines.size) {
            val idx = (startAfterIndex + offset) % lines.size
            val candidateLine = lines[idx]
            if (idx in host.triedPlayerLineIndices || candidateLine.key in host.triedPlayerLineKeys) continue
            val epIdx = IrisViewModelHelpers.matchEpisodeIndexForLine(
                line = candidateLine,
                targetEpisodeName = targetEpisodeName,
                fallbackIndex = fallbackEpisodeIndex,
            )
            val matchedEp = candidateLine.episodes.getOrNull(epIdx) ?: continue
            return LineEpisodeCandidate(
                lineIndex = idx,
                line = candidateLine,
                episodeIndex = epIdx,
                episode = matchedEp,
            )
        }
        return null
    }

    suspend fun findDirectFallbackLine(
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        failedLine: FfiPlayLine,
        episode: FfiEpisodeItem,
    ): ResolvedFallbackLine? {
        val epIdx = failedLine.episodes.indexOfFirst { it.key == episode.key || it.name == episode.name }
        var probed = 0
        for ((idx, otherLine) in detail.lines.withIndex()) {
            if (otherLine.key == failedLine.key) continue
            if (probed >= MAX_FALLBACK_LINE_PROBES) break
            val matchedIdx = IrisViewModelHelpers.matchEpisodeIndexForLine(
                line = otherLine,
                targetEpisodeName = episode.name,
                fallbackIndex = epIdx.coerceAtLeast(0),
            )
            val matchedEp = otherLine.episodes.getOrNull(matchedIdx) ?: continue
            probed += 1
            val outcome = withTimeoutOrNull(FALLBACK_LINE_RESOLVE_TIMEOUT_MS) {
                runCatching {
                    activeCore.resolveEpisode(
                        siteKey = detail.mediaKey.siteKey,
                        itemId = detail.mediaKey.itemId,
                        lineKey = otherLine.key,
                        episode = matchedEp,
                    )
                }.getOrNull()
            }
            if (outcome is FfiResolveOutcome.Direct) {
                return ResolvedFallbackLine(
                    lineIndex = idx,
                    line = otherLine,
                    episodeIndex = matchedIdx,
                    episode = matchedEp,
                    request = outcome.request,
                )
            }
        }
        return null
    }
}
