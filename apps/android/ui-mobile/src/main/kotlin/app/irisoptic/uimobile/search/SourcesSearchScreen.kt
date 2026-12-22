package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonObject

@Composable
fun SourcesSearchScreen(
    query: String,
    siteId: String?,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenVersion: (MobileRoute.Version) -> Unit,
    onOpenSettings: (String?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val sourceState by model.sourceSearch.state.collectAsStateWithLifecycle()
    val revision = sourceState.packRevision
    val routeRevision = rememberSaveable(query, siteId) { revision }
    val site = siteId?.takeIf { it.isNotBlank() && routeRevision == revision }
    val route = normalizeSourceQuery(query)
    val buckets = rememberSourceSearchBuckets(sourceState)
    key(route, revision) {
        LaunchedEffect(site) {
            val selection = InlineSourceSelection.take(route, site) ?: return@LaunchedEffect
            if (sourceState.rawQuery != route) return@LaunchedEffect
            val group = buckets.hits.firstOrNull { it.siteKey == site } ?: return@LaunchedEffect
            val hit = (group.items + group.weakItems).firstOrNull { it.mediaKey == selection } ?: return@LaunchedEffect
            openSourceVersion(model, hit, onOpenVersion)
        }
        SourcesSearchPage(
            sourceState, buckets, model, route, site, onBack, onOpenVersion, onOpenSettings, modifier,
        )
    }
}

@Composable
private fun SourcesSearchPage(
    sourceState: SourceSearchState,
    buckets: SourceSearchBuckets,
    model: IrisAppViewModel,
    routeQuery: String,
    siteId: String?,
    onBack: () -> Unit,
    onOpenVersion: (MobileRoute.Version) -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyStaggeredGridState()
    var submittedQuery by rememberSaveable { mutableStateOf(routeQuery) }
    var inputQuery by rememberSaveable { mutableStateOf(routeQuery) }
    var siteSeed by rememberSaveable { mutableStateOf(siteId) }
    var querySubmission by remember { mutableIntStateOf(0) }
    val filters = rememberSourceSearchFilters(submittedQuery, sourceState.packRevision, siteSeed)
    LaunchedEffect(model) {
        val current = model.sourceSearch.state.value
        if (!current.pack.bool("installed")) model.sourceSearch.loadPack()
        if (submittedQuery.isNotBlank() &&
            (current.rawQuery != submittedQuery || (!current.searching && current.siteResults.isEmpty()))
        ) {
            model.sourceSearch.search(submittedQuery)
        }
    }
    SyncSourcesSearchScroll(
        SourceSearchScrollInput(querySubmission, filters.siteKey, filters.onlyHits, routeQuery),
        listState,
    )
    SourcesSearchScaffold(
        sourceState = sourceState,
        buckets = buckets,
        listState = listState,
        inputQuery = inputQuery,
        filters = filters,
        onInputChange = { inputQuery = it },
        onBack = onBack,
        onSubmitSearch = { rawText ->
            val clean = normalizeSourceQuery(rawText)
            if (clean.isNotEmpty()) {
                focusManager.clearFocus()
                inputQuery = clean
                if (submittedQuery != clean) siteSeed = null
                submittedQuery = clean
                querySubmission++
                model.sourceSearch.search(clean)
            }
        },
        onCancelSearch = model.sourceSearch::cancelSearch,
        onRetrySite = { model.sourceSearch.retrySite(it) },
        onSelectItem = { openSourceVersion(model, it, onOpenVersion) },
        onOpenSettings = onOpenSettings,
        modifier = modifier,
    )
}

private fun openSourceVersion(
    model: IrisAppViewModel,
    item: SourceHitItemUi,
    onOpenVersion: (MobileRoute.Version) -> Unit,
) {
    if (!item.canOpenDetail) return
    model.sourceSearch.openDetail(item.mediaKey, item.raw)
    onOpenVersion(item.toVersionRoute())
}

private fun SourceHitItemUi.toVersionRoute() = MobileRoute.Version(
    kind = "source",
    id = id,
    title = title,
    detailKey = detailKey,
    configId = mediaKey.configId,
    siteKey = mediaKey.siteKey,
    itemId = mediaKey.itemId,
)

@Composable
private fun SyncSourcesSearchScroll(scrollInput: SourceSearchScrollInput, listState: LazyStaggeredGridState) {
    var previous by remember { mutableStateOf(scrollInput) }
    LaunchedEffect(scrollInput) {
        if (shouldResetSourceSearchScroll(previous, scrollInput)) {
            listState.scrollToItem(0)
            previous = scrollInput
        }
    }
}

@Composable
private fun SourcesSearchScaffold(
    sourceState: SourceSearchState,
    buckets: SourceSearchBuckets,
    listState: LazyStaggeredGridState,
    inputQuery: String,
    filters: SourceSearchFilters,
    onInputChange: (String) -> Unit,
    onBack: () -> Unit,
    onSubmitSearch: (String) -> Unit,
    onCancelSearch: () -> Unit,
    onRetrySite: (String) -> Unit,
    onSelectItem: (SourceHitItemUi) -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isScrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 }
    }
    val hasEnabledSearchable = remember(sourceState.pack["sites"]) {
        hasEnabledSearchableSites(sourceState.pack.items("sites"))
    }
    val topTitle = sourceState.rawQuery.ifBlank { inputQuery }.ifBlank { "找片源" }
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
        SubPageTopBar(title = topTitle, onBack = onBack, scrolled = isScrolled)
        Column(modifier = Modifier.weight(1f).fillMaxWidth().padding(start = sidebarInset)) {
            SourcesSearchInputRow(
                query = inputQuery,
                searching = sourceState.searching,
                onQueryChange = onInputChange,
                onSubmit = { onSubmitSearch(inputQuery) },
                onCancelSearch = onCancelSearch,
            )
            when {
                !buckets.packInstalled && !sourceState.searching -> SourcesPackMissingState(
                    title = "尚未安装点播源包",
                    description = "请前往「设置 → 点播源包」安装并启用源包，之后即可按作品名并发搜索各站片源。",
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
                !hasEnabledSearchable && !sourceState.searching && buckets.totalSites == 0 -> SourcesPackMissingState(
                    title = "尚未启用可搜索站点",
                    description = "当前源包没有已启用的可搜索站点，请前往源包设置开启站点后再试。",
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
                else -> SourcesSearchBody(
                    sourceState = sourceState,
                    buckets = buckets,
                    listState = listState,
                    inputQuery = inputQuery,
                    filters = filters,
                    onRetrySite = onRetrySite,
                    onSelectItem = onSelectItem,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SourcesSearchBody(
    sourceState: SourceSearchState,
    buckets: SourceSearchBuckets,
    listState: LazyStaggeredGridState,
    inputQuery: String,
    filters: SourceSearchFilters,
    onRetrySite: (String) -> Unit,
    onSelectItem: (SourceHitItemUi) -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isWideScreen = IrisLiquidTheme.windowSizeClass != LiquidWindowSizeClass.Compact
    val tier = filters.tier
    val selectedSiteKey = filters.siteKey
    val filtered = remember(buckets, tier) { buckets.forTier(tier) }
    val selectedSiteGroup = remember(filtered, selectedSiteKey) {
        selectedSiteKey?.let { key -> filtered.allSites.firstOrNull { it.siteKey == key } }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        SearchSectionHeader(
            title = "片源",
            actionLabel = "站点管理",
            onAction = { onOpenSettings("pack") },
            modifier = Modifier.padding(horizontal = IrisLiquidTheme.metrics.pageMargin, vertical = 2.dp),
        )
        SourcesProgressBanner(
            searching = sourceState.searching,
            buckets = buckets,
            activeQuery = sourceState.rawQuery.ifBlank { inputQuery },
        )
        if (buckets.totalSites > 0) {
            SourcesSiteFilterBar(
                allBuckets = buckets,
                selectedTier = tier,
                onSelectTier = filters::selectTier,
                selectedSiteKey = selectedSiteKey,
                onlyHits = filters.onlyHits,
                isWideScreen = isWideScreen,
                onToggleOnlyHits = {
                    filters.onlyHits = !filters.onlyHits
                    if (filters.onlyHits) filters.siteKey = null
                },
                onSelectSite = { filters.siteKey = it },
            )
        }
        if (filtered.totalSites == 0 && tier != null) {
            SourcesOnlyHitsEmptyCard(sourceState.searching, tier)
            return@Column
        }
        SourcesResultsList(
            filters = filters,
            listState = listState,
            buckets = filtered,
            selectedSiteGroup = selectedSiteGroup,
            onlyHits = filters.onlyHits,
            searching = sourceState.searching,
            onRetrySite = onRetrySite,
            onSelectItem = onSelectItem,
            modifier = Modifier.weight(1f),
        )
    }
}
private fun hasEnabledSearchableSites(sites: List<JsonObject>): Boolean {
    return sites.isEmpty() || sites.any { site ->
        val enabled = site.bool("enabled", site.child("irisMeta").bool("enabled", true))
        enabled && isSiteSearchable(site)
    }
}
