package app.irisoptic.uimobile.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlaybackPhase
import kotlinx.serialization.json.JsonObject

internal data class VodEpisodeNav(
    val line: JsonObject?,
    val prev: JsonObject?,
    val next: JsonObject?,
)

@Composable
internal fun PlayerHudOverlay(
    playback: PlaybackPresenter,
    onScrubbing: (Boolean) -> Unit,
    title: String,
    subtitle: String,
    state: PlaybackState,
    episodeNav: VodEpisodeNav,
    sessionRate: Float,
    isLandscape: Boolean,
    isLocal: Boolean,
    pipSupported: Boolean,
    canCast: Boolean,
    resumePromptMs: Long?,
    isProtectedSurface: Boolean,
    onBack: () -> Unit,
    onToggleInfo: () -> Unit,
    onLock: () -> Unit,
    onOpenCast: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenSettings: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekDelta: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onRestartFromBeginning: () -> Unit,
    onSwitchToExo: () -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleLandscape: () -> Unit,
    onInteract: () -> Unit,
) {
    val hasError = state.error != null || state.engine.phase == PlaybackPhase.FAILED
    val edgeDp = resolveCinemaEdgePaddingDp(IrisLiquidTheme.metrics.viewportWidthDp.value).dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color(0xCC060609),
                    0.26f to Color.Transparent,
                    0.66f to Color.Transparent,
                    1f to Color(0xDB060609),
                ),
            )
            .safeDrawingPadding()
            .padding(horizontal = edgeDp, vertical = 12.dp),
    ) {
        PlayerHudHeader(
            playback, title, subtitle, state, hasError, pipSupported, canCast, isProtectedSurface,
            onBack, onToggleInfo, onLock, onOpenCast, onEnterPip, onOpenSettings, onSwitchToExo, onInteract,
        )

        PlayerCenterOverlay(
            state = state,
            hasError = hasError,
            isProtectedSurface = isProtectedSurface,
            onTogglePlay = { onTogglePlay(); onInteract() },
            onSeekDelta = { delta -> onSeekDelta(delta); onInteract() },
            modifier = Modifier.align(Alignment.Center),
        )

        PlayerHudFooter(
            playback, state, episodeNav, sessionRate, isLandscape, isLocal, isProtectedSurface,
            resumePromptMs.takeUnless { hasError }, onRestartFromBeginning, onSeekTo, onScrubbing,
            onPrevEpisode, onNextEpisode, onOpenSettings, onOpenEpisodes, onCycleAspect,
            onToggleMute, onToggleLandscape, onInteract,
        )
    }
}

@Composable
private fun PlayerTopHudBar(
    title: String,
    subtitle: String,
    showInfo: Boolean,
    pipSupported: Boolean,
    canCast: Boolean,
    isProtectedSurface: Boolean,
    onBack: () -> Unit,
    onToggleInfo: () -> Unit,
    onLock: () -> Unit,
    onOpenCast: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudCircleIconButton(
            icon = LiquidIcons.Back,
            description = "返回",
            isProtectedSurface = isProtectedSurface,
            onClick = onBack,
        )
        PlayerTitle(title, subtitle, Modifier.weight(1f))
        HudCircleIconButton(
            icon = PlayerIcons.Info,
            description = "常显播放统计信息",
            isProtectedSurface = isProtectedSurface,
            highlighted = showInfo,
            onClick = onToggleInfo,
        )
        HudCircleIconButton(
            icon = PlayerIcons.Lock,
            description = "锁定触控",
            isProtectedSurface = isProtectedSurface,
            onClick = onLock,
        )
        if (canCast) {
            HudCircleIconButton(
                icon = LiquidIcons.Cast,
                description = "局域网投屏",
                isProtectedSurface = isProtectedSurface,
                onClick = onOpenCast,
            )
        }
        if (pipSupported) {
            HudCircleIconButton(
                icon = PlayerIcons.Pip,
                description = "画中画",
                isProtectedSurface = isProtectedSurface,
                onClick = onEnterPip,
            )
        }
        HudCircleIconButton(
            icon = PlayerIcons.Sliders,
            description = "播放设置",
            isProtectedSurface = isProtectedSurface,
            onClick = onOpenSettings,
        )
    }
}

private fun PlaybackState.isLoadingVideo() = !engine.hasConfirmedFirstFrame ||
    engine.phase == PlaybackPhase.CONNECTING || engine.phase == PlaybackPhase.BUFFERING ||
    engine.phase == PlaybackPhase.WAITING_FIRST_FRAME

