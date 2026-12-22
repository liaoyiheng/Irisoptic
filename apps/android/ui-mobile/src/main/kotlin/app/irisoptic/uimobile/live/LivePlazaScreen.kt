package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidHeroSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.StatusView
import app.irisoptic.designsystem.liquid.components.media.HeroCarousel
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.resolveTopBarScrolled
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LivePresenter
import app.irisoptic.featurestate.LiveState
import app.irisoptic.uimobile.navigation.MobileRoute

private val LivePlazaModes = listOf("推荐", "分类", "关注", "搜索")

/**
 * Live Plaza root screen (`live.mjs` 1:1 implementation).
 * Public entry signature matches shell integration contract.
 */
@Composable
fun LivePlazaScreen(
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onOpenRoom: (MobileRoute.Room) -> Unit,
    modifier: Modifier = Modifier,
    onHasHeroHeaderChanged: (Boolean) -> Unit = {},
) {
    val liveState by model.live.state.collectAsStateWithLifecycle()

    val filters = rememberSaveable(saver = LivePlazaFilters.Saver) {
        LivePlazaFilters(platformId = liveState.platform ?: LivePlatforms.All.id)
    }
    LaunchedEffect(model.live) {
        val current = model.live.state.value
        if (current.loadingRooms || current.loadingMore) return@LaunchedEffect
        if (current.rooms.isEmpty() && current.categories.isEmpty()) {
            filters.reload(model.live)
        } else if (current.platforms.isEmpty()) {
            model.live.loadPlatforms()
        }
    }

    val listState = rememberLazyListState()
    val feed = rememberLivePlazaFeed(liveState, filters.platformId)
    val status = resolveLivePlazaStatus(liveState.loadingRooms, feed.allRoomsEmpty, liveState.error != null, filters.mode)
    val hasHeroHeader = status == StatusKind.Content && filters.mode == MODE_RECOMMENDED && feed.rooms.isNotEmpty()
    val hasFullBleedHero = hasHeroHeader &&
        !usesCompactLiveHero(IrisLiquidTheme.metrics.viewportWidthDp, IrisLiquidTheme.metrics.viewportHeightDp)
    LaunchedEffect(hasFullBleedHero) { onHasHeroHeaderChanged(hasFullBleedHero) }

    LivePlazaStatus(
        status = status,
        error = liveState.error?.message,
        onReload = { filters.reload(model.live) },
        modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg),
    ) {
        LivePlazaFeedBody(
            presenter = model.live,
            listState = listState,
            filters = filters,
            feed = feed,
            startingQr = liveState.startingQr,
            loadingRooms = liveState.loadingRooms,
            loadingMore = liveState.loadingMore,
            scrollState = scrollState,
            onTopBarScrolledChanged = onTopBarScrolledChanged,
            onModeSelect = { filters.selectMode(it, listState, model.live) },
            onPlatformSelect = { filters.selectPlatform(it.id, listState, model.live, liveState.platform) },
            onCategorySelect = { filters.selectCategory(it, listState, model.live) },
            onOpenRoom = { onOpenRoom(it.toRoute()) },
            onOpenFollowed = { onOpenRoom(it.toRoute()) },
        )
    }

    liveState.qr?.let { qr -> LiveBiliQrLoginSheet(qr = qr, presenter = model.live) }
}

@Composable
private fun LivePlazaStatus(
    status: StatusKind,
    error: String?,
    onReload: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val statusModifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
    StatusView(
        kind = status,
        modifier = modifier,
        loadingContent = { ProvideLiquidSkeletonPhase { LivePlazaLoadingSkeleton() } },
        emptyContent = {
            LiquidEmptyState(
                title = "暂无在线直播间",
                description = "刷新重试以获取最新热门直播列表。",
                icon = LiquidIcons.Live,
                actionLabel = "重新加载",
                onAction = onReload,
                modifier = statusModifier,
            )
        },
        errorContent = {
            LiquidErrorState(
                title = "直播列表加载失败",
                description = error ?: "请检查网络连接后重试。",
                retryLabel = "重试",
                onRetry = onReload,
                modifier = statusModifier,
            )
        },
        content = content,
    )
}

