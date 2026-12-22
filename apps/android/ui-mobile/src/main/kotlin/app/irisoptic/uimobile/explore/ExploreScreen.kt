package app.irisoptic.uimobile.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.flow.first

/**
 * Multi-dimensional explore & schedule screen (`MobileRoute.Explore`) supporting:
 * - `movie` / `tv`: multi-facet TMDB discover filtering + release/air calendar (`按日` / `按月`)
 * - `anime`: Bangumi tag/year/season/sort browsing + 7-day weekly broadcast schedule
 * - `movie` with `initialMode == "collection"`: direct movie franchise/collection entry
 */
@Composable
fun ExploreScreen(
    kind: String,
    initialMode: String,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val normalized = remember(kind) { ExploreCatalogOptions.normalizeKind(kind) }
    val ui = rememberSaveable(normalized, initialMode, saver = exploreUiSaver(normalized, initialMode)) {
        ExploreUiState(normalized, initialMode)
    }
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val globalError by model.container.error.collectAsStateWithLifecycle()
    val error = if (normalized != "anime" && catalog.tmdbKeyMissing) {
        "未配置 TMDB API Key，请在设置中完成配置。"
    } else globalError?.message
    val filterGrid = rememberKindGrid(normalized)
    val calendarGrid = rememberKindGrid(normalized)
    val activeGrid = if (ui.mode == ExploreMode.Filter) filterGrid else calendarGrid
    val scrolled by remember(activeGrid) {
        derivedStateOf { activeGrid.firstVisibleItemIndex > 0 || activeGrid.firstVisibleItemScrollOffset > 12 }
    }
    ExploreRequests(ui, catalog, model, filterGrid, calendarGrid)
    val pool = rememberCalendarPool(ui, catalog)
    val openCard: (ExploreCardItem) -> Unit = { item ->
        val key = item.raw.child("key")
        if (key.isNotEmpty()) model.catalog.rememberDetailSeed(key, item.raw)
        onOpenDetail(ExploreMapper.toDetailRoute(item, normalized))
    }

    Box(modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
        ExploreBodyContent() {
            if (ui.mode == ExploreMode.Filter) {
                ExploreFilterResults(ui, catalog, model, filterGrid, error, openCard)
            } else {
                ExploreCalendarResults(ui, catalog, model, calendarGrid, pool, error, openCard)
            }
        }
        SubPageTopBar(
            title = ExploreCatalogOptions.kindTitle(normalized),
            onBack = onBack,
            scrolled = scrolled,
            actions = {
                LiquidSegmentedControl(
                    items = listOf("全部作品", ExploreCatalogOptions.calendarTitle(normalized)),
                    selectedIndex = ui.mode.ordinal,
                    onSelect = { ui.mode = ExploreMode.entries[it] },
                    modifier = Modifier.width(164.dp),
                    compactLabels = true,
                )
            },
        )
        ExploreSheets(ui, pool)
    }
}

private class ExploreUiState(val kind: String, initialMode: String) {
    var mode by mutableStateOf(ExploreMode.fromInitial(initialMode))
    var filter by mutableStateOf(initialExploreFilter(initialMode))
    var showDatePicker by mutableStateOf(false)
    var period by mutableStateOf(ExploreCatalogOptions.DefaultCalendarPeriod)
    var date by mutableStateOf(ExploreDate.today())
    var market by mutableStateOf("main")
    var reloadNonce by mutableIntStateOf(0)
    var loadedPage by mutableIntStateOf(1)
    var pendingCount by mutableIntStateOf(-1)

    fun stepDate(delta: Int) {
        date = if (period == ExploreCalendarPeriod.Month) date.shiftMonths(delta) else date.shiftDays(delta)
    }

    fun loadNext(model: IrisAppViewModel) {
        val current = model.catalog.state.value
        if (mode != ExploreMode.Filter || pendingCount >= 0) return
        val nextPage = loadedPage + 1
        if (kind == "anime") {
            if (current.loadingAnimeBrowse || current.anime.size < loadedPage * 20) return
            pendingCount = current.anime.size
            requestBangumiFilterPage(filter, nextPage, model)
        } else {
            if (current.loadingDiscover || current.discoverKind != kind || current.discover.isEmpty()) return
            if (nextPage > current.discoverTotalPages) return
            pendingCount = current.discover.size
            triggerExploreLoad(kind, mode, filter, date, market, current, model, nextPage)
        }
    }
}

