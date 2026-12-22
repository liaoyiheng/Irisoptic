package app.irisoptic.uimobile.iptv

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisIcons
import app.irisoptic.designsystem.liquid.components.controls.LiquidFilterChip
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import app.irisoptic.uimobile.cast.castControls
import app.irisoptic.uimobile.player.enterPlayerLandscapeOrientation
import app.irisoptic.uimobile.player.isActivityCurrentlyPortrait
import app.irisoptic.uimobile.player.restorePlayerPortraitOrientation

private val CatchupAmber = Color(0xFFD97706)
private val FavoriteStarGold = Color(0xFFFFC107)

@Composable
internal fun ChannelPlayerCanvas(
    model: IrisAppViewModel,
    title: String,
    groupName: String,
    logoUrl: String?,
    channelNumber: Int?,
    lineName: String,
    qualityBadge: String?,
    epg: IptvEpgTimelineUi,
    fullscreen: Boolean,
    hudVisible: Boolean,
    isFavorite: Boolean,
    catchupTitle: String?,
    onToggleHud: () -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onReturnToLive: () -> Unit,
    onCast: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val controller = model.playback.controller
    val playback by model.playback.stableState.collectAsStateWithLifecycle()
    val castActive = model.castControls().remoteActive
    val hasConfirmedFirstFrame = controller != null && playback.engine.hasConfirmedFirstFrame
    val latestToggleHud by rememberUpdatedState(onToggleHud)
    val latestToggleFullscreen by rememberUpdatedState(onToggleFullscreen)
    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { latestToggleHud() },
                    onDoubleTap = { latestToggleFullscreen() },
                )
            },
    ) {
        if (controller != null) {
            IrisPlayerSurfaceView(controller = controller, modifier = Modifier.matchParentSize())
        }
        if (!hasConfirmedFirstFrame) {
            ChannelBrandMedallion(
                title = title,
                groupName = groupName,
                logoUrl = logoUrl,
                programmeTitle = catchupTitle ?: epg.current?.title,
                status = if (playback.error == null) "正在连接" else "播放失败",
                hudVisible = hudVisible && !fullscreen && !IrisLiquidTheme.metrics.isSideBySideExpanded,
                modifier = Modifier.matchParentSize(),
            )
        }
        ChannelPlayerHudOverlay(
            title = title,
            channelNumber = channelNumber,
            lineName = lineName,
            qualityBadge = qualityBadge,
            epg = epg,
            fullscreen = fullscreen,
            hudVisible = hudVisible,
            isFavorite = isFavorite,
            castActive = castActive,
            catchupTitle = catchupTitle,
            onBack = onBack,
            onToggleFavorite = onToggleFavorite,
            onReturnToLive = onReturnToLive,
            onCast = onCast,
            onToggleFullscreen = onToggleFullscreen,
            onStepChannel = onStepChannel,
            onOpenSwitcher = onOpenSwitcher,
            modifier = Modifier.matchParentSize(),
        )
    }
}

internal fun resolveIptvHudCastBottomPaddingDp(castActive: Boolean): Float =
    if (castActive) 72f else 0f

@Composable
private fun ChannelPlayerHudOverlay(
    title: String,
    channelNumber: Int?,
    lineName: String,
    qualityBadge: String?,
    epg: IptvEpgTimelineUi,
    fullscreen: Boolean,
    hudVisible: Boolean,
    isFavorite: Boolean,
    castActive: Boolean,
    catchupTitle: String?,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onReturnToLive: () -> Unit,
    onCast: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = hudVisible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.62f),
                        0.35f to Color.Transparent,
                        0.65f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.72f),
                    ),
                )
                .safeDrawingPadding()
                .padding(horizontal = if (IrisLiquidTheme.metrics.isWideLayout) 18.dp else 10.dp, vertical = 10.dp),
        ) {
            ChannelHudTopBar(
                title = title,
                channelNumber = channelNumber,
                lineName = lineName,
                qualityBadge = qualityBadge,
                fullscreen = fullscreen,
                isFavorite = isFavorite,
                catchupActive = !catchupTitle.isNullOrBlank(),
                onBack = onBack,
                onToggleFavorite = onToggleFavorite,
                onCast = onCast,
                onToggleFullscreen = onToggleFullscreen,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            ChannelHudBottomBar(
                epg = epg,
                catchupTitle = catchupTitle,
                onReturnToLive = onReturnToLive,
                onStepChannel = onStepChannel,
                onOpenSwitcher = onOpenSwitcher,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = resolveIptvHudCastBottomPaddingDp(castActive).dp),
            )
        }
    }
}

