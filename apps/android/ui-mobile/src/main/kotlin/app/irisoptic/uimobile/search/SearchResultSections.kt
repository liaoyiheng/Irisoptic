package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.media.MediaShelfHeader
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropController
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun SearchResultsBody(
    submittedQuery: String,
    listState: LazyStaggeredGridState,
    searchingCatalog: Boolean,
    searchingSources: Boolean,
    groups: CatalogSearchGroups,
    sourceBuckets: SourceSearchBuckets,
    filters: SourceSearchFilters,
    onOpenDetail: (SearchMediaHitUi) -> Unit,
    onOpenPerson: (SearchPersonHitUi) -> Unit,
    onOpenSources: (String, String?) -> Unit,
    onRetrySite: (String) -> Unit,
    focusSources: Boolean,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
    onOpenSettings: ((String?) -> Unit)? = null,
) {
    val query = normalizeSourceQuery(submittedQuery)
    val metrics = IrisLiquidTheme.metrics
    val contentWidth = (metrics.viewportWidthDp - LocalSidebarContentInsetDp.current - metrics.pageMargin * 2)
        .value.coerceAtLeast(0f)
    val people = remember(groups.personHits) { personSections(groups.personHits) }
    val catalogCount = listOf(groups.movieHits, groups.tvHits, groups.animeHits).count { it.isNotEmpty() }
    val sourceIndex = 1 + catalogCount + people.size + if (groups.isEmpty) 1 else 0
    val scope = rememberCoroutineScope()
    val jump: () -> Unit = { scope.launch { listState.animateScrollToItem(sourceIndex) } }
    val columns = sourceColumns(contentWidth)
    val hasSourceTask = searchingSources || sourceBuckets.totalSites > 0
    LaunchedEffect(query, focusSources, searchingCatalog) {
        if (focusSources) kotlinx.coroutines.delay(100)
        if (!searchingCatalog && SearchTabSessionMemory.shouldConsumeFocusSources(query, focusSources)) {
            listState.animateScrollToItem(sourceIndex)
        }
    }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalItemSpacing = 14.dp,
        state = listState,
        contentPadding = PaddingValues(start = metrics.pageMargin, end = metrics.pageMargin,
            top = 6.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),

        modifier = modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        item(span = StaggeredGridItemSpan.FullLine, key = "catalog-header") {
            CatalogSectionHeader(
                showJump = hasSourceTask,
                searchingSources = searchingSources,
                totalSites = sourceBuckets.totalSites,
                hitCount = sourceBuckets.totalHitItems,
                onJump = jump,
            )
        }
        if (groups.isEmpty) item(span = StaggeredGridItemSpan.FullLine, key = "catalog-status") {
            if (searchingCatalog) LiquidShelfSkeleton(aspect = PosterAspect.Portrait, itemCount = 4)
            else Text("暂无相关作品或人物", Modifier, color = IrisLiquidTheme.colors.muted)
        }
        catalogMediaShelfItem("movies-shelf", "电影", groups.movieHits, onOpenDetail)
        catalogMediaShelfItem("tv-shelf", "剧集", groups.tvHits, onOpenDetail)
        catalogMediaShelfItem("anime-shelf", "动画", groups.animeHits, onOpenDetail)
        people.forEach { (title, entries) ->
            item(span = StaggeredGridItemSpan.FullLine, key = title) { PeopleGrid(title, entries, onOpenPerson) }
        }
        item(span = StaggeredGridItemSpan.FullLine, key = "source-header") {
            SourceHeader(sourceBuckets, query, searchingSources, filters, columns, onOpenSources, onOpenSettings)
        }
        inlineSources(query, sourceBuckets.forTier(filters.tier), filters, searchingSources, onRetrySite, onOpenSources)
    }
}

@Composable
private fun CatalogSectionHeader(
    showJump: Boolean,
    searchingSources: Boolean,
    totalSites: Int,
    hitCount: Int,
    onJump: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("作品", color = colors.fg, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        if (showJump) {
            JumpToSources(searchingSources, totalSites, hitCount, onJump)
        }
    }
}

