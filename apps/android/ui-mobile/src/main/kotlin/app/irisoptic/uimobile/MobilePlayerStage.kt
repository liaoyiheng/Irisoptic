package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisCinemaSlider
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.IrisDanmakuController
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuOverlay
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import kotlinx.coroutines.flow.StateFlow
import uniffi.iris_ffi.FfiQualityOption

@Composable
internal fun Modifier.mobileHudGlass() = irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
    .border(1.dp, IrisTheme.palette.playerDockBorder, CircleShape)

@Composable
internal fun MobilePlayerTopBar(
    title: String,
    subtitle: String,
    isLive: Boolean,
    danmakuEnabled: Boolean,
    onBack: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenCast: (() -> Unit)?,
    badgeText: String? = null,
    isLandscape: Boolean = false,
    onToggleOrientation: (() -> Unit)? = null,
    onLockScreen: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MobileHudIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
            modifier = Modifier.mobileHudGlass(),
            sizeDp = 44,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    color = CinemaTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = IrisTracking.heading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isLive) {
                    LiveBadge()
                } else if (!badgeText.isNullOrBlank()) {
                    Text(
                        text = badgeText,
                        color = CinemaAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TabularNums,
                        maxLines = 1,
                    )
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = TabularNums,
                    color = CinemaTextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val topPillBtnSize = 40
        Row(
            modifier = Modifier.mobileHudGlass().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (onToggleOrientation != null) {
                MobileHudIconButton(
                    icon = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = if (isLandscape) "切换竖屏" else "切换横屏",
                    onClick = onToggleOrientation,
                    tint = CinemaAccent,
                    sizeDp = topPillBtnSize,
                )
            }
            if (isLandscape && onLockScreen != null) {
                MobileHudIconButton(
                    icon = Icons.Rounded.Lock,
                    contentDescription = "锁定屏幕",
                    onClick = onLockScreen,
                    sizeDp = topPillBtnSize,
                )
            }
            if (!isLive) {
                MobileHudIconButton(
                    icon = if (danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                    contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                    onClick = onToggleDanmaku,
                    tint = if (danmakuEnabled) CinemaTextPrimary else CinemaTextSecondary,
                    containerColor = if (danmakuEnabled) Color.White.copy(alpha = 0.18f) else Color.Transparent,
                    sizeDp = topPillBtnSize,
                )
            }
            if (onOpenCast != null) {
                MobileHudIconButton(Icons.Rounded.Cast, "投屏", onOpenCast, sizeDp = topPillBtnSize)
            }
            if (isLandscape) {
                MobileHudIconButton(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    contentDescription = "画中画",
                    onClick = onEnterPip,
                    sizeDp = topPillBtnSize,
                )
            }
        }
    }
}

@Composable
internal fun LiveBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(CinemaLiveRed.copy(alpha = 0.24f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(CinemaLiveRed, CircleShape))
        Text(
            text = "实时直播",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MobileDanmakuLayer(
    controller: IrisDanmakuController,
    config: DanmakuOverlayConfig,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlayerProgress>,
    danmakuItems: List<IrisDanmakuEntry>,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    IrisDanmakuOverlay(
        controller = controller,
        config = config,
        isPlaying = isPlaying,
        positionMs = progress.positionMs,
        danmakuItems = danmakuItems,
        modifier = modifier,
    )
}

@Composable
internal fun MobileTimelineRow(
    progressFlow: StateFlow<PlayerProgress>,
    scrubPositionMs: Long?,
    ambientHue: Color,
    onScrubChange: (Long) -> Unit,
    onScrubCommit: () -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val durationMs = progress.durationMs.coerceAtLeast(0L)
    val displayPosMs = (scrubPositionMs ?: progress.positionMs)
        .coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
    val playedFraction = if (durationMs > 0L) displayPosMs.toFloat() / durationMs else 0f
    val bufferedFraction = (progress.bufferedPercent / 100f).coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = formatTimeMs(displayPosMs),
            color = CinemaTextPrimary,
            fontSize = 12.sp,
            style = TabularNums,
        )
        IrisCinemaSlider(
            value = playedFraction,
            onValueChange = { onScrubChange((it * durationMs).toLong()) },
            enabled = durationMs > 0L,
            onValueChangeFinished = onScrubCommit,
            timeLabel = if (durationMs > 0L) ({ frac -> formatTimeMs((frac * durationMs).toLong()) }) else null,
            drawTrack = true,
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .drawBehind {
                    if (bufferedFraction > 0f) {
                        val inset = 6.5.dp.toPx()
                        val width = (size.width - inset * 2).coerceAtLeast(0f)
                        val thickness = 4.dp.toPx()
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.24f),
                            topLeft = Offset(inset, (size.height - thickness) / 2),
                            size = Size(width * bufferedFraction, thickness),
                            cornerRadius = CornerRadius(thickness / 2),
                        )
                    }
                },
        )
        Text(
            text = if (durationMs > 0L) "-${formatTimeMs(durationMs - displayPosMs)}" else "--:--",
            color = CinemaTextSecondary,
            fontSize = 12.sp,
            style = TabularNums,
        )
    }
}

