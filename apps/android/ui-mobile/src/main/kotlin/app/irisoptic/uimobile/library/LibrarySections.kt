package app.irisoptic.uimobile.library

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.LazyListThresholdLoadMoreEffect
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlin.math.roundToInt


internal fun LazyListScope.libraryHistorySection(
    items: List<LibraryHistoryItem>,
    query: String,
    hasMore: Boolean,
    pageMargin: Dp,
    imageWidthDp: Int,
    onQueryChange: (String) -> Unit,
    onResume: (LibraryHistoryItem) -> Unit,
    onRemove: (LibraryHistoryItem) -> Unit,
    onReSearch: (String) -> Unit,
    onOpenPackSettings: () -> Unit,
    onLoadMore: () -> Unit,
    onEmptyAction: () -> Unit,
    filtered: List<LibraryHistoryItem>,
    columns: Int,
    preview: Boolean,
) {
    if (preview && filtered.isEmpty()) return
    if (preview) {
        item(key = "section-history-header", contentType = "section-history-header") {
            Text(
                text = "最近观看",
                color = IrisLiquidTheme.colors.muted,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = pageMargin),
            )
        }
    }
    if (!preview && shouldShowLibraryInlineSearch(items.size)) {
        item(key = "section-history-search", contentType = "section-history-search") {
            LibraryInlineSearchField(
                query = query,
                placeholder = "筛选观看历史…",
                onQueryChange = onQueryChange,
            )
        }
    }
    if (filtered.isEmpty()) {
        item(key = "section-history-empty", contentType = "section-history-empty") {
            LiquidEmptyState(
                title = if (items.isEmpty()) "暂无观看历史" else "未找到匹配的历史记录",
                description = "播放过的影片会显示在这里，可从上次位置继续。",
                icon = LiquidIcons.History,
                actionLabel = if (items.isEmpty()) "找片观看" else "显示全部",
                onAction = if (items.isEmpty()) onEmptyAction else { -> onQueryChange("") },
            )
        }
        return
    }
    libraryRows(filtered, columns, pageMargin, "history", { it.id }, 16.dp) { record ->
        LibraryHistoryCard(
            item = record,
            onResume = { onResume(record) },
            onRemove = { onRemove(record) },
            imageWidthDp = imageWidthDp,
            onReSearch = { onReSearch(record.title) },
            onOpenPackSettings = onOpenPackSettings,
        )
    }
    if (hasMore && query.isBlank()) {
        item(key = "section-history-more", contentType = "section-history-more") {
            HistoryLoadMoreFooter(onLoadMore)
        }
    }
}

@Composable
private fun HistoryLoadMoreFooter(onLoadMore: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minWidth = 120.dp, minHeight = 40.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onLoadMore),
        ) {
            Text(
                text = "加载更多",
                color = IrisLiquidTheme.colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            )
        }
    }
}


internal fun LazyListScope.libraryWorksSection(
    items: List<LibraryWorkItem>,
    query: String,
    activeFilter: String,
    filterChoices: List<LibraryFilterChoice>,
    columns: Int,
    pageMargin: Dp,
    cardGap: Dp,
    onQueryChange: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onOpenDetail: (LibraryWorkItem) -> Unit,
    onRemoveFavorite: (LibraryWorkItem) -> Unit,
    onEmptyAction: () -> Unit,
    rows: List<List<LibraryWorkItem>>,
    preview: Boolean,
) {
    if (preview && rows.isEmpty()) return
    if (preview) item(key = "section-works-header", contentType = "section-works-header") {
        Text(
            text = "最近收藏",
            color = IrisLiquidTheme.colors.muted,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = pageMargin),
        )
    }
    if (!preview && shouldShowLibraryInlineSearch(items.size)) {
        item(key = "section-works-search", contentType = "section-works-search") {
            LibraryInlineSearchField(
                query = query,
                placeholder = "筛选作品收藏…",
                onQueryChange = onQueryChange,
            )
        }
    }
    if (!preview && items.isNotEmpty() && filterChoices.size > 1) {
        item(key = "section-works-filters", contentType = "section-works-filters") {
            FilterChipBar(
                items = filterChoices.map { FilterChipItem(it.id, it.label, selected = it.id == activeFilter) },
                onSelect = { onFilterChange(it.id) },
            )
        }
    }
    if (rows.isEmpty()) {
        item(key = "section-works-empty", contentType = "section-works-empty") {
            val isFiltered = query.isNotBlank() || activeFilter.isNotBlank()
            LiquidEmptyState(
                title = if (items.isEmpty() || !isFiltered) "暂无作品收藏" else "暂无符合条件的记录",
                description = if (isFiltered) "换个筛选条件，或查看全部记录。" else "在作品详情中收藏，稍后可从这里继续浏览。",
                icon = LiquidIcons.Heart,
                actionLabel = if (isFiltered) "显示全部" else "发现影片",
                onAction = if (isFiltered) {
                    {
                        onFilterChange("")
                        onQueryChange("")
                    }
                } else {
                    onEmptyAction
                },
            )
        }
        return
    }
    libraryRows(rows.flatten(), columns, pageMargin, "works", { it.sharedKey }, cardGap) { work ->
        LibraryWorkCard(work, { onOpenDetail(work) }, { onRemoveFavorite(work) }, Modifier.widthIn(max = 168.dp))
    }
}


