package app.irisoptic.uimobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSettingsTab(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    sessionRate: Float,
    onSelectSessionRate: (Float) -> Unit,
) {
    val engine = playbackState.engine

    PlaybackSpeedAndAspect(model, engine.aspectMode, sessionRate, onSelectSessionRate)

    EmbeddedTrackSection(
        title = "视频轨",
        autoLabel = "自动",
        tracks = engine.videoTracks,
        onSelect = model.playback::selectVideoTrack,
    )
    EmbeddedTrackSection(
        title = "音轨",
        autoLabel = "默认",
        tracks = engine.audioTracks,
        onSelect = model.playback::selectAudioTrack,
    )
    EmbeddedTrackSection(
        title = "内嵌字幕轨",
        autoLabel = "关闭",
        tracks = engine.subtitleTracks,
        onSelect = model.playback::selectSubtitleTrack,
    )

    DrawerSectionTitle("播放内核")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerEngineKind.entries.forEach { kind ->
            DrawerChoiceChip(
                label = engineKindLabel(kind),
                selected = engine.engineKind == kind,
            ) {
                model.playback.switchEngine(kind)
            }
        }
    }
    if (playbackState.autoFallbackToMpv) {
        AutoFallbackEngineRow(
            onSwitchBackToExo = { model.playback.switchEngine(PlayerEngineKind.EXO) },
        )
    }

    DrawerToggleRow(
        title = "常显播放统计信息",
        subtitle = "在播放画面左上角持续显示分辨率、解码与缓冲",
        checked = playbackState.showInformation,
        onCheckedChange = model.playback::setInformation,
    )

    val isProtectedSurface = playbackState.isHardwareProtectedSurface || engine.isHardwareProtectedSurface
    val protectionReason = playbackState.surfaceProtectionReason ?: engine.surfaceProtectionReason
    PlayerStatsDetailCard(
        playback = model.playback,
        engineKind = engine.engineKind,
        isProtectedSurface = isProtectedSurface,
        protectionReason = protectionReason,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmbeddedTrackSection(
    title: String,
    autoLabel: String,
    tracks: List<TrackOption>,
    onSelect: (String?) -> Unit,
) {
    if (tracks.isEmpty()) return
    val noneSelected = tracks.none { it.selected }
    DrawerSectionTitle(title)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DrawerChoiceChip(label = autoLabel, selected = noneSelected) { onSelect(null) }
        tracks.forEach { track ->
            DrawerChoiceChip(label = track.label.ifBlank { track.id }, selected = track.selected) {
                onSelect(track.id)
            }
        }
    }
}

@Composable
private fun PlayerStatsDetailCard(
    playback: PlaybackPresenter,
    engineKind: PlayerEngineKind,
    isProtectedSurface: Boolean,
    protectionReason: String?,
) {
    val stats = playback.displayStats()
    val resolution = if (stats.videoWidth != null && stats.videoHeight != null) {
        "${stats.videoWidth} × ${stats.videoHeight}"
    } else "—"
    val decodeMode = when (stats.hwDecode) {
        true -> "硬件解码"
        false -> "软件解码"
        null -> "—"
    }
    val surfaceLabel = if (isProtectedSurface) {
        "安全表面 (${protectionReason ?: "HDR/DRM"})"
    } else "标准 TextureView"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "播放统计详情",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        StatLine("播放内核", engineKindLabel(engineKind))
        StatLine("分辨率 / 帧率", "$resolution · ${stats.fps?.let { "%.1f fps".format(it) } ?: "—"}")
        StatLine("视频 / 音频编码", "${stats.videoCodec ?: "—"} / ${stats.audioCodec ?: "—"}")
        StatLine("解码模式", decodeMode)
        StatLine(
            "缓冲 / 速率",
            "${stats.bufferedDurationMs?.let { "${it / 1000L}s" } ?: "—"} · ${formatTransferRate(stats.downloadBytesPerSec) ?: formatBitrate(stats.mediaBitrateBps) ?: "—"}",
        )
        StatLine("渲染表面", surfaceLabel)
    }
}

@Composable
private fun AutoFallbackEngineRow(onSwitchBackToExo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "已自动切换 MPV 解码",
            color = Color.White.copy(alpha = 0.90f),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f),
        )
        DrawerChoiceChip(
            label = "切回 Media3",
            selected = false,
            onClick = onSwitchBackToExo,
        )
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = DarkLiquidColors.muted, style = MaterialTheme.typography.labelMedium)
        Text(
            text = value,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSpeedAndAspect(
    model: IrisAppViewModel,
    currentMode: VideoAspectMode,
    sessionRate: Float,
    onSelectSessionRate: (Float) -> Unit,
) {
    DrawerSectionTitle("播放倍速（仅当前会话生效）")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlayerSessionSpeeds.forEach { rate ->
            DrawerChoiceChip(
                label = formatSpeedLabel(rate),
                selected = kotlin.math.abs(sessionRate - rate) < 0.01f,
            ) {
                onSelectSessionRate(rate)
            }
        }
    }

    DrawerSectionTitle("画面比例")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VideoAspectMode.entries.forEach { mode ->
            DrawerChoiceChip(
                label = aspectModeLabel(mode),
                selected = currentMode == mode,
            ) {
                model.playback.setAspectRatioMode(mode)
            }
        }
    }
}
