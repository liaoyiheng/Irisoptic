package app.irisoptic.uitv

import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.isDlnaCastUrl
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.IrisDanmakuController
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuOverlay
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import kotlinx.coroutines.flow.StateFlow
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiQualityOption
import app.irisoptic.player.ui.IrisVideoSurface

internal data class TvPlayerFocusHandles(
    val playButton: FocusRequester = FocusRequester(),
    val timeline: FocusRequester = FocusRequester(),
    val panelEntry: FocusRequester = FocusRequester(),
    val panelClose: FocusRequester = FocusRequester(),
    val restoreHud: FocusRequester = FocusRequester(),
    val viewport: FocusRequester = FocusRequester(),
    val errorPrimary: FocusRequester = FocusRequester(),
    val emptyGuide: FocusRequester = FocusRequester(),
)

internal data class TvPlayerStageModel(
    val currentUrl: String,
    val currentTitle: String,
    val hudSubtitle: String,
    val currentEpisodeName: String,
    val isLive: Boolean,
    val showHud: Boolean,
    val zenMode: Boolean,
    val cinemaMode: Boolean,
    val preferSoftDecode: Boolean,
    val skipIntroMs: Long,
    val skipOutroMs: Long,
    val panel: TvPlayerPanel?,
    val switchNotice: String?,
    val notice: String?,
    val danmakuConfig: DanmakuOverlayConfig,
    val danmakuItems: List<IrisDanmakuEntry>,
    val isLoadingDanmaku: Boolean,
    val lines: List<FfiPlayLine>,
    val lineProbeMap: Map<String, FfiLineProbeStatus>,
    val currentLineIndex: Int,
    val currentEpisodeIndex: Int,
    val nextEpisode: Pair<Int, String>?,
    val latencyLabel: String?,
    val resolvedCurrentStream: Boolean,
    val verifiedStartupLatencyMs: UInt?,
    val castState: IrisUiState?,
    val activeCastDeviceName: String?,
    val qualityOptions: List<FfiQualityOption> = emptyList(),
    val activeQualityIndex: Int = -1,
    val activeQualityLabel: String = "",
    val adaptiveSingleStream: Boolean = false,
)

internal data class TvPlayerStageActions(
    val onBack: () -> Unit,
    val onTogglePlayPause: () -> Unit,
    val onSeekBy: (Long) -> Unit,
    val onSeekTo: (Long) -> Unit,
    val onSeekFinished: (Long) -> Unit,
    val onSelectPanel: (TvPlayerPanel?) -> Unit,
    val onEnterZen: () -> Unit,
    val onRestoreHud: () -> Unit,
    val onToggleHudByClick: () -> Unit,
    val onBumpHud: () -> Unit,
    val onResetHudTimer: () -> Unit,
    val onShowNotice: (String) -> Unit,
    val onToggleDanmaku: () -> Unit,
    val onReloadDanmaku: () -> Unit,
    val onSendSampleDanmaku: () -> Unit,
    val onSwitchEngine: (PlayerEngineKind) -> Unit,
    val onToggleSoftDecode: (Boolean) -> Unit,
    val onSelectAspect: (VideoAspectMode?) -> Unit,
    val onMarkIntro: (Long) -> Unit,
    val onMarkOutro: (Long) -> Unit,
    val onClearSkipMarkers: () -> Unit,
    val onSkipIntro: () -> Unit,
    val onShouldSkipOutro: (Long, Long) -> Boolean,
    val onPlayNextEpisode: () -> Unit,
    val onSelectLineEpisode: (Int, Int) -> Unit,
    val onReprobeLines: () -> Unit,
    val onRetryStream: () -> Unit,
    val onPickLocalFile: () -> Unit,
    val onLaunchExternal: () -> Unit,
    val onDiscoverCastDevices: () -> Unit,
    val onCastToDevice: (FfiDlnaDevice) -> Unit,
    val onDisconnectCast: () -> Unit,
    val onSelectQuality: (FfiQualityOption) -> Unit = {},
)

