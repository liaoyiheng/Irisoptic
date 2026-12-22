package app.irisoptic.uimobile.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import app.irisoptic.uimobile.cast.CastSheetOverlay
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

private const val ResumeBannerDurationMs = 6_000L

/**
 * Full-screen VOD player aligned 1:1 with `public/mobile/player.mjs` and `player-touch.mjs`.
 * Strictly omits online subtitle search/loading and VOD danmaku; session playback speed is non-persistent.
 */
@Composable
fun FullScreenPlayerScreen(
    route: MobileRoute.Player,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenSources: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playbackState = model.playback.screenPlaybackState()
    val activity = LocalContext.current.findHostActivity()
    val initialOrientation = rememberSaveable {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    val enteredFromPortrait = rememberSaveable {
        isActivityCurrentlyPortrait(activity)
    }
    val handleBack: () -> Unit = {
        restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
        onBack()
    }

    val visible = rememberSaveable { mutableStateOf(true) }
    val locked = rememberSaveable { mutableStateOf(false) }
    val landscape = rememberSaveable { mutableStateOf(true) }
    val controls = remember { VodControls(visible, locked, landscape) }

    PlayerImmersiveLifecycleEffect(
        activity = activity,
        isLandscape = controls.isLandscape,
        initialOrientation = initialOrientation,
        enteredFromPortrait = enteredFromPortrait,
        onDisposeReset = { model.playback.setSpeed(1.0f) },
    )
    controls.PlayerEffects(route, model, playbackState, handleBack)
    CinemaDarkTheme {
        controls.PlayerStage(route, model, playbackState, handleBack, onOpenSources, modifier)
    }
}

@Composable
private fun VodControls.PlayerStage(
    route: MobileRoute.Player,
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    handleBack: () -> Unit,
    onOpenSources: (String) -> Unit,
    modifier: Modifier,
) {
    val isProtectedSurface = playbackState.isHardwareProtectedSurface
    val isLocal = route.isLocal || playbackState.target.text("delivery") == "local_file"
    val displayTitle = playbackState.target.text("title", route.title).ifBlank { "正在播放" }
    val sourceDetail by remember(model) {
        model.sourceSearch.state.map { it.detail }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.sourceSearch.state.value.detail)
    val resumedFromMs = playbackState.resumedFromMs?.takeIf { it > 0L }
    var dismissedResumePrompt by remember(playbackState.engine.requestId, resumedFromMs) {
        mutableStateOf(false)
    }
    LaunchedEffect(playbackState.engine.requestId, resumedFromMs, playbackState.engine.hasConfirmedFirstFrame) {
        if (resumedFromMs != null && playbackState.engine.hasConfirmedFirstFrame) {
            delay(ResumeBannerDurationMs)
            dismissedResumePrompt = true
        }
    }
    val resumePromptMs = resumedFromMs?.takeIf { !dismissedResumePrompt }
    val hudVisibility = remember { MutableTransitionState(false) }
    hudVisibility.targetState = !locked && hudVisible
    val edgeDp = resolveCinemaEdgePaddingDp(IrisLiquidTheme.metrics.viewportWidthDp.value).dp
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF040406)),
    ) {
        VideoAndGestures(model)

        if (!locked && !hudVisibility.currentState && !hudVisibility.targetState && hudVisibility.isIdle) {
            PlayerPersistentStatsBadge(
                model.playback, playbackState, isProtectedSurface,
                modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding()
                    .padding(start = edgeDp, top = 69.dp),
            )
        }
        AnimatedVisibility(
            visibleState = hudVisibility,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.matchParentSize(),
        ) {
            VodHud(
                model, playbackState, displayTitle, sourceDetail, isLocal, handleBack,
                resumePromptMs, dismissResume = { dismissedResumePrompt = true },
            )
        }
        // Recovery stays outside the auto-hiding HUD.
        if (playbackState.error != null || playbackState.engine.phase == PlaybackPhase.FAILED) {
            FailureCard(model, playbackState, isLocal, handleBack, { onOpenSources(displayTitle) }, Modifier.align(Alignment.Center))
        } else {
            PlayerTransferHud(model.playback, playbackState, hudVisibility.targetState, Modifier.align(Alignment.Center))
        }
        if (locked && unlockButtonVisible) {
            UnlockButton(isProtectedSurface, edgeDp, Modifier.align(Alignment.TopEnd))
        }
        PlayerGestureFeedbackOverlay(gestureFeedback, isProtectedSurface)
        PlayerSheets(model, playbackState, sourceDetail)
    }
}