@Composable
private fun ChannelBrandMedallion(
    title: String,
    groupName: String,
    logoUrl: String?,
    programmeTitle: String?,
    status: String,
    hudVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val mark = remember(title, groupName) { channelMarkGradient(title, groupName) }
    Box(
        modifier = modifier
            .background(
                Brush.radialGradient(
                    colors = listOf(mark.startColor.copy(alpha = 0.34f), Color.Black),
                ),
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(visible = !hudVisible, enter = fadeIn(), exit = fadeOut()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChannelLogoMark(
                    name = title,
                    groupName = groupName,
                    logoUrl = logoUrl,
                    size = 56.dp,
                    cornerRadius = 14.dp,
                )
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(status, Modifier.background(Color(0x80000000), CircleShape).padding(9.dp, 3.dp),
                    color = Color.White, fontSize = 11.sp)
                if (!programmeTitle.isNullOrBlank()) Text(
                    programmeTitle, color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ChannelHudTopBar(
    title: String,
    channelNumber: Int?,
    lineName: String,
    qualityBadge: String?,
    fullscreen: Boolean,
    isFavorite: Boolean,
    catchupActive: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCast: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HudCircleButton(icon = LiquidIcons.Back, contentDescription = "返回", onClick = onBack)
        Box(Modifier.weight(1f)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                ChannelHudBadges(catchupActive, channelNumber, qualityBadge, lineName)
            }
        }
        HudCircleButton(
            icon = LiquidIcons.Star,
            contentDescription = if (isFavorite) "取消收藏频道" else "收藏频道",
            tint = if (isFavorite) FavoriteStarGold else Color.White,
            onClick = onToggleFavorite,
        )
        HudCircleButton(icon = LiquidIcons.Cast, contentDescription = "投屏", onClick = onCast)
        HudCircleButton(
            icon = if (fullscreen) LiquidIcons.ExitFullscreen else LiquidIcons.Fullscreen,
            contentDescription = if (fullscreen) "退出全屏" else "全屏播放",
            onClick = onToggleFullscreen,
        )
    }
}

@Composable
private fun ChannelHudBottomBar(
    epg: IptvEpgTimelineUi,
    catchupTitle: String?,
    onReturnToLive: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DarkFrostedHudSurface(modifier = modifier.widthIn(max = 720.dp).fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            ChannelProgrammeCopy(epg, catchupTitle)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
                if (!catchupTitle.isNullOrBlank()) {
                    Text("回到直播", Modifier.background(CatchupAmber, CircleShape)
                        .tactilePress(TactilePressScale.Pill, role = Role.Button, onClick = onReturnToLive)
                        .padding(10.dp, 6.dp), color = Color.White, fontSize = 12.sp)
                }
                HudCircleButton(IrisIcons.ChevronLeft, "上一台", onClick = { onStepChannel(-1) })
                HudCircleButton(LiquidIcons.ChevronRight, "下一台", onClick = { onStepChannel(1) })
                HudCircleButton(IrisIcons.Grid, "快速选台", onClick = onOpenSwitcher)
            }
        }
    }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    DarkFrostedHudSurface(
        modifier = Modifier
            .size(if (IrisLiquidTheme.metrics.isSideBySideExpanded) 40.dp else 34.dp)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick),
        shape = CircleShape,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.align(Alignment.Center).size(17.dp),
        )
    }
}

@Composable
internal fun QuickSwitchLines(
    lines: List<IptvLineUi>,
    activeLineIndex: Int,
    onSelectLine: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (lines.size < 2) return
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "line-label", contentType = "iptv_line_label") {
            Text(
                text = "线路",
                color = IrisLiquidTheme.colors.muted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        items(lines, key = { "line-${it.index}-${it.id}" }, contentType = { "iptv_line" }) { line ->
            LiquidFilterChip(
                label = line.name,
                selected = line.index == activeLineIndex,
                onClick = { onSelectLine(line.index) },
            )
        }
    }
}

@Composable
internal fun ChannelFullscreenEffect(fullscreen: Boolean) {
    val activity = LocalContext.current.findHostActivity() ?: return
    if (!fullscreen) return
    val originalOrientation = rememberSaveable { activity.requestedOrientation }
    val enteredFromPortrait = rememberSaveable { isActivityCurrentlyPortrait(activity) }
    DisposableEffect(activity) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val originalBehavior = controller.systemBarsBehavior
        enterPlayerLandscapeOrientation(activity)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.systemBarsBehavior = originalBehavior
            controller.show(WindowInsetsCompat.Type.systemBars())
            if (!activity.isChangingConfigurations) {
                restorePlayerPortraitOrientation(activity, originalOrientation, enteredFromPortrait)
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
private fun ChannelHudBadges(catchupActive: Boolean, channelNumber: Int?, qualityBadge: String?, lineName: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (catchupActive) {
            Text(
                text = "回看中",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CatchupAmber)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        } else {
            LivePillBadge()
        }
        ChannelNumberBadge(number = channelNumber, onDarkSurface = true)
        QualityPillBadge(label = qualityBadge ?: lineName, onDarkSurface = true)
    }
}

@Composable
private fun ChannelProgrammeCopy(epg: IptvEpgTimelineUi, catchupTitle: String?) {
    val current = epg.current
    val catchup = !catchupTitle.isNullOrBlank()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (catchup) "回看中 · $catchupTitle" else current?.title ?: "实时电视直播",
            Modifier.weight(1f), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!catchup) Text(current?.timeRangeLabel.orEmpty(), color = Color(0xD1F5F5F7), fontSize = 12.sp)
    }
    if (catchup) return
    epg.next?.let {
        Text("下一档 · " + it.startLabel + " " + it.title, color = Color.White.copy(alpha = .72f),
            fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    current?.progress?.let {
        LiquidProgressBar(progress = it, trackColor = Color.White.copy(alpha = .22f),
            activeColor = Color(0xFFFF3B30), height = 4.dp)
    }
}