@Composable
internal fun TvPlayerStage(
    controller: UnifiedIrisPlayerController,
    danmakuController: IrisDanmakuController,
    snapshot: PlayerSnapshot,
    feedback: TvPlayerFeedback,
    focus: TvPlayerFocusHandles,
    scrubState: TvTimelineScrubState,
    model: TvPlayerStageModel,
    actions: TvPlayerStageActions,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val (topEnter, topExit) = tvHudMotion((-14).dp, top = true)
    val (bottomEnter, bottomExit) = tvHudMotion(20.dp)
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion) { entrance.animateTo(1f, IrisMotion.sheet(reducedMotion)) }

    val anyPanelOpen = model.panel != null
    val currentLine = model.lines.getOrNull(model.currentLineIndex)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .tvPlayerKeyHandler(
                showHud = model.showHud,
                zenMode = model.zenMode,
                hasBlockingOverlay = snapshot.errorDetail != null || model.currentUrl.isBlank(),
                isLive = model.isLive,
                canSeek = { controller.progress.value.durationMs > 0L },
                durationMsProvider = { controller.progress.value.durationMs },
                positionMsProvider = { controller.progress.value.positionMs },
                scrubState = scrubState,
                feedback = feedback,
                onSeekBy = actions.onSeekBy,
                onTogglePlayPause = actions.onTogglePlayPause,
                onBumpHud = actions.onBumpHud,
                onResetHudTimer = actions.onResetHudTimer,
                onFixedVolumeNotice = actions.onShowNotice,
            )
            .focusRequester(focus.viewport)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                when {
                    model.panel != null -> actions.onSelectPanel(null)
                    model.zenMode -> actions.onRestoreHud()
                    else -> actions.onToggleHudByClick()
                }
            },
    ) {
        IrisVideoSurface(
            controller = controller,
            engine = snapshot.engine,
            aspectMode = snapshot.aspectMode,
            modifier = Modifier.fillMaxSize(),
        )
        TvCinemaShading(model.cinemaMode, model.showHud)
        if (!model.zenMode && !model.isLive) {
            TvDanmakuLayer(
                controller = danmakuController,
                config = model.danmakuConfig,
                isPlaying = snapshot.isPlaying,
                progressFlow = controller.progress,
                danmakuItems = model.danmakuItems,
                modifier = Modifier.fillMaxSize(),
            )
        }

        AnimatedVisibility(
            visible = model.showHud,
            enter = topEnter,
            exit = topExit,
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val cleanTitle = if (model.currentEpisodeName.isBlank()) {
                model.currentTitle
            } else {
                model.currentTitle.removeSuffix(" · ${model.currentEpisodeName}")
            }
            val specBadge = model.activeQualityLabel.takeIf { it.isNotBlank() }
                ?: formatCleanTvQualityBadge(snapshot.videoTracks.firstOrNull { it.selected }?.label)
            TvPlayerTopBar(
                title = cleanTitle,
                episode = model.currentEpisodeName,
                isLive = model.isLive,
                danmakuEnabled = model.danmakuConfig.enabled,
                castActive = model.panel == TvPlayerPanel.Cast || model.activeCastDeviceName != null,
                onBack = actions.onBack,
                onToggleDanmaku = actions.onToggleDanmaku,
                onOpenCast = if (model.castState == null) null else { { actions.onSelectPanel(TvPlayerPanel.Cast) } },
                specBadge = specBadge,
            )
        }

        if (model.castState != null) {
            TvCastStatus(
                deviceName = model.activeCastDeviceName,
                visible = !anyPanelOpen && !model.zenMode,
                onDisconnect = actions.onDisconnectCast,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        TvPlayerFeedbackOverlays(feedback)
        TvPlayerBufferingIndicator(
            visible = snapshot.state == PlaybackLifecycleState.BUFFERING &&
                snapshot.errorDetail == null && model.currentUrl.isNotBlank(),
            modifier = Modifier.align(Alignment.Center),
        )
        TvRestoreHud(model.zenMode, focus.restoreHud, Modifier.align(Alignment.BottomEnd), actions.onRestoreHud)

        when {
            model.switchNotice != null && !anyPanelOpen && !model.zenMode ->
                TvPlayerSwitchNoticeBanner(model.switchNotice, Modifier.align(Alignment.TopCenter))
            snapshot.errorDetail != null && !anyPanelOpen && !model.zenMode ->
                TvPlayerErrorCard(
                    errorDetail = snapshot.errorDetail ?: "播放加载失败",
                    hasLines = model.lines.isNotEmpty(),
                    primaryFocus = focus.errorPrimary,
                    onSwitchLine = { actions.onSelectPanel(TvPlayerPanel.Lines) },
                    onRetry = actions.onRetryStream,
                    modifier = Modifier.align(Alignment.Center),
                )
            model.currentUrl.isBlank() && !anyPanelOpen && !model.zenMode ->
                TvPlayerEmptyGuideCard(
                    primaryFocus = focus.emptyGuide,
                    onPickLocalFile = actions.onPickLocalFile,
                    onBack = actions.onBack,
                    modifier = Modifier.align(Alignment.Center),
                )
            model.notice != null && !anyPanelOpen && !model.zenMode ->
                TvPlayerNoticeBanner(model.notice, Modifier.align(Alignment.TopCenter))
        }

        if (!model.isLive && model.skipIntroMs > 0L) {
            TvSkipIntroPill(
                progressFlow = controller.progress,
                skipIntroMs = model.skipIntroMs,
                visible = model.showHud && model.panel == null,
                modifier = Modifier.align(Alignment.BottomEnd),
                onSkipIntro = actions.onSkipIntro,
            )
        }
        if (!model.isLive && model.nextEpisode != null) {
            TvNextEpisode(
                progressFlow = controller.progress,
                playbackEnded = snapshot.state == PlaybackLifecycleState.ENDED,
                skipOutroMs = model.skipOutroMs,
                onShouldSkipOutro = actions.onShouldSkipOutro,
                visible = model.showHud && model.panel == null,
                name = model.nextEpisode.second,
                modifier = Modifier.align(Alignment.BottomEnd),
                onSelect = actions.onPlayNextEpisode,
            )
        }

        AnimatedVisibility(
            visible = model.showHud,
            enter = bottomEnter,
            exit = bottomExit,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            TvPlayerBottomBar(
                snapshot = snapshot,
                progressFlow = controller.progress,
                isLive = model.isLive,
                hasLines = model.lines.isNotEmpty(),
                episodeCount = currentLine?.episodes?.size ?: 0,
                currentEpisodeIndex = model.currentEpisodeIndex,
                lineLatency = model.latencyLabel,
                hasCast = model.castState != null,
                playButtonFocus = focus.playButton,
                timelineFocus = focus.timeline,
                panelFocus = focus.panelEntry,
                scrubState = scrubState,
                panel = model.panel,
                panelContent = { displayed ->
                    TvPlayerStagePanelContent(
                        displayed = displayed,
                        controller = controller,
                        snapshot = snapshot,
                        entryFocus = focus.panelEntry,
                        closeFocus = focus.panelClose,
                        model = model,
                        actions = actions,
                    )
                },
                onTogglePlayPause = actions.onTogglePlayPause,
                onReplay10 = { actions.onSeekBy(-10_000L); actions.onBumpHud() },
                onForward10 = { actions.onSeekBy(10_000L); actions.onBumpHud() },
                onBumpHud = actions.onBumpHud,
                onSeek = actions.onSeekTo,
                onSeekFinished = actions.onSeekFinished,
                onSelectPanel = actions.onSelectPanel,
                onMute = if (feedback.canAdjustVolume) {
                    { feedback.adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE) }
                } else null,
                qualityOptions = model.qualityOptions,
                activeQualityLabel = model.activeQualityLabel,
            )
        }

        Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - entrance.value }.background(IrisDarkPalette.bgSunk))
    }
}

