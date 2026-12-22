package app.irisoptic.uimobile.live


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.MediaShelf
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val LiveSearchScopes = listOf("搜房间", "搜主播")

internal fun LazyListScope.recommendedModeItems(
    rooms: List<LiveRoomUi>,
    followedAnchors: List<FollowedAnchorUi>,
    gridColumns: Int,
    onOpenRoom: (LiveRoomUi) -> Unit,
    onOpenFollowed: (FollowedAnchorUi) -> Unit,
    onUnfollowAnchor: (FollowedAnchorUi) -> Unit,
) {
    if (followedAnchors.isNotEmpty()) {
        item(key = "live-shelf-followed", contentType = "live_shelf_followed") {
            FollowedShelf(followedAnchors, onOpenFollowed, onUnfollowAnchor)
        }
    }

    if (rooms.isEmpty()) {
        item(key = "live-rec-empty", contentType = "live_rec_empty") {
            LiquidEmptyState(
                title = "当前平台暂无在播房间",
                description = "切换其他平台或稍后刷新试试。",
                icon = LiquidIcons.Live,
            )
        }
        return
    }

    val hotRooms = rooms.take(12)
    item(key = "live-shelf-hot", contentType = "live_shelf_hot") {
        MediaShelf(title = "正在热播", subtitle = "精选热门直播间") {
            items(items = hotRooms, key = { "hot-${it.key}" }, contentType = { "live_room_card" }) { room ->
                LiveRoomCard(
                    room = room,
                    onClick = { onOpenRoom(room) },
                    sharedKeyPrefix = "hot-room",
                )
            }
        }
    }

    val categoryShelves = rooms
        .filter { it.categoryName.isNotBlank() }
        .groupBy { it.categoryName }
        .entries
        .filter { it.value.size >= 2 }
        .take(6)

    categoryShelves.forEach { (categoryName, catRooms) ->
        item(key = "live-shelf-cat-$categoryName", contentType = "live_shelf_cat") {
            CategoryShelf(categoryName, catRooms, onOpenRoom)
        }
    }

    item(key = "live-all-heading", contentType = "live_all_heading") { LiveSectionTitle(title = "全部直播", count = rooms.size) }
    val gridRows = rooms.chunked(gridColumns)
    items(items = gridRows, key = { row -> "live-grid-${row.first().key}" }, contentType = { "live_room_row" }) { row ->
        LiveRoomGridRow(
            rooms = row,
            columns = gridColumns,
            onOpenRoom = onOpenRoom,
            sharedKeyPrefix = "grid-room",
        )
    }
}

