package app.irisoptic.uimobile.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidScrubber
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.player.CinemaPrimaryPlayButton
import app.irisoptic.uimobile.player.PlayerIcons
import app.irisoptic.uimobile.player.formatPlayerTime

private val ReturnLocalBg = Color(0xFFE4F1FF)
private val ReturnLocalFg = Color(0xFF152335)

@Composable
internal fun CastRemoteControlView(
    model: IrisAppViewModel,
    castState: CastControls,
    playbackState: CastLocalMedia,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onTransferBack: () -> Unit,
    onEndCast: () -> Unit,
) {
    val deviceName = castState.deviceName
    val programTitle = castState.programTitle.ifBlank { playbackState.title.ifBlank { "正在投屏" } }
    val phase = castState.phase
    val isPlaying = castState.isPlaying
    val reportsProgress = castState.reportsProgress
    val durationMs = castState.duration(playbackState)
    val isVod = castState.scene.ifBlank { playbackState.scene?.wireName.orEmpty() } == "vod" || durationMs > 0L
    val controlsEnabled = phase != "connecting" && phase != "stopping"

    val statusBadge = when {
        castState.error != null -> "连接异常"
        phase == "connecting" -> "正在连接"
        !reportsProgress -> "无进度回报"
        isPlaying -> "远端播放中"
        else -> "已暂停"
    }

    CastRemoteStatusCard(deviceName = deviceName, programTitle = programTitle, statusBadge = statusBadge)

    CastRemoteTransportRow(
        isVod = isVod,
        isPlaying = isPlaying,
        controlsEnabled = controlsEnabled,
        seekEnabled = controlsEnabled && reportsProgress && durationMs > 0L,
        currentPosMs = { model.cast.state.value.remotePositionMs().coerceAtLeast(0L) },
        durationMs = durationMs,
        onPlay = onPlay,
        onPause = onPause,
        onSeek = onSeek,
    )

    CastTimeline(model, castState, playbackState, isVod, controlsEnabled, onSeek)

    CastRemoteActionButtons(
        enabled = phase != "stopping",
        onTransferBack = onTransferBack,
        onEndCast = onEndCast,
    )
}

@Composable
private fun CastRemoteStatusCard(
    deviceName: String,
    programTitle: String,
    statusBadge: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "已连接 · $deviceName",
                color = DarkLiquidColors.accent,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = programTitle,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(DarkLiquidColors.accentSoft)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = statusBadge,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CastRemoteTransportRow(
    isVod: Boolean,
    isPlaying: Boolean,
    controlsEnabled: Boolean,
    seekEnabled: Boolean,
    currentPosMs: () -> Long,
    durationMs: Long,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isVod) {
            RemoteCircleButton(
                icon = PlayerIcons.Rewind10,
                label = "后退 10 秒",
                size = 48.dp,
                enabled = seekEnabled,
            ) {
                onSeek((currentPosMs() - 10_000L).coerceAtLeast(0L))
            }
            Spacer(Modifier.width(22.dp))
        }
        CinemaPrimaryPlayButton(
            isPlaying = isPlaying,
            enabled = controlsEnabled,
            size = 64.dp,
            onClick = { if (isPlaying) onPause() else onPlay() },
        )
        if (isVod) {
            Spacer(Modifier.width(22.dp))
            RemoteCircleButton(
                icon = PlayerIcons.Forward10,
                label = "前进 10 秒",
                size = 48.dp,
                enabled = seekEnabled,
            ) {
                onSeek((currentPosMs() + 10_000L).coerceAtMost(durationMs))
            }
        }
    }
}

@Composable
private fun CastRemoteActionButtons(
    enabled: Boolean,
    onTransferBack: () -> Unit,
    onEndCast: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 44.dp)
                .clip(CircleShape)
                .background(ReturnLocalBg)
                .tactilePress(TactilePressScale.Pill, enabled = enabled, onClick = onTransferBack)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = LiquidIcons.Back,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = ReturnLocalFg,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "转回本机继续播放",
                color = ReturnLocalFg,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .clip(CircleShape)
                .background(Color(0x38FF453A))
                .border(1.dp, Color(0x66FF453A), CircleShape)
                .tactilePress(TactilePressScale.Pill, enabled = enabled, onClick = onEndCast)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "停止投屏",
                color = Color(0xFFFF6961),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CastRemoteSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val liveFraction = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    val displayFraction = if (scrubbing) scrubFraction else liveFraction
    val displayMs = (displayFraction * safeDuration).toLong()

    Column(modifier = Modifier.fillMaxWidth()) {
        LiquidScrubber(
            progress = liveFraction,
            onSeek = { targetFraction ->
                val target = (targetFraction.coerceIn(0f, 1f) * safeDuration).toLong()
                onSeek(target)
            },
            enabled = enabled,
            activeColor = DarkLiquidColors.accent,
            trackColor = Color.White.copy(alpha = 0.22f),
            bufferedColor = DarkLiquidColors.accentSoft,
            onScrubStateChanged = { dragging, previewFraction ->
                scrubbing = dragging
                scrubFraction = previewFraction
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatPlayerTime(displayMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
            Text(formatPlayerTime(durationMs), color = DarkLiquidColors.muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun RemoteCircleButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = Color.White.copy(alpha = 0.12f)
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .tactilePress(TactilePressScale.Icon, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(26.dp),
            tint = Color.White,
        )
    }
}

@Composable
private fun CastTimeline(
    model: IrisAppViewModel,
    controls: CastControls,
    media: CastLocalMedia,
    isVod: Boolean,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val duration = model.castTimelineDuration(controls, media)
    if (controls.reportsProgress && duration > 0L) {
        CastRemoteSeekBar(model.castPositionMs().coerceAtLeast(0L), duration, enabled, onSeek)
        return
    }
    val hint = if (isVod && !controls.reportsProgress) {
        val position = model.castPositionMs()
        val confirmed = if (position >= 0L) formatPlayerTime(position) else "等待确认"
        "远端设备不回报实时进度 · 上次确认 $confirmed"
    } else {
        "远端播放中 · 当前频道不支持定位"
    }
    CastBanner(text = hint, isError = false)
}
