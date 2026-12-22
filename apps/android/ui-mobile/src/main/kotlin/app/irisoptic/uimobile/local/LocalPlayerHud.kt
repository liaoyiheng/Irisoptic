package app.irisoptic.uimobile.local

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.components.controls.LiquidScrubber
import app.irisoptic.designsystem.liquid.components.controls.LiquidSlider
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.uimobile.player.CinemaDockContent
import app.irisoptic.uimobile.player.CinemaPrimaryPlayButton
import app.irisoptic.uimobile.player.PlayerIcons
import app.irisoptic.uimobile.player.playerVolume

/**
 * Top cinema HUD bar: back circle button, file name + "本地播放" subtitle, pick video & settings buttons.
 */
@Composable
internal fun LocalPlayerTopHud(
    title: String,
    canLock: Boolean,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xC2000000), Color.Transparent),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HudCircleButton(
            icon = LiquidIcons.Back,
            description = "返回",
            onClick = onBack,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.ifBlank { "未选择视频" },
                color = DarkLiquidColors.darkHudFg,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "本地播放",
                color = DarkLiquidColors.muted,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        if (canLock) {
            HudCircleButton(
                icon = PlayerIcons.Lock,
                description = "锁定触控",
                onClick = onLock,
            )
        }
        HudCircleButton(
            icon = LiquidIcons.Plus,
            description = "选择视频",
            onClick = onPickVideo,
        )
        HudCircleButton(
            icon = LocalPlayerIcons.Sliders,
            description = "本地播放设置",
            onClick = onOpenSettings,
        )
    }
}

/**
 * Center cinema transport cluster: rewind 10s, play/pause primary button, forward 10s.
 */
@Composable
internal fun LocalPlayerCenterTransport(
    isPlaying: Boolean,
    enabled: Boolean,
    onRewind: () -> Unit,
    onTogglePlay: () -> Unit,
    onForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.alpha(if (enabled) 1f else 0.42f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        HudCircleButton(
            icon = LocalPlayerIcons.Rewind10,
            description = "后退 10 秒",
            size = 40.dp,
            iconSize = 28.dp,
            enabled = enabled,
            onClick = onRewind,
        )
        CinemaPrimaryPlayButton(
            isPlaying = isPlaying,
            enabled = enabled,
            size = 64.dp,
            iconSize = 28.dp,
            onClick = onTogglePlay,
        )
        HudCircleButton(
            icon = LocalPlayerIcons.Forward10,
            description = "前进 10 秒",
            size = 40.dp,
            iconSize = 28.dp,
            enabled = enabled,
            onClick = onForward,
        )
    }
}

/**
 * Bottom cinema dock wrapped in [DarkFrostedHudSurface]:
 * timeline with scrubbing bubble + action controls (mute/volume, speed, aspect, captions, fullscreen).
 */
@Composable
internal fun LocalPlayerBottomDock(
    hasMedia: Boolean,
    playback: PlaybackPresenter,
    speed: Float,
    aspectMode: VideoAspectMode,
    subtitleActive: Boolean,
    isLandscape: Boolean,
    onScrubbing: (Boolean) -> Unit,
    onInteract: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleCaptions: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview = remember(playback) { mutableStateOf<Long?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LocalScrubPreview(preview)
        DarkFrostedHudSurface(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth(),
        ) {
            CinemaDockContent(timeline = {
                LocalTimelineRow(playback, hasMedia, preview, onScrubbing, onInteract)
            }, actions = {
                LocalActionsRow(
                    hasMedia = hasMedia,
                    playback = playback,
                    speed = speed,
                    aspectMode = aspectMode,
                    subtitleActive = subtitleActive,
                    isLandscape = isLandscape,
                    onInteract = onInteract,
                    onOpenSettings = onOpenSettings,
                    onToggleCaptions = onToggleCaptions,
                    onToggleFullscreen = onToggleFullscreen,
                )
            })
        }
    }
}