@Composable
internal fun PlayerTransferHud(
    playback: PlaybackPresenter,
    state: PlaybackState,
    controlsVisible: Boolean,
    modifier: Modifier,
) {
    val event by playback.torrentStats.collectAsStateWithLifecycle()
    val torrent = event.torrentTelemetry()
    val loading = state.isLoadingVideo()
    val status = when {
        torrent != null -> torrent.hud(loading, controlsVisible) ?: return
        !loading || !controlsVisible -> return
        state.coreState.text("phase") == "resolving" -> "正在解析片源…"
        state.engine.phase == PlaybackPhase.BUFFERING -> "网络缓冲中…"
        else -> "正在连接并等待首帧…"
    }
    val clearance = if (!loading && controlsVisible) 72.dp else 0.dp
    PlayerAdaptiveHudPill(state.isHardwareProtectedSurface, modifier.padding(bottom = clearance * 2)) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loading && torrent?.state != "error") LiquidLoadingRing(modifier = Modifier.size(16.dp))
            Text(status, color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PlayerCenterOverlay(
    state: PlaybackState,
    hasError: Boolean,
    isProtectedSurface: Boolean,
    onTogglePlay: () -> Unit,
    onSeekDelta: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Error card is rendered outside the auto-hiding HUD layer in FullScreenPlayerScreen.
    if (hasError) return

    if (state.isLoadingVideo()) return

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        HudCircleIconButton(
            icon = PlayerIcons.Rewind10,
            description = "后退 10 秒",
            isProtectedSurface = isProtectedSurface,
            size = 40.dp,
            iconSize = 28.dp,
            onClick = { onSeekDelta(-10_000L) },
        )
        CinemaPrimaryPlayButton(
            isPlaying = state.engine.isPlaying,
            onClick = onTogglePlay,
        )
        HudCircleIconButton(
            icon = PlayerIcons.Forward10,
            description = "前进 10 秒",
            isProtectedSurface = isProtectedSurface,
            size = 40.dp,
            iconSize = 28.dp,
            onClick = { onSeekDelta(10_000L) },
        )
    }
}

@Composable
internal fun LiquidLoadingRing(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val angle = if (reducedMotion) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "playerLoadingRing")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "playerLoadingAngle",
        )
        animated
    }
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = color.copy(alpha = 0.22f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 250f,
            useCenter = false,
            style = stroke,
        )
    }
}

@Composable
private fun BoxScope.PlayerHudHeader(
    playback: PlaybackPresenter,
    title: String,
    subtitle: String,
    state: PlaybackState,
    hasError: Boolean,
    pipSupported: Boolean,
    canCast: Boolean,
    isProtectedSurface: Boolean,
    onBack: () -> Unit,
    onToggleInfo: () -> Unit,
    onLock: () -> Unit,
    onOpenCast: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToExo: () -> Unit,
    onInteract: () -> Unit,
) {
    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlayerTopHudBar(
            title = title,
            subtitle = subtitle,
            showInfo = state.showInformation,
            pipSupported = pipSupported,
            canCast = canCast,
            isProtectedSurface = isProtectedSurface,
            onBack = onBack,
            onToggleInfo = { onToggleInfo(); onInteract() },
            onLock = onLock,
            onOpenCast = { onOpenCast(); onInteract() },
            onEnterPip = onEnterPip,
            onOpenSettings = { onOpenSettings(); onInteract() },
        )
        PlayerPersistentStatsBadge(playback, state, isProtectedSurface)
        if (state.autoFallbackToMpv && !hasError) {
            AutoFallbackMpvNoticePill(
                isProtectedSurface = isProtectedSurface,
                onSwitchBackToExo = { onSwitchToExo(); onInteract() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun BoxScope.PlayerHudFooter(
    playback: PlaybackPresenter,
    state: PlaybackState,
    episodeNav: VodEpisodeNav,
    sessionRate: Float,
    isLandscape: Boolean,
    isLocal: Boolean,
    isProtectedSurface: Boolean,
    resumePromptMs: Long?,
    onRestartFromBeginning: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbing: (Boolean) -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleLandscape: () -> Unit,
    onInteract: () -> Unit,
) {
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (resumePromptMs != null) {
            PlayerResumeBanner(
                positionMs = resumePromptMs,
                isProtectedSurface = isProtectedSurface,
                onRestart = { onRestartFromBeginning(); onInteract() },
            )
        }
        PlayerAdaptiveHudSurface(isProtectedSurface, Modifier.fillMaxWidth(), RoundedCornerShape(24.dp)) {
            CinemaDockContent(timeline = {
                state.engine.seekWindow?.takeIf { it.isValid }?.let { window ->
                    PlayerSeekTimeline(
                        playback = playback,
                        window = window,
                        isProtectedSurface = isProtectedSurface,
                        onSeek = { target -> onSeekTo(target); onInteract() },
                        onScrubbing = onScrubbing,
                    )
                }
            }, actions = {
                PlayerBottomDock(
                    playback = playback,
                    state = state,
                    episodeNav = episodeNav,
                    sessionRate = sessionRate,
                    isLandscape = isLandscape,
                    isLocal = isLocal,
                    isProtectedSurface = isProtectedSurface,
                    onPrevEpisode = { onPrevEpisode(); onInteract() },
                    onNextEpisode = { onNextEpisode(); onInteract() },
                    onOpenSettings = { onOpenSettings(); onInteract() },
                    onOpenEpisodes = { onOpenEpisodes(); onInteract() },
                    onCycleAspect = { onCycleAspect(); onInteract() },
                    onToggleMute = { onToggleMute(); onInteract() },
                    onToggleLandscape = { onToggleLandscape(); onInteract() },
                )
            })
        }
    }
}

@Composable
private fun PlayerTitle(title: String, subtitle: String, modifier: Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title.ifBlank { "正在播放" },
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
