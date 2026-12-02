package app.irisoptic.featurestate

import kotlin.math.abs
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiSkipIntroOutro
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal class IrisWatchHistoryOps(
    private val host: IrisViewModelHost,
    private val onFindDirectFallbackLine: suspend (
        activeCore: FfiIrisCoreInterface,
        detail: FfiMediaDetail,
        failedLine: FfiPlayLine,
        episode: FfiEpisodeItem,
    ) -> ResolvedFallbackLine?,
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
    ) -> Unit,
) {
    fun clearWatchHistory() {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching { activeCore.clearWatchHistory() }
                .onSuccess {
                    host.updateState { it.copy(watchHistory = emptyList(), statusMessage = "已清空观看历史") }
                }
                .onFailure { error ->
                    host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
                }
        }
    }

    fun reportPlaybackProgress(positionMs: Long, durationMs: Long, force: Boolean = false) {
        val safePos = positionMs.coerceAtLeast(0L)
        host.lastObservedPlaybackPositionMs = safePos
        val activeCore = host.core ?: return
        val state = host.currentState
        if (state.playbackPrefs.incognitoMode) return
        val playback = state.activePlayback ?: return
        if (playback.isLive) return
        val detail = host.activePlayerDetail ?: return
        val episode = host.activePlayerEpisode ?: return
        val lines = state.activePlayerLines.ifEmpty { detail.lines }
        val line = lines.getOrNull(state.activePlayerLineIndex) ?: lines.firstOrNull() ?: return

        val now = host.clockMs()
        if (!force && host.lastHistoryPersistRequestId == playback.requestId) {
            val elapsed = now - host.lastHistoryPersistAtMs
            val posDelta = abs(safePos - host.lastHistoryPersistPositionMs)
            if (elapsed < IrisViewModelHelpers.PROGRESS_SAVE_MIN_INTERVAL_MS ||
                posDelta < IrisViewModelHelpers.PROGRESS_SAVE_MIN_DELTA_MS
            ) {
                return
            }
        }
        host.lastHistoryPersistRequestId = playback.requestId
        host.lastHistoryPersistAtMs = now
        host.lastHistoryPersistPositionMs = safePos

        val record = FfiWatchHistoryRecord(
            mediaKey = detail.mediaKey,
            title = detail.title,
            posterUrl = detail.posterUrl,
            lineKey = line.key,
            episodeKey = episode.key,
            episodeName = episode.name,
            positionMs = safePos.toULong(),
            durationMs = durationMs.takeIf { it > 0L }?.toULong(),
            updatedAtMs = now,
        )
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.saveWatchHistory(record)
                val fromCore = runCatching {
                    activeCore.listWatchHistory(IrisViewModelHelpers.WATCH_HISTORY_LIMIT)
                }.getOrNull()
                IrisViewModelHelpers.mergeSavedWatchHistory(fromCore, host.currentState.watchHistory, record)
            }.onSuccess { updated ->
                host.updateState { it.copy(watchHistory = updated) }
            }
        }
    }

    fun resumeWatchHistory(record: FfiWatchHistoryRecord) {
        val activeCore = host.core ?: return
        val resumePos = record.positionMs.toLong().coerceAtLeast(0L)
        host.playbackJob?.cancel()
        host.playbackJob = host.scope.launch(host.ioDispatcher) {
            host.updateState {
                it.copy(
                    isResolvingEpisode = true,
                    detailSiteKey = record.mediaKey.siteKey,
                    detailError = null,
                )
            }
            runCatching {
                val detail = activeCore.siteDetail(
                    siteKey = record.mediaKey.siteKey,
                    itemId = record.mediaKey.itemId,
                )
                val isFav = runCatching { activeCore.isFavorite(detail.mediaKey) }.getOrDefault(false)
                detail to isFav
            }.onSuccess { (detail, isFav) ->
                if (detail.lines.isEmpty()) {
                    host.updateState {
                        it.copy(
                            detail = detail,
                            detailIsFavorite = isFav,
                            isResolvingEpisode = false,
                            statusMessage = "未找到可续播线路",
                        )
                    }
                    return@onSuccess
                }
                val lineIndex = detail.lines.indexOfFirst { it.key == record.lineKey }
                    .takeIf { it >= 0 }
                    ?: detail.lines.indexOfFirst { it.name == record.lineKey }
                        .takeIf { it >= 0 }
                    ?: 0
                val line = detail.lines[lineIndex]
                val episodeIndex = line.episodes.indexOfFirst { it.key == record.episodeKey }
                    .takeIf { it >= 0 }
                    ?: IrisViewModelHelpers.matchEpisodeIndexForLine(line, record.episodeName, fallbackIndex = 0)
                val episode = line.episodes.getOrNull(episodeIndex)
                if (episode == null) {
                    host.updateState {
                        it.copy(
                            detail = detail,
                            detailIsFavorite = isFav,
                            detailPreferredLineIndex = lineIndex,
                            isResolvingEpisode = false,
                            statusMessage = "未找到可续播剧集",
                        )
                    }
                    return@onSuccess
                }
                host.updateState {
                    it.copy(
                        detail = detail,
                        detailIsFavorite = isFav,
                        detailPreferredLineIndex = lineIndex,
                    )
                }
                host.resetPlaybackRecoveryTracking(lineIndex, line.key)
                host.activePlayerDetail = detail
                host.activePlayerEpisodeIndex = episodeIndex
                runCatching {
                    activeCore.resolveEpisode(
                        siteKey = detail.mediaKey.siteKey,
                        itemId = detail.mediaKey.itemId,
                        lineKey = line.key,
                        episode = episode,
                    )
                }.onSuccess { outcome ->
                    when (outcome) {
                        is FfiResolveOutcome.Direct -> {
                            onLaunchResolvedPlayback(
                                activeCore,
                                detail,
                                line,
                                lineIndex,
                                episode,
                                episodeIndex,
                                outcome.request,
                                null,
                                null,
                                resumePos,
                            )
                        }
                        is FfiResolveOutcome.NeedsParser -> {
                            val fallback = onFindDirectFallbackLine(activeCore, detail, line, episode)
                            if (fallback != null) {
                                host.triedPlayerLineIndices.add(fallback.lineIndex)
                                host.triedPlayerLineKeys.add(fallback.line.key)
                                val notice = "原线路需解析，已自动切换直连线路：${fallback.line.name}"
                                onLaunchResolvedPlayback(
                                    activeCore,
                                    detail,
                                    fallback.line,
                                    fallback.lineIndex,
                                    fallback.episode,
                                    fallback.episodeIndex,
                                    fallback.request,
                                    notice,
                                    notice,
                                    resumePos,
                                )
                            } else {
                                host.updateState {
                                    it.copy(
                                        isResolvingEpisode = false,
                                        statusMessage = "该集需要解析器处理：${outcome.rawUrl}",
                                    )
                                }
                            }
                        }
                        is FfiResolveOutcome.Unsupported -> {
                            host.updateState {
                                it.copy(
                                    isResolvingEpisode = false,
                                    statusMessage = "暂不支持播放：${outcome.reason}",
                                )
                            }
                        }
                    }
                }.onFailure { error ->
                    host.updateState {
                        it.copy(
                            isResolvingEpisode = false,
                            statusMessage = "续播解析失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    }
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isResolvingEpisode = false,
                        detailError = error.message ?: error.javaClass.simpleName,
                        statusMessage = "续播加载失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun deleteWatchHistoryItem(siteKey: String, itemId: String) {
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                val stored = runCatching { activeCore.listWatchHistory(100u) }.getOrDefault(emptyList())
                val source = stored.ifEmpty { host.currentState.watchHistory }
                val remaining = source.filterNot {
                    it.mediaKey.siteKey == siteKey && it.mediaKey.itemId == itemId
                }
                activeCore.clearWatchHistory()
                for (item in remaining.asReversed()) {
                    activeCore.saveWatchHistory(item)
                }
                val refreshed = runCatching {
                    activeCore.listWatchHistory(IrisViewModelHelpers.WATCH_HISTORY_LIMIT)
                }.getOrNull()
                if (refreshed != null && (refreshed.isNotEmpty() || remaining.isEmpty())) {
                    refreshed
                } else {
                    remaining
                }
            }.onSuccess { updated ->
                host.updateState { it.copy(watchHistory = updated, statusMessage = "已删除观看记录") }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun saveSkipIntroOutro(introMs: Long, outroMs: Long) {
        val activeCore = host.core ?: return
        val detail = host.activePlayerDetail ?: host.currentState.detail ?: return
        val safeIntro = introMs.coerceAtLeast(0L)
        val safeOutro = outroMs.coerceAtLeast(0L)
        val skip = FfiSkipIntroOutro(
            introMs = safeIntro.toULong(),
            outroMs = safeOutro.toULong(),
        )
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSkipIntroOutro(detail.mediaKey, skip)
            }.onSuccess {
                host.updateState { current ->
                    val updatedPlayback = current.activePlayback?.let { pb ->
                        if (pb.isLive) pb else pb.copy(skipIntroMs = safeIntro, skipOutroMs = safeOutro)
                    }
                    current.copy(
                        activePlayback = updatedPlayback,
                        statusMessage = "已保存跳过片头片尾设置",
                    )
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun shouldSkipOutro(positionMs: Long, durationMs: Long): Boolean {
        val activeCore = host.core ?: return false
        val state = host.currentState
        if (!state.playbackPrefs.skipIntroOutro) return false
        val playback = state.activePlayback ?: return false
        if (playback.isLive || playback.skipOutroMs <= 0L) return false
        val skip = FfiSkipIntroOutro(
            introMs = playback.skipIntroMs.coerceAtLeast(0L).toULong(),
            outroMs = playback.skipOutroMs.coerceAtLeast(0L).toULong(),
        )
        val duration = durationMs.takeIf { it > 0L }?.toULong()
        return runCatching {
            activeCore.shouldSkipOutro(
                positionMs = positionMs.coerceAtLeast(0L).toULong(),
                durationMs = duration,
                skip = skip,
            )
        }.getOrDefault(false)
    }
}