internal fun LazyListScope.librarySourcesSection(
    items: List<LibrarySourceItem>,
    query: String,
    pageMargin: Dp,
    onQueryChange: (String) -> Unit,
    onOpenVersion: (LibrarySourceItem) -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenSettings: (String?) -> Unit,
    onRemoveFavorite: (LibrarySourceItem) -> Unit,
    onEmptyAction: () -> Unit,
    filtered: List<LibrarySourceItem>,
    columns: Int,
) {

    if (shouldShowLibraryInlineSearch(items.size)) {
        item(key = "section-sources-search", contentType = "section-sources-search") {
            LibraryInlineSearchField(
                query = query,
                placeholder = "筛选片源收藏…",
                onQueryChange = onQueryChange,
            )
        }
    }
    if (filtered.isEmpty()) {
        item(key = "section-sources-empty", contentType = "section-sources-empty") {
            LiquidEmptyState(
                title = if (items.isEmpty()) "暂无片源收藏" else "未找到匹配的片源",
                description = "在片源面板中收藏具体版本，方便下次选集。",
                icon = LiquidIcons.Collection,
                actionLabel = if (items.isEmpty()) "搜索作品" else "显示全部",
                onAction = if (items.isEmpty()) onEmptyAction else { -> onQueryChange("") },
            )
        }
        return
    }
    libraryRows(filtered, columns, pageMargin, "source", { it.id }) { source ->
        LibrarySourceRow(
            item = source,
            onOpenVersion = { onOpenVersion(source) },
            onReSearch = { onOpenSources(source.title) },
            onOpenPackSettings = { onOpenSettings("pack") },
            onRemoveFavorite = { onRemoveFavorite(source) },
        )
    }
}

internal fun librarySectionRowOffset(size: Int): Int = if (shouldShowLibraryInlineSearch(size)) 2 else 1

@Composable
internal fun LibraryHistoryListEffects(
    listState: LazyListState,
    firstRow: Int,
    history: List<LibraryHistoryItem>,
    columns: Int,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
) {
    val context = LocalContext.current
    val widthPx = with(LocalDensity.current) { historyImageWidth(columns).roundToPx() }
    val historyEnd = firstRow + (history.size + columns - 1) / columns
    repeat(columns) { column ->
        LazyListPrefetchAheadEffect(
            listState = listState,
            itemCount = historyEnd,
            resolveUrl = { history.getOrNull((it - firstRow) * columns + column)?.resolveHistoryArtwork(context) },
            usage = IrisImageUsage.LandscapeCard,
            targetWidthPx = widthPx,
            targetHeightPx = (widthPx * 9f / 16f).roundToInt(),
        )
    }
    val paging = remember(listState, historyEnd) { HistoryPageRequest() }
    val requestNextPage = { paging.request(onLoadMore) }
    LazyListThresholdLoadMoreEffect(
        listState = listState,
        itemCount = historyEnd,
        threshold = 8,
        enabled = canLoadMore && history.isNotEmpty(),
        onLoadMore = requestNextPage,
    )
    if (canLoadMore && history.isNotEmpty()) {
        LaunchedEffect(listState, historyEnd) {
            // The last visible index can already belong to the next section.
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                val first = visible.firstOrNull()?.index ?: return@snapshotFlow false
                val last = visible.last().index
                first < historyEnd && last >= historyEnd
            }.collect { spansHistoryEnd ->
                if (spansHistoryEnd) requestNextPage()
            }
        }
    }
}

private class HistoryPageRequest {
    private var requested = false

    fun request(loadMore: () -> Unit) {
        if (requested) return
        requested = true
        loadMore()
    }
}

@Composable
internal fun LibraryFavoriteListPrefetch(
    listState: LazyListState,
    firstWorkRow: Int,
    workRows: List<List<LibraryWorkItem>>,
    firstSourceRow: Int,
    sources: List<LibrarySourceItem>,
    columns: Int,
    rowColumns: Int,
) {
    val density = LocalDensity.current
    val aspect = PosterAspect.Portrait
    val widthPx = with(density) { aspect.defaultWidth(IrisLiquidTheme.metrics.viewportWidthDp).roundToPx() }
    if (workRows.isNotEmpty()) {
        repeat(columns) { column ->
            LazyListPrefetchAheadEffect(
                listState = listState,
                itemCount = firstWorkRow + workRows.size,
                prefetchCount = 2,
                resolveUrl = { index ->
                    workRows.getOrNull(index - firstWorkRow)?.getOrNull(column)?.let { it.posterUrl ?: it.backdropUrl }
                },
                usage = IrisImageUsage.PosterCard,
                targetWidthPx = widthPx,
                targetHeightPx = (widthPx / aspect.aspectRatio).roundToInt(),
            )
        }
    }
    if (sources.isNotEmpty()) repeat(rowColumns) { column ->
        LazyListPrefetchAheadEffect(
            listState = listState,
            itemCount = firstSourceRow + (sources.size + rowColumns - 1) / rowColumns,
            resolveUrl = { sources.getOrNull((it - firstSourceRow) * rowColumns + column)?.posterUrl },
            usage = IrisImageUsage.SmallThumb,
            targetWidthPx = with(density) { 52.dp.roundToPx() },
            targetHeightPx = with(density) { 72.dp.roundToPx() },
        )
    }
}

@Composable
internal fun historyImageWidth(columns: Int = 0): Dp {
    val metrics = IrisLiquidTheme.metrics
    val resolvedColumns = if (columns > 0) columns else historyColumns(metrics.viewportWidthDp.value.toInt())
    return metrics.viewportWidthDp / resolvedColumns
}

internal fun <T> LazyListScope.libraryRows(
    entries: List<T>, columns: Int, margin: Dp, id: String, key: (T) -> String,
    gap: Dp = 12.dp, card: @Composable (T) -> Unit,
) {
    items(entries.chunked(columns), key = { "$id-${key(it.first())}" }, contentType = { id }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(gap)) {
            row.forEach { entry -> Box(Modifier.weight(1f)) { card(entry) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
