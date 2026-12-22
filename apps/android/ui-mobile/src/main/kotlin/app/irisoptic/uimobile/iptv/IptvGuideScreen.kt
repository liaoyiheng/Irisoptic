package app.irisoptic.uimobile.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.StatusView
import app.irisoptic.designsystem.liquid.components.media.MediaShelf
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay

private const val CHANNEL_PAGE_SIZE = 48
private const val EPG_TICK_MS = 30_000L

@Composable
fun IptvGuideScreen(
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onOpenChannel: (MobileRoute.Channel) -> Unit,
    onOpenSettings: (String?) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
) {
    val state by model.iptv.state.collectAsStateWithLifecycle()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var hasAttemptedInitialLoad by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedGroup by rememberSaveable(state.sourceId) { mutableStateOf("") }
    var visibleCount by rememberSaveable(state.sourceId, selectedGroup, searchQuery) {
        mutableIntStateOf(CHANNEL_PAGE_SIZE)
    }

    LaunchedEffect(Unit) {
        if (shouldTriggerInitialIptvLoad(hasAttemptedInitialLoad, state.sources.isEmpty(), state.loading)) {
            hasAttemptedInitialLoad = true
            model.iptv.load(restore = true, forceRefresh = false)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(EPG_TICK_MS)
            nowMs = System.currentTimeMillis()
        }
    }

    val snapshot = rememberGuideSnapshot(state, nowMs)
    val favoriteChannels = remember(state.favoriteChannels) { mapIptvFavoriteChannels(state.favoriteChannels) }
    val activeRefreshing = state.loading || (snapshot.activeSourceId != null && snapshot.activeSourceId in state.refreshing)
    val activeError = snapshot.activeSourceId?.let { state.refreshErrors[it] } ?: state.refreshError
    val statusKind = resolveGuideStatus(
        hasSources = snapshot.sources.isNotEmpty() || favoriteChannels.isNotEmpty(),
        hasChannels = snapshot.allChannels.isNotEmpty() || favoriteChannels.isNotEmpty(),
        loading = activeRefreshing,
        hasError = activeError != null,
    )
    val onRefresh = { refreshIptvGuide(model, state, snapshot.activeSourceId) }

    IptvGuideStatusShell(
        statusKind = statusKind,
        hasSources = snapshot.sources.isNotEmpty(),
        errorMessage = activeError?.message,
        onRefresh = onRefresh,
        onOpenSettings = { onOpenSettings("iptv") },
        modifier = modifier,
    ) {
        IptvGuideContent(
            model = model,
            state = state,
            snapshot = snapshot,
            nowMs = nowMs,
            favoriteChannels = favoriteChannels,
            inlineErrorMessage = activeError?.message,
            searchQuery = searchQuery,
            selectedGroup = selectedGroup,
            visibleCount = visibleCount,
            contentPadding = contentPadding,
            scrollState = scrollState,
            onTopBarScrolledChanged = onTopBarScrolledChanged,
            onQueryChange = { searchQuery = it },
            onSelectGroup = { selectedGroup = it },
            onShowMore = { visibleCount += CHANNEL_PAGE_SIZE },
            onRefresh = onRefresh,
            onOpenSettings = { onOpenSettings("iptv") },
            onOpenChannel = onOpenChannel,
        )
    }
}

@Composable
private fun IptvGuideStatusShell(
    statusKind: StatusKind,
    hasSources: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    StatusView(
        kind = statusKind,
        modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg),
        loadingContent = { ProvideLiquidSkeletonPhase { IptvGuideLoadingSkeleton() } },
        emptyContent = {
            IptvGuideEmptyContent(
                hasSources = hasSources,
                onOpenSettings = onOpenSettings,
                onRefresh = onRefresh,
            )
        },
        errorContent = {
            LiquidErrorState(
                title = "电视源加载失败",
                description = errorMessage ?: "请检查订阅地址或网络连接后重试。",
                onRetry = onRefresh,
                modifier = Modifier.fillMaxSize().padding(start = LocalSidebarContentInsetDp.current, top = 72.dp),
            )
        },
        content = content,
    )
}

