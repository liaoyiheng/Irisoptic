package app.irisoptic.uimobile.local

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import app.irisoptic.uimobile.player.AutoFallbackMpvNoticePill
import app.irisoptic.uimobile.player.HudCircleIconButton
import app.irisoptic.uimobile.player.PlayerErrorRecoveryCard
import app.irisoptic.uimobile.player.PlayerGestureFeedbackOverlay
import app.irisoptic.uimobile.player.PlayerGestureLayer
import app.irisoptic.uimobile.player.PlayerIcons
import app.irisoptic.uimobile.player.resolvePlaybackErrorMessage

private const val LocalSeekStepMs: Long = 10_000L

/**
 * Centered empty-state or playback-error prompt with a primary "选择视频文件" capsule button.
 */
@Composable
internal fun LocalPlayerEmptyOrErrorOverlay(
    message: String,
    isError: Boolean,
    onPickVideo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = message,
            color = if (isError) Color(0xFFFFB4AB) else Color(0xD9FFFFFF),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
        )
        DarkFrostedHudSurface(
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .defaultMinSize(minWidth = 156.dp, minHeight = 46.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onPickVideo),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = LiquidIcons.Film,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "选择视频文件",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Full-bleed cinema stage for local playback: surface, physical gestures, HUD, persistent
 * error recovery card, lock-screen unlock orb, gesture feedback, and settings sheet.
 */
@Composable
internal fun LocalPlayerStage(
    session: LocalSession,
    playbackState: PlaybackState,
    isLandscape: Boolean,
    onBack: () -> Unit,
    onPickVideo: () -> Unit,
    onPickSubtitle: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasError = session.hasError(playbackState)
    val showHud = !session.locked && (session.controlsVisible || !session.hasMedia)
    val onSwitchEngine: (PlayerEngineKind) -> Unit = { session.switchEngine(it, hasError) }
    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (session.hasMedia) LocalCanvas(session, hasError)
        AnimatedVisibility(showHud, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            LocalHeader(session, playbackState, hasError, onBack, onPickVideo, onSwitchEngine)
        }
        LocalPlayerCenterSlot(
            model = session.model,
            playbackState = playbackState,
            hasMedia = session.hasMedia,
            hasError = hasError,
            controlsVisible = showHud,
            onPickVideo = onPickVideo,
            onRetryCurrent = session::retryCurrent,
            onSwitchEngine = onSwitchEngine,
            onBack = onBack,
            onInteract = session::interact,
        )
        AnimatedVisibility(
            showHud && !hasError, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            LocalDock(session, playbackState, isLandscape, onToggleFullscreen)
        }
        if (session.locked && session.unlockButtonVisible) {
            HudCircleIconButton(
                icon = PlayerIcons.Unlock,
                description = "解除锁屏",
                isProtectedSurface = playbackState.isHardwareProtectedSurface,
                size = 46.dp,
                iconSize = 20.dp,
                onClick = { session.setScreenLocked(false) },
                modifier = Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 18.dp),
            )
        }
        PlayerGestureFeedbackOverlay(session.feedback, playbackState.isHardwareProtectedSurface)
        if (session.settingsOpen) LocalSettings(session, playbackState, onPickSubtitle, onSwitchEngine)
    }
}

@Composable
private fun BoxScope.LocalCanvas(session: LocalSession, hasError: Boolean) {
    val playback = session.model.playback
    playback.controller?.let { IrisPlayerSurfaceView(controller = it, modifier = Modifier.matchParentSize()) }
    if (hasError) return
    PlayerGestureLayer(
        playback = playback,
        locked = session.locked,
        sessionRate = session.sessionRate,
        onToggleHud = { session.controlsVisible = !session.controlsVisible },
        onLockedTap = {
            session.unlockButtonVisible = !session.unlockButtonVisible
            session.interact()
        },
        onInteraction = session::interact,
        onFeedback = session.feedback::update,
        onTouchingChange = { session.isTouching = it },
        modifier = Modifier.matchParentSize(),
    )
}

