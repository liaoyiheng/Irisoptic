package app.irisoptic.uimobile.library

import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.uimobile.iptv.ChannelLogoMark
import app.irisoptic.uimobile.navigation.MobileRoute
import coil.compose.AsyncImage
import java.util.Locale

internal fun LazyListScope.libraryLiveSection(
    items: List<LibraryLiveFollowItem>,
    query: String,
    pageMargin: Dp,
    onQueryChange: (String) -> Unit,
    onOpenRoom: (MobileRoute.Room) -> Unit,
    onUnfollow: (LibraryLiveFollowItem) -> Unit,
    onSwitchLive: () -> Unit,
    columns: Int,
    tags: LibraryTags,
) {
    if (items.isEmpty()) {
        item(key = "section-live-empty", contentType = "section-live-empty") {
            LiquidEmptyState(
                title = "暂无关注主播",
                description = "在直播间关注主播，之后可从这里回到原房间。",
                icon = LiquidIcons.Live,
                actionLabel = "发现直播",
                onAction = onSwitchLive,
            )
        }
        return
    }
    if (shouldShowLibraryInlineSearch(items.size)) {
        item(key = "section-live-search", contentType = "section-live-search") {
            LibraryInlineSearchField(
                query = query,
                placeholder = "筛选关注主播…",
                onQueryChange = onQueryChange,
            )
        }
    }
    item("live-filters") { LibraryTagBar(tags, items) }
    val visible = filterLiveFollows(items.filter(tags::matches), query, tags::tagsFor)
    if (visible.isEmpty()) item("live-no-match") {
        LiquidEmptyState(
            title = "暂无符合条件的记录",
            description = "换个筛选条件，或查看全部记录。",
            icon = LiquidIcons.Live,
            actionLabel = "显示全部",
            onAction = {
                tags.activeFilter = ""
                onQueryChange("")
            },
        )
    }
    libraryRows(visible, columns, pageMargin, "live", { it.id }) { follow ->
        LibraryLiveFollowRow(
            item = follow,
            onClick = { onOpenRoom(follow.toRoomRoute()) },
            onUnfollow = { onUnfollow(follow) },
            rowTags = tags.tagsFor(follow.id),
            selectedTag = tags.selectedTag,
            onToggleTag = tags::toggleTagFilter,
            onEdit = { tags.editing = follow },
        )
    }
}

internal fun LazyListScope.libraryIptvSection(
    items: List<LibraryIptvFavoriteItem>,
    query: String,
    pageMargin: Dp,
    onQueryChange: (String) -> Unit,
    onOpenChannel: (MobileRoute.Channel) -> Unit,
    onUnfavorite: (LibraryIptvFavoriteItem) -> Unit,
    onSwitchIptv: () -> Unit,
    columns: Int,
) {
    if (items.isEmpty()) {
        item(key = "section-iptv-empty", contentType = "section-iptv-empty") {
            LiquidEmptyState(
                title = "暂无收藏频道",
                description = "在电视分区收藏频道，之后可从这里直接打开。",
                icon = LiquidIcons.Iptv,
                actionLabel = "浏览电视频道",
                onAction = onSwitchIptv,
            )
        }
        return
    }
    if (shouldShowLibraryInlineSearch(items.size)) {
        item(key = "section-iptv-search", contentType = "section-iptv-search") {
            LibraryInlineSearchField(
                query = query,
                placeholder = "筛选收藏频道…",
                onQueryChange = onQueryChange,
            )
        }
    }
    val visible = filterIptvFavorites(items, query)
    if (visible.isEmpty()) {
        item("iptv-no-match") {
            LiquidEmptyState(
                title = "未找到匹配的频道",
                description = "换个筛选词，或查看全部频道。",
                icon = LiquidIcons.Iptv,
                actionLabel = "显示全部",
                onAction = { onQueryChange("") },
            )
        }
        return
    }
    libraryRows(visible, columns, pageMargin, "iptv", { it.id }) { channel ->
        LibraryIptvFavoriteRow(
            item = channel,
            onClick = { onOpenChannel(channel.toChannelRoute()) },
            onUnfavorite = { onUnfavorite(channel) },
        )
    }
}

