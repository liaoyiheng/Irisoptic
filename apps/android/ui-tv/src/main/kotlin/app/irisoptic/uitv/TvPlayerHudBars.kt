package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.VideoAspectMode
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import uniffi.iris_ffi.FfiQualityOption

private val PlayerCtaInk = Color(0xFF090A0EL)

@Composable
internal fun TvPlayerTopBar(
    title: String,
    episode: String,
    isLive: Boolean,
    danmakuEnabled: Boolean,
    castActive: Boolean,
    onBack: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onOpenCast: (() -> Unit)?,
    specBadge: String? = null,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TvHudIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
            size = 42.dp,
            iconSize = 22.dp,
            bgColor = Color.Transparent,
            modifier = Modifier.tvHudGlass(),
        )

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                color = IrisDarkPalette.tx,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.heading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isLive) {
                TvLiveStatusBadge()
            } else if (episode.isNotBlank()) {
                Surface(
                    shape = CircleShape,
                    color = palette.playerDockBg,
                    border = BorderStroke(1.dp, palette.playerDockBorder),
                ) {
                    Text(
                        text = episode,
                        modifier = Modifier.widthIn(max = 200.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                        color = IrisDarkPalette.tx.copy(alpha = 0.92f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TabularNums,
                    )
                }
            }
            if (!specBadge.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = palette.cinemaAccent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, palette.cinemaAccent.copy(alpha = 0.38f)),
                ) {
                    Text(
                        text = specBadge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        color = palette.cinemaAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        style = TabularNums,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.tvHudGlass().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!isLive) {
                TvHudIconButton(
                    icon = if (danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                    contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                    onClick = onToggleDanmaku,
                    tint = if (danmakuEnabled) palette.cinemaAccent else IrisDarkPalette.tx2,
                    bgColor = if (danmakuEnabled) palette.cinemaAccent.copy(alpha = 0.16f) else Color.Transparent,
                )
            }
            if (onOpenCast != null) {
                TvHudIconButton(
                    icon = Icons.Rounded.Cast,
                    contentDescription = "投屏",
                    onClick = onOpenCast,
                    tint = if (castActive) IrisDarkPalette.ok else IrisDarkPalette.tx,
                    bgColor = if (castActive) IrisDarkPalette.ok.copy(alpha = 0.18f) else Color.Transparent,
                )
            }
        }
    }
}