@Composable
private fun LocalHeader(
    session: LocalSession,
    state: PlaybackState,
    hasError: Boolean,
    onBack: () -> Unit,
    onPickVideo: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LocalPlayerTopHud(
            title = session.activeTitle,
            canLock = session.hasMedia && !hasError,
            onBack = onBack,
            onLock = { session.setScreenLocked(true) },
            onPickVideo = onPickVideo,
            onOpenSettings = { session.showSettings(true) },
        )
        if (state.autoFallbackToMpv && session.hasMedia && !hasError) {
            AutoFallbackMpvNoticePill(
                isProtectedSurface = state.isHardwareProtectedSurface,
                onSwitchBackToExo = { onSwitchEngine(PlayerEngineKind.EXO) },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun LocalDock(
    session: LocalSession,
    state: PlaybackState,
    isLandscape: Boolean,
    onToggleFullscreen: () -> Unit,
) {
    val engine = state.engine
    LocalPlayerBottomDock(
        hasMedia = session.hasMedia,
        playback = session.model.playback,
        speed = engine.playbackSpeed,
        aspectMode = engine.aspectMode,
        subtitleActive = engine.externalSubtitle != null && engine.externalSubtitleVisible,
        isLandscape = isLandscape,
        onScrubbing = { session.scrubbing = it },
        onInteract = session::interact,
        onOpenSettings = { session.showSettings(true) },
        onToggleCaptions = {
            if (engine.externalSubtitle == null) session.showSettings(true)
            else session.model.playback.setExternalSubtitleVisible(!engine.externalSubtitleVisible)
            session.interact()
        },
        onToggleFullscreen = onToggleFullscreen,
    )
}

@Composable
private fun LocalSettings(
    session: LocalSession,
    state: PlaybackState,
    onPickSubtitle: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
) {
    val engine = state.engine
    val playback = session.model.playback
    LocalPlayerSettingsSheet(
        currentSpeed = engine.playbackSpeed,
        currentAspect = engine.aspectMode,
        currentEngine = engine.engineKind,
        autoFallbackToMpv = state.autoFallbackToMpv,
        subtitleFileName = engine.externalSubtitle?.label?.takeIf(String::isNotBlank)
            ?: session.currentSubtitleUri?.let { session.currentSubtitleLabel },
        subtitleVisible = engine.externalSubtitleVisible,
        subtitleMessage = engine.externalSubtitleError?.takeIf(String::isNotBlank) ?: session.subtitleNotice,
        onSelectSpeed = {
            session.sessionRate = it
            playback.setSpeed(it)
            session.interact()
        },
        onSelectAspect = { playback.setAspectRatioMode(it); session.interact() },
        onSelectEngine = onSwitchEngine,
        onPickSubtitle = onPickSubtitle,
        onToggleSubtitleVisible = {
            playback.setExternalSubtitleVisible(!engine.externalSubtitleVisible)
            session.interact()
        },
        onRemoveSubtitle = session::removeSubtitle,
        onDismiss = { session.showSettings(false) },
    )
}

@Composable
private fun BoxScope.LocalPlayerCenterSlot(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    hasMedia: Boolean,
    hasError: Boolean,
    controlsVisible: Boolean,
    onPickVideo: () -> Unit,
    onRetryCurrent: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onBack: () -> Unit,
    onInteract: () -> Unit,
) {
    val engine = playbackState.engine
    if (!hasMedia) {
        LocalPlayerEmptyOrErrorOverlay(
            message = "选择一个本机视频文件开始播放",
            isError = false,
            onPickVideo = onPickVideo,
            modifier = Modifier.align(Alignment.Center),
        )
        return
    }
    if (hasError) {
        // Persistent failure card: rendered outside HUD auto-hide so it never vanishes.
        PlayerErrorRecoveryCard(
            reason = resolvePlaybackErrorMessage(
                diagnosticDetail = playbackState.diagnosticDetail,
                coreErrorMessage = playbackState.error?.message,
                engineErrorMessage = engine.errorMessage,
                isLocal = true,
            ),
            isLocal = true,
            currentEngine = engine.engineKind,
            onRetry = onRetryCurrent,
            onSwitchEngine = onSwitchEngine,
            onBack = onBack,
            onPickLocalVideo = onPickVideo,
            modifier = Modifier.align(Alignment.Center),
        )
        return
    }
    AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
        LocalPlayerCenterTransport(
            isPlaying = engine.isPlaying,
            enabled = true,
            onRewind = {
                model.playback.seekBy(-LocalSeekStepMs)
                onInteract()
            },
            onTogglePlay = {
                if (engine.isPlaying) model.playback.pause() else model.playback.play()
                onInteract()
            },
            onForward = {
                model.playback.seekBy(LocalSeekStepMs)
                onInteract()
            },
        )
    }
}