private fun exploreUiSaver(kind: String, initialMode: String) = listSaver<ExploreUiState, Any?>(
    save = {
        listOf(
            it.mode.ordinal, it.period.ordinal, it.market, it.date.year, it.date.month, it.date.day,
            it.reloadNonce, it.loadedPage, it.pendingCount, ArrayList(saveExploreFilter(it.filter)),
        )
    },
    restore = { saved ->
        ExploreUiState(kind, initialMode).apply {
            mode = ExploreMode.entries[saved[0] as Int]
            period = ExploreCalendarPeriod.entries[saved[1] as Int]
            market = saved[2] as String
            date = ExploreDate(saved[3] as Int, saved[4] as Int, saved[5] as Int)
            reloadNonce = saved[6] as Int
            loadedPage = saved[7] as Int
            pendingCount = saved[8] as Int
            filter = restoreExploreFilter(saved[9] as List<*>)
        }
    },
)

private fun saveExploreFilter(filter: ExploreFilterState): List<Any?> = with(filter) {
    listOf(
        genre, decade, language, region, minScore, minVotes, tvStatus, tvType, sort,
        animeForm, animeTag, animeYear, animeSeason, animeMinScore, animeSort,
    )
}

private fun restoreExploreFilter(saved: List<*>) = ExploreFilterState(
    genre = saved[0] as String, decade = saved[1] as String, language = saved[2] as String,
    region = saved[3] as String, minScore = saved[4] as String, minVotes = saved[5] as String,
    tvStatus = saved[6] as String, tvType = saved[7] as String, sort = saved[8] as String,
    animeForm = saved[9] as String, animeTag = saved[10] as String, animeYear = saved[11] as Int?,
    animeSeason = saved[12] as String, animeMinScore = saved[13] as String, animeSort = saved[14] as String,
)

@Composable
private fun rememberKindGrid(kind: String): LazyGridState {
    val movies = rememberLazyGridState()
    val tv = rememberLazyGridState()
    val anime = rememberLazyGridState()
    return when (kind) {
        "tv" -> tv
        "anime" -> anime
        else -> movies
    }
}

@Composable
private fun ExploreRequests(
    ui: ExploreUiState,
    catalog: CatalogState,
    model: IrisAppViewModel,
    filterGrid: LazyGridState,
    calendarGrid: LazyGridState,
) {
    ResetExploreScroll(exploreFilterResetKey(ui.kind, ui.filter), filterGrid)
    val calendarKey = exploreCalendarResetKey(ui.kind, ui.period, ui.date, ui.market, catalog.weekday)
    ResetExploreScroll(calendarKey, calendarGrid)
    val requestKey = arrayListOf(
        exploreFilterResetKey(ui.kind, ui.filter), ui.mode.wireValue,
        ui.date.yearMonthString(), ui.market, ui.reloadNonce.toString(),
    )
    var lastRequest by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    LaunchedEffect(requestKey) {
        val current = model.catalog.state.value
        if (lastRequest == requestKey && hasExploreRequestData(ui, current)) return@LaunchedEffect
        lastRequest = requestKey
        ui.loadedPage = 1
        ui.pendingCount = -1
        triggerExploreLoad(ui.kind, ui.mode, ui.filter, ui.date, ui.market, current, model)
    }
}

@Composable
private fun ResetExploreScroll(filterKey: String, grid: LazyGridState) {
    var previousKey by remember { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (previousKey == filterKey) return@LaunchedEffect
        grid.scrollToItem(0)
        previousKey = filterKey
    }
}

private fun hasExploreRequestData(ui: ExploreUiState, catalog: CatalogState): Boolean = when {
    ui.kind != "anime" -> catalog.discoverKind == ui.kind && (catalog.loadingDiscover || catalog.discover.isNotEmpty())
    ui.mode == ExploreMode.Filter -> catalog.loadingAnimeBrowse || catalog.anime.isNotEmpty()
    else -> catalog.loadingCalendar || catalog.calendar.isNotEmpty()
}

