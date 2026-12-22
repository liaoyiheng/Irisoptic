package app.irisoptic.uimobile.search

import app.irisoptic.uimobile.home.rememberCatalogImages
import app.irisoptic.uimobile.home.CatalogImages
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonObject

@Composable
fun SearchScreen(
    initialQuery: String,
    focusSources: Boolean,
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenPerson: (MobileRoute.Person) -> Unit,
    onOpenSources: (String, String?) -> Unit,
    onOpenExplore: (String, String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
    onOpenSettings: ((String?) -> Unit)? = null,
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val sourceState by model.sourceSearch.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    SearchBootstrap(model)
    val idleListState = rememberLazyListState()
    val resultsListState = rememberLazyStaggeredGridState()
    val initialRestored = remember(initialQuery) { restoredQuery(initialQuery, catalog, sourceState) }
    var queryText by rememberSaveable(initialQuery) { mutableStateOf(initialRestored) }
    var submittedQuery by rememberSaveable(initialQuery) { mutableStateOf(initialRestored) }
    val filters = rememberSourceSearchFilters(submittedQuery, sourceState.packRevision)
    var showSuggestions by rememberSaveable(initialQuery) { mutableStateOf(false) }
    var searchSubmitTick by remember { mutableIntStateOf(0) }
    var composing by remember(initialQuery) { mutableStateOf(false) }
    PreviewRequests(model, queryText, showSuggestions && !composing)
    val submitSearch: (String) -> Unit = { rawTerm ->
        val trimmed = rawTerm.trim()
        if (trimmed.isNotEmpty()) {
            focusManager.clearFocus()
            showSuggestions = false
            queryText = trimmed
            submittedQuery = trimmed
            searchSubmitTick++
            submitQuery(model, trimmed)
        }
    }
    val cancelSearch: () -> Unit = {
        focusManager.clearFocus()
        showSuggestions = false
        queryText = ""
        submittedQuery = ""
        SearchTabSessionMemory.clearActiveOnly()
        model.catalog.resetSearch()
        model.sourceSearch.cancelSearch()
    }
    OnSearchPackChanged(sourceState.packRevision) {
        submittedQuery = ""
        showSuggestions = false
        searchSubmitTick = 0
    }
    SearchScreenEffects(
        initialQuery, focusSources, submittedQuery, searchSubmitTick,
        idleListState, resultsListState, scrollState, model, submitSearch, onTopBarScrolledChanged,
    )
    SearchScreenLayout(
        images = rememberCatalogImages(model),
        queryText = queryText, submittedQuery = submittedQuery, showSuggestions = showSuggestions,
        catalog = catalog, sourceState = sourceState, filters = filters,
        idleListState = idleListState, resultsListState = resultsListState, contentPadding = contentPadding,
        focusSources = focusSources && submittedQuery == initialQuery.trim(), onRetrySite = { model.sourceSearch.retrySite(it) },
        onQueryChange = { next ->
            composing = next.composition != null
            queryText = next.text
            showSuggestions = next.text.isNotBlank()
            if (next.text.isEmpty()) submittedQuery = ""
        },
        onSubmit = { submitSearch(queryText) }, onSelectSuggestion = submitSearch,
        onClear = cancelSearch, onCancel = cancelSearch,
        onRemoveRecent = { model.catalog.removeSearchHistory(it) },
        onClearRecents = model.catalog::clearSearchHistory,
        onOpenDetail = { hit -> onOpenDetail(hit.toDetailRoute(model)) },
        onOpenPerson = { person -> onOpenPerson(person.toPersonRoute()) },
        onOpenSources = onOpenSources, onOpenExplore = onOpenExplore, onOpenSettings = onOpenSettings, modifier = modifier,
    )
}

@Composable
private fun OnSearchPackChanged(revision: Long, reset: () -> Unit) {
    var observed by rememberSaveable { mutableStateOf(revision) }
    LaunchedEffect(revision) {
        if (observed == revision) return@LaunchedEffect
        observed = revision
        SearchTabSessionMemory.clearActiveOnly()
        SearchTabSessionMemory.resetInitGuardsIfIdle(focusSources = false)
        reset()
    }
}

private fun restoredQuery(initial: String, catalog: CatalogState, source: SourceSearchState): String {
    val active = catalog.unifiedHits.isNotEmpty() || catalog.searchingUnified || source.rawQuery.isNotBlank()
    return SearchTabSessionMemory.restoreActiveQuery(initial, active)
}

@Composable
private fun SearchBootstrap(model: IrisAppViewModel) {
    LaunchedEffect(model) {
        val catalog = model.catalog.state.value
        if (catalog.movieShelves.isEmpty() && !catalog.tmdbKeyMissing) model.catalog.loadMovieShelves()
        if (!model.sourceSearch.state.value.pack.bool("installed")) model.sourceSearch.loadPack()
    }
}

private fun submitQuery(model: IrisAppViewModel, query: String) {
    SearchTabSessionMemory.markSubmitted(query)
    model.catalog.addSearchHistory(query)
    model.catalog.resetSearch()
    model.catalog.unifiedSearch(query)
    normalizeSourceQuery(query).takeIf(String::isNotEmpty)?.let { model.sourceSearch.search(it) }
}

@Composable
private fun SearchScreenEffects(
    initialQuery: String,
    focusSources: Boolean,
    submittedQuery: String,
    searchSubmitTick: Int,
    idleListState: LazyListState,
    resultsListState: LazyStaggeredGridState,
    scrollState: LiquidTabBarScrollState,
    model: IrisAppViewModel,
    onSubmit: (String) -> Unit,
    onTopBarScrolledChanged: (Boolean) -> Unit,
) {
    LaunchedEffect(Unit) { model.catalog.refreshSearchHistory() }
    LaunchedEffect(searchSubmitTick) {
        if (searchSubmitTick > 0) resultsListState.scrollToItem(0)
    }
    LaunchedEffect(initialQuery, focusSources) {
        val trimmed = initialQuery.trim()
        if (trimmed.isEmpty()) {
            SearchTabSessionMemory.resetInitGuardsIfIdle(focusSources)
            return@LaunchedEffect
        }
        if (SearchTabSessionMemory.shouldAutoSubmit(trimmed)) {
            onSubmit(trimmed)
        }
    }
    if (submittedQuery.isBlank()) {
        SyncSearchScrollChrome(idleListState, scrollState, onTopBarScrolledChanged) {
            idleListState.firstVisibleItemIndex * 240f + idleListState.firstVisibleItemScrollOffset
        }
    } else {
        SyncSearchScrollChrome(resultsListState, scrollState, onTopBarScrolledChanged) {
            resultsListState.firstVisibleItemIndex * 240f + resultsListState.firstVisibleItemScrollOffset
        }
    }
}

@Composable
private fun SearchScreenLayout(
    images: CatalogImages,
    focusSources: Boolean,
    onRetrySite: (String) -> Unit,
    queryText: String,
    submittedQuery: String,
    showSuggestions: Boolean,
    catalog: CatalogState,
    sourceState: SourceSearchState,
    filters: SourceSearchFilters,
    idleListState: LazyListState,
    resultsListState: LazyStaggeredGridState,
    contentPadding: PaddingValues,
    onQueryChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onSelectSuggestion: (String) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onOpenDetail: (SearchMediaHitUi) -> Unit,
    onOpenPerson: (SearchPersonHitUi) -> Unit,
    onOpenSources: (String, String?) -> Unit,
    onOpenExplore: (String, String) -> Unit,
    onOpenSettings: ((String?) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val local = rememberLocalCatalog(catalog)
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(IrisLiquidTheme.colors.bg)
            .padding(start = sidebarInset)
            .statusBarsPadding()
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        if (metrics.isWideLayout) {
            Text(
                text = "搜索",
                color = IrisLiquidTheme.colors.fg,
                fontSize = metrics.pageTitleSize,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = metrics.pageMargin, vertical = 4.dp),
            )
        }
        SearchInputHeader(
            query = queryText,
            showCancel = queryText.isNotEmpty() || submittedQuery.isNotEmpty() || catalog.searchingUnified || catalog.searching,
            onQueryChange = onQueryChange,
            onSubmit = onSubmit,
            onClear = onClear,
            onCancel = onCancel,
        )
        if (showSuggestions && queryText.isNotBlank()) {
            SearchPreview(images, queryText, catalog, local, onSelectSuggestion, onOpenDetail, contentPadding)
            return@Column
        }
        SearchBodyContent(
            images, local, focusSources, onRetrySite,
            submittedQuery, catalog, sourceState, filters, idleListState, resultsListState, contentPadding,
            onSelectSuggestion, onRemoveRecent, onClearRecents, onOpenDetail, onOpenPerson, onOpenSources, onOpenExplore,
            onOpenSettings, Modifier.weight(1f),
        )
    }
}

