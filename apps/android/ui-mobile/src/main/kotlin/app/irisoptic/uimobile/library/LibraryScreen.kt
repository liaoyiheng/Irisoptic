package app.irisoptic.uimobile.library

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import app.irisoptic.corebridge.bool
import app.irisoptic.uimobile.iptv.mapIptvGuideSnapshot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay

private const val TopBarScrollThresholdDp: Float = 24f
private const val HistoryUndoLimit: Int = 10

@Composable
fun LibraryScreen(
    initialSection: String?,
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onOpenDetail: (MobileRoute) -> Unit,
    onOpenLocal: (String?) -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenSettings: (String?) -> Unit,
    onSwitchTab: (LiquidRootTab) -> Unit,
    modifier: Modifier = Modifier,
    onOpenRoom: (MobileRoute.Room) -> Unit = {},
    onOpenChannel: (MobileRoute.Channel) -> Unit = {},
    onOpenPlayer: (MobileRoute.Player) -> Unit = {},
    onOpenVersion: (MobileRoute.Version) -> Unit = onOpenDetail,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val libraryState by model.library.state.collectAsStateWithLifecycle()
    val raw = rememberLibraryModel(model, libraryState)
    val actions = LibraryActions(model, onOpenDetail, onOpenSources, onOpenSettings, onSwitchTab,
        onOpenRoom, onOpenChannel, onOpenPlayer, onOpenVersion)
    var section by rememberSaveable(initialSection) { mutableStateOf(LibrarySection.fromKey(initialSection)) }
    val states = LibrarySection.entries.associateWith { sectionKey ->
        rememberSaveable(sectionKey, saver = LazyListState.Saver) { LazyListState() }
    }
    val listState = states.getValue(section)
    BackHandler(section != LibrarySection.All) { section = LibrarySection.All }
    SyncLibraryScrollChrome(listState, scrollState, onTopBarScrolledChanged)
    val localVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenLocal(uri.toString())
    }
    val pickVideo = {
        try {
            localVideoPicker.launch(arrayOf("video/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            onOpenLocal(null)
        }
    }
    val pending = remember { mutableStateListOf<LibraryHistoryItem>() }
    val historyEmpty = libraryState.history.isEmpty()
    LaunchedEffect(libraryState.libraryRevision, raw.history) {
        pruneHistoryQueue(pending, libraryState)
    }
    val pendingIds = pending.mapTo(HashSet()) { it.id }
    val ui = remember(raw, pendingIds) { raw.copy(history = raw.history.filterNot { it.id in pendingIds }) }
    val playback = rememberHistoryActions(actions, pending)
    val sidebarInset = LocalSidebarContentInsetDp.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val undoBottom = maxOf(contentPadding.calculateBottomPadding(), navBottom) + 12.dp
    BoxWithConstraints(modifier.fillMaxSize().padding(start = sidebarInset)) {
        val metrics = IrisLiquidTheme.metrics
        val sidebar = sidebarInset > 0.dp ||
            (metrics.isWideLayout && metrics.viewportWidthDp - maxWidth >= metrics.sidebarWidth * 0.8f)
        val containerWidth = (maxWidth - metrics.pageMargin * 2).value.toInt().coerceAtLeast(0)
        val columns = ((maxWidth - metrics.pageMargin * 2 + metrics.cardGap) / (124.dp + metrics.cardGap))
            .toInt().coerceAtLeast(1)
        LibraryContent(ui, section, { section = it }, listState, columns, containerWidth, sidebar, actions,
            playback, pickVideo, libraryState.hasMoreHistory, libraryState.refreshing, contentPadding)
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 400.dp).fillMaxWidth()
                .padding(horizontal = metrics.pageMargin).padding(bottom = undoBottom),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (playback.resolving) LibraryResumeProgressBanner()
            if (!historyEmpty && pending.isNotEmpty()) LibraryUndoBar(pending.last().title, pending.size,
                onUndo = { if (pending.isNotEmpty()) pending.removeAt(pending.lastIndex) })
        }
    }
    if (libraryState.confirmClearHistory) {
        LibraryClearHistoryDialog(model.library::cancelClearHistory) {
            pending.clear()
            model.library.confirmClearHistory()
        }
    }
}

internal fun pruneHistoryQueue(pending: MutableList<LibraryHistoryItem>, state: LibraryState) {
    if (pending.isEmpty() || cancelPendingIfEmpty(state.history.isEmpty(), pending)) return
    val records = state.history + state.dramaContinue + state.animeContinue
    pending.removeAll { item ->
        records.firstOrNull { MediaKey.fromJson(it.child("mediaKey")) == item.mediaKey } != item.raw
    }
}