private fun CatalogState.discoverFor(kind: String) =
    if (kind != "anime" && discoverKind == kind) discover else emptyList()

@Composable
private fun rememberCalendarPool(ui: ExploreUiState, catalog: CatalogState): List<ExploreCardItem> {
    if (ui.kind == "anime" || ui.mode != ExploreMode.Calendar) return emptyList()
    val primary = catalog.discoverFor(ui.kind)
    val shelves = if (ui.kind == "tv") catalog.tvShelves else catalog.movieShelves
    val raw = if (primary.isNotEmpty()) primary else {
        val fallback = remember(shelves) { shelves.flatMap { it.items("items") } }
        fallback.ifEmpty { catalog.drama }
    }
    return remember(ui.kind, raw, ui.market) {
        ExploreMapper.mapCardItems(raw, ui.kind, calendarMode = true, market = ui.market)
    }
}

@Composable
private fun ExploreSheets(ui: ExploreUiState, pool: List<ExploreCardItem>) {
    if (ui.showDatePicker) {
        val month = ui.date.yearMonthString()
        val dates = remember(pool, month) { ExploreMapper.extractMarkedDates(pool, month) }
        ExploreCalendarPickerSheet(
            selectedDate = ui.date,
            period = ui.period,
            markedIsoDates = dates,
            onSelectDate = { picked ->
                ui.date = picked
                ui.showDatePicker = false
            },
            onResetToToday = {
                ui.date = ExploreDate.today()
                ui.showDatePicker = false
            },
            onDismiss = { ui.showDatePicker = false },
        )
    }
}