@Composable
private fun SourceHeader(
    buckets: SourceSearchBuckets,
    query: String,
    searching: Boolean,
    state: SourceSearchFilters,
    columns: Int,
    openSources: (String, String?) -> Unit,
    openSettings: ((String?) -> Unit)?,
) {
    val colors = IrisLiquidTheme.colors
    val openAll = { openSources(query, null) }
    val openPack = { openSettings?.invoke("pack") ?: openAll() }
    Column {
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("片源", color = colors.fg, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (buckets.totalSites > 0) {
                Text(
                    text = "查看全部",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = openAll)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            Text(
                text = "站点管理",
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .tactilePress(
                        scale = TactilePressScale.Pill,
                        role = Role.Button,
                        onClick = openPack,
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        SourcesProgressBanner(searching, buckets, query, inset = false)
        if (buckets.totalSites > 0) SourcesSiteFilterBar(
            buckets, state.siteKey, state.onlyHits, columns > 1,
            selectedTier = state.tier,
            onSelectTier = state::selectTier,
            onToggleOnlyHits = { state.onlyHits = !state.onlyHits; state.siteKey = null },
            onSelectSite = { state.siteKey = it }, inset = false,
        )
    }
}

@Composable
private fun JumpToSources(searching: Boolean, totalSites: Int, count: Int, jump: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val label = formatJumpToSourcesLabel(searching, totalSites, count)
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(colors.accentSoft, CircleShape)
            .border(1.dp, colors.accent.copy(alpha = 0.28f), CircleShape)
            .tactilePress(role = Role.Button, onClick = jump)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (searching) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(colors.accent))
        }
        Text(label, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun LazyStaggeredGridScope.inlineSources(
    query: String, buckets: SourceSearchBuckets, state: SourceSearchFilters, searching: Boolean,
    retry: (String) -> Unit, open: (String, String?) -> Unit,
) {
    if (state.tier != null && buckets.totalSites == 0) {
        item(span = StaggeredGridItemSpan.FullLine, key = "empty-tier") {
            SourcesOnlyHitsEmptyCard(searching, state.tier)
        }
        return
    }
    val selected = state.siteKey?.let { key -> buckets.allSites.firstOrNull { it.siteKey == key } }
    if (selected != null) {
        item(span = StaggeredGridItemSpan.FullLine, key = "single-" + selected.siteKey) {
            InlineSite(selected, state, retry, query, open, full = true)
        }
        return
    }
    sourceOverview(SourceOverview(buckets), state.showOther, { state.showOther = !state.showOther }) {
        InlineSite(it, state, retry, query, open)
    }
    if (state.onlyHits && buckets.hits.isEmpty() && buckets.pending.isEmpty()) {
        item(span = StaggeredGridItemSpan.FullLine, key = "no-hit") { SourcesOnlyHitsEmptyCard(false) }
    }
    if (!state.onlyHits && buckets.failed.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine, key = "failures") {
        SourceFailedSitesCard(buckets.failed, retry)
    }
    if (!state.onlyHits && buckets.empty.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine, key = "empty-sites") {
        SourceEmptySitesSection(buckets.empty, buckets.allEmpty, state.emptyExpanded) {
            state.emptyExpanded = !state.emptyExpanded
        }
    }
    if (!searching && buckets.totalSites == 0 && !state.onlyHits) item(span = StaggeredGridItemSpan.FullLine, key = "no-sites") {
        Text("暂无可搜索站点", Modifier, color = IrisLiquidTheme.colors.muted)
    }
}

@Composable
private fun InlineSite(
    group: SourceSiteGroupUi, state: SourceSearchFilters, retry: (String) -> Unit, query: String, open: (String, String?) -> Unit,
    full: Boolean = false,
) {
    val key = group.siteKey
    SourceSiteCard(
        group = group, expanded = key in state.expanded, weakExpanded = key in state.weak, full = full,
        onToggleExpand = { state.toggleExpanded(key) },
        onToggleWeakExpand = { state.toggleWeak(key) },
        onRetry = { retry(key) },
        onSelectItem = { hit ->
            InlineSourceSelection.select(query, hit.mediaKey)
            open(query, key)
        },
    )
}

private fun LazyStaggeredGridScope.catalogMediaShelfItem(
    key: String,
    title: String,
    hits: List<SearchMediaHitUi>,
    onOpenDetail: (SearchMediaHitUi) -> Unit,
) {
    if (hits.isEmpty()) return
    item(span = StaggeredGridItemSpan.FullLine, key = key, contentType = "media-shelf") {
        SearchMediaShelf(title, hits, onOpenDetail, inset = false)
    }
}

@Composable
internal fun SearchMediaShelf(
    title: String,
    hits: List<SearchMediaHitUi>,
    onOpenDetail: (SearchMediaHitUi) -> Unit,
    inset: Boolean = true,
) {
    val metrics = IrisLiquidTheme.metrics
    val state = rememberLazyListState()
    val open: (SearchMediaHitUi) -> () -> Unit = { { onOpenDetail(it) } }
    val aspect = PosterAspect.Portrait
    val width = (metrics.viewportWidthDp * 0.38f).coerceIn(144.dp, 166.dp)
    val widthPx = with(LocalDensity.current) { width.roundToPx() }
    val backdrop = LocalLiquidBackdropController.current
    LaunchedEffect(state, backdrop) {
        if (backdrop == null) return@LaunchedEffect
        try {
            snapshotFlow { state.isScrollInProgress }.collect { backdrop.isFastScrolling = it }
        } finally {
            if (state.isScrollInProgress) backdrop.isFastScrolling = false
        }
    }
    LazyListPrefetchAheadEffect(
        listState = state,
        itemCount = hits.size,
        resolveUrl = { hits.getOrNull(it)?.posterCard?.imageUrl },
        usage = IrisImageUsage.PosterCard,
        targetWidthPx = widthPx,
        targetHeightPx = (widthPx / aspect.aspectRatio).roundToInt(),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MediaShelfHeader(title, null, null, "", Modifier.fillMaxWidth().padding(horizontal = if (inset) metrics.pageMargin else 0.dp), state)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = if (inset) metrics.pageMargin else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        ) {
            items(hits, key = { it.posterCard.sharedKey }, contentType = { "media-poster" }) { hit ->
                PosterCard(item = hit.posterCard, onClick = open(hit), width = width)
            }
        }
    }
}

@Composable
private fun PeopleGrid(title: String, people: List<SearchPersonHitUi>, open: (SearchPersonHitUi) -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    val cell: @Composable (SearchPersonHitUi) -> Unit = { person -> PersonAvatarCard(person) { open(person) } }
    val columns = ((metrics.viewportWidthDp - metrics.pageMargin * 2).value / 96f).toInt().coerceIn(2, 8)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SearchSectionHeader(title)
        for (first in people.indices step columns) {
            val row = people.subList(first, minOf(first + columns, people.size))
            FixedCellRow(row, columns, cell)
        }
    }
}

@Composable
private fun PersonAvatarCard(
    person: SearchPersonHitUi,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    var loadFailed by remember(person.avatarUrl) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(84.dp)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .irisSharedElement(person.sharedKey)
                .clip(CircleShape)
                .background(colors.grouped)
                .border(1.dp, colors.hairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (!person.avatarUrl.isNullOrBlank() && !loadFailed) {
                val request = remember(person.avatarUrl, context) {
                    buildIrisImageRequest(
                        context = context,
                        url = person.avatarUrl,
                        usage = IrisImageUsage.Avatar,
                    )
                }
                AsyncImage(
                    model = request,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    onError = { loadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(text = person.name.take(1).uppercase(), color = colors.fg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(
            text = person.name,
            color = colors.fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (!person.subtitle.isNullOrBlank()) {
            Text(
                text = person.subtitle,
                color = colors.muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal class SourceOverview(buckets: SourceSearchBuckets) {
    private val domains = buckets.hits.partition { it.tier != null || !it.isSupplemental() }
    val main = domains.first
    val other = domains.second
    val pending = buckets.pending
}

internal fun LazyStaggeredGridScope.sourceOverview(
    overview: SourceOverview,
    showOther: Boolean,
    toggle: () -> Unit,
    card: @Composable (SourceSiteGroupUi) -> Unit,
) {
    overview.main.groupBy { it.tierOrder }.forEach { (tier, sites) ->
        item(key = "tier-$tier", span = StaggeredGridItemSpan.FullLine) {
            Text(sourceTierLabel(tier), color = IrisLiquidTheme.colors.fg, fontWeight = FontWeight.Bold)
        }
        items(sites, key = { "hit-" + it.siteKey }) { card(it) }
    }
    if (shouldCollapsePendingSites(overview.pending.size)) {
        item(key = "pending-summary", span = StaggeredGridItemSpan.FullLine) {
            SourcePendingSummaryCard(overview.pending)
        }
    } else {
        items(overview.pending, key = { "pending-" + it.siteKey }) { card(it) }
    }
    if (overview.other.isEmpty()) return
    item(key = "other-sites", span = StaggeredGridItemSpan.FullLine) {
        SourceExpandFooterRow(
            label = (if (showOther) "收起" else "") + "其他非影视结果（" + overview.other.size + " 站）",
            accent = false, onClick = toggle,
        )
    }
    if (showOther) items(overview.other, key = { "other-" + it.siteKey }) { card(it) }
}