private class LibraryActions(
    val model: IrisAppViewModel,
    val detail: (MobileRoute) -> Unit,
    val sources: (String) -> Unit,
    val settings: (String?) -> Unit,
    val tab: (LiquidRootTab) -> Unit,
    val room: (MobileRoute.Room) -> Unit,
    val channel: (MobileRoute.Channel) -> Unit,
    val player: (MobileRoute.Player) -> Unit,
    val version: (MobileRoute.Version) -> Unit,
)

private class HistoryActions(
    val resolving: Boolean,
    val resume: (LibraryHistoryItem) -> Unit,
    val remove: (LibraryHistoryItem) -> Unit,
)

@Composable
private fun rememberHistoryActions(actions: LibraryActions, pendingDeletedHistory: MutableList<LibraryHistoryItem>): HistoryActions {
    val model = actions.model
    val resume = rememberHistoryResume(model, actions.player, actions.sources)
    val flushPendingDeletes: () -> Unit = {
        pruneHistoryQueue(pendingDeletedHistory, model.library.state.value)
        val toDelete = pendingDeletedHistory.toList()
        pendingDeletedHistory.clear()
        toDelete.forEach { model.library.removeHistory(it.mediaKey) }
    }
    DisposableEffect(Unit) { onDispose { flushPendingDeletes() } }
    return HistoryActions(resume.resolving, resume.resume, remove = { item ->
        if (pendingDeletedHistory.none { it.id == item.id }) pendingDeletedHistory.add(item)
        pruneHistoryQueue(pendingDeletedHistory, model.library.state.value)
        if (pendingDeletedHistory.size > HistoryUndoLimit) {
            model.library.removeHistory(pendingDeletedHistory.removeAt(0).mediaKey)
        }
    })
}

@Composable
private fun rememberLibraryModel(model: IrisAppViewModel, libraryState: LibraryState): LibraryUiModel {
    val siteNameByKey = rememberSiteNames(model)
    val rawUiModel = remember(
        libraryState.libraryRevision,
        libraryState.catalogFavorites, libraryState.sourceFavorites, libraryState.history, libraryState.dramaContinue,
        libraryState.animeContinue, libraryState.followedAnchors, libraryState.favoriteChannels, siteNameByKey,
    ) { LibraryMapper.map(libraryState, siteNameByKey) }
    val liveStatus = rememberLiveStatus(model)
    val iptv by model.iptv.state.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rawUiModel.iptvFavorites.isNotEmpty()) {
        if (rawUiModel.iptvFavorites.isEmpty()) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L)
        }
    }
    return remember(rawUiModel, iptv, now, liveStatus) {
        val data = rawUiModel.copy(liveFollows = rawUiModel.liveFollows.map { item ->
            item.copy(live = liveStatus[item.id] ?: item.live)
        })
        if (data.iptvFavorites.isEmpty()) return@remember data
        val channels = mapIptvGuideSnapshot(iptv, now).allChannels.associateBy { it.channelId }
        data.copy(iptvFavorites = data.iptvFavorites.map { favorite ->
            val channel = channels[favorite.channelId]?.takeIf { favorite.sourceId == null || it.sourceId == favorite.sourceId }
            favorite.copy(programme = channel?.currentProgramme?.title ?: favorite.programme,
                progress = channel?.progress ?: channel?.currentProgramme?.progress)
        })
    }
}

