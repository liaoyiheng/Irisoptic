package app.irisoptic.uimobile.version

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.shell.normalizedPanAuth
import kotlinx.serialization.json.JsonObject

@Immutable
internal data class PendingVersionLaunch(
    val itemKey: String,
    val title: String,
    val streamId: String,
    val isFileChoice: Boolean,
    val targetMediaKey: MediaKey?,
    val targetBefore: JsonObject,
    val requestIdBefore: Long,
    val errorBefore: CoreError?,
    val detailErrorBefore: CoreError?,
    val parserUrlBefore: String? = null,
    val retryEpisode: VersionEpisodeUi? = null,
    val retryFile: VersionFileUi? = null,
)

internal sealed interface VersionLaunchOutcome {
    data object Waiting : VersionLaunchOutcome
    data object Cancelled : VersionLaunchOutcome
    data class ReadyToPlay(val route: MobileRoute.Player) : VersionLaunchOutcome
    data class DeferredToResolutionHost(val reason: String, val parserError: String? = null) : VersionLaunchOutcome
    data class Failed(val message: String, val retryable: Boolean) : VersionLaunchOutcome
}

@Stable
internal class VersionLaunchController(
    val pendingLaunch: PendingVersionLaunch?,
    val launchErrorMessage: String?,
    val retryAction: (() -> Unit)?,
    val startEpisode: (VersionDetailUi, VersionLineUi?, VersionEpisodeUi) -> Unit,
    val startFile: (VersionDetailUi, VersionFileUi) -> Unit,
    val clearTransientState: () -> Unit,
    val dismissError: () -> Unit,
)

internal fun evaluateVersionLaunchOutcome(
    pending: PendingVersionLaunch,
    sourceState: SourceSearchState,
    playbackState: PlaybackState,
): VersionLaunchOutcome {
    val playbackErr = playbackState.error?.takeIf { it !== pending.errorBefore }
    val detailErr = sourceState.detailError?.takeIf { it !== pending.detailErrorBefore }
    val quota = listOfNotNull(playbackErr, detailErr).firstOrNull { it.code == "PAN_QUOTA_FULL" }
    if (quota != null) return VersionLaunchOutcome.Failed(quota.message, retryable = false)
    if (playbackState.sniffRequest != null || playbackState.sharePasswordRequirement != null) {
        return VersionLaunchOutcome.DeferredToResolutionHost(reason = "play")
    }
    if (playbackState.sniffCancelled && playbackErr == null) return VersionLaunchOutcome.Cancelled
    if (sourceState.auth?.normalizedPanAuth() != null) {
        return VersionLaunchOutcome.DeferredToResolutionHost(reason = "auth")
    }
    if (sourceState.files.isNotEmpty()) {
        return VersionLaunchOutcome.DeferredToResolutionHost(reason = "files")
    }
    val activeParserUrl = sourceState.parserUrl?.takeIf { url ->
        url.isNotBlank() && (!pending.isFileChoice || url != pending.parserUrlBefore)
    }
    if (activeParserUrl != null) {
        val parserErr = playbackState.error?.takeIf { it !== pending.errorBefore }?.message
        return VersionLaunchOutcome.DeferredToResolutionHost(reason = "parser", parserError = parserErr)
    }
    val activeError = playbackErr ?: detailErr
    if (activeError != null) {
        val message = activeError.message.ifBlank { "播放地址解析失败，请重试或切换其他线路。" }
        return VersionLaunchOutcome.Failed(message = message, retryable = activeError.retryable)
    }
    if (!isPlaybackLoadReady(pending, playbackState)) {
        return VersionLaunchOutcome.Waiting
    }
    val resolvedStreamId = playbackState.target.text("fileId").ifBlank { pending.streamId }
    return VersionLaunchOutcome.ReadyToPlay(
        MobileRoute.Player(title = pending.title, streamId = resolvedStreamId, isLocal = false),
    )
}

private fun isPlaybackLoadReady(
    pending: PendingVersionLaunch,
    playbackState: PlaybackState,
): Boolean {
    if (playbackState.scene != PlaybackScene.VOD || playbackState.target.isEmpty()) return false
    val targetMediaKey = playbackState.target.child("mediaKey").takeIf { it.isNotEmpty() }?.let(MediaKey::fromJson)
    if (pending.targetMediaKey != null && targetMediaKey != null && targetMediaKey != pending.targetMediaKey) {
        return false
    }
    val requestId = playbackState.engine.requestId
    if (requestId <= 0L || requestId == pending.requestIdBefore) return false
    if (playbackState.engine.phase == PlaybackPhase.IDLE) return false
    return pending.isFileChoice ||
        playbackState.target != pending.targetBefore ||
        playbackState.target.text("episodeKey") == pending.streamId
}