@Composable
internal fun MobileCompactTimelineStrip(
    progressFlow: StateFlow<PlayerProgress>,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val palette = IrisTheme.palette
    val durationMs = progress.durationMs.coerceAtLeast(0L)
    val posMs = progress.positionMs.coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
    val fraction = if (durationMs > 0L) (posMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = formatTimeMs(posMs),
            color = CinemaTextPrimary,
            fontSize = 11.sp,
            style = TabularNums,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(3.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.2f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(
                        Brush.horizontalGradient(listOf(palette.prismStart, palette.prismEnd)),
                        CircleShape,
                    ),
            )
        }
        Text(
            text = if (durationMs > 0L) formatTimeMs(durationMs) else "--:--",
            color = CinemaTextSecondary,
            fontSize = 11.sp,
            style = TabularNums,
        )
    }
}

@Composable
internal fun MobilePlayerBottomBar(
    snapshot: PlayerSnapshot,
    isLive: Boolean,
    seekable: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    panel: MobileIslandPanel?,
    lineLabel: String?,
    episodeLabel: String?,
    onPanel: (MobileIslandPanel) -> Unit,
    qualityOptions: List<FfiQualityOption> = emptyList(),
    activeQualityIndex: Int = -1,
    activeQualityLabel: String = "",
    onOpenQuality: () -> Unit = { onPanel(MobileIslandPanel.Quality) },
    onOpenSpeed: () -> Unit = { onPanel(MobileIslandPanel.Speed) },
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MobileHudIconButton(
                if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (snapshot.isPlaying) "暂停" else "播放",
                onTogglePlayPause,
                tint = CinemaPrimaryBtnFg,
                containerColor = CinemaPrimaryBtn,
                sizeDp = 40,
                pressedScale = .94f,
            )
            if (isLive) {
                LiveBadge(Modifier.padding(start = 6.dp))
            } else if (seekable) {
                MobileHudIconButton(Icons.Rounded.Replay10, "快退 10 秒", { onSeek(-10_000L) }, sizeDp = 36, pressedScale = .92f)
                MobileHudIconButton(Icons.Rounded.Forward10, "快进 10 秒", { onSeek(10_000L) }, sizeDp = 36, pressedScale = .92f)
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
        ) {
            if (qualityOptions.size > 1) {
                val resolvedQuality = activeQualityLabel.ifBlank {
                    qualityOptions.getOrNull(activeQualityIndex)?.let { it.label.ifBlank { it.quality } }.orEmpty()
                }.ifBlank { "默认" }
                PlayerTextButton(
                    label = resolvedQuality,
                    onClick = onOpenQuality,
                    modifier = Modifier.widthIn(max = 96.dp),
                    selected = panel == MobileIslandPanel.Quality,
                )
            }
            if (!isLive) {
                PlayerTextButton(
                    label = formatSpeedLabel(snapshot.speed),
                    onClick = onOpenSpeed,
                    selected = panel == MobileIslandPanel.Speed || kotlin.math.abs(snapshot.speed - 1.0f) >= 0.05f,
                )
            }
            if (lineLabel != null) {
                PlayerTextButton(lineLabel, { onPanel(MobileIslandPanel.Lines) }, selected = panel == MobileIslandPanel.Lines)
            }
            if (!isLive && episodeLabel != null) {
                PlayerTextButton(episodeLabel, { onPanel(MobileIslandPanel.Episodes) }, selected = panel == MobileIslandPanel.Episodes)
            }
            val settingsSelected = panel == MobileIslandPanel.Settings
            MobileHudIconButton(
                Icons.Rounded.Tune,
                "音画设置",
                { onPanel(MobileIslandPanel.Settings) },
                tint = if (settingsSelected) CinemaPrimaryBtnFg else CinemaTextPrimary,
                containerColor = if (settingsSelected) CinemaPrimaryBtn else Color.Transparent,
                sizeDp = 38,
            )
        }
    }
}

