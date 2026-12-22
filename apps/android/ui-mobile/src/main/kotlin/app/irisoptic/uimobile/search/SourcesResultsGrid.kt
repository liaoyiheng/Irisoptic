package app.irisoptic.uimobile.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyStaggeredGridPrefetchAheadEffect
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
private fun SourcesPosterPrefetch(listState: LazyStaggeredGridState, hits: List<SourceSiteGroupUi>) {
    val density = LocalDensity.current
    repeat(2) { posterIndex ->
        LazyStaggeredGridPrefetchAheadEffect(
            gridState = listState,
            itemCount = hits.size + 1,
            prefetchCount = 3,
            resolveUrl = { hits.getOrNull(it - 1)?.items?.getOrNull(posterIndex)?.posterUrl },
            usage = IrisImageUsage.SmallThumb,
            targetWidthPx = with(density) { 35.dp.roundToPx() },
            targetHeightPx = with(density) { 52.5.dp.roundToPx() },
        )
    }
}

@Composable
internal fun SourcesResultsList(
    filters: SourceSearchFilters,
    listState: LazyStaggeredGridState,
    buckets: SourceSearchBuckets,
    selectedSiteGroup: SourceSiteGroupUi?,
    onlyHits: Boolean,
    searching: Boolean,
    onRetrySite: (String) -> Unit,
    onSelectItem: (SourceHitItemUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val contentWidth = (metrics.viewportWidthDp - LocalSidebarContentInsetDp.current - metrics.pageMargin * 2)
        .value.coerceAtLeast(0f)
    val columns = sourceColumns(contentWidth)
    val overview = remember(buckets) { SourceOverview(buckets) }
    if (selectedSiteGroup == null) SourcesPosterPrefetch(listState, overview.main)
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalItemSpacing = 14.dp,
        state = listState,
        contentPadding = PaddingValues(
            start = metrics.pageMargin,
            end = metrics.pageMargin,
            top = 0.dp,
            bottom = 36.dp,
        ),
        modifier = modifier.navigationBarsPadding(),
    ) {
        // Permanent slot-0 anchor prevents scroll jumps when filters or streaming states change.
        item(span = StaggeredGridItemSpan.FullLine, key = "sources-header-anchor", contentType = "sources-header-anchor") {
            Spacer(modifier = Modifier.height(0.dp))
        }
        if (selectedSiteGroup != null) {
            val toggleWeak = { filters.toggleWeak(selectedSiteGroup.siteKey) }
            val retry = { onRetrySite(selectedSiteGroup.siteKey) }
            val noToggle: () -> Unit = {}
            item(span = StaggeredGridItemSpan.FullLine, key = "single-${selectedSiteGroup.siteKey}", contentType = "source-site") {
                SourceSiteCard(
                    group = selectedSiteGroup,
                    expanded = true,
                    weakExpanded = selectedSiteGroup.siteKey in filters.weak,
                    full = true,
                    onToggleExpand = noToggle,
                    onToggleWeakExpand = toggleWeak,
                    onRetry = retry,
                    onSelectItem = onSelectItem,
                )
            }
            return@LazyVerticalStaggeredGrid
        }
        sourceOverview(overview, filters.showOther, { filters.showOther = !filters.showOther }) { site ->
            SourceSiteCard(
                group = site,
                expanded = site.siteKey in filters.expanded,
                weakExpanded = site.siteKey in filters.weak,
                full = false,
                onToggleExpand = { filters.toggleExpanded(site.siteKey) },
                onToggleWeakExpand = { filters.toggleWeak(site.siteKey) },
                onRetry = { onRetrySite(site.siteKey) },
                onSelectItem = onSelectItem,
            )
        }
        sourcesSecondaryStatusItems(
            buckets, onlyHits, searching, filters.emptyExpanded,
            { filters.emptyExpanded = !filters.emptyExpanded }, onRetrySite,
        )
    }
}

private fun LazyStaggeredGridScope.sourcesSecondaryStatusItems(
    buckets: SourceSearchBuckets,
    onlyHits: Boolean,
    searching: Boolean,
    emptyGroupExpanded: Boolean,
    onToggleEmptyExpand: () -> Unit,
    onRetrySite: (String) -> Unit,
) {
    if (onlyHits && buckets.hits.isEmpty() && buckets.pending.isEmpty() && buckets.totalSites > 0) {
        item(span = StaggeredGridItemSpan.FullLine, key = "only-hits-empty", contentType = "only-hits-empty") {
            SourcesOnlyHitsEmptyCard(hasPending = buckets.pending.isNotEmpty())
        }
    }
    if (!onlyHits && buckets.failed.isNotEmpty()) {
        item(span = StaggeredGridItemSpan.FullLine, key = "failed-group", contentType = "failed-group") {
            SourceFailedSitesCard(failed = buckets.failed, onRetrySite = onRetrySite)
        }
    }
    if (!onlyHits && buckets.empty.isNotEmpty()) {
        item(span = StaggeredGridItemSpan.FullLine, key = "empty-group", contentType = "empty-group") {
            SourceEmptySitesSection(
                emptySites = buckets.empty,
                allEmpty = buckets.allEmpty,
                expanded = emptyGroupExpanded,
                onToggleExpand = onToggleEmptyExpand,
            )
        }
    }
    if (buckets.totalSites == 0 && !searching) {
        item(span = StaggeredGridItemSpan.FullLine, key = "idle-prompt", contentType = "idle-prompt") {
            LiquidEmptyState(
                title = "输入作品名开始搜源",
                description = "系统会自动过滤年份括号等冗余信息，仅以纯作品名并发搜索已启用站点。",
                icon = LiquidIcons.Search,
            )
        }
    }
}