private data class LivePlazaFeed(
    val allRoomsEmpty: Boolean,
    val rooms: List<LiveRoomUi>,
    val categories: List<LiveCategoryUi>,
    val accounts: List<LiveAccountUi>,
    val followedAnchors: List<FollowedAnchorUi>,
    val followedKeys: Set<String>,
)

@Composable
private fun rememberLivePlazaFeed(state: LiveState, platformId: String): LivePlazaFeed {
    val rooms = remember(state.rooms) { LiveModelMapper.parseRooms(state.rooms) }
    val categories = remember(state.categories) { LiveModelMapper.parseCategories(state.categories) }
    val accounts = remember(state.accounts) { LiveModelMapper.parseAccounts(state.accounts) }
    val followed = remember(state.followedAnchors, rooms) {
        val byKey = rooms.associateBy { it.key }
        LiveModelMapper.parseFollowedAnchors(state.followedAnchors).map { it.copy(room = byKey[it.key] ?: it.room) }
    }
    val followedKeys = remember(followed) { followed.mapTo(HashSet()) { it.key } }
    val visibleRooms = remember(rooms, platformId) {
        if (platformId == LivePlatforms.All.id) rooms else rooms.filter { it.platform == platformId }
    }
    val visibleAnchors = remember(followed, platformId) {
        if (platformId == LivePlatforms.All.id) followed else followed.filter { it.platform == platformId }
    }
    return remember(visibleRooms, categories, accounts, visibleAnchors, followedKeys) {
        LivePlazaFeed(visibleRooms.isEmpty(), visibleRooms, categories, accounts, visibleAnchors, followedKeys)
    }
}

@Composable
private fun LivePlazaFeedBody(
    presenter: LivePresenter,
    listState: LazyListState,
    filters: LivePlazaFilters,
    feed: LivePlazaFeed,
    startingQr: Boolean,
    loadingRooms: Boolean,
    loadingMore: Boolean,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onModeSelect: (Int) -> Unit,
    onPlatformSelect: (LivePlatformSpec) -> Unit,
    onCategorySelect: (String) -> Unit,
    onOpenRoom: (LiveRoomUi) -> Unit,
    onOpenFollowed: (FollowedAnchorUi) -> Unit,
) {
    val sizeClass = IrisLiquidTheme.windowSizeClass
    var heroHeightDp by remember { mutableStateOf(460.dp) }
    val hasHero = filters.mode == MODE_RECOMMENDED && feed.rooms.isNotEmpty()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    SyncLiveScrollChrome(
        listState = listState,
        heroHeightDp = if (hasHero) heroHeightDp else 0.dp,
        isWideScreen = sizeClass != LiquidWindowSizeClass.Compact,
        tabScrollState = scrollState,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
    )

    val columns = liveGridColumns(sizeClass)
    LivePlazaPagingEffects(listState, filters, feed.rooms, columns, presenter, loadingRooms, loadingMore)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = if (hasHero) 0.dp else statusBarTop + 56.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (hasHero) {
            item(key = "live-hero", contentType = "live_hero") {
                LivePlazaHero(feed, presenter, onOpenRoom, onHeightMeasured = { heroHeightDp = it })
            }
        } else {
            item(key = "live-root-header", contentType = "live_root_header") {
                val colors = IrisLiquidTheme.colors
                val metrics = IrisLiquidTheme.metrics
                val sidebarInset = LocalSidebarContentInsetDp.current
                Text(
                    text = "直播",
                    color = colors.fg,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin, top = 4.dp),
                )
            }
        }
        item(key = "live-toolbar", contentType = "live_toolbar") {
            LivePlazaToolbar(filters, feed.accounts, startingQr, presenter, onModeSelect, onPlatformSelect)
        }
        livePlazaModeItems(
            filters, feed, columns, presenter, loadingRooms, onModeSelect, onCategorySelect, onOpenRoom, onOpenFollowed,
        )
    }
}