@Composable
internal fun TvLiveStatusBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(IrisDarkPalette.ok.copy(alpha = 0.18f), CircleShape)
            .border(1.dp, IrisDarkPalette.ok.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(IrisDarkPalette.ok, CircleShape),
        )
        Text(
            text = "实时直播",
            color = IrisDarkPalette.ok,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun TvPlayerBottomBar(
    snapshot: PlayerSnapshot,
    progressFlow: StateFlow<PlayerProgress>,
    isLive: Boolean,
    hasLines: Boolean,
    episodeCount: Int,
    currentEpisodeIndex: Int,
    lineLatency: String?,
    hasCast: Boolean,
    playButtonFocus: FocusRequester,
    timelineFocus: FocusRequester,
    panelFocus: FocusRequester,
    scrubState: TvTimelineScrubState,
    panel: TvPlayerPanel?,
    panelContent: @Composable (TvPlayerPanel) -> Unit,
    onTogglePlayPause: () -> Unit,
    onReplay10: () -> Unit,
    onForward10: () -> Unit,
    onBumpHud: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit,
    onSelectPanel: (TvPlayerPanel) -> Unit,
    onMute: (() -> Unit)?,
    qualityOptions: List<FfiQualityOption> = emptyList(),
    activeQualityLabel: String = "",
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val hasSeekableDuration by remember(progressFlow) {
            progressFlow.map { it.durationMs > 0L }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = false)
        if (panel == null) {
            if (isLive) {
                TvLiveTimelineStrip(lineLatency)
            } else {
                TvTimelineRow(
                    progressFlow = progressFlow,
                    timelineFocus = timelineFocus,
                    scrubState = scrubState,
                    onBumpHud = onBumpHud,
                    onSeek = onSeek,
                    onSeekFinished = onSeekFinished,
                )
            }
        }

        TvPlayerMorphIsland(panel, panelFocus, playButtonFocus, panelContent) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TvHudIconButton(
                    icon = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (snapshot.isPlaying) "暂停" else "播放",
                    onClick = onTogglePlayPause,
                    size = 48.dp,
                    iconSize = 24.dp,
                    bgColor = Color.White,
                    tint = PlayerCtaInk,
                    isCta = true,
                    modifier = Modifier.focusRequester(playButtonFocus),
                )
                if (!isLive && hasSeekableDuration) {
                    TvHudIconButton(Icons.Rounded.Replay10, "快退 10 秒", onReplay10, size = 40.dp, iconSize = 20.dp, bgColor = Color.Transparent)
                    TvHudIconButton(Icons.Rounded.Forward10, "快进 10 秒", onForward10, size = 40.dp, iconSize = 20.dp, bgColor = Color.Transparent)
                }
                if (onMute != null) {
                    TvHudIconButton(Icons.AutoMirrored.Rounded.VolumeUp, "切换静音", onMute, size = 40.dp, iconSize = 20.dp, bgColor = Color.Transparent)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasLines) {
                    TvMorphTabTrigger(
                        label = if (lineLatency == null) "线路" else "线路 · $lineLatency",
                        icon = Icons.Rounded.SwapVert,
                        selected = panel == TvPlayerPanel.Lines,
                        onClick = { onSelectPanel(TvPlayerPanel.Lines) },
                    )
                }
                if (!isLive && episodeCount > 1) {
                    val epLabel = if (currentEpisodeIndex >= 0) {
                        "选集 · ${currentEpisodeIndex + 1}/$episodeCount"
                    } else {
                        "选集 · $episodeCount"
                    }
                    TvMorphTabTrigger(
                        label = epLabel,
                        icon = null,
                        selected = panel == TvPlayerPanel.Episodes,
                        onClick = { onSelectPanel(TvPlayerPanel.Episodes) },
                    )
                }
                if (hasCast) {
                    TvMorphTabTrigger(
                        label = "投屏",
                        icon = Icons.Rounded.Cast,
                        selected = panel == TvPlayerPanel.Cast,
                        onClick = { onSelectPanel(TvPlayerPanel.Cast) },
                    )
                }
                if (qualityOptions.size > 1) {
                    val resolvedLabel = activeQualityLabel.ifBlank {
                        qualityOptions.firstOrNull()?.let { it.label.ifBlank { it.quality } }.orEmpty()
                    }.ifBlank { "清晰度" }
                    TvMorphTabTrigger(
                        label = resolvedLabel,
                        icon = Icons.Rounded.HighQuality,
                        selected = panel == TvPlayerPanel.Quality,
                        onClick = { onSelectPanel(TvPlayerPanel.Quality) },
                    )
                }
                TvMorphTabTrigger(
                    label = if (isLive) "音画与解码" else "音画 · ${formatTvSpeed(snapshot.speed)}",
                    icon = Icons.Rounded.Tune,
                    selected = panel == TvPlayerPanel.Settings,
                    onClick = { onSelectPanel(TvPlayerPanel.Settings) },
                )
            }
        }
    }
}

@Composable
private fun TvMorphTabTrigger(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    TvFocusablePill(
        onClick = onClick,
        bgColor = Color.Transparent,
        selected = selected,
        selectedBgColor = Color.White,
        isCta = selected,
    ) {
        val fg = if (selected) PlayerCtaInk else IrisDarkPalette.tx
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            }
            Text(
                text = label,
                color = fg,
                style = TabularNums,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TvHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    bgColor: Color = IrisTheme.palette.playerDockBg,
    tint: Color = IrisDarkPalette.tx,
    isCta: Boolean = false,
) {
    Surface(
        modifier = modifier.size(size).tvPlayerButton(isCta = isCta, onClick = onClick),
        shape = CircleShape,
        color = bgColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
internal fun TvFocusablePill(
    onClick: () -> Unit,
    bgColor: Color,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectedBgColor: Color = Color.White.copy(alpha = .22f),
    enabled: Boolean = true,
    isCta: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.tvPlayerButton(enabled = enabled, isCta = isCta, onClick = onClick),
        shape = CircleShape,
        color = if (selected) selectedBgColor else bgColor,
        content = content,
    )
}

internal fun VideoAspectMode.tvLabel(): String = when (this) {
    VideoAspectMode.FIT -> "原始比例"
    VideoAspectMode.FILL -> "铺满银幕"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
}

internal fun formatTvSpeed(speed: Float): String {
    return if (speed % 1f == 0f) {
        String.format(Locale.US, "%.1f×", speed)
    } else {
        "${speed}×"
    }
}

internal fun formatTvTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, min, sec)
    } else {
        String.format(Locale.US, "%02d:%02d", min, sec)
    }
}
