package app.irisoptic.uimobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisRadiusTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.CastResult
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.isDlnaCastUrl
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.IrisDanmakuController
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuOverlay
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.ui.IrisVideoSurface
import app.irisoptic.player.util.PipHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiQualityOption

@Composable
fun MobileTestPlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialUrl: String? = null,
    initialTitle: String? = null,
    autoPlay: Boolean = false,
    initialHeaders: Map<String, String> = emptyMap(),
    initialStartPositionMs: Long = 0L,
    effectiveStartMs: Long = 0L,
    playbackRequestId: Long = 0L,
    isLive: Boolean = false,
    historySiteKey: String = "",
    historyItemId: String = "",
    skipIntroMs: Long = 0L,
    skipOutroMs: Long = 0L,
    playbackPrefs: IrisPlaybackPrefs = IrisPlaybackPrefs(),
    onUpdatePlaybackPrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit = {},
    onReportProgress: (positionMs: Long, durationMs: Long, force: Boolean) -> Unit = { _, _, _ -> },
    onSaveSkipIntroOutro: (introMs: Long, outroMs: Long) -> Unit = { _, _ -> },
    onShouldSkipOutro: (positionMs: Long, durationMs: Long) -> Boolean = { _, _ -> false },
    onPlayNextEpisode: () -> Boolean = { false },
    onReprobeLines: (() -> Unit)? = null,
    isProbingLines: Boolean = false,
    lines: List<FfiPlayLine> = emptyList(),
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    currentLineIndex: Int = 0,
    currentEpisodeName: String = "",
    switchNotice: String? = null,
    danmakuEnabled: Boolean = true,
    danmakuItems: List<FfiDanmakuItem> = emptyList(),
    isLoadingDanmaku: Boolean = false,
    onDanmakuEnabledChange: (Boolean) -> Unit = {},
    onReloadDanmaku: () -> Unit = {},
    onTryAutoFallbackLine: (String) -> Boolean = { false },
    onSwitchLineEpisode: (Int, Int) -> Unit = { _, _ -> },
    onClearSwitchNotice: () -> Unit = {},
    candidateId: String? = null,
    onPlaybackStarted: (Long, String?, Long) -> Unit = { _, _, _ -> },
    castState: IrisUiState? = null,
    onDiscoverCastDevices: () -> Unit = {},
    onCastCurrent: (FfiDlnaDevice, String) -> Unit = { _, _ -> },
    qualityOptions: List<FfiQualityOption> = emptyList(),
    activeQualityIndex: Int = -1,
    activeQualityLabel: String = "",
    adaptiveSingleStream: Boolean = false,
    onSelectQuality: (FfiQualityOption) -> Unit = {},
) {
    val context = LocalContext.current
    val currentLine = lines.getOrNull(currentLineIndex)
    val currentEpisodeIndex = currentLine?.episodes?.indexOfFirst { it.name == currentEpisodeName } ?: -1
    val nextEpisode = currentLine?.episodes?.getOrNull(currentEpisodeIndex + 1)
        ?.takeIf { !isLive && currentEpisodeIndex >= 0 && currentEpisodeName.isNotBlank() }

    val (session, mappedDanmaku) = rememberMobilePlayerSession(
        context = context,
        initialUrl = initialUrl,
        initialTitle = initialTitle,
        autoPlay = autoPlay,
        initialHeaders = initialHeaders,
        initialStartPositionMs = initialStartPositionMs,
        effectiveStartMs = effectiveStartMs,
        playbackRequestId = playbackRequestId,
        isLive = isLive,
        historySiteKey = historySiteKey,
        historyItemId = historyItemId,
        playbackPrefs = playbackPrefs,
        danmakuEnabled = danmakuEnabled,
        danmakuItems = danmakuItems,
        lines = lines,
        currentLineIndex = currentLineIndex,
        currentEpisodeIndex = currentEpisodeIndex,
        nextEpisode = nextEpisode,
        candidateId = candidateId,
        castResultKey = castState?.castResult,
        onReportProgress = onReportProgress,
        onPlayNextEpisode = onPlayNextEpisode,
        onSwitchLineEpisode = onSwitchLineEpisode,
        onTryAutoFallbackLine = onTryAutoFallbackLine,
        onClearSwitchNotice = onClearSwitchNotice,
        onPlaybackStarted = onPlaybackStarted,
    )

    val controller = session.controller
    val snapshot by controller.snapshot.collectAsStateWithLifecycle()
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    val topOffset = with(density) { (-14).dp.roundToPx() }
    val bottomOffset = with(density) { 20.dp.roundToPx() }

    val lineName = currentLine?.name?.ifBlank { "线路${currentLineIndex + 1}" }
    val activeQuality = remember(snapshot.videoTracks) {
        snapshot.videoTracks.firstOrNull { it.selected }?.label?.takeIf { it.isNotBlank() }
    }
    val hudSubtitle = listOfNotNull(lineName, activeQuality).joinToString(" · ")
    val hostActivity = remember(context) { context.findHostActivity() }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var screenLocked by remember { mutableStateOf(false) }
    var lockButtonVisible by remember { mutableStateOf(false) }
    var lockButtonTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(screenLocked, lockButtonVisible, lockButtonTick) {
        if (screenLocked && lockButtonVisible) {
            delay(3_000L)
            lockButtonVisible = false
        }
    }

    DisposableEffect(hostActivity) {
        onDispose {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun flushAndBack() {
        if (!isLive) {
            val prog = controller.progress.value
            onReportProgress(prog.positionMs, prog.durationMs, true)
            if (!playbackPrefs.incognitoMode && historySiteKey.isNotBlank() && historyItemId.isNotBlank()) {
                controller.captureHistoryThumbnail(historySiteKey, historyItemId, force = true)
            }
        }
        onBack()
    }

    BackHandler {
        when {
            screenLocked -> flushAndBack()
            session.showCastSheet -> session.closeCastSheet()
            session.islandExpanded -> { session.closeIsland(); session.bumpHud() }
            else -> flushAndBack()
        }
    }

    var entered by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { entered = true }
    val stageAlpha by animateFloatAsState(if (entered) 1f else 0f, IrisMotion.sheet(reduced), label = "Player entrance")
    val canSeek by remember(controller, isLive) {
        controller.progress.map { !isLive && it.durationMs > 0L }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = !isLive && controller.progress.value.durationMs > 0L)

    Box(modifier.fillMaxSize().background(CinemaBlack).graphicsLayer { alpha = stageAlpha }) {
        IrisVideoSurface(controller, snapshot.engine, snapshot.aspectMode, Modifier.fillMaxSize())
        if (!isLive) {
            MobileDanmakuGate(
                controller = session.danmakuController,
                config = session.danmakuConfig,
                isPlaying = snapshot.isPlaying,
                progressFlow = controller.progress,
                danmakuItems = mappedDanmaku,
                modifier = Modifier.fillMaxSize(),
            )
        }

        MobilePlayerScenery(session.controlsVisible && !screenLocked, session.cinema, CinemaAccent)
        Box(
            Modifier.matchParentSize().mobilePlayerGestures(
                onTap = {
                    when {
                        screenLocked -> {
                            lockButtonVisible = true
                            lockButtonTick++
                        }
                        session.islandExpanded -> { session.closeIsland(); session.bumpHud() }
                        session.hudVisible -> session.hudVisible = false
                        else -> session.bumpHud()
                    }
                },
                onTogglePlayPause = {
                    if (!screenLocked) session.togglePlayback(snapshot, initialHeaders, candidateId, initialUrl)
                },
                onSeek = if (canSeek && !session.islandExpanded && !screenLocked) {
                    { delta -> session.seekRelative(delta, isLive, onReportProgress) }
                } else null,
                onLevel = { edge, value ->
                    if (!screenLocked) {
                        if (edge == PlayerEdge.Brightness) session.brightness = value else session.volume = value
                        session.activeEdge = edge
                        session.levelTick++
                    }
                },
                locked = screenLocked,
                longPressSpeedEnabled = !isLive && canSeek && !session.islandExpanded && !session.showCastSheet && !screenLocked,
                onLongPressSpeedStart = { session.startLongPressSpeed() },
                onLongPressSpeedEnd = { session.stopLongPressSpeed() },
                horizontalScrubEnabled = canSeek && !session.islandExpanded && !session.showCastSheet && !screenLocked,
                onHorizontalScrubStart = {
                    val pos = controller.progress.value.positionMs
                    session.gestureScrubStartMs = pos
                    session.gestureScrubTargetMs = pos
                },
                onHorizontalScrubDelta = { fraction ->
                    val dur = controller.progress.value.durationMs
                    if (dur > 0L) {
                        val spanMs = dur.coerceIn(60_000L, 180_000L)
                        session.gestureScrubTargetMs = (session.gestureScrubStartMs + (fraction * spanMs).toLong()).coerceIn(0L, dur)
                    }
                },
                onHorizontalScrubEnd = { cancelled ->
                    val target = session.gestureScrubTargetMs
                    val dur = controller.progress.value.durationMs
                    session.gestureScrubTargetMs = null
                    if (!cancelled && target != null && dur > 0L) {
                        controller.seekTo(target)
                        onReportProgress(target, dur, true)
                    }
                },
            ),
        )

        val isPausedIndicator = !snapshot.isPlaying &&
            snapshot.state == PlaybackLifecycleState.READY &&
            snapshot.errorDetail == null &&
            !session.anyPanelOpen &&
            !screenLocked &&
            session.gestureScrubTargetMs == null
        MobilePausedAwareCenterIndicator(
            buffering = snapshot.state == PlaybackLifecycleState.BUFFERING && snapshot.errorDetail == null,
            bufferedPercent = snapshot.bufferedPercent,
            paused = isPausedIndicator,
            isLive = isLive,
            progressFlow = controller.progress,
            onResume = {
                session.togglePlayback(snapshot, initialHeaders, candidateId, initialUrl)
                session.bumpHud()
            },
            modifier = Modifier.align(Alignment.Center),
        )

        MobilePlayerScrubOverlay(
            targetMs = session.gestureScrubTargetMs,
            deltaMs = (session.gestureScrubTargetMs ?: session.gestureScrubStartMs) - session.gestureScrubStartMs,
            durationMs = controller.progress.value.durationMs,
            modifier = Modifier.align(Alignment.Center),
        )
        Box(
            modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(0.5f),
            contentAlignment = Alignment.Center,
        ) {
            MobilePlayerFlash(
                visible = session.flashVisible && session.gestureScrubTargetMs == null && (session.flash?.direction ?: 0) < 0,
                flash = session.flash,
            )
        }
        Box(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.5f),
            contentAlignment = Alignment.Center,
        ) {
            MobilePlayerFlash(
                visible = session.flashVisible && session.gestureScrubTargetMs == null && (session.flash?.direction ?: 0) > 0,
                flash = session.flash,
            )
        }
        MobilePlayerFlash(
            visible = session.flashVisible && session.gestureScrubTargetMs == null && (session.flash?.direction ?: 0) == 0,
            flash = session.flash,
            modifier = Modifier.align(Alignment.Center),
        )
        MobilePlayerSpeedCapsule(
            visible = session.longPressSpeedActive,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 18.dp),
        )
        MobilePlayerPillar(
            edge = session.activeEdge ?: PlayerEdge.Volume,
            shown = session.activeEdge != null,
            level = if (session.activeEdge == PlayerEdge.Brightness) session.brightness else session.volume,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
        )

        AnimatedVisibility(
            visible = screenLocked && lockButtonVisible,
            enter = fadeIn(IrisMotion.fast(reduced)),
            exit = fadeOut(IrisMotion.fast(reduced)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(start = 20.dp),
        ) {
            PlayerTextButton(
                label = "解锁",
                onClick = {
                    screenLocked = false
                    lockButtonVisible = false
                    session.showFlash(PlayerFlash("屏幕已解锁", Icons.Rounded.LockOpen))
                    session.bumpHud()
                },
                modifier = Modifier.mobileHudGlass(),
                icon = Icons.Rounded.LockOpen,
            )
        }

        AnimatedVisibility(
            visible = session.controlsVisible && !screenLocked,
            enter = fadeIn(IrisMotion.tween(MobilePlayerMotion.hudTopMs, reduced)) + slideInVertically(IrisMotion.tween(MobilePlayerMotion.hudTopMs, reduced)) { topOffset },
            exit = fadeOut(IrisMotion.tween(MobilePlayerMotion.hudTopMs, reduced)) + slideOutVertically(IrisMotion.tween(MobilePlayerMotion.hudTopMs, reduced)) { topOffset },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            MobilePlayerTopBar(
                title = if (currentEpisodeName.isBlank()) session.currentTitle else session.currentTitle.removeSuffix(" · $currentEpisodeName"),
                subtitle = hudSubtitle,
                isLive = isLive,
                danmakuEnabled = session.danmakuConfig.enabled,
                onBack = ::flushAndBack,
                onToggleDanmaku = {
                    val next = !session.danmakuConfig.enabled
                    session.danmakuConfig = session.danmakuConfig.copy(enabled = next)
                    onDanmakuEnabledChange(next)
                    session.bumpHud()
                },
                onOpenCast = if (castState == null || session.playbackUrl == null) null else {
                    {
                        session.islandPanel = MobileIslandPanel.Cast.takeUnless { it == session.islandPanel }
                        session.bumpHud()
                        if (session.islandPanel == MobileIslandPanel.Cast && session.playbackUrl?.let(::isDlnaCastUrl) == true) {
                            onDiscoverCastDevices()
                        }
                    }
                },
                onEnterPip = {
                    if (!PipHelper.enterPip(context)) session.actionNotice = "当前设备或系统不支持画中画"
                    session.bumpHud()
                },
                badgeText = currentEpisodeName.takeIf { it.isNotBlank() && !isLive },
                isLandscape = isLandscape,
                onToggleOrientation = hostActivity?.let { activity ->
                    {
                        activity.requestedOrientation = if (isLandscape) {
                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                        session.bumpHud()
                    }
                },
                onLockScreen = {
                    session.closeIsland()
                    screenLocked = true
                    lockButtonVisible = true
                    lockButtonTick++
                    session.showFlash(PlayerFlash("已锁定屏幕", Icons.Rounded.Lock))
                },
            )
        }

        val activeCastDevice = (castState?.castResult as? CastResult.Success)?.deviceName
            ?.takeUnless { session.castBannerDismissed || session.anyPanelOpen }
        Column(
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobilePlayerCastBanner(
                deviceName = activeCastDevice,
                onDisconnect = {
                    session.castBannerDismissed = true
                    session.actionNotice = "已断开投屏"
                },
            )
            MobilePlayerNotice(
                message = (switchNotice ?: session.actionNotice).takeUnless { session.anyPanelOpen },
                icon = if (switchNotice != null) Icons.Rounded.SwapVert else Icons.Rounded.Info,
            )
        }

        if (switchNotice == null && snapshot.errorDetail != null && !session.anyPanelOpen) {
            MobilePlayerErrorCard(
                errorDetail = snapshot.errorDetail ?: "播放加载失败",
                hasLines = lines.isNotEmpty(),
                onSwitchLine = { session.islandPanel = MobileIslandPanel.Lines; session.hudVisible = true },
                onRetry = {
                    val target = session.playbackUrl?.trim().orEmpty()
                    if (target.isNotEmpty()) {
                        session.loadMedia(PlaybackMediaSpec(target, session.currentTitle, session.buildRequestHeaders(initialHeaders)), candidateId, initialUrl)
                    }
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }

        MobilePlayerSkipCapsules(
            progressFlow = controller.progress,
            snapshot = snapshot,
            isLive = isLive,
            visibleBase = !session.anyPanelOpen && !screenLocked,
            skipIntroMs = skipIntroMs,
            nextEpisodeLabel = nextEpisode?.name?.ifBlank { "第 ${currentEpisodeIndex + 2} 集" },
            onShouldSkipOutro = onShouldSkipOutro,
            onSkipIntro = {
                val dur = controller.progress.value.durationMs
                val target = if (dur > 0L) skipIntroMs.coerceAtMost(dur) else skipIntroMs
                controller.seekTo(target)
                onReportProgress(target, dur, true)
                session.showFlash(PlayerFlash("已跳过片头", Icons.Rounded.SkipNext, 1))
            },
            onPlayNext = {
                if (!isLive) {
                    val prog = controller.progress.value
                    onReportProgress(prog.positionMs, prog.durationMs, true)
                }
                if (!onPlayNextEpisode() && nextEpisode != null) {
                    onSwitchLineEpisode(currentLineIndex, currentEpisodeIndex + 1)
                }
            },
            slideOffsetPx = bottomOffset,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(end = 16.dp, bottom = 164.dp),
        )

        val renderDrawerContent: @Composable (MobileIslandPanel, Boolean) -> Unit = { openPanel, isSideDrawer ->
            when (openPanel) {
                MobileIslandPanel.Settings -> MobilePlayerSettingsSheet(
                    snapshot = snapshot,
                    activeTab = session.settingsTab,
                    isLive = isLive,
                    preferSoftDecode = session.preferSoftDecode,
                    skipIntroMs = skipIntroMs,
                    skipOutroMs = skipOutroMs,
                    canMarkSkip = !isLive && lines.isNotEmpty(),
                    danmakuConfig = session.danmakuConfig,
                    danmakuCount = danmakuItems.size,
                    isLoadingDanmaku = isLoadingDanmaku,
                    onSelectTab = { session.settingsTab = it },
                    onClose = { session.closeIsland(); session.bumpHud() },
                    onSwitchEngine = { session.switchEngine(it, onUpdatePlaybackPrefs) },
                    onToggleSoftDecode = { session.toggleSoftDecode(it, onUpdatePlaybackPrefs) },
                    cinema = session.cinema,
                    onSelectAspect = session::selectAspect,
                    onSelectSpeed = controller::setSpeed,
                    onMarkIntro = { session.markIntro(skipOutroMs, onSaveSkipIntroOutro) },
                    onMarkOutro = { session.markOutro(skipIntroMs, onSaveSkipIntroOutro) },
                    onClearSkipMarkers = { onSaveSkipIntroOutro(0L, 0L); session.actionNotice = "已清除片头片尾标记" },
                    onSelectVideoTrack = controller::selectVideoTrack,
                    onSelectAudioTrack = controller::selectAudioTrack,
                    onSelectSubtitleTrack = controller::selectSubtitleTrack,
                    onUpdateDanmaku = { updated ->
                        val toggled = updated.enabled != session.danmakuConfig.enabled
                        session.danmakuConfig = updated
                        if (toggled) onDanmakuEnabledChange(updated.enabled)
                    },
                    onReloadDanmaku = onReloadDanmaku,
                    onLaunchExternal = { session.launchExternal(context, initialHeaders) },
                    onEnterPip = {
                        if (!PipHelper.enterPip(context)) session.actionNotice = "当前设备或系统不支持画中画"
                        session.closeIsland()
                        session.bumpHud()
                    },
                    onLockScreen = {
                        session.closeIsland()
                        screenLocked = true
                        lockButtonVisible = true
                        lockButtonTick++
                        session.showFlash(PlayerFlash("已锁定屏幕", Icons.Rounded.Lock))
                    },
                    qualityOptions = qualityOptions,
                    adaptiveSingleStream = adaptiveSingleStream,
                    isSideDrawer = isSideDrawer,
                )

                MobileIslandPanel.Cast -> {
                    val activeUrl = session.playbackUrl.orEmpty()
                    if (castState != null) {
                        MobilePlayerCastDrawer(
                            state = castState,
                            localFile = !isDlnaCastUrl(activeUrl),
                            castActive = castState.castResult is CastResult.Success && !session.castBannerDismissed,
                            onDiscover = onDiscoverCastDevices,
                            onSelect = { device ->
                                if (activeUrl.isNotBlank()) {
                                    session.castBannerDismissed = false
                                    onCastCurrent(device, activeUrl)
                                }
                            },
                            onDisconnectCast = {
                                session.castBannerDismissed = true
                                session.closeIsland()
                                session.actionNotice = "已断开投屏"
                            },
                            onClose = { session.closeIsland(); session.bumpHud() },
                            isSideDrawer = isSideDrawer,
                        )
                    }
                }

                MobileIslandPanel.Quality -> MobilePlayerQualitySheet(
                    qualityOptions = qualityOptions,
                    activeQualityIndex = activeQualityIndex,
                    activeQualityLabel = activeQualityLabel,
                    onSelectQuality = { option ->
                        onSelectQuality(option)
                        session.closeIsland()
                        session.bumpHud()
                    },
                    onClose = { session.closeIsland(); session.bumpHud() },
                    isSideDrawer = isSideDrawer,
                )

                MobileIslandPanel.Speed -> MobilePlayerSpeedSheet(
                    currentSpeed = snapshot.speed,
                    onSelectSpeed = { speed ->
                        controller.setSpeed(speed)
                        session.closeIsland()
                        session.bumpHud()
                    },
                    onClose = { session.closeIsland(); session.bumpHud() },
                    isSideDrawer = isSideDrawer,
                )

                MobileIslandPanel.Lines,
                MobileIslandPanel.Episodes -> MobilePlayerLineEpisodeSheet(
                    lines = lines,
                    currentLineIndex = currentLineIndex,
                    currentEpisodeName = currentEpisodeName,
                    episodesOnly = openPanel == MobileIslandPanel.Episodes,
                    lineProbeMap = lineProbeMap,
                    isProbingLines = isProbingLines,
                    onReprobeLines = onReprobeLines,
                    onSelectLineEpisode = { lineIdx, epIdx ->
                        if (!isLive) {
                            val prog = controller.progress.value
                            onReportProgress(prog.positionMs, prog.durationMs, true)
                        }
                        session.closeIsland()
                        onSwitchLineEpisode(lineIdx, epIdx)
                        session.bumpHud()
                    },
                    onClose = { session.closeIsland(); session.bumpHud() },
                    isSideDrawer = isSideDrawer,
                )
            }
        }

        if (isLandscape) {
            val sideDrawerOffsetPx = with(density) { 336.dp.roundToPx() }
            val lastSidePanel = remember { mutableStateOf(session.islandPanel) }
            SideEffect { if (session.islandPanel != null) lastSidePanel.value = session.islandPanel }
            AnimatedVisibility(
                visible = session.controlsVisible && !screenLocked && session.islandPanel != null,
                enter = fadeIn(IrisMotion.fast(reduced)) + slideInHorizontally(IrisMotion.springPanel(reduced)) { sideDrawerOffsetPx },
                exit = fadeOut(IrisMotion.fast(reduced)) + slideOutHorizontally(IrisMotion.springPanel(reduced)) { sideDrawerOffsetPx },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(top = 64.dp, bottom = 92.dp, end = 12.dp),
            ) {
                val drawerShape = RoundedCornerShape(IrisRadiusTokens.card.dp)
                Box(
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight()
                        .irisGlass(IrisGlassVariant.PlayerDock, drawerShape)
                        .border(1.dp, IrisTheme.palette.playerDockBorder, drawerShape)
                        .clip(drawerShape),
                ) {
                    (session.islandPanel ?: lastSidePanel.value)?.let { openPanel ->
                        renderDrawerContent(openPanel, true)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = session.controlsVisible && !screenLocked,
            enter = fadeIn(IrisMotion.sheet(reduced)) + slideInVertically(IrisMotion.sheet(reduced)) { bottomOffset },
            exit = fadeOut(IrisMotion.sheet(reduced)) + slideOutVertically(IrisMotion.sheet(reduced)) { bottomOffset },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val bottomBar: @Composable () -> Unit = {
                MobilePlayerBottomBar(
                    snapshot = snapshot,
                    isLive = isLive,
                    seekable = canSeek,
                    onTogglePlayPause = { session.togglePlayback(snapshot, initialHeaders, candidateId, initialUrl) },
                    onSeek = { delta -> session.seekRelative(delta, isLive, onReportProgress) },
                    panel = session.islandPanel,
                    lineLabel = if (lines.isEmpty()) null else "线路",
                    episodeLabel = currentLine?.episodes?.size?.takeIf { it > 1 }?.let {
                        if (currentEpisodeIndex >= 0) "${currentEpisodeIndex + 1}/$it" else "选集"
                    },
                    onPanel = { requested ->
                        session.islandPanel = requested.takeUnless { it == session.islandPanel }
                        session.bumpHud()
                    },
                    qualityOptions = qualityOptions,
                    activeQualityIndex = activeQualityIndex,
                    activeQualityLabel = activeQualityLabel,
                    onOpenQuality = {
                        session.islandPanel = MobileIslandPanel.Quality.takeUnless { it == session.islandPanel }
                        session.bumpHud()
                    },
                    onOpenSpeed = {
                        session.islandPanel = MobileIslandPanel.Speed.takeUnless { it == session.islandPanel }
                        session.bumpHud()
                    },
                )
            }
            Column(
                Modifier
                    .navigationBarsPadding()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                    .widthIn(max = if (isLandscape) 640.dp else 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isLive) {
                    if (isLandscape || !session.islandExpanded) {
                        MobileTimelineRow(controller.progress, session.scrubPositionMs, CinemaAccent, { session.scrubPositionMs = it; session.bumpHud() }) {
                            session.scrubPositionMs?.let { target ->
                                controller.seekTo(target)
                                onReportProgress(target, controller.progress.value.durationMs, true)
                            }
                            session.scrubPositionMs = null
                            session.bumpHud()
                        }
                    } else {
                        MobileCompactTimelineStrip(controller.progress)
                    }
                }
                if (isLandscape) {
                    val barShape = RoundedCornerShape(IrisRadiusTokens.overlay.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .irisGlass(IrisGlassVariant.Cinema, barShape)
                            .clip(barShape),
                    ) {
                        bottomBar()
                    }
                } else {
                    MobilePlayerMorphIsland(
                        panel = session.islandPanel,
                        panelContent = { openPanel -> renderDrawerContent(openPanel, false) },
                        transport = bottomBar,
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
private fun MobilePausedAwareCenterIndicator(
    buffering: Boolean,
    bufferedPercent: Int,
    paused: Boolean,
    isLive: Boolean,
    progressFlow: StateFlow<PlayerProgress>,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pausedCaption = when {
        !paused -> ""
        isLive -> "LIVE · PAUSED"
        else -> {
            val currentProg by progressFlow.collectAsStateWithLifecycle()
            "PAUSED · ${formatTimeMs(currentProg.positionMs)} / ${formatTimeMs(currentProg.durationMs)}"
        }
    }
    MobilePlayerCenterIndicator(
        buffering = buffering,
        bufferedPercent = bufferedPercent,
        paused = paused,
        pausedCaption = pausedCaption,
        onResume = onResume,
        modifier = modifier,
    )
}

@Composable
private fun MobileDanmakuGate(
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