@Composable
private fun LivePlazaHero(
    feed: LivePlazaFeed,
    presenter: LivePresenter,
    onOpenRoom: (LiveRoomUi) -> Unit,
    onHeightMeasured: (Dp) -> Unit,
) {
    val rooms = remember(feed.rooms) { feed.rooms.take(5) }
    if (usesCompactLiveHero(IrisLiquidTheme.metrics.viewportWidthDp, IrisLiquidTheme.metrics.viewportHeightDp)) {
        LiveCompactHeroBanner(rooms, feed.followedKeys, onOpenRoom, onHeightMeasured) {
            toggleLiveFollow(it, feed.followedKeys, presenter)
        }
        return
    }
    val slides = remember(rooms, feed.followedKeys) { rooms.map { it.toHeroSlideModel(it.key in feed.followedKeys) } }
    val roomById = remember(rooms) { rooms.associateBy { it.key } }
    val metrics = IrisLiquidTheme.metrics
    HeroCarousel(
        slides = slides,
        imageUsage = IrisImageUsage.LiveCover,
        primaryActionLabel = "进入直播间",
        primaryActionIcon = LiquidIcons.Play,
        onPrimaryAction = { slide -> roomById[slide.id]?.let(onOpenRoom) },
        onToggleFavorite = { slide -> roomById[slide.id]?.let { toggleLiveFollow(it, feed.followedKeys, presenter) } },
        onSlideClick = { slide -> roomById[slide.id]?.let(onOpenRoom) },
        onHeightMeasured = onHeightMeasured,
        modifier = Modifier
            .height(liveHeroHeight(metrics.viewportWidthDp, metrics.viewportHeightDp))
            .clipToBounds(),
    )
}

private fun toggleLiveFollow(room: LiveRoomUi, followedKeys: Set<String>, presenter: LivePresenter) {
    if (room.key in followedKeys) {
        presenter.unfollowAnchor(room.platform, room.roomId)
    } else {
        presenter.followAnchor(room.platform, room.roomId, room.anchorName.ifBlank { room.title }, room.avatarUrl, room.title)
    }
}

@Composable
private fun LivePlazaToolbar(
    filters: LivePlazaFilters,
    accounts: List<LiveAccountUi>,
    startingQr: Boolean,
    presenter: LivePresenter,
    onModeSelect: (Int) -> Unit,
    onPlatformSelect: (LivePlatformSpec) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val isWideToolbar = IrisLiquidTheme.windowSizeClass != LiquidWindowSizeClass.Compact
    val refreshIcon: @Composable () -> Unit = {
        Icon(
            imageVector = LiquidIcons.Refresh,
            contentDescription = "刷新直播列表",
            tint = IrisLiquidTheme.colors.fg,
            modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                filters.reload(presenter)
                presenter.refreshFollowedAnchors()
                presenter.loadAccounts()
            }.padding(10.dp),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isWideToolbar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LiquidSegmentedControl(
                    items = LivePlazaModes,
                    selectedIndex = filters.mode,
                    onSelect = onModeSelect,
                    modifier = Modifier.widthIn(min = 240.dp, max = 280.dp),
                )
                LivePlatformFilterBar(
                    selectedPlatformId = filters.platformId,
                    onSelectPlatform = onPlatformSelect,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.weight(1f),
                )
                refreshIcon()
            }
        } else {
            LiquidSegmentedControl(
                items = LivePlazaModes,
                selectedIndex = filters.mode,
                onSelect = onModeSelect,
                modifier = Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = metrics.pageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LivePlatformFilterBar(filters.platformId, onPlatformSelect, Modifier.weight(1f))
                refreshIcon()
            }
        }
        if (filters.platformId == LivePlatforms.Bilibili.id) {
            LiveAccountQuickBar(
                accounts = accounts,
                startingQr = startingQr,
                onStartBiliLogin = presenter::startQrLogin,
                onClearAccount = presenter::clearAccount,
                modifier = Modifier.padding(start = sidebarInset),
            )
        }
    }
}