internal fun LazyListScope.categoryModeItems(
    selectedPlatformId: String,
    selectedCategoryId: String,
    categories: List<LiveCategoryUi>,
    rooms: List<LiveRoomUi>,
    loadingRooms: Boolean,
    gridColumns: Int,
    onCategorySelect: (String) -> Unit,
    onOpenRoom: (LiveRoomUi) -> Unit,
) {
    val platformSpec = LivePlatforms.byId(selectedPlatformId)
    val catCols = gridColumns

    if (selectedCategoryId.isNotBlank()) {
        categorySelectedItems(selectedCategoryId, categories, rooms, loadingRooms, gridColumns, onCategorySelect, onOpenRoom)
        return
    }

    if (categories.isEmpty()) {
        item(key = "live-cat-empty", contentType = "live_cat_empty") {
            if (loadingRooms) {
                ProvideLiquidSkeletonPhase { LiquidShelfSkeleton(aspect = PosterAspect.LiveLandscape, itemCount = 3) }
            } else {
                LiquidEmptyState(
                    title = "暂无${platformSpec.label}分区目录",
                    description = "切换其他平台或稍后重试。",
                    icon = LiquidIcons.Live,
                )
            }
        }
        return
    }

    item(key = "live-cat-heading", contentType = "live_cat_heading") {
        LiveSectionTitle(title = "${platformSpec.label} · 直播分区", count = categories.size)
    }
    val catRows = categories.chunked(catCols)
    items(items = catRows, key = { row -> "cat-row-${row.first().id}" }, contentType = { "live_category_row" }) { row ->
        val metrics = IrisLiquidTheme.metrics
        val sidebarInset = LocalSidebarContentInsetDp.current
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            row.forEach { cat ->
                val count = rooms.count { it.categoryId == cat.id || it.categoryName == cat.name }
                LiveCategoryTile(
                    category = cat,
                    platformColor = platformSpec.brandColor,
                    selected = cat.id == selectedCategoryId,
                    onClick = { onCategorySelect(cat.id) },
                    modifier = Modifier.weight(1f),
                    roomCount = count,
                )
            }
            repeat(catCols - row.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}

internal fun LazyListScope.followingModeItems(
    followedAnchors: List<FollowedAnchorUi>,
    onOpenFollowed: (FollowedAnchorUi) -> Unit,
    onUnfollowAnchor: (FollowedAnchorUi) -> Unit,
    gridColumns: Int,
    onBackToRecommended: () -> Unit,
) {
    if (followedAnchors.isEmpty()) {
        item(key = "live-following-empty", contentType = "live_following_empty") {
            LiquidEmptyState(
                title = "还没有关注的主播",
                description = "在直播间关注主播后，开播动态与快速回房将展示在这里。",
                icon = LiquidIcons.Heart,
                actionLabel = "去推荐逛逛",
                onAction = onBackToRecommended,
                modifier = Modifier.padding(top = 24.dp),
            )
        }
        return
    }
    item(key = "live-following-heading", contentType = "live_following_heading") {
        LiveSectionTitle(title = "已关注主播", count = followedAnchors.size, unit = "位")
    }
    items(followedAnchors.chunked(gridColumns), key = { "follow-row-" + it.first().key }) { anchors ->
        val margin = IrisLiquidTheme.metrics.pageMargin
        val sidebarInset = LocalSidebarContentInsetDp.current
        Row(
            Modifier.fillMaxWidth().padding(start = margin + sidebarInset, end = margin),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            anchors.forEach { anchor ->
                FollowedAnchorCard(anchor, { onOpenFollowed(anchor) }, { onUnfollowAnchor(anchor) }, Modifier.weight(1f))
            }
            repeat(gridColumns - anchors.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun FollowedAnchorCard(
    anchor: FollowedAnchorUi,
    onOpen: () -> Unit,
    onUnfollow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val room = anchor.room ?: return
    LiveRoomCard(room, onOpen, modifier = modifier, sharedKeyPrefix = "followed")
}

internal fun LazyListScope.searchModeItems(
    query: String,
    scopeIndex: Int,
    rooms: List<LiveRoomUi>,
    gridColumns: Int,
    onQueryChange: (String) -> Unit,
    onScopeSelect: (Int) -> Unit,
    onOpenRoom: (LiveRoomUi) -> Unit,
) {
    item(key = "live-search-controls", contentType = "live_search_controls") {
        LiveSearchControls(query, scopeIndex, onQueryChange, onScopeSelect)
    }

    val trimmed = query.trim()
    val matched = if (trimmed.isEmpty()) {
        rooms
    } else {
        rooms.filter { room ->
            if (scopeIndex == 0) {
                room.title.contains(trimmed, ignoreCase = true) ||
                    room.roomId.contains(trimmed, ignoreCase = true) ||
                    room.categoryName.contains(trimmed, ignoreCase = true)
            } else {
                room.anchorName.contains(trimmed, ignoreCase = true)
            }
        }
    }

    if (matched.isEmpty()) {
        item(key = "live-search-empty", contentType = "live_search_empty") {
            LiquidEmptyState(
                title = "未找到匹配的直播间",
                description = "尝试更换关键词，或切换“搜房间 / 搜主播”与平台筛选。",
                icon = LiquidIcons.Search,
            )
        }
    } else {
        item(key = "live-search-heading", contentType = "live_search_heading") {
            LiveSectionTitle(title = if (trimmed.isEmpty()) "已载入直播间" else "搜索结果", count = matched.size)
        }
        val rows = matched.chunked(gridColumns)
        items(items = rows, key = { row -> "search-grid-${row.first().key}" }, contentType = { "live_room_row" }) { row ->
            LiveRoomGridRow(
                rooms = row,
                columns = gridColumns,
                onOpenRoom = onOpenRoom,
                sharedKeyPrefix = "search-grid-room",
            )
        }
    }
}

@Composable
internal fun LiveSectionTitle(title: String, count: Int, unit: String = "间") {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = title, color = colors.fg, fontSize = metrics.sectionTitleSize, fontWeight = FontWeight.Bold)
        Text(text = "$count $unit", color = colors.muted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CategoryBackChip(selectedCategoryId: String, selectedName: String, onCategorySelect: (String) -> Unit) {
    FilterChipBar(
        items = listOf(
            FilterChipItem(id = "all-cat", label = "全部分区", icon = LiquidIcons.Back, selected = false),
            FilterChipItem(id = selectedCategoryId, label = selectedName, selected = true),
        ),
        onSelect = { chip -> if (chip.id == "all-cat") onCategorySelect("") },
        modifier = Modifier.padding(start = LocalSidebarContentInsetDp.current),
    )
}

@Composable
private fun CategoryShelf(categoryName: String, catRooms: List<LiveRoomUi>, onOpenRoom: (LiveRoomUi) -> Unit) {
    MediaShelf(title = categoryName, subtitle = "${catRooms.size} 间在播") {
        items(items = catRooms.take(12), key = { "cat-$categoryName-${it.key}" }, contentType = { "live_room_card" }) { room ->
            LiveRoomCard(
                room = room,
                onClick = { onOpenRoom(room) },
                sharedKeyPrefix = "cat-$categoryName-room",
            )
        }
    }
}

@Composable
private fun FollowedShelf(followedAnchors: List<FollowedAnchorUi>, onOpenFollowed: (FollowedAnchorUi) -> Unit, onUnfollowAnchor: (FollowedAnchorUi) -> Unit) {
    MediaShelf(title = "我的关注", subtitle = "${followedAnchors.size} 位主播") {
        items(items = followedAnchors, key = { "rec-follow-${it.key}" }, contentType = { "live_anchor_card" }) { anchor ->
            FollowedAnchorCard(
                anchor = anchor,
                onOpen = { onOpenFollowed(anchor) },
                onUnfollow = { onUnfollowAnchor(anchor) },
            )
        }
    }
}

private fun LazyListScope.categorySelectedItems(
    selectedCategoryId: String,
    categories: List<LiveCategoryUi>,
    rooms: List<LiveRoomUi>,
    loadingRooms: Boolean,
    gridColumns: Int,
    onCategorySelect: (String) -> Unit,
    onOpenRoom: (LiveRoomUi) -> Unit,
) {
    val selectedName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "当前分区"
    item(key = "live-cat-back-chip", contentType = "live_cat_back_chip") {
        CategoryBackChip(selectedCategoryId, selectedName, onCategorySelect)
    }
    if (rooms.isEmpty() && !loadingRooms) {
        item(key = "live-cat-rooms-empty", contentType = "live_cat_rooms_empty") {
            LiquidEmptyState(
                title = "该分区暂无在线房间",
                description = "试试返回全部分区浏览其他内容。",
                icon = LiquidIcons.Live,
                actionLabel = "全部分区",
                onAction = { onCategorySelect("") },
            )
        }
        return
    }
    val rows = rooms.chunked(gridColumns)
    items(items = rows, key = { row -> "cat-room-${row.first().key}" }, contentType = { "live_room_row" }) { row ->
        LiveRoomGridRow(rooms = row, columns = gridColumns, onOpenRoom = onOpenRoom, sharedKeyPrefix = "cat-grid-room")
    }
}

@Composable
private fun LiveSearchControls(
    query: String,
    scopeIndex: Int,
    onQueryChange: (String) -> Unit,
    onScopeSelect: (Int) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val controlMod = Modifier
        .fillMaxWidth()
        .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
    if (metrics.viewportWidthDp >= 620.dp) {
        Row(
            modifier = controlMod,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiveSearchField(query = query, onQueryChange = onQueryChange, modifier = Modifier.weight(1f))
            LiquidSegmentedControl(
                items = LiveSearchScopes,
                selectedIndex = scopeIndex,
                onSelect = onScopeSelect,
                modifier = Modifier.width(164.dp),
            )
        }
    } else {
        Column(modifier = controlMod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveSearchField(query = query, onQueryChange = onQueryChange)
            LiquidSegmentedControl(
                items = LiveSearchScopes,
                selectedIndex = scopeIndex,
                onSelect = onScopeSelect,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