@Composable
private fun IptvGuideContent(
    model: IrisAppViewModel,
    state: IptvState,
    snapshot: IptvGuideSnapshotUi,
    nowMs: Long,
    favoriteChannels: List<IptvFavoriteChannelUi>,
    inlineErrorMessage: String?,
    searchQuery: String,
    selectedGroup: String,
    visibleCount: Int,
    contentPadding: PaddingValues,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectGroup: (String) -> Unit,
    onShowMore: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChannel: (MobileRoute.Channel) -> Unit,
) {
    val listState = rememberLazyListState()
    SyncGuideScroll(listState, scrollState, onTopBarScrolledChanged)

    var saved by rememberSaveable { mutableStateOf(false) }
    val favorites = saved || snapshot.sources.isEmpty()
    val directory = remember(snapshot, favoriteChannels, favorites) {
        if (favorites) snapshot.withFavoriteChannels(favoriteChannels) else snapshot
    }
    val view = rememberGuideDirectoryView(directory, favoriteChannels, searchQuery, selectedGroup, visibleCount)
    GuideLogoPrefetch(listState, view)
    LaunchedEffect(snapshot.activeSourceId, favorites, view.effectiveGroup, searchQuery) {
        listState.scrollToItem(0)
    }
    val pick: (IptvChannelUi) -> Unit = { ch ->
        model.iptv.selectChannel(ch.sourceId, ch.groupName, ch.channelId)
        onOpenChannel(MobileRoute.Channel(ch.channelId, ch.name, ch.sourceId.ifBlank { null }))
    }
    val open: (IptvChannelUi) -> Unit = { ch ->
        val fav = if (favorites) favoriteChannels.find { it.channelId == ch.channelId } else null
        if (fav == null) pick(ch) else openFavoriteChannel(fav, state, snapshot, model, pick, onOpenChannel)
    }
    val changeSource: (String?) -> Unit = { id ->
        saved = id == null
        onSelectGroup("")
        if (id != null) model.iptv.selectSource(id, forceRefresh = false)
    }
    val layoutDir = LocalLayoutDirection.current
    val pageMargin = IrisLiquidTheme.metrics.pageMargin
    val sidebarInset = LocalSidebarContentInsetDp.current

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 1260.dp).fillMaxWidth(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDir),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(layoutDir),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        guideBlock("guide-root-header") {
            IptvGuideRootHeader(nowMs = nowMs, pageMargin = pageMargin, sidebarInset = sidebarInset)
        }
        guideShelfItems(directory, inlineErrorMessage, searchQuery, pageMargin, sidebarInset, onRefresh, open)
        guideFilterControlItems(directory, searchQuery, view.groupChips, sidebarInset, onQueryChange, changeSource,
            onSelectGroup, favorites, onOpenSettings)
        guideChannelGroupItems(directory, view.filteredCount, view.shownCount, view.groupedShown,
            view.effectiveGroup, searchQuery, view.favoriteIds, pageMargin, sidebarInset, onQueryChange, onSelectGroup,
            { toggleChannelFavorite(model, it) }, open, onShowMore)
    }
}

@Composable
private fun IptvGuideRootHeader(nowMs: Long, pageMargin: Dp, sidebarInset: Dp) {
    val colors = IrisLiquidTheme.colors
    val clockLabel = remember(nowMs / EPG_TICK_MS) {
        java.text.SimpleDateFormat("M月d日 · HH:mm", java.util.Locale.CHINA).format(java.util.Date(nowMs))
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = pageMargin + sidebarInset, end = pageMargin),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = "电视指南", color = colors.fg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(text = "$clockLabel · 实时节目排期", color = colors.muted, fontSize = 13.sp)
    }
}

private data class GuideDirectoryViewState(
    val favoriteIds: Set<String>,
    val effectiveGroup: String,
    val filteredCount: Int,
    val shownCount: Int,
    val groupedShown: List<IptvGroupUi>,
    val groupChips: List<FilterChipItem>,
)