private fun LazyListScope.livePlazaModeItems(
    filters: LivePlazaFilters,
    feed: LivePlazaFeed,
    gridColumns: Int,
    presenter: LivePresenter,
    loadingRooms: Boolean,
    onModeSelect: (Int) -> Unit,
    onCategorySelect: (String) -> Unit,
    onOpenRoom: (LiveRoomUi) -> Unit,
    onOpenFollowed: (FollowedAnchorUi) -> Unit,
) {
    val unfollow: (FollowedAnchorUi) -> Unit = { presenter.unfollowAnchor(it.platform, it.roomId) }
    when (filters.mode) {
        MODE_RECOMMENDED -> recommendedModeItems(feed.rooms, feed.followedAnchors, gridColumns, onOpenRoom, onOpenFollowed, unfollow)
        MODE_CATEGORIES -> categoryModeItems(
            filters.platformId, filters.categoryId, feed.categories, feed.rooms,
            loadingRooms, gridColumns, onCategorySelect, onOpenRoom,
        )
        MODE_FOLLOWING -> followingModeItems(feed.followedAnchors, onOpenFollowed, unfollow, gridColumns) { onModeSelect(MODE_RECOMMENDED) }
        MODE_SEARCH -> searchModeItems(
            filters.query, filters.searchScope, feed.rooms, gridColumns,
            { filters.query = it }, { filters.searchScope = it }, onOpenRoom,
        )
    }
}

@Composable
private fun LivePlazaLoadingSkeleton() {
    Column(modifier = Modifier.fillMaxSize()) {
        LiquidHeroSkeleton()
        Spacer(modifier = Modifier.height(20.dp))
        LiquidShelfSkeleton(aspect = PosterAspect.LiveLandscape, itemCount = 3)
        Spacer(modifier = Modifier.height(24.dp))
        LiquidShelfSkeleton(aspect = PosterAspect.LiveLandscape, itemCount = 3)
    }
}

@Composable
private fun SyncLiveScrollChrome(
    listState: LazyListState,
    heroHeightDp: Dp,
    isWideScreen: Boolean,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    LaunchedEffect(listState, heroHeightDp, isWideScreen, tabScrollState) {
        var lastOffsetPx = 0f
        val itemEstimatePx = with(density) { heroHeightDp.toPx() }
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            if (index == 0) offset.toFloat() else itemEstimatePx + (index - 1) * 300f + offset
        }.collect { currentPx ->
            val deltaPx = currentPx - lastOffsetPx
            lastOffsetPx = currentPx
            val offsetDp = currentPx / density.density
            val deltaDp = deltaPx / density.density
            tabScrollState.onScroll(scrollOffsetDp = offsetDp, deltaYDp = deltaDp)
            onTopBarScrolledChanged(
                resolveTopBarScrolled(offsetDp, heroHeightDp.value, isWideScreen),
            )
        }
    }
}

private fun resolveLivePlazaStatus(
    loading: Boolean,
    roomsEmpty: Boolean,
    hasError: Boolean,
    modeIndex: Int,
): StatusKind = when {
    modeIndex == MODE_FOLLOWING -> StatusKind.Content
    loading && roomsEmpty -> StatusKind.Loading
    roomsEmpty && hasError -> StatusKind.Error
    roomsEmpty && modeIndex == MODE_RECOMMENDED -> StatusKind.Empty
    else -> StatusKind.Content
}

private fun liveGridColumns(sizeClass: LiquidWindowSizeClass) = when (sizeClass) {
    LiquidWindowSizeClass.Compact -> 2
    LiquidWindowSizeClass.Medium -> 3
    LiquidWindowSizeClass.Expanded -> 4
}