@Composable
private fun VodControls.VodHud(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    displayTitle: String,
    sourceDetail: JsonObject?,
    isLocal: Boolean,
    handleBack: () -> Unit,
    resumePromptMs: Long?,
    dismissResume: () -> Unit,
) {
    val activity = LocalContext.current.findHostActivity()
    val isProtectedSurface = playbackState.isHardwareProtectedSurface
    val canSend by remember(model) {
        model.cast.state.map { it.canSend }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.cast.state.value.canSend)
    val displaySubtitle = remember(playbackState.target, playbackState.engine.stats) {
        buildPlayerSubtitle(playbackState)
    }
    val episodeNav = remember(playbackState.target, sourceDetail) {
        resolveVodEpisodeNav(playbackState, sourceDetail)
    }
    val pipSupported = remember(activity) { isPipSupported(activity) }
    val historyScope = playbackState.target.text("historyScope", "drama")
    fun selectEpisode(episode: JsonObject?) {
        val line = episodeNav.line ?: return
        if (episode != null) model.sourceSearch.selectEpisode(line, episode, historyScope)
    }
    PlayerHudOverlay(
        playback = model.playback,
        onScrubbing = { scrubbing = it },
        title = displayTitle,
        subtitle = displaySubtitle,
        state = playbackState,
        episodeNav = episodeNav,
        sessionRate = sessionRate,
        isLandscape = isLandscape,
        isLocal = isLocal,
        pipSupported = pipSupported,
        canCast = !isLocal && canSend,
        resumePromptMs = resumePromptMs,
        isProtectedSurface = isProtectedSurface,
        onBack = handleBack,
        onToggleInfo = { model.playback.setInformation(!playbackState.showInformation) },
        onLock = ::lockScreen,
        onOpenCast = { castSheetVisible = true },
        onEnterPip = { enterPlayerPictureInPicture(activity) },
        onOpenEpisodes = { drawerTab = PlayerDrawerTab.EPISODES },
        onOpenSettings = { drawerTab = PlayerDrawerTab.SETTINGS },
        onTogglePlay = {
            if (playbackState.engine.isPlaying) model.playback.pause() else model.playback.play()
        },
        onSeekDelta = model.playback::seekBy,
        onSeekTo = model.playback::seek,
        onRestartFromBeginning = {
            dismissResume()
            model.playback.seek(0L)
        },
        onSwitchToExo = { model.playback.switchEngine(PlayerEngineKind.EXO) },
        onPrevEpisode = { selectEpisode(episodeNav.prev) },
        onNextEpisode = { selectEpisode(episodeNav.next) },
        onCycleAspect = {
            val modes = VideoAspectMode.entries
            val nextIdx = (modes.indexOf(playbackState.engine.aspectMode) + 1) % modes.size
            model.playback.setAspectRatioMode(modes[nextIdx])
        },
        onToggleMute = { model.playback.setMuted(!model.playback.stableState.value.muted) },
        onToggleLandscape = { isLandscape = !isLandscape },
        onInteract = { interactionTick++ },
    )
}

@Composable
private fun VodControls.FailureCard(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    isLocal: Boolean,
    handleBack: () -> Unit,
    onOpenSources: () -> Unit,
    modifier: Modifier,
) {
    PlayerErrorRecoveryCard(
        quotaFull = playbackState.error?.code == "PAN_QUOTA_FULL",
        reason = playbackState.error?.takeIf { it.code == "PAN_QUOTA_FULL" }?.message ?: resolvePlaybackErrorMessage(
            diagnosticDetail = playbackState.diagnosticDetail,
            coreErrorMessage = playbackState.error?.message,
            engineErrorMessage = playbackState.engine.errorMessage,
            isLocal = isLocal,
        ),
        isLocal = isLocal,
        currentEngine = playbackState.engine.engineKind,
        onRetry = {
            model.playback.retry()
            interactionTick++
        },
        onSwitchEngine = { nextKind ->
            model.playback.switchEngine(nextKind)
            model.playback.retry()
            interactionTick++
        },
        onBack = handleBack,
        onSwitchLine = if (isLocal) null else ({
            drawerTab = PlayerDrawerTab.EPISODES
            interactionTick++
        }),
        onOpenSources = if (isLocal) null else onOpenSources,
        modifier = modifier,
    )
}

