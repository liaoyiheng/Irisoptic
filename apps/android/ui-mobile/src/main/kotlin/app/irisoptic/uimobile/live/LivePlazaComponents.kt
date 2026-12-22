package app.irisoptic.uimobile.live

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

/**
 * Anchor circular avatar prioritizing [avatarUrl] (`anchorAvatarUrl`), falling back to
 * a deterministic hash-colored circle with the anchor's first character.
 */
@Composable
fun LiveAnchorAvatar(
    avatarUrl: String?,
    anchorName: String,
    fallbackMark: String,
    sizeDp: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var failed by remember(avatarUrl) { mutableStateOf(false) }
    val bg = remember(anchorName, fallbackMark) {
        anchorAvatarAccentColor(anchorName.ifBlank { fallbackMark })
    }
    val initial = anchorName.trim().firstOrNull()?.uppercaseChar()?.toString()
        ?: fallbackMark.take(1).ifBlank { "播" }

    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarUrl.isNullOrBlank() && !failed) {
            val request = remember(avatarUrl, context) {
                buildIrisImageRequest(
                    context = context,
                    url = avatarUrl,
                    usage = IrisImageUsage.Avatar,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = anchorName,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = initial,
                color = Color.White,
                fontSize = (sizeDp * 0.42f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/**
 * 16:9 Live room card using [IrisImageUsage.LiveCover] (no stale disk cache),
 * platform brand pill, live/replay status, viewer badge, and anchor avatar caption.
 */
@Composable
fun LiveRoomCard(
    room: LiveRoomUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    sharedKeyPrefix: String = "room",
) {
    val colors = IrisLiquidTheme.colors
    val resolvedWidth = width ?: PosterAspect.LiveLandscape.defaultWidth(IrisLiquidTheme.metrics.viewportWidthDp)

    Column(
        modifier = modifier
            .width(resolvedWidth)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
    ) {
        RoomArtwork(room, sharedKeyPrefix)
        Spacer(modifier = Modifier.height(7.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveAnchorAvatar(
                avatarUrl = room.avatarUrl,
                anchorName = room.anchorName,
                fallbackMark = room.platformSpec.mark,
                sizeDp = 26,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = room.title.ifBlank { "直播间 ${room.roomId}" },
                    color = colors.fg,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOf(room.anchorName, room.platformSpec.label)
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Responsive 16:9 live room grid row computing exact tile width for [PosterCard].
 */
@Composable
fun LiveRoomGridRow(
    rooms: List<LiveRoomUi>,
    columns: Int,
    onOpenRoom: (LiveRoomUi) -> Unit,
    modifier: Modifier = Modifier,
    sharedKeyPrefix: String = "grid-room",
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val safeCols = columns.coerceAtLeast(1)
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
    ) {
        val totalGap = metrics.cardGap * (safeCols - 1)
        val tileWidth = ((maxWidth - totalGap) / safeCols).coerceAtLeast(120.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        ) {
            rooms.forEach { room ->
                LiveRoomCard(
                    room = room,
                    onClick = { onOpenRoom(room) },
                    width = tileWidth,
                    sharedKeyPrefix = sharedKeyPrefix,
                )
            }
            repeat(safeCols - rooms.size) { Spacer(modifier = Modifier.width(tileWidth)) }
        }
    }
}

/**
 * Platform filter chip bar in strict order: 全部、哔哩哔哩、虎牙、斗鱼,
 * highlighting the selected chip with its exact platform brand color.
 */
@Composable
fun LivePlatformFilterBar(
    selectedPlatformId: String,
    onSelectPlatform: (LivePlatformSpec) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues? = null,
) {
    val metrics = IrisLiquidTheme.metrics
    val resolvedPadding = contentPadding ?: PaddingValues(
        start = metrics.pageMargin + LocalSidebarContentInsetDp.current,
        end = metrics.pageMargin,
        top = 2.dp,
        bottom = 2.dp,
    )
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = resolvedPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(items = LivePlatforms.FilterOrder, key = { it.id }, contentType = { "live_platform" }) { spec ->
            PlatformBrandChip(
                spec = spec,
                selected = selectedPlatformId == spec.id,
                onClick = { onSelectPlatform(spec) },
            )
        }
    }
}

@Composable
private fun PlatformBrandChip(
    spec: LivePlatformSpec,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    val bgColor by animateColorAsState(
        targetValue = if (selected) spec.brandColor else colors.grouped.copy(alpha = 0.84f),
        animationSpec = tween(160),
        label = "livePlatformChipBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) Color.White else colors.fg,
        animationSpec = tween(160),
        label = "livePlatformChipFg",
    )
    val borderColor = if (selected) Color.Transparent else colors.hairline

    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(shape)
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (spec.id != LivePlatforms.All.id) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color.White else spec.brandColor),
            )
        }
        Text(
            text = spec.label,
            color = fgColor,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * Category tile for the Live "分类" directory grid.
 */
@Composable
fun LiveCategoryTile(
    category: LiveCategoryUi,
    platformColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    roomCount: Int? = null,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (selected) platformColor else colors.hairline
    Box(
        modifier.aspectRatio(16f / 9f).clip(shape).border(1.dp, borderColor, shape)
            .background(Brush.linearGradient(listOf(Color(0xFF303B56), Color(0xFF17141F))))
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
    ) {
        val context = LocalContext.current
        category.coverUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                remember(context, url) { buildIrisImageRequest(context, url, IrisImageUsage.LiveCover) },
                null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                .padding(start = 12.dp, end = 10.dp, top = 28.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = category.name,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (roomCount != null) {
                    Text(
                        text = "$roomCount 间在播",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            Icon(LiquidIcons.ChevronRight, null, Modifier.size(16.dp), tint = Color.White)
        }
    }
}

@Composable
fun LiveSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "搜索房间、房间号或分区",
    modifier: Modifier = Modifier,
) {
    LiquidSearchField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = placeholder,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun BoxScope.RoomCoverBadges(room: LiveRoomUi) {
    val pill = Modifier.background(Color(0xBF120E16), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp)
    Row(Modifier.align(Alignment.TopStart).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (room.isLive || room.isReplayCarousel) {
            Row(pill, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!room.isReplayCarousel) BroadcastDot(6.dp)
                Text(if (room.isReplayCarousel) "轮播" else "LIVE", color = Color.White,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (room.categoryName.isNotBlank()) {
            Text(room.categoryName, pill, color = Color.White, fontSize = 10.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if ((room.viewerCount ?: 0L) > 0L) {
        Text(room.metricText, Modifier.align(Alignment.BottomEnd).padding(8.dp),
            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun RoomArtwork(room: LiveRoomUi, sharedKeyPrefix: String, radius: Dp = IrisLiquidTheme.metrics.cardCornerRadius) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val cardShape = RoundedCornerShape(radius)
    var coverFailed by remember(room.coverUrl) { mutableStateOf(false) }
    val sharedKey = "$sharedKeyPrefix-${room.platform}-${room.roomId}"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .irisSharedElement(sharedKey)
            .clip(cardShape)
            .background(Color(0xFF101114))
            .border(1.dp, colors.hairline, cardShape),
    ) {
        PosterArtFallback(
            seed = "${room.key}:${room.title}",
            title = room.title,
            showTitle = room.coverUrl.isNullOrBlank() || coverFailed,
            modifier = Modifier.fillMaxSize(),
        )
        if (!room.coverUrl.isNullOrBlank() && !coverFailed) {
            val size = liveCoverSize()
            val request = remember(room.coverUrl, context, size) {
                buildIrisImageRequest(
                    context = context,
                    url = room.coverUrl,
                    usage = IrisImageUsage.LiveCover,
                    targetWidthPx = size.width,
                    targetHeightPx = size.height,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = room.title,
                contentScale = ContentScale.Crop,
                onError = { coverFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000)))),
        )
        RoomCoverBadges(room)
    }
}