@Composable
internal fun LibraryLiveFollowRow(
    item: LibraryLiveFollowItem,
    onClick: () -> Unit,
    onUnfollow: () -> Unit,
    rowTags: List<String>,
    selectedTag: String?,
    onToggleTag: (String) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val badge = platformBadge(item.platform)
    val rowShape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(colors.grouped, rowShape)
            .border(1.dp, colors.hairline, rowShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            AnchorAvatar(url = item.coverUrl, name = item.anchorName)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.anchorName,
                        color = colors.fg,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    PlatformBadgePill(label = badge.first, tint = badge.second)
                }
                val status = when (item.live) {
                    true -> "直播中"
                    false -> "未开播"
                    null -> ""
                }
                val subtitle = listOf(status, item.roomTitle, item.categoryName)
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                    .ifBlank { "房间号 ${item.roomId}" }
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(LiquidIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(16.dp))
            RemoveCollectionButton(
                contentDescription = "取消关注 ${item.anchorName}",
                onClick = onUnfollow,
            )
        }
        LiveFollowTagBar(rowTags, selectedTag, onToggleTag, onEdit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveFollowTagBar(
    rowTags: List<String>,
    selectedTag: String?,
    onToggleTag: (String) -> Unit,
    onEdit: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        rowTags.forEach { tag ->
            val selected = selectedTag == tag
            Text(
                text = tag,
                color = if (selected) colors.accent else colors.fg,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) colors.accentSoft else colors.ctrlBg, CircleShape)
                    .border(
                        1.dp,
                        if (selected) colors.accent.copy(alpha = 0.35f) else colors.ctrlBorder,
                        CircleShape,
                    )
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = { onToggleTag(tag) })
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Text(
            text = "编辑标签",
            color = colors.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.ctrlBg, CircleShape)
                .border(1.dp, colors.ctrlBorder, CircleShape)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onEdit)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun LibraryIptvFavoriteRow(
    item: LibraryIptvFavoriteItem,
    onClick: () -> Unit,
    onUnfavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val rowShape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(colors.grouped, rowShape)
            .border(1.dp, colors.hairline, rowShape)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        ChannelLogoMark(
            name = item.channelName,
            groupName = item.groupName,
            logoUrl = item.logoUrl,
            size = 48.dp,
            cornerRadius = 11.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = item.channelName,
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = item.programme ?: item.groupName
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = colors.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            item.progress?.let {
                LiquidProgressBar(
                    progress = it.coerceIn(0f, 1f),
                    modifier = Modifier.widthIn(max = 176.dp).fillMaxWidth(),
                )
            }
        }
        Icon(LiquidIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(16.dp))
        RemoveCollectionButton(
            contentDescription = "取消收藏 ${item.channelName}",
            onClick = onUnfavorite,
        )
    }
}

@Composable
private fun rememberLibraryBadgeRequest(url: String): coil.request.ImageRequest {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { 44.dp.roundToPx() }
    return remember(context, url, sizePx) {
        buildIrisImageRequest(context, url, IrisImageUsage.SmallThumb, sizePx, targetHeightPx = sizePx)
    }
}

@Composable
private fun AnchorAvatar(url: String?, name: String) {
    val colors = IrisLiquidTheme.colors
    var failed by remember(url) { mutableStateOf(false) }
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(listOf(colors.accent.copy(alpha = 0.32f), colors.accentSoft)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank() && !failed) {
            AsyncImage(
                model = rememberLibraryBadgeRequest(url),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (initial.isNotEmpty()) {
            Text(text = initial, color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        } else {
            Icon(LiquidIcons.Live, null, tint = colors.accent, modifier = Modifier.size(18.dp))
        }
    }
}

private fun platformBadge(platform: String): Pair<String, Color> = when (platform.lowercase(Locale.US)) {
    "bilibili" -> "B站" to Color(0xFFFB7299)
    "huya" -> "虎牙" to Color(0xFFFF9F0A)
    "douyu" -> "斗鱼" to Color(0xFFFF6B35)
    else -> platform.ifBlank { "直播" } to Color(0xFF64D2FF)
}

@Composable
private fun PlatformBadgePill(label: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f), CircleShape)
            .border(1.dp, tint.copy(alpha = 0.30f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text = label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