@Composable
private fun LibraryContent(
    ui: LibraryUiModel, section: LibrarySection, select: (LibrarySection) -> Unit,
    listState: LazyListState, columns: Int, containerWidth: Int, sidebar: Boolean, actions: LibraryActions,
    playback: HistoryActions, pickVideo: () -> Unit, hasMore: Boolean, refreshing: Boolean,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val metrics = IrisLiquidTheme.metrics
    val root = section == LibrarySection.All
    val library = actions.model.library
    var query by rememberSaveable(section) { mutableStateOf("") }
    var workFilter by rememberSaveable(section) { mutableStateOf("") }
    val workChoices = remember(ui.works) { buildWorkFilterChoices(ui.works) }
    val effectiveWorkFilter = if (workChoices.any { it.id == workFilter }) workFilter else ""
    val history = remember(ui.history, section, query) {
        if (root) ui.history.take(6) else filterHistory(ui.history, query)
    }
    val works = remember(ui.works, section, query, effectiveWorkFilter, columns) {
        (if (root) ui.works.take(12) else filterWorks(ui.works, query, effectiveWorkFilter)).chunked(columns)
    }
    val sources = remember(ui.sources, query) { filterSources(ui.sources, query) }
    val showHistory = root || section == LibrarySection.History
    val historyStart = if (root) (if (sidebar) 3 else 4) else librarySectionRowOffset(ui.history.size)
    val historyColumns = historyColumns(containerWidth)
    val rowColumns = libraryRowColumns(containerWidth)
    val historyImageWidthDp = if (historyColumns > 0) containerWidth / historyColumns else containerWidth
    val worksStart = if (root) historyStart + maxOf(1, (history.size + historyColumns - 1) / historyColumns) + 1
        else librarySectionRowOffset(ui.works.size)
    if (showHistory) LibraryHistoryListEffects(listState, historyStart, history, historyColumns,
        !root && hasMore && query.isBlank() && !refreshing, library::loadMoreHistory)
    LibraryFavoriteListPrefetch(listState, worksStart,
        if (root || section == LibrarySection.Works) works else emptyList(),
        librarySectionRowOffset(ui.sources.size), if (section == LibrarySection.Versions) sources else emptyList(),
        columns, rowColumns)
    ResetLibraryScroll(section, query, workFilter, listState)
    val tags = rememberLibraryTags(ui.liveFollows)
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listInset = PaddingValues(
        top = statusTop + contentPadding.calculateTopPadding() + 8.dp,
        bottom = maxOf(contentPadding.calculateBottomPadding(), navBottom) + 28.dp,
    )
    val displayCount = resolveSectionDisplayCount(section, ui, history.size, works, sources.size, query, tags)
    val clearHistory = if (section == LibrarySection.History && ui.history.isNotEmpty()) library::requestClearHistory else null
    val discover = { actions.tab(LiquidRootTab.Movie) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = listInset,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("library-header") {
            LibraryHeader(
                section = section,
                count = displayCount,
                onBack = { select(LibrarySection.All) },
                onPickLocalVideo = pickVideo,
                onClearHistory = clearHistory,
            )
        }
        if (root && !sidebar) item("groups") { LibraryGroups(ui, select) }
        if (root) item("recent") {
            Text("最近观看与收藏", color = IrisLiquidTheme.colors.fg, fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = metrics.pageMargin))
        }
        if (root && ui.history.isEmpty() && ui.works.isEmpty()) {
            item("recent-empty") { LibraryRecentEmptyCard(discover) }
        } else {
            libraryPrimarySections(
                ui, root, showHistory, root || section == LibrarySection.Works, hasMore, metrics.pageMargin, metrics.cardGap,
                columns, historyColumns, historyImageWidthDp, query, effectiveWorkFilter,
                workChoices, history, works, actions, playback, library, { query = it }, { workFilter = it },
            )
        }
        librarySecondarySections(section, ui, query, metrics.pageMargin, rowColumns, tags, actions, library) { query = it }
    }
}

@Composable
private fun ResetLibraryScroll(section: LibrarySection, query: String, workFilter: String, listState: LazyListState) {
    val filters = query to workFilter
    var previous by remember(section) { mutableStateOf(filters) }
    LaunchedEffect(section, filters) {
        if (previous == filters) return@LaunchedEffect
        if (query.isNotBlank() || workFilter.isNotBlank()) listState.scrollToItem(0)
        previous = filters
    }
}

private fun resolveSectionDisplayCount(
    section: LibrarySection,
    ui: LibraryUiModel,
    historyCount: Int,
    workRows: List<List<LibraryWorkItem>>,
    sourceCount: Int,
    query: String,
    tags: LibraryTags,
): Int = when (section) {
    LibrarySection.History -> historyCount
    LibrarySection.Works -> workRows.sumOf { it.size }
    LibrarySection.Versions -> sourceCount
    LibrarySection.Live -> filterLiveFollows(ui.liveFollows.filter(tags::matches), query, tags::tagsFor).size
    LibrarySection.Iptv -> filterIptvFavorites(ui.iptvFavorites, query).size
    LibrarySection.All -> 0
}

@Composable
private fun LibraryRecentEmptyCard(onDiscover: () -> Unit) {
    LiquidEmptyState(
        title = "暂无最近动态",
        description = "收藏感兴趣的作品，或观看影片后从这里继续。",
        icon = LiquidIcons.History,
        actionLabel = "去发现影片",
        onAction = onDiscover,
    )
}