@Composable
private fun rememberGuideDirectoryView(
    snapshot: IptvGuideSnapshotUi,
    favoriteChannels: List<IptvFavoriteChannelUi>,
    searchQuery: String,
    selectedGroup: String,
    visibleCount: Int,
): GuideDirectoryViewState {
    val favoriteIds = remember(favoriteChannels) { favoriteChannels.mapTo(HashSet()) { it.channelId } }
    val effectiveGroup = selectedGroup.takeIf { name -> snapshot.groups.any { it.name == name } }.orEmpty()
    val filtered = remember(snapshot.allChannels, searchQuery, effectiveGroup) {
        filterIptvChannels(snapshot.allChannels, searchQuery, effectiveGroup.ifBlank { null })
    }
    val shownChannels = remember(filtered, visibleCount) { filtered.take(visibleCount) }
    val groupedShown = remember(shownChannels) {
        shownChannels.groupBy { it.groupName }.entries.map { (name, channels) -> IptvGroupUi(name, channels) }
    }
    val groupChips = remember(snapshot.groups, snapshot.totalChannelCount, effectiveGroup) {
        buildGuideGroupChips(snapshot, effectiveGroup)
    }
    return GuideDirectoryViewState(favoriteIds, effectiveGroup, filtered.size, shownChannels.size, groupedShown, groupChips)
}

private fun IptvGuideSnapshotUi.withFavoriteChannels(favorites: List<IptvFavoriteChannelUi>): IptvGuideSnapshotUi {
    val active = allChannels.associateBy { it.channelId }
    val channels = favorites.map { fav ->
        active[fav.channelId]?.takeIf { fav.sourceId == null || fav.sourceId == it.sourceId }
            ?: IptvChannelUi(
                sourceId = fav.sourceId.orEmpty(), groupName = fav.group ?: "收藏频道", channelId = fav.channelId,
                name = fav.name, rawName = fav.name, logoUrl = fav.logoUrl, number = null, qualityBadge = null,
                lineCount = 0, lines = emptyList(), currentProgramme = null, nextProgramme = null, progress = null,
            )
    }
    val groups = channels.groupBy { it.groupName }.map { (name, items) -> IptvGroupUi(name, items) }
    return copy(allChannels = channels, groups = groups, totalChannelCount = channels.size, featuredChannels = emptyList())
}

private fun LazyListScope.guideShelfItems(
    snapshot: IptvGuideSnapshotUi,
    inlineErrorMessage: String?,
    searchQuery: String,
    pageMargin: Dp,
    sidebarInset: Dp,
    onRefresh: () -> Unit,
    onOpenChannel: (IptvChannelUi) -> Unit,
) {
    if (!inlineErrorMessage.isNullOrBlank()) {
        guideBlock("guide-error-banner") {
            IptvInlineWarningBanner(
                message = "刷新失败 · $inlineErrorMessage",
                onRetry = onRefresh,
                modifier = Modifier.padding(start = pageMargin + sidebarInset, end = pageMargin),
            )
        }
    }
    if (snapshot.featuredChannels.isNotEmpty() && searchQuery.isBlank()) {
        guideBlock("guide-featured") {
            FeaturedShelf(snapshot, onOpenChannel)
        }
    }
}

private fun LazyListScope.guideFilterControlItems(
    snapshot: IptvGuideSnapshotUi,
    searchQuery: String,
    groupChips: List<FilterChipItem>,
    sidebarInset: Dp,
    onQueryChange: (String) -> Unit,
    onSelectSource: (String?) -> Unit,
    onSelectGroup: (String) -> Unit,
    favorites: Boolean,
    onOpenSettings: () -> Unit,
) {
    guideBlock("guide-browser-head") {
        Box(modifier = Modifier.padding(start = sidebarInset)) {
            IptvBrowserControls(
                snapshot = snapshot,
                searchQuery = searchQuery,
                onQueryChange = onQueryChange,
                onSelectSource = onSelectSource,
                favorites = favorites,
                onOpenSettings = onOpenSettings,
            )
        }
    }
    if (groupChips.size > 1) {
        guideBlock("guide-group-chips") {
            FilterChipBar(
                items = groupChips,
                onSelect = { chip -> onSelectGroup(chip.id) },
                modifier = Modifier.padding(start = sidebarInset),
            )
        }
    }
}