@Composable
private fun TvPlayerStagePanelContent(
    displayed: TvPlayerPanel,
    controller: UnifiedIrisPlayerController,
    snapshot: PlayerSnapshot,
    entryFocus: FocusRequester,
    closeFocus: FocusRequester,
    model: TvPlayerStageModel,
    actions: TvPlayerStageActions,
) {
    when (displayed) {
        TvPlayerPanel.Settings -> TvPlayerSettingsPanel(
            snapshot = snapshot,
            progressFlow = controller.progress,
            cinemaMode = model.cinemaMode,
            isLive = model.isLive,
            skipIntroMs = model.skipIntroMs,
            skipOutroMs = model.skipOutroMs,
            danmakuEnabled = model.danmakuConfig.enabled,
            entryFocus = entryFocus,
            closeFocus = closeFocus,
            onClose = { actions.onSelectPanel(null) },
            onSelectAspect = actions.onSelectAspect,
            onSelectSpeed = controller::setSpeed,
            onSelectAudioTrack = controller::selectAudioTrack,
            onSelectSubtitleTrack = controller::selectSubtitleTrack,
            onMarkIntro = actions.onMarkIntro,
            onMarkOutro = actions.onMarkOutro,
            onClearSkipMarkers = actions.onClearSkipMarkers,
            onToggleDanmaku = actions.onToggleDanmaku,
        )
        TvPlayerPanel.Cast -> if (model.castState != null) {
            TvCastMorphPanel(
                localFile = !isDlnaCastUrl(model.currentUrl),
                state = model.castState,
                activeCastDeviceName = model.activeCastDeviceName,
                entryFocus = entryFocus,
                closeFocus = closeFocus,
                onDiscover = actions.onDiscoverCastDevices,
                onSelect = actions.onCastToDevice,
                onDisconnect = actions.onDisconnectCast,
                onClose = { actions.onSelectPanel(null) },
            )
        }
        TvPlayerPanel.Quality -> TvPlayerQualityPanel(
            qualityOptions = model.qualityOptions,
            activeQualityIndex = model.activeQualityIndex,
            activeQualityLabel = model.activeQualityLabel,
            entryFocus = entryFocus,
            closeFocus = closeFocus,
            onSelectQuality = { option ->
                actions.onSelectQuality(option)
                actions.onSelectPanel(null)
            },
            onClose = { actions.onSelectPanel(null) },
        )
        TvPlayerPanel.Lines, TvPlayerPanel.Episodes -> TvPlayerLineEpisodePanel(
            panel = displayed,
            lines = model.lines,
            currentLineIndex = model.currentLineIndex,
            currentEpisodeName = model.currentEpisodeName,
            entryFocus = entryFocus,
            closeFocus = closeFocus,
            onSelectLineEpisode = actions.onSelectLineEpisode,
            onReprobeLines = actions.onReprobeLines,
            onClose = { actions.onSelectPanel(null) },
            lineProbeMap = model.lineProbeMap,
        )
    }
}

private fun formatCleanTvQualityBadge(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val lower = text.lowercase()
    return when {
        "3840" in lower || "2160" in lower || "4k" in lower || "uhd" in lower -> "4K"
        "2560" in lower || "1440" in lower || "2k" in lower -> "2K"
        "1920" in lower || "1080" in lower -> "1080P"
        "1280" in lower || "720" in lower -> "720P"
        "exo" in lower || "mpv" in lower || "硬解" in text || "软解" in text -> null
        else -> text
    }
}

@Composable
private fun TvDanmakuLayer(
    controller: IrisDanmakuController,
    config: DanmakuOverlayConfig,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlayerProgress>,
    danmakuItems: List<IrisDanmakuEntry>,
    modifier: Modifier = Modifier,
) {
    val positionMs = if (config.enabled && danmakuItems.isNotEmpty()) {
        progressFlow.collectAsStateWithLifecycle().value.positionMs
    } else {
        0L
    }
    IrisDanmakuOverlay(
        controller = controller,
        config = config,
        isPlaying = isPlaying,
        positionMs = positionMs,
        danmakuItems = danmakuItems,
        modifier = modifier,
    )
}