private fun LazyListScope.libraryPrimarySections(
    ui: LibraryUiModel,
    root: Boolean,
    showHistory: Boolean,
    showWorks: Boolean,
    hasMore: Boolean,
    pageMargin: androidx.compose.ui.unit.Dp,
    cardGap: androidx.compose.ui.unit.Dp,
    columns: Int,
    historyColumns: Int,
    historyImageWidthDp: Int,
    query: String,
    workFilter: String,
    workChoices: List<LibraryFilterChoice>,
    history: List<LibraryHistoryItem>,
    works: List<List<LibraryWorkItem>>,
    actions: LibraryActions,
    playback: HistoryActions,
    library: app.irisoptic.featurestate.LibraryPresenter,
    onQueryChange: (String) -> Unit,
    onWorkFilterChange: (String) -> Unit,
) {
    if (showHistory) libraryHistorySection(
        items = ui.history, query = query, hasMore = !root && hasMore, pageMargin = pageMargin,
        imageWidthDp = historyImageWidthDp, onQueryChange = onQueryChange, onResume = playback.resume,
        onRemove = playback.remove, onReSearch = actions.sources, onOpenPackSettings = { actions.settings("pack") },
        onLoadMore = library::loadMoreHistory, onEmptyAction = { actions.tab(LiquidRootTab.Search) },
        filtered = history, columns = historyColumns, preview = root,
    )
    if (showWorks) libraryWorksSection(
        items = ui.works, query = query, activeFilter = workFilter, filterChoices = workChoices,
        columns = columns, pageMargin = pageMargin, cardGap = cardGap,
        onQueryChange = onQueryChange, onFilterChange = onWorkFilterChange,
        onOpenDetail = { actions.detail(it.toDetailRoute()) },
        onRemoveFavorite = { library.setCatalogFavorite(it.raw, false) },
        onEmptyAction = { actions.tab(LiquidRootTab.Movie) }, rows = works, preview = root,
    )
}

private fun LazyListScope.librarySecondarySections(
    section: LibrarySection,
    ui: LibraryUiModel,
    query: String,
    pageMargin: androidx.compose.ui.unit.Dp,
    rowColumns: Int,
    tags: LibraryTags,
    actions: LibraryActions,
    library: app.irisoptic.featurestate.LibraryPresenter,
    onQueryChange: (String) -> Unit,
) {
    if (section == LibrarySection.Versions) librarySourcesSection(ui.sources, query, pageMargin,
        onQueryChange, { actions.version(it.toVersionRoute()) }, actions.sources, actions.settings,
        { library.setSourceFavorite(it.raw, false) }, { actions.tab(LiquidRootTab.Search) },
        filterSources(ui.sources, query), rowColumns)
    if (section == LibrarySection.Live) libraryLiveSection(ui.liveFollows, query, pageMargin,
        onQueryChange, actions.room, { library.unfollowAnchor(it.platform, it.roomId) },
        { actions.tab(LiquidRootTab.Live) }, rowColumns, tags)
    if (section == LibrarySection.Iptv) libraryIptvSection(ui.iptvFavorites, query, pageMargin,
        onQueryChange, actions.channel, { library.unfavoriteChannel(it.channelId) },
        { actions.tab(LiquidRootTab.Iptv) }, rowColumns)
}


@Composable
private fun SyncLibraryScrollChrome(
    listState: LazyListState,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    LaunchedEffect(listState, scrollState, density) {
        var lastOffsetPx = 0
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            if (index == 0) offset else 160 + (index - 1) * 180 + offset
        }.collect { currentPx ->
            val deltaPx = currentPx - lastOffsetPx
            lastOffsetPx = currentPx
            val offsetDp = currentPx / density.density
            val deltaDp = deltaPx / density.density
            scrollState.onScroll(scrollOffsetDp = offsetDp, deltaYDp = deltaDp)
            onTopBarScrolledChanged(offsetDp >= TopBarScrollThresholdDp)
        }
    }
}

@Composable
private fun rememberLiveStatus(model: IrisAppViewModel): Map<String, Boolean> {
    val statuses = remember(model.live) {
        model.live.state.map { live ->
            (live.rooms + listOfNotNull(live.room)).mapNotNull { room ->
                val platform = room.text("platform")
                val id = room.text("roomId", room.text("id"))
                if (platform.isEmpty() || id.isEmpty() || "isLive" !in room) null
                else "$platform:$id" to room.bool("isLive")
            }.toMap()
        }.distinctUntilChanged()
    }
    return statuses.collectAsStateWithLifecycle(initialValue = emptyMap()).value
}