@Composable
internal fun rememberVersionLaunchController(
    routeScopeKey: String,
    model: IrisAppViewModel,
    detail: VersionDetailUi,
    activeLine: VersionLineUi?,
    sourceState: SourceSearchState,
    playbackState: PlaybackState,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
): VersionLaunchController {
    var pendingLaunch by remember(routeScopeKey) { mutableStateOf<PendingVersionLaunch?>(null) }
    var armedContinuation by remember(routeScopeKey) { mutableStateOf<PendingVersionLaunch?>(null) }
    var launchErrorMessage by remember(routeScopeKey) { mutableStateOf<String?>(null) }
    var launchErrorRetryable by remember(routeScopeKey) { mutableStateOf(true) }
    var lastFailedEpisode by remember(routeScopeKey) { mutableStateOf<VersionEpisodeUi?>(null) }
    var lastFailedFile by remember(routeScopeKey) { mutableStateOf<VersionFileUi?>(null) }

    VersionLaunchObserver(
        pendingLaunch = pendingLaunch,
        armedContinuation = armedContinuation,
        sourceState = sourceState,
        playbackState = playbackState,
        onPendingChange = { pendingLaunch = it },
        onArmedChange = { armedContinuation = it },
        onError = { msg, retry -> launchErrorMessage = msg; launchErrorRetryable = retry },
        onOpenPlayer = onOpenPlayer,
    )

    val startEpisode: (VersionDetailUi, VersionLineUi?, VersionEpisodeUi) -> Unit = { d, line, episode ->
        if (line != null && pendingLaunch == null) {
            launchErrorMessage = null; lastFailedEpisode = episode; lastFailedFile = null; armedContinuation = null
            pendingLaunch = dispatchEpisodeSelection(model, d, line, episode) { msg ->
                launchErrorMessage = msg; launchErrorRetryable = true
            }
        }
    }
    val startFile: (VersionDetailUi, VersionFileUi) -> Unit = { d, file ->
        if (pendingLaunch == null) {
            launchErrorMessage = null; lastFailedEpisode = null; lastFailedFile = file; armedContinuation = null
            pendingLaunch = dispatchFileSelection(model, d, file) { msg ->
                launchErrorMessage = msg; launchErrorRetryable = false
            }
        }
    }
    val retryAction = resolveRetryAction(
        retryable = launchErrorRetryable,
        episode = lastFailedEpisode,
        file = lastFailedFile,
        onPlayEpisode = { ep -> startEpisode(detail, activeLine, ep) },
        onChooseFile = { file -> startFile(detail, file) },
    )
    return VersionLaunchController(
        pendingLaunch = pendingLaunch,
        launchErrorMessage = launchErrorMessage,
        retryAction = retryAction,
        startEpisode = startEpisode,
        startFile = startFile,
        clearTransientState = { pendingLaunch = null; armedContinuation = null; launchErrorMessage = null },
        dismissError = { launchErrorMessage = null },
    )
}

@Composable
private fun VersionLaunchObserver(
    pendingLaunch: PendingVersionLaunch?,
    armedContinuation: PendingVersionLaunch?,
    sourceState: SourceSearchState,
    playbackState: PlaybackState,
    onPendingChange: (PendingVersionLaunch?) -> Unit,
    onArmedChange: (PendingVersionLaunch?) -> Unit,
    onError: (String?, Boolean) -> Unit,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
) {
    LaunchedEffect(
        pendingLaunch,
        armedContinuation,
        playbackState.scene,
        playbackState.target,
        playbackState.engine.requestId,
        playbackState.engine.phase,
        playbackState.error,
        playbackState.sniffRequest,
        playbackState.sniffCancelled,
        playbackState.sharePasswordRequirement,
        sourceState.auth,
        sourceState.files,
        sourceState.parserUrl,
        sourceState.detailError,
    ) {
        val pending = pendingLaunch
        if (pending != null) {
            handlePendingOutcome(
                pending, evaluateVersionLaunchOutcome(pending, sourceState, playbackState),
                sourceState, playbackState, onPendingChange, onArmedChange, onError, onOpenPlayer,
            )
            return@LaunchedEffect
        }
        val armed = armedContinuation ?: return@LaunchedEffect
        handleArmedOutcome(
            evaluateVersionLaunchOutcome(armed, sourceState, playbackState),
            onArmedChange, onError, onOpenPlayer,
        )
    }
}

private fun handlePendingOutcome(
    pending: PendingVersionLaunch,
    outcome: VersionLaunchOutcome,
    sourceState: SourceSearchState,
    playbackState: PlaybackState,
    onPendingChange: (PendingVersionLaunch?) -> Unit,
    onArmedChange: (PendingVersionLaunch?) -> Unit,
    onError: (String?, Boolean) -> Unit,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
) {
    when (outcome) {
        VersionLaunchOutcome.Waiting -> Unit
        VersionLaunchOutcome.Cancelled -> { onPendingChange(null); onArmedChange(null) }
        is VersionLaunchOutcome.ReadyToPlay -> {
            onPendingChange(null); onArmedChange(null); onOpenPlayer(outcome.route)
        }
        is VersionLaunchOutcome.DeferredToResolutionHost -> {
            onPendingChange(null)
            if (outcome.reason != "parser") {
                onArmedChange(
                    pending.copy(
                        requestIdBefore = playbackState.engine.requestId,
                        errorBefore = playbackState.error,
                        detailErrorBefore = sourceState.detailError,
                        parserUrlBefore = sourceState.parserUrl,
                    ),
                )
            } else {
                onArmedChange(null); onError(outcome.parserError, false)
            }
        }
        is VersionLaunchOutcome.Failed -> {
            onPendingChange(null); onArmedChange(null); onError(outcome.message, outcome.retryable)
        }
    }
}

