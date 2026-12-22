package app.irisoptic.uimobile.live

import androidx.compose.ui.draw.clipToBounds
import app.irisoptic.designsystem.liquid.motion.HeroFeatherMask
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

@Suppress("UNUSED_PARAMETER")
internal fun usesCompactLiveHero(width: Dp, height: Dp) = width < 760.dp

internal fun liveHeroHeight(width: Dp, height: Dp): Dp =
    if (usesCompactLiveHero(width, height)) width * (9f / 16f)
    else minOf(width * 0.42f, height * 0.52f).coerceIn(350.dp, 470.dp)

@Composable
internal fun BroadcastDot(size: Dp, color: Color = Color(0xFFFF3B30)) {
    val alpha = if (IrisLiquidTheme.config.reducedMotion) 1f else {
        rememberInfiniteTransition(label = "broadcast").animateFloat(
            1f, 0.46f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "live",
        ).value
    }
    Box(Modifier.size(size).background(color.copy(alpha = alpha), CircleShape))
}

@Composable
internal fun LiveCompactHeroBanner(
    rooms: List<LiveRoomUi>,
    followed: Set<String>,
    onOpen: (LiveRoomUi) -> Unit,
    onHeight: (Dp) -> Unit,
    onFollow: (LiveRoomUi) -> Unit,
) {
    val pager = rememberPagerState { rooms.size }
    val room = rooms.getOrNull(pager.currentPage) ?: rooms.firstOrNull() ?: return
    val density = LocalDensity.current
    val colors = IrisLiquidTheme.colors
    val margin = IrisLiquidTheme.metrics.pageMargin
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 48.dp
    val reduced = IrisLiquidTheme.config.reducedMotion
    LaunchedEffect(pager.settledPage, reduced, rooms.size) {
        if (reduced || rooms.size < 2) return@LaunchedEffect
        delay(6500)
        if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % rooms.size)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().onSizeChanged { onHeight(with(density) { it.height.toDp() }) }) {
        val titleSize = (maxWidth.value * .048f).coerceIn(19f, 25f).sp
        val height = (maxWidth - margin * 2) * (9f / 16f) + top + 48.dp
        LiveHeroAmbient(room.coverUrl, Modifier.fillMaxWidth().height(height))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = top + 6.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(state = pager, pageSpacing = 10.dp, key = { rooms[it].key }) { index ->
                val current = rooms[index]
                Box(Modifier.tactilePress(TactilePressScale.Card, role = Role.Button, onClick = { onOpen(current) })) {
                    RoomArtwork(current, "hero-room", 16.dp)
                }
            }
            LiveCompactHeroMetaRow(room, Modifier.padding(top = 12.dp))
            Text(
                text = room.title,
                color = colors.fg,
                fontSize = titleSize,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            LiveCompactHeroAnchorRow(room, Modifier.padding(top = 8.dp))
            LiveHeroActions(room.key in followed, { onOpen(room) }, { onFollow(room) })
            if (rooms.size > 1) {
                LiveCompactHeroDots(
                    count = rooms.size,
                    activeIndex = pager.currentPage,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveCompactHeroMetaRow(room: LiveRoomUi, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    val metaItems = buildList {
        add(room.platformSpec.shortLabel)
        if (room.categoryName.isNotBlank()) add(room.categoryName)
        if (room.metricText.isNotBlank()) add(room.metricText)
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xCF111217))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!room.isReplayCarousel) BroadcastDot(6.dp)
            Text(
                text = if (room.isReplayCarousel) "轮播" else "LIVE",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = metaItems.joinToString(" · "),
            color = colors.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveCompactHeroAnchorRow(room: LiveRoomUi, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveAnchorAvatar(
            avatarUrl = room.avatarUrl,
            anchorName = room.anchorName,
            fallbackMark = room.platformSpec.mark,
            sizeDp = 24,
        )
        Text(
            text = room.anchorName.ifBlank { room.platformSpec.label },
            color = colors.fg,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveCompactHeroDots(count: Int, activeIndex: Int, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { idx ->
            val selected = idx == activeIndex
            Box(
                modifier = Modifier
                    .scale(if (selected) 1.25f else 1f)
                    .size(6.dp)
                    .background(if (selected) colors.fg else colors.muted.copy(alpha = 0.42f), CircleShape),
            )
        }
    }
}

@Composable
private fun LiveHeroAmbient(url: String?, modifier: Modifier) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val bg = IrisLiquidTheme.colors.bg
    val blur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(28.dp) else Modifier
    Box(modifier.background(bg).clipToBounds()) {
        AsyncImage(
            remember(context, url) { buildIrisImageRequest(context, url, IrisImageUsage.LiveCover, targetWidthPx = 72) },
            null, Modifier.fillMaxSize().then(blur), contentScale = ContentScale.Crop,
        )
        Box(Modifier.fillMaxSize().background(bg.copy(alpha = .4f)))
        HeroFeatherMask(Modifier.fillMaxSize(), bg)
    }
}

@Composable
private fun LiveHeroActions(followed: Boolean, open: () -> Unit, follow: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val ink = Color(0xFF1D1D1F)
    Row(
        modifier = Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("进入直播间", Modifier.background(if (colors.darkTheme) Color.White else ink, CircleShape)
            .tactilePress(TactilePressScale.Pill, role = Role.Button, onClick = open)
            .padding(horizontal = 22.dp, vertical = 11.dp),
            color = if (colors.darkTheme) Color.Black else Color.White, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (followed) colors.accentSoft else colors.grouped)
                .border(1.dp, if (followed) colors.accent.copy(alpha = 0.35f) else colors.hairline, CircleShape)
                .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = follow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (followed) LiquidIcons.Check else LiquidIcons.Plus,
                contentDescription = if (followed) "取消关注主播" else "关注主播",
                tint = if (followed) colors.accent else colors.fg,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