@Composable
internal fun MobilePlayerSkipCapsules(
    progressFlow: StateFlow<PlayerProgress>,
    snapshot: PlayerSnapshot,
    isLive: Boolean,
    visibleBase: Boolean,
    skipIntroMs: Long,
    nextEpisodeLabel: String?,
    onShouldSkipOutro: (positionMs: Long, durationMs: Long) -> Boolean,
    onSkipIntro: () -> Unit,
    onPlayNext: () -> Unit,
    slideOffsetPx: Int,
    modifier: Modifier = Modifier,
) {
    if (isLive) return
    val progress by progressFlow.collectAsStateWithLifecycle()
    val reduced = rememberReducedMotion()
    val pos = progress.positionMs
    val dur = progress.durationMs
    val showSkipIntro = visibleBase && skipIntroMs > 0L && pos < skipIntroMs && snapshot.state != PlaybackLifecycleState.ERROR
    val inOutroWindow = dur > 0L && (
        onShouldSkipOutro(pos, dur) || (dur > 30_000L && (dur - pos) in 1L..15_000L)
        )
    val showNextEpisode = visibleBase && nextEpisodeLabel != null &&
        (inOutroWindow || snapshot.state == PlaybackLifecycleState.ENDED)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            visible = showSkipIntro,
            enter = fadeIn(IrisMotion.fast(reduced)) + slideInHorizontally(IrisMotion.springPanel(reduced)) { slideOffsetPx },
            exit = fadeOut(IrisMotion.fast(reduced)) + slideOutHorizontally(IrisMotion.springPanel(reduced)) { slideOffsetPx },
        ) {
            PlayerTextButton(
                label = "跳过片头",
                onClick = onSkipIntro,
                modifier = Modifier.mobileHudGlass(),
                icon = Icons.Rounded.SkipNext,
            )
        }
        AnimatedVisibility(
            visible = showNextEpisode,
            enter = fadeIn(IrisMotion.fast(reduced)) + slideInHorizontally(IrisMotion.springPanel(reduced)) { slideOffsetPx },
            exit = fadeOut(IrisMotion.fast(reduced)) + slideOutHorizontally(IrisMotion.springPanel(reduced)) { slideOffsetPx },
        ) {
            PlayerTextButton(
                label = "下一集 · ${nextEpisodeLabel.orEmpty()}",
                onClick = onPlayNext,
                modifier = Modifier.mobileHudGlass(),
                icon = Icons.Rounded.SkipNext,
            )
        }
    }
}

@Composable
internal fun MobilePlayerErrorCard(
    errorDetail: String,
    hasLines: Boolean,
    onSwitchLine: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 420.dp)
            .irisGlass(IrisGlassVariant.PlayerDock, shape)
            .border(1.dp, CinemaError.copy(alpha = 0.5f), shape)
            .clip(shape),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "当前线路播放失败",
                color = CinemaError,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = errorDetail,
                color = CinemaTextSecondary,
                fontSize = 12.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasLines) {
                    IrisCinemaButton(
                        onClick = onSwitchLine,
                        variant = IrisCinemaButtonVariant.PrimaryWhite,
                        tvFocusRing = false,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        val fg = LocalContentColor.current
                        Icon(Icons.Rounded.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp), tint = fg)
                        Text("切换线路", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
                    }
                }
                IrisCinemaButton(
                    onClick = onRetry,
                    variant = IrisCinemaButtonVariant.CinemaGlass,
                    tvFocusRing = false,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = CinemaTextPrimary)
                    Text("重试", fontSize = 13.sp, color = CinemaTextPrimary)
                }
            }
        }
    }
}

@Composable
internal fun MobileHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = CinemaTextPrimary,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    sizeDp: Int = 40,
    pressedScale: Float = .96f,
) {
    val interactions = remember { MutableInteractionSource() }
    Box(
        Modifier.pressScale(interactions, pressedScale = pressedScale).then(modifier).size(sizeDp.dp)
            .clip(CircleShape).background(containerColor)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription,
            tint = tint,
            modifier = Modifier.size(if (sizeDp >= 40) 20.dp else if (sizeDp >= 36) 18.dp else 15.dp),
        )
    }
}