private fun handleArmedOutcome(
    outcome: VersionLaunchOutcome,
    onArmedChange: (PendingVersionLaunch?) -> Unit,
    onError: (String?, Boolean) -> Unit,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
) {
    when (outcome) {
        VersionLaunchOutcome.Waiting -> Unit
        VersionLaunchOutcome.Cancelled -> onArmedChange(null)
        is VersionLaunchOutcome.ReadyToPlay -> { onArmedChange(null); onOpenPlayer(outcome.route) }
        is VersionLaunchOutcome.DeferredToResolutionHost -> {
            if (outcome.reason == "parser") { onArmedChange(null); onError(outcome.parserError, false) }
        }
        is VersionLaunchOutcome.Failed -> { onArmedChange(null); onError(outcome.message, outcome.retryable) }
    }
}

private fun dispatchEpisodeSelection(
    model: IrisAppViewModel,
    detail: VersionDetailUi,
    line: VersionLineUi,
    episode: VersionEpisodeUi,
    onFailure: (String) -> Unit,
): PendingVersionLaunch? {
    val currentSource = model.sourceSearch.state.value
    if (detail.mediaKey != null && currentSource.detailKey != detail.mediaKey) {
        model.sourceSearch.openDetail(detail.mediaKey)
    }
    if (model.sourceSearch.state.value.detail == null) {
        onFailure("片源详情尚未加载完成，请稍后重试。")
        return null
    }
    val currentPlayback = model.playback.state.value
    val latestSource = model.sourceSearch.state.value
    val pending = PendingVersionLaunch(
        itemKey = "ep-${line.key}-${episode.key}-${episode.index}",
        title = "${detail.title} · ${episode.name}",
        streamId = episode.key,
        isFileChoice = false,
        targetMediaKey = detail.mediaKey,
        targetBefore = currentPlayback.target,
        requestIdBefore = currentPlayback.engine.requestId,
        errorBefore = currentPlayback.error,
        detailErrorBefore = latestSource.detailError,
        parserUrlBefore = latestSource.parserUrl,
        retryEpisode = episode,
    )
    model.sourceSearch.selectEpisode(line.raw, episode.raw, detail.historyScope, episode.progress?.resumePositionMs ?: 0L)
    return pending
}

private fun dispatchFileSelection(
    model: IrisAppViewModel,
    detail: VersionDetailUi,
    file: VersionFileUi,
    onFailure: (String) -> Unit,
): PendingVersionLaunch? {
    val currentSource = model.sourceSearch.state.value
    val hasPlayRequest = file.raw.child("playRequest").isNotEmpty()
    val fileId = file.raw.text("fileId", file.raw.text("id"))
    if (!hasPlayRequest && (currentSource.selection == null || fileId.isBlank())) {
        onFailure("该文件缺少有效播放参数，请重新选择分集。")
        return null
    }
    val currentPlayback = model.playback.state.value
    val pending = PendingVersionLaunch(
        itemKey = "file-${file.id}-${file.index}",
        title = file.name,
        streamId = file.id,
        isFileChoice = true,
        targetMediaKey = detail.mediaKey,
        targetBefore = currentPlayback.target,
        requestIdBefore = currentPlayback.engine.requestId,
        errorBefore = currentPlayback.error,
        detailErrorBefore = currentSource.detailError,
        parserUrlBefore = currentSource.parserUrl,
        retryFile = file,
    )
    model.sourceSearch.chooseFile(file.raw)
    return pending
}

private fun resolveRetryAction(
    retryable: Boolean,
    episode: VersionEpisodeUi?,
    file: VersionFileUi?,
    onPlayEpisode: (VersionEpisodeUi) -> Unit,
    onChooseFile: (VersionFileUi) -> Unit,
): (() -> Unit)? = when {
    !retryable -> null
    episode != null -> ({ onPlayEpisode(episode) })
    file != null -> ({ onChooseFile(file) })
    else -> null
}

internal fun isVersionDetailLoading(
    route: MobileRoute.Version,
    sourceState: SourceSearchState,
    detail: VersionDetailUi,
    detailLoadTriggered: Boolean,
): Boolean {
    val routeMediaKey = resolveVersionMediaKey(route, sourceState)
    val loadingThisKey = sourceState.loadingDetail && routeMediaKey != null && sourceState.detailKey == routeMediaKey
    val awaitingInitialLoad = routeMediaKey != null && !detailLoadTriggered && detail.lines.isEmpty() && detail.unavailable == null
    return loadingThisKey || awaitingInitialLoad
}