@Composable
private fun SearchBodyContent(
    images: CatalogImages,
    local: List<JsonObject>,
    focusSources: Boolean,
    onRetrySite: (String) -> Unit,
    submittedQuery: String,
    catalog: CatalogState,
    sourceState: SourceSearchState,
    filters: SourceSearchFilters,
    idleListState: LazyListState,
    resultsListState: LazyStaggeredGridState,
    contentPadding: PaddingValues,
    onSelectTerm: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onOpenDetail: (SearchMediaHitUi) -> Unit,
    onOpenPerson: (SearchPersonHitUi) -> Unit,
    onOpenSources: (String, String?) -> Unit,
    onOpenExplore: (String, String) -> Unit,
    onOpenSettings: ((String?) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val recentTerms = remember(catalog.searchHistory) {
        catalog.searchHistory.mapNotNull { it.text("keyword").trim().takeIf(String::isNotBlank) }.distinct()
    }
    val catalogGroups = remember(images, catalog.unifiedHits) {
        parseCatalogSearchGroups(catalog.unifiedHits, emptyList(), images)
    }
    val sameQuery = normalizeSourceQuery(submittedQuery) == sourceState.rawQuery
    val sourceBuckets = if (sameQuery) rememberSourceSearchBuckets(sourceState) else SourceSearchBuckets()
    if (submittedQuery.isBlank()) {
        SearchIdleContent(
            listState = idleListState,
            artwork = remember(images, local) { categoryArtwork(local, images) },
            recentTerms = recentTerms,
            onSelectTerm = onSelectTerm,
            onRemoveRecent = onRemoveRecent,
            onClearRecents = onClearRecents,
            onOpenExplore = onOpenExplore,
            contentPadding = contentPadding,
            modifier = modifier,
        )
    } else {
        SearchResultsBody(
            submittedQuery = submittedQuery,
            listState = resultsListState,
            searchingCatalog = catalog.searchingUnified || catalog.searching,
            searchingSources = sameQuery && sourceState.searching,
            groups = catalogGroups,
            sourceBuckets = sourceBuckets,
            filters = filters,
            onRetrySite = onRetrySite, focusSources = focusSources,
            onOpenDetail = onOpenDetail,
            onOpenPerson = onOpenPerson,
            onOpenSources = onOpenSources,
            onOpenSettings = onOpenSettings,
            contentPadding = contentPadding,
            modifier = modifier,
        )
    }
}

private fun SearchMediaHitUi.toDetailRoute(model: IrisAppViewModel): MobileRoute.Detail {
    if (rawKey.isNotEmpty()) model.catalog.rememberDetailSeed(rawKey, raw)
    return MobileRoute.Detail(
        kind = kind,
        id = id,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        sharedKey = posterCard.sharedKey,
    )
}

private fun SearchPersonHitUi.toPersonRoute() = MobileRoute.Person(
    source = source,
    id = id,
    name = name,
    avatarUrl = avatarUrl,
    sharedKey = sharedKey,
    entityKind = if (entityKind == "character") "character" else "person",
)

@Composable
private fun SearchInputHeader(
    query: String,
    showCancel: Boolean,
    onQueryChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.pageMargin, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ComposingSearchInput(query, onQueryChange, onSubmit, onClear, Modifier.weight(1f))
        if (showCancel) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = metrics.minTouchTarget)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onCancel)
                    .semantics { contentDescription = "取消搜索" }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    color = colors.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
internal fun SearchSuggestionsDropdown(
    suggestions: List<SearchSuggestionUi>,
    onSelect: (SearchSuggestionUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassSurface(modifier = modifier, shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            suggestions.take(4).forEachIndexed { index, item ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(0.5.dp)
                            .background(colors.hairline),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = { onSelect(item) })
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(LiquidIcons.Search, null, tint = colors.muted, modifier = Modifier.size(15.dp))
                    Text(
                        text = item.title,
                        color = colors.fg,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!item.subtitle.isNullOrBlank()) {
                        Text(text = item.subtitle, color = colors.muted, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncSearchScrollChrome(
    listState: Any,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    offset: () -> Float,
) {
    val density = LocalDensity.current
    LaunchedEffect(listState, scrollState) {
        var previousOffsetDp = 0f
        snapshotFlow {
            offset() / density.density
        }.collect { offsetDp ->
            val deltaDp = offsetDp - previousOffsetDp
            previousOffsetDp = offsetDp
            scrollState.onScroll(scrollOffsetDp = offsetDp, deltaYDp = deltaDp)
            onTopBarScrolledChanged(offsetDp > 24f)
        }
    }
}