@Composable
private fun LocalTimelineRow(
    playback: PlaybackPresenter,
    hasMedia: Boolean,
    previewMs: MutableState<Long?>,
    onScrubbing: (Boolean) -> Unit,
    onInteract: () -> Unit,
) {
    val progress by playback.progress.collectAsStateWithLifecycle()
    val durationMs = progress.durationMs.coerceAtLeast(0L)
    val displayPositionMs = (previewMs.value ?: progress.positionMs).coerceIn(0L, durationMs)
    val enabled = hasMedia && durationMs > 0L
    val fraction = if (durationMs > 0L) (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = formatLocalTime(displayPositionMs),
            color = DarkLiquidColors.darkHudFg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        LiquidScrubber(
            progress = fraction,
            bufferedProgress = (progress.positionMs + progress.bufferedMs).toFloat() / durationMs.coerceAtLeast(1L),
            enabled = enabled,
            activeColor = Color.White,
            trackColor = Color.White.copy(alpha = 0.24f),
            bufferedColor = Color.White.copy(alpha = 0.40f),
            onScrubStateChanged = { dragging, preview ->
                if ((previewMs.value != null) != dragging) onScrubbing(dragging)
                previewMs.value = if (dragging) (preview * durationMs).toLong() else null
            },
            onSeek = { targetFraction ->
                if (durationMs > 0L) {
                    playback.seek((targetFraction * durationMs).toLong())
                    onInteract()
                }
            },
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatLocalTime(durationMs),
            color = DarkLiquidColors.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun LocalActionsRow(
    hasMedia: Boolean,
    playback: PlaybackPresenter,
    speed: Float,
    aspectMode: VideoAspectMode,
    subtitleActive: Boolean,
    isLandscape: Boolean,
    onInteract: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleCaptions: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        LocalVolumeControls(playback, onInteract)
        HudActionPill(
            label = formatPlaybackRateLabel(speed),
            onClick = onOpenSettings,
        )
        HudActionPill(
            label = "比例",
            icon = LiquidIcons.Film,
            onClick = onOpenSettings,
        )
            HudInlineIconButton(
                icon = LocalPlayerIcons.Captions,
                description = "外挂字幕",
                tint = if (subtitleActive) DarkLiquidColors.accent else DarkLiquidColors.darkHudFg,
                enabled = hasMedia,
                onClick = onToggleCaptions,
            )
            HudInlineIconButton(
                icon = if (isLandscape) LocalPlayerIcons.FullscreenExit else LocalPlayerIcons.FullscreenEnter,
                description = if (isLandscape) "退出横屏全屏" else "切换横屏全屏",
                onClick = onToggleFullscreen,
            )
        }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp = 42.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
) {
    DarkFrostedHudSurface(
        shape = CircleShape,
        modifier = Modifier
            .size(size)
            .tactilePress(
                scale = TactilePressScale.Icon,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.Center)
                .size(iconSize),
        )
    }
}

@Composable
private fun HudInlineIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = DarkLiquidColors.darkHudFg,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier
            .requiredSize(40.dp)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else 0.4f)
            .tactilePress(
                scale = TactilePressScale.Icon,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun HudActionPill(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier
            .sizeIn(minWidth = 40.dp, minHeight = 40.dp)
            .clip(shape)
            .background(Color(0x21FFFFFF), shape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LocalScrubPreview(preview: MutableState<Long?>) {
    val scrubbingMs = preview.value ?: return
    DarkFrostedHudSurface(shape = RoundedCornerShape(10.dp)) {
        Text(
            text = formatLocalTime(scrubbingMs),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun LocalVolumeControls(playback: PlaybackPresenter, onInteract: () -> Unit) {
    val (volume, muted) = playback.playerVolume()
    HudInlineIconButton(
        icon = if (muted || volume <= 0.01f) LocalPlayerIcons.VolumeOff else LocalPlayerIcons.VolumeOn,
        description = if (muted) "取消静音" else "静音",
        onClick = {
            playback.setMuted(!muted)
            onInteract()
        },
    )
    LocalVolumeSlider(playback, if (muted) 0f else volume, onInteract)
}

@Composable
private fun LocalVolumeSlider(playback: PlaybackPresenter, volume: Float, onInteract: () -> Unit) {
    val writer = remember(playback) { VolumeSliderWriter(playback) }
    LiquidSlider(
        value = writer.pending ?: volume,
        onValueChange = writer::move,
        onValueChangeFinished = {
            writer.finish()
            onInteract()
        },
        activeColor = Color.White,
        modifier = Modifier.width(96.dp).finishVolumeDrag(writer),
    )
}