@Composable
private fun ExploreBodyContent(content: @Composable ColumnScope.() -> Unit) {
    val short = IrisLiquidTheme.metrics.isCompactHeightLandscape
    val sidebarInset = LocalSidebarContentInsetDp.current
    Box(Modifier.fillMaxSize().padding(start = sidebarInset), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 1240.dp).fillMaxSize().statusBarsPadding().padding(top = if (short) 52.dp else 68.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun ColumnScope.ExploreFilterResults(
    ui: ExploreUiState,
    catalog: CatalogState,
    model: IrisAppViewModel,
    grid: LazyGridState,
    error: String?,
    openCard: (ExploreCardItem) -> Unit,
) {
    val anime = ui.kind == "anime"
    val raw = if (anime) catalog.anime else catalog.discoverFor(ui.kind)
    val items = remember(ui.kind, raw) { ExploreMapper.mapCardItems(raw, ui.kind) }
    val loading = if (anime) catalog.loadingAnimeBrowse else catalog.loadingDiscover
    // discoverPage advances when a request starts. Only advance locally on a successful append.
    LaunchedEffect(ui, ui.pendingCount) {
        val initialCount = ui.pendingCount
        if (initialCount < 0) return@LaunchedEffect
        val current = model.catalog.state.first { if (anime) !it.loadingAnimeBrowse else !it.loadingDiscover }
        if (initialCount != ui.pendingCount) return@LaunchedEffect
        val count = if (anime) current.anime.size else current.discoverFor(ui.kind).size
        if (count > initialCount) ui.loadedPage++
        ui.pendingCount = -1
    }
    val more = if (anime) items.size >= ui.loadedPage * 20
    else catalog.discoverKind == ui.kind && ui.loadedPage < catalog.discoverTotalPages
    val reset = { ui.filter = ui.filter.resetFor(ui.kind) }
    ExploreFacets(ui.kind, ui.filter, reset) { ui.filter = it }
    Text(
        text = "已收录 · ${items.size} 部",
        color = IrisLiquidTheme.colors.muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = IrisLiquidTheme.metrics.pageMargin),
    )
    ExploreFilterGrid(
        items = items,
        status = resolveExploreStatus(items.size, loading, error != null),
        errorMessage = error,
        hasMore = more,
        loadingMore = (loading || ui.pendingCount >= 0) && items.isNotEmpty(),
        gridState = grid,
        onCardClick = openCard,
        onLoadMore = { ui.loadNext(model) },
        onResetFilters = reset,
        onRetry = { ui.reloadNonce++ },
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun ColumnScope.ExploreCalendarResults(
    ui: ExploreUiState,
    catalog: CatalogState,
    model: IrisAppViewModel,
    grid: LazyGridState,
    pool: List<ExploreCardItem>,
    error: String?,
    openCard: (ExploreCardItem) -> Unit,
) {
    if (ui.kind == "anime") {
        val items = remember(catalog.calendar, catalog.weekday) { ExploreMapper.mapAnimeCalendarDay(catalog) }
        ExploreAnimeCalendarContent(
            weekday = catalog.weekday,
            items = items,
            status = resolveExploreStatus(items.size, catalog.loadingCalendar, error != null),
            errorMessage = error,
            gridState = grid,
            onSelectWeekday = { model.catalog.chooseWeekday(it) },
            onCardClick = openCard,
            onRetry = { model.catalog.loadAnime(forceRefresh = true) },
            modifier = Modifier.weight(1f),
        )
    } else {
        val groups = remember(pool, ui.period, ui.date) { ExploreMapper.groupCalendarItems(pool, ui.period, ui.date) }
        val count = groups.sumOf { it.items.size }
        ExploreTmdbCalendarContent(
            kind = ui.kind,
            period = ui.period,
            anchorDate = ui.date,
            market = ui.market,
            groups = groups,
            status = resolveExploreStatus(count, catalog.loadingDiscover && pool.isEmpty(), error != null),
            errorMessage = error,
            gridState = grid,
            onPeriodChange = { ui.period = it },
            onStepDate = ui::stepDate,
            onOpenDatePicker = { ui.showDatePicker = true },
            onSelectMarket = { ui.market = it },
            onResetToToday = { ui.date = ExploreDate.today() },
            onCardClick = openCard,
            onRetry = { ui.reloadNonce++ },
            modifier = Modifier.weight(1f),
        )
    }
}

private fun triggerExploreLoad(
    kind: String,
    mode: ExploreMode,
    filter: ExploreFilterState,
    anchorDate: ExploreDate,
    market: String,
    catalog: CatalogState,
    model: IrisAppViewModel,
    page: Int = 1,
) {
    if (kind == "anime") {
        if (mode == ExploreMode.Calendar) {
            if (catalog.calendar.isEmpty() && !catalog.loadingCalendar) model.catalog.loadAnime()
        } else {
            requestBangumiFilterPage(filter = filter, page = 1, model = model)
        }
        return
    }
    val req = if (mode == ExploreMode.Filter) {
        buildTmdbDiscoverRequest(kind, filter)
    } else {
        buildTmdbCalendarRequest(kind, anchorDate, market)
    }
    model.catalog.discoverTmdb(
        kind = kind,
        page = page,
        region = req.region,
        language = req.language,
        year = req.year,
        withGenres = req.withGenres,
        withoutGenres = req.withoutGenres,
        sortBy = req.sortBy,
        extra = req.extra,
    )
}

private fun requestBangumiFilterPage(
    filter: ExploreFilterState,
    page: Int,
    model: IrisAppViewModel,
) {
    val quarter = filter.animeQuarter()
    val effectiveYear = filter.animeYear ?: if (quarter != null) ExploreDate.currentYear() else null
    val tags = listOf(filter.animeForm, filter.animeTag).filter(String::isNotBlank)
    val rating = if (filter.animeMinScore.isNotBlank()) listOf(">=${filter.animeMinScore}") else emptyList()
    model.catalog.filterBangumi(
        sort = filter.animeSort,
        tags = tags,
        rating = rating,
        year = effectiveYear,
        quarter = quarter,
        page = page,
        limit = 20,
    )
}

private fun resolveExploreStatus(
    itemCount: Int,
    loading: Boolean,
    hasError: Boolean,
): StatusKind = when {
    itemCount > 0 -> StatusKind.Content
    loading -> StatusKind.Loading
    hasError -> StatusKind.Error
    else -> StatusKind.Empty
}