@Composable
private fun VodControls.PlayerSheets(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    sourceDetail: JsonObject?,
) {
    drawerTab?.let { tab ->
        PlayerDrawerSheet(
            initialTab = tab,
            model = model,
            playbackState = playbackState,
            sourceDetail = sourceDetail,
            sessionRate = sessionRate,
            isProtectedSurface = playbackState.isHardwareProtectedSurface,
            onSelectSessionRate = { rate ->
                sessionRate = rate
                model.playback.setSpeed(rate)
                interactionTick++
            },
            onDismiss = {
                drawerTab = null
                interactionTick++
            },
        )
    }

    CastSheetOverlay(
        visible = castSheetVisible,
        model = model,
        onDismiss = {
            castSheetVisible = false
            interactionTick++
        },
    )
}

@Composable
private fun PlayerImmersiveLifecycleEffect(
    activity: Activity?,
    isLandscape: Boolean,
    initialOrientation: Int,
    enteredFromPortrait: Boolean,
    onDisposeReset: () -> Unit,
) {
    LaunchedEffect(activity, isLandscape) {
        activity ?: return@LaunchedEffect
        if (isLandscape) {
            enterPlayerLandscapeOrientation(activity)
        } else {
            restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
        }
    }

    DisposableEffect(activity, initialOrientation, enteredFromPortrait) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness ?: -1f
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val originalBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            onDisposeReset()
            window?.let { win ->
                win.attributes = win.attributes.apply { screenBrightness = originalBrightness }
            }
            if (originalBehavior != null) {
                controller?.systemBarsBehavior = originalBehavior
            }
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (activity != null && !activity.isChangingConfigurations) {
                restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
            }
        }
    }
}

private fun isPipSupported(activity: Activity?): Boolean {
    if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
}

private fun enterPlayerPictureInPicture(activity: Activity?) {
    if (!isPipSupported(activity) || activity == null) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
        runCatching { activity.enterPictureInPictureMode(params) }
    }
}

private fun buildPlayerSubtitle(state: PlaybackState): String {
    val stats = state.engine.stats
    val videoHeight = stats.videoHeight
    val resolution = if (stats.videoWidth != null && videoHeight != null && videoHeight > 0) {
        "${videoHeight}p"
    } else null
    return listOfNotNull(
        state.target.text("episodeName").takeIf { it.isNotBlank() },
        state.target.text("qualityName", state.target.text("lineName")).takeIf { it.isNotBlank() },
        resolution,
    ).joinToString(" · ")
}

private fun resolveVodEpisodeNav(state: PlaybackState, sourceDetail: JsonObject?): VodEpisodeNav {
    val targetMediaKey = state.target.child("mediaKey")
    val line = sourceDetail
        ?.takeIf { it.child("mediaKey") == targetMediaKey }
        ?.items("lines")
        ?.firstOrNull { it.text("lineKey") == state.target.text("lineKey") }
    val episodes = line?.items("episodes").orEmpty()
    val currentIndex = episodes.indexOfFirst { it.text("episodeKey") == state.target.text("episodeKey") }
    val prev = if (currentIndex > 0) episodes.getOrNull(currentIndex - 1) else null
    val next = if (currentIndex >= 0) episodes.getOrNull(currentIndex + 1) else null
    return VodEpisodeNav(line = line, prev = prev, next = next)
}

@Composable
private fun VodControls.UnlockButton(
    isProtectedSurface: Boolean,
    edgeDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    HudCircleIconButton(
        icon = PlayerIcons.Unlock,
        description = "解除锁屏",
        isProtectedSurface = isProtectedSurface,
        size = 46.dp,
        iconSize = 20.dp,
        onClick = ::unlock,
        modifier = modifier
            .safeDrawingPadding()
            .padding(top = 14.dp, end = edgeDp),
    )
}

@Composable
private fun VodControls.VideoAndGestures(model: IrisAppViewModel) {
    Box(Modifier.fillMaxSize()) {
        model.playback.controller?.let { controller ->
            IrisPlayerSurfaceView(
                controller = controller,
                modifier = Modifier
                    .matchParentSize()
                    .semantics { contentDescription = "播放画面" },
            )
        }

        PlayerGestureLayer(
            playback = model.playback,
            locked = locked,
            sessionRate = sessionRate,
            onToggleHud = { hudVisible = !hudVisible },
            onLockedTap = {
                unlockButtonVisible = !unlockButtonVisible
                interactionTick++
            },
            onInteraction = { interactionTick++ },
            onFeedback = gestureFeedback::update,
            onTouchingChange = { isTouching = it },
            modifier = Modifier.matchParentSize(),
        )
    }
}
