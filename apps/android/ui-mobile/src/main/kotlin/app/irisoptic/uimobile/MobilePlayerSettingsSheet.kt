package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisAppleSwitch
import app.irisoptic.designsystem.IrisAppleSwitchSize
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisCinemaSlider
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import java.util.Locale
import kotlin.math.abs
import uniffi.iris_ffi.FfiQualityOption

internal val CinemaBlack = IrisDarkPalette.bg
internal val CinemaSurface = IrisDarkPalette.playerDockBg
internal val CinemaHairline = IrisDarkPalette.playerDockBorder
internal val CinemaPrimaryBtn = Color.White
internal val CinemaPrimaryBtnFg = IrisDarkPalette.priTx
internal val CinemaAccent = IrisDarkPalette.cinemaAccent
internal val CinemaTextPrimary = IrisDarkPalette.tx
internal val CinemaTextSecondary = IrisDarkPalette.tx2
internal val CinemaTextMuted = IrisDarkPalette.tx3
internal val CinemaOk = IrisDarkPalette.ok
internal val CinemaWarn = IrisDarkPalette.warn
internal val CinemaError = IrisDarkPalette.err
internal val CinemaLiveRed = IrisDarkPalette.err

internal val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal enum class MobileSettingsTab(val label: String) {
    Playback("播放"),
    Tracks("轨道"),
    Danmaku("弹幕"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobilePlayerSettingsSheet(
    snapshot: PlayerSnapshot,
    activeTab: MobileSettingsTab,
    isLive: Boolean,
    preferSoftDecode: Boolean,
    skipIntroMs: Long,
    skipOutroMs: Long,
    canMarkSkip: Boolean,
    danmakuConfig: DanmakuOverlayConfig,
    danmakuCount: Int,
    isLoadingDanmaku: Boolean,
    onSelectTab: (MobileSettingsTab) -> Unit,
    onClose: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onToggleSoftDecode: (Boolean) -> Unit,
    cinema: Boolean,
    onSelectAspect: (VideoAspectMode?) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onMarkIntro: () -> Unit,
    onMarkOutro: () -> Unit,
    onClearSkipMarkers: () -> Unit,
    onSelectVideoTrack: (String) -> Unit,
    onSelectAudioTrack: (String) -> Unit,
    onSelectSubtitleTrack: (String) -> Unit,
    onUpdateDanmaku: (DanmakuOverlayConfig) -> Unit,
    onReloadDanmaku: () -> Unit,
    onLaunchExternal: () -> Unit,
    onEnterPip: (() -> Unit)? = null,
    onLockScreen: (() -> Unit)? = null,
    qualityOptions: List<FfiQualityOption> = emptyList(),
    adaptiveSingleStream: Boolean = false,
    isSideDrawer: Boolean = false,
) {
    var advancedExpanded by remember { mutableStateOf(false) }
    val safeTab = activeTab
    Box(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isSideDrawer) Modifier.fillMaxHeight() else Modifier.heightIn(max = 320.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    MobilePlayerPillGroup(MobileSettingsTab.entries, safeTab.ordinal, { it.label }, onSelectTab)
                }
                MobileHudIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭设置",
                    tint = CinemaTextSecondary,
                    onClick = onClose,
                    sizeDp = 40,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (safeTab) {
                    MobileSettingsTab.Playback -> {
                        if (adaptiveSingleStream && qualityOptions.size <= 1) {
                            AdaptiveQualityNoticeRow()
                        }
                        if (!isLive) {
                            SettingsGroupLabel("播放倍速")
                            MobilePlayerPillGroup(
                                items = SPEED_OPTIONS,
                                selectedIndex = SPEED_OPTIONS.indexOfFirst { abs(snapshot.speed - it) < .05f }.coerceAtLeast(0),
                                label = ::formatSpeedLabel,
                                onSelect = onSelectSpeed,
                            )
                        }
                        SettingsGroupLabel("画面比例")
                        val aspects = listOf(VideoAspectMode.FIT, null, VideoAspectMode.FILL, VideoAspectMode.RATIO_16_9, VideoAspectMode.RATIO_4_3)
                        MobilePlayerPillGroup(
                            items = aspects,
                            selectedIndex = aspects.indexOf(if (cinema) null else snapshot.aspectMode).coerceAtLeast(0),
                            label = { it?.displayLabel() ?: "2.39:1 影院" },
                            onSelect = onSelectAspect,
                        )
                        if (!isLive && canMarkSkip) {
                            val skipSummary = buildString {
                                append("片头 ")
                                append(if (skipIntroMs > 0L) formatTimeMs(skipIntroMs) else "未设")
                                append(" · 片尾剩余 ")
                                append(if (skipOutroMs > 0L) formatTimeMs(skipOutroMs) else "未设")
                            }
                            SettingsGroupLabel("跳过片头片尾（$skipSummary）")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CinemaOptionPill(
                                    label = "设当前为片头",
                                    selected = skipIntroMs > 0L,
                                    onClick = onMarkIntro,
                                )
                                CinemaOptionPill(
                                    label = "设当前为片尾",
                                    selected = skipOutroMs > 0L,
                                    onClick = onMarkOutro,
                                )
                                if (skipIntroMs > 0L || skipOutroMs > 0L) {
                                    CinemaOptionPill(
                                        label = "清除标记",
                                        selected = false,
                                        onClick = onClearSkipMarkers,
                                    )
                                }
                            }
                        }

                        val engineLabel = if (snapshot.engine == PlayerEngineKind.EXO) "ExoPlayer" else "libmpv"
                        val decodeLabel = if (preferSoftDecode) "软解" else "硬解"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, CinemaHairline, RoundedCornerShape(10.dp))
                                .clickable { advancedExpanded = !advancedExpanded }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "更多 / 高级",
                                color = CinemaTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$engineLabel · $decodeLabel",
                                color = CinemaTextSecondary,
                                fontSize = 11.5.sp,
                            )
                            Icon(
                                imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (advancedExpanded) "收起高级设置" else "展开高级设置",
                                tint = CinemaTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        AnimatedVisibility(visible = advancedExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SettingsGroupLabel("播放内核与解码")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PlayerEngineKind.entries.forEach { kind ->
                                        CinemaOptionPill(
                                            label = if (kind == PlayerEngineKind.EXO) "ExoPlayer + FFmpeg" else "libmpv",
                                            selected = snapshot.engine == kind,
                                            onClick = { onSwitchEngine(kind) },
                                        )
                                    }
                                    CinemaOptionPill(
                                        label = if (preferSoftDecode) "软解优先" else "硬解优先",
                                        selected = preferSoftDecode,
                                        onClick = { onToggleSoftDecode(!preferSoftDecode) },
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (onEnterPip != null) {
                                        IrisCinemaButton(
                                            onClick = onEnterPip,
                                            variant = IrisCinemaButtonVariant.CinemaGlass,
                                            tvFocusRing = false,
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                        ) {
                                            Text("画中画", style = IrisTypography.caption)
                                        }
                                    }
                                    if (onLockScreen != null) {
                                        IrisCinemaButton(
                                            onClick = onLockScreen,
                                            variant = IrisCinemaButtonVariant.CinemaGlass,
                                            tvFocusRing = false,
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                        ) {
                                            Text("锁定屏幕", style = IrisTypography.caption)
                                        }
                                    }
                                    IrisCinemaButton(
                                        onClick = onLaunchExternal,
                                        variant = IrisCinemaButtonVariant.CinemaGlass,
                                        tvFocusRing = false,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text("外部播放器", style = IrisTypography.caption)
                                    }
                                }
                            }
                        }
                    }

                    MobileSettingsTab.Tracks -> {
                        TrackSection("画质轨", snapshot.videoTracks, onSelectVideoTrack)
                        TrackSection("音轨", snapshot.audioTracks, onSelectAudioTrack)
                        TrackSection("字幕轨", snapshot.subtitleTracks, onSelectSubtitleTrack)
                    }

                    MobileSettingsTab.Danmaku -> {
                        val danmakuStatusText = when {
                            !danmakuConfig.enabled -> "已关闭直连弹幕"
                            isLoadingDanmaku -> "正在匹配直连弹幕…"
                            danmakuCount > 0 -> "已加载 $danmakuCount 条直连弹幕"
                            else -> "暂无匹配直连弹幕"
                        }
                        IrisHairlineRow(
                            title = "启用弹幕叠加",
                            subtitle = danmakuStatusText,
                            trailing = {
                                IrisAppleSwitch(
                                    checked = danmakuConfig.enabled,
                                    onCheckedChange = { onUpdateDanmaku(danmakuConfig.copy(enabled = it)) },
                                    size = IrisAppleSwitchSize.Compact,
                                    tvFocusRing = false,
                                    contentDescription = "启用弹幕叠加",
                                )
                            },
                            onClick = { onUpdateDanmaku(danmakuConfig.copy(enabled = !danmakuConfig.enabled)) },
                            showDivider = true,
                            cinemaStyle = true,
                        )
                        DanmakuSliderRow(
                            label = "透明度",
                            valueText = "${(danmakuConfig.alpha * 100).toInt()}%",
                            value = danmakuConfig.alpha,
                            range = 0.2f..1.0f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(alpha = it)) },
                        )
                        DanmakuSliderRow(
                            label = "字号缩放",
                            valueText = "${String.format(Locale.US, "%.1f", danmakuConfig.textScale)}×",
                            value = danmakuConfig.textScale,
                            range = 0.6f..1.8f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(textScale = it)) },
                        )
                        DanmakuSliderRow(
                            label = "弹幕速度",
                            valueText = "${String.format(Locale.US, "%.1f", danmakuConfig.speedFactor)}×",
                            value = danmakuConfig.speedFactor,
                            range = 0.5f..2.0f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(speedFactor = it)) },
                        )
                        IrisCinemaButton(
                            onClick = onReloadDanmaku,
                            enabled = danmakuConfig.enabled && !isLoadingDanmaku,
                            variant = IrisCinemaButtonVariant.CinemaGlass,
                            tvFocusRing = false,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = if (isLoadingDanmaku) "拉取中…" else "重新拉取弹幕",
                                style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdaptiveQualityNoticeRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
            .border(1.dp, CinemaHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = null,
            tint = CinemaAccent,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "自动清晰度 · 自适应码率",
            color = CinemaTextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    Text(
        text = text,
        color = CinemaTextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun CinemaOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(10.dp)
    val bgModifier = if (selected) {
        Modifier
            .background(IrisTheme.prismSoftBrush, shape)
            .border(1.dp, Brush.linearGradient(listOf(palette.prismStart, palette.prismEnd)), shape)
    } else {
        Modifier
            .background(Color.White.copy(alpha = 0.06f), shape)
            .border(1.dp, CinemaHairline, shape)
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .then(bgModifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = if (selected) CinemaTextPrimary else CinemaTextSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
private fun DanmakuSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = CinemaTextSecondary, fontSize = 12.sp)
            Text(valueText, color = CinemaTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        IrisCinemaSlider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
        )
    }
}

@Composable
private fun TrackSection(
    title: String,
    tracks: List<TrackOption>,
    onSelect: (String) -> Unit,
) {
    SettingsGroupLabel(title)
    if (tracks.isEmpty()) {
        Text(
            text = "暂无可选$title",
            style = MaterialTheme.typography.bodySmall,
            color = CinemaTextMuted,
        )
    } else {
        MobilePlayerPillGroup(
            items = tracks,
            selectedIndex = tracks.indexOfFirst { it.selected }.coerceAtLeast(0),
            label = TrackOption::label,
        ) { onSelect(it.id) }
    }
}

internal fun VideoAspectMode.displayLabel(): String = when (this) {
    VideoAspectMode.FIT -> "适应"
    VideoAspectMode.FILL -> "填充"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
}

internal fun formatSpeedLabel(speed: Float): String {
    return if (speed % 1f == 0f) {
        String.format(Locale.US, "%.1f×", speed)
    } else {
        "${speed}×"
    }
}

internal fun formatTimeMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