private fun LazyListScope.guideChannelGroupItems(
    snapshot: IptvGuideSnapshotUi,
    filteredCount: Int,
    shownCount: Int,
    groupedShown: List<IptvGroupUi>,
    effectiveGroup: String,
    searchQuery: String,
    favoriteIds: Set<String>,
    pageMargin: Dp,
    sidebarInset: Dp,
    onQueryChange: (String) -> Unit,
    onSelectGroup: (String) -> Unit,
    onToggleFavorite: (IptvChannelUi) -> Unit,
    onOpenChannel: (IptvChannelUi) -> Unit,
    onShowMore: () -> Unit,
) {
    guideBlock("guide-count-status") {
        Text(
            text = if (searchQuery.isBlank()) "$filteredCount 个频道" else "$filteredCount 个匹配频道 · “$searchQuery”",
            color = IrisLiquidTheme.colors.muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = pageMargin + sidebarInset, end = pageMargin),
        )
    }
    if (groupedShown.isEmpty()) {
        guideBlock("guide-filter-empty") {
            LiquidEmptyState(
                title = if (searchQuery.isNotBlank()) "没有匹配的频道或节目" else "当前分组暂无频道",
                description = if (searchQuery.isNotBlank()) "尝试更换关键词或清空搜索条件。" else "切换到其他分组或刷新订阅源。",
                icon = LiquidIcons.Search,
                actionLabel = if (searchQuery.isNotBlank()) "清空搜索" else "全部频道",
                onAction = { if (searchQuery.isNotBlank()) onQueryChange("") else onSelectGroup("") },
                modifier = Modifier.padding(start = pageMargin + sidebarInset, end = pageMargin),
            )
        }
    }
    for (group in groupedShown) {
        val prefix = "${snapshot.activeSourceId}-${group.name.length}-${group.name}"
        item(key = "group-hdr-$prefix", contentType = "iptv_group_header") {
            if (effectiveGroup.isBlank()) {
                IptvChannelGroupHeader(group, Modifier.padding(start = pageMargin + sidebarInset, end = pageMargin))
            }
        }
        itemsIndexed(
            items = group.channels,
            key = { _, channel -> "channel-$prefix-${channel.channelId}" },
            contentType = { _, _ -> "iptv_channel_row" },
        ) { index, channel ->
            val position = channelRowPosition(index, group.channels.size)
            val bottom = if (index == group.channels.lastIndex) 16.dp else 0.dp
            IptvChannelGroupRow(
                channel = channel,
                position = position,
                isFavorite = channel.channelId in favoriteIds,
                onToggleFavorite = { onToggleFavorite(channel) },
                onClick = { onOpenChannel(channel) },
                modifier = Modifier.padding(start = pageMargin + sidebarInset, end = pageMargin, bottom = bottom),
            )
        }
    }
    if (filteredCount > shownCount) {
        guideBlock("guide-load-more") {
            Box(Modifier.padding(start = sidebarInset)) { ShowMoreChannels(filteredCount - shownCount, onShowMore) }
        }
    }
}

@Composable
private fun ShowMoreChannels(remaining: Int, onShowMore: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LiquidGlassPill(
            modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onShowMore),
        ) {
            Text(
                text = "显示更多频道（剩余 ${remaining}）",
                color = IrisLiquidTheme.colors.fg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 11.dp),
            )
        }
    }
}

private fun LazyListScope.guideBlock(id: String, content: @Composable () -> Unit) {
    item(key = id, contentType = id) {
        Box(Modifier.fillMaxWidth().padding(bottom = 16.dp)) { content() }
    }
}

@Composable
private fun GuideLogoPrefetch(listState: LazyListState, view: GuideDirectoryViewState) {
    val urls = remember(view.groupedShown) {
        buildList<String?> {
            for (group in view.groupedShown) {
                add(null) // Group header.
                group.channels.mapTo(this) { it.logoUrl }
            }
        }
    }
    // Optional shelves precede the directory. Only the load-more button can follow it.
    val total by remember(listState) { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    val end = total - if (view.filteredCount > view.shownCount) 1 else 0
    val first = end - urls.size
    LazyListPrefetchAheadEffect(
        listState = listState,
        itemCount = end,
        resolveUrl = { urls.getOrNull(it - first) },
        usage = IrisImageUsage.Logo,
        targetWidthPx = IPTV_LOGO_WIDTH_PX,
    )
}

@Composable
private fun FeaturedShelf(snapshot: IptvGuideSnapshotUi, onOpenChannel: (IptvChannelUi) -> Unit) {
    MediaShelf(title = "正在热播频道") {
        items(
            snapshot.featuredChannels,
            key = { "featured-${it.sourceId}-${it.groupName}-${it.channelId}" },
            contentType = { "iptv_featured" },
        ) { channel ->
            FeaturedChannelCard(
                channel = channel,
                onClick = { onOpenChannel(channel) },
            )
        }
    }
}
