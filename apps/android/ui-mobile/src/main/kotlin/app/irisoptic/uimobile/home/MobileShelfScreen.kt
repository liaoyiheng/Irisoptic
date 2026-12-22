package app.irisoptic.uimobile.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.LazyGridPrefetchAheadEffect
import app.irisoptic.designsystem.LazyGridThresholdLoadMoreEffect
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay

/**
 * Full-shelf multi-column adaptive grid screen (`MobileRoute.Shelf`).
 */
@Composable
fun MobileShelfScreen(
    route: MobileRoute.Shelf,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    modifier: Modifier = Modifier,
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val feed = rememberDiscoveryFeed(route.kind, catalog, model)
    val shelf = remember(route.shelfId, feed.shelves) { feed.shelves.firstOrNull { it.id == route.shelfId } }
    val pager = rememberShelfPager(route, model, shelf)
    val gridState = rememberLazyGridState()
    val scrolled by remember(gridState) {
        derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 12 }
    }

    Box(modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
        if (shelf == null || shelf.items.isEmpty()) {
            LiquidEmptyState(
                title = "该栏目暂无内容",
                description = "返回上一页刷新后再试。",
                actionLabel = "返回",
                onAction = onBack,
                modifier = Modifier.fillMaxSize().padding(start = LocalSidebarContentInsetDp.current),
            )
        } else {
            ShelfGrid(shelf, gridState, pager) { card ->
                val detail = MobileCatalogMapper.detailRoute(route.kind, card, feed.rawLookup[card.id])
                openDiscoveryDetail(model, feed, detail, onOpenDetail)
            }
        }
        SubPageTopBar(
            title = route.title.ifBlank { shelf?.title ?: "全部内容" },
            onBack = onBack,
            scrolled = scrolled,
        )
    }
}

private data class ShelfPager(
    val page: Int,
    val loading: Boolean,
    val hasMore: Boolean,
    val loadMore: () -> Unit,
)

@Composable
private fun rememberShelfPager(
    route: MobileRoute.Shelf,
    model: IrisAppViewModel,
    shelf: DiscoveryShelfModel?,
): ShelfPager {
    val id = route.shelfId
    val isTmdb = MobileCatalogMapper.isTmdbShelfKind(id)
    val error by model.container.error.collectAsStateWithLifecycle()
    // TMDB shelves normally only expose totalPages. Commit a page after the merged list grows.
    var page by rememberSaveable(id) { mutableIntStateOf(shelf?.page ?: 1) }
    var pendingSize by remember(id) { mutableIntStateOf(-1) }
    var errorAtStart by remember(id) { mutableStateOf(error) }
    val count = shelf?.items?.size ?: 0
    LaunchedEffect(id, model) {
        if (isTmdb && shelf == null) model.catalog.loadTmdbShelf(id, page = 1)
    }
    LaunchedEffect(id, count, pendingSize, error, shelf?.page) {
        if (pendingSize < 0) return@LaunchedEffect
        when {
            count > pendingSize -> page = maxOf(page + 1, shelf?.page ?: 1)
            error == null || error == errorAtStart -> delay(20_000)
        }
        pendingSize = -1
    }
    val hasMore = isTmdb && page < (shelf?.totalPages ?: 1)
    return ShelfPager(page, pendingSize >= 0, hasMore) {
        if (hasMore && pendingSize < 0) {
            pendingSize = count
            errorAtStart = error
            model.catalog.loadTmdbShelf(id, page + 1)
        }
    }
}

@Composable
private fun ShelfGrid(
    shelf: DiscoveryShelfModel,
    gridState: LazyGridState,
    pager: ShelfPager,
    onCardClick: (PosterCardModel) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val columns = resolveShelfColumnCount(IrisLiquidTheme.windowSizeClass, shelf.aspect)
    val size = posterRequestSize(shelf.aspect)
    LazyGridPrefetchAheadEffect(
        gridState, shelf.items.size,
        resolveUrl = { shelf.items.getOrNull(it)?.imageUrl },
        usage = shelf.aspect.imageUsage,
        targetWidthPx = size.width,
        targetHeightPx = size.height,
    )
    LazyGridThresholdLoadMoreEffect(
        gridState, shelf.items.size, threshold = 6,
        enabled = pager.hasMore && !pager.loading,
        onLoadMore = pager.loadMore,
    )
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = metrics.pageMargin + sidebarInset,
            end = metrics.pageMargin,
            top = 96.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(shelf.items, key = { it.id }, contentType = { it.aspect }) { card ->
            PosterCard(item = card, onClick = { onCardClick(card) }, modifier = Modifier.fillMaxWidth())
        }
        if (pager.hasMore) {
            item(key = "shelf-load-more", contentType = "footer", span = { GridItemSpan(maxLineSpan) }) {
                ShelfFooter(pager, shelf.totalPages)
            }
        }
    }
}

@Composable
private fun ShelfFooter(pager: ShelfPager, totalPages: Int) {
    val colors = IrisLiquidTheme.colors
    Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        LiquidGlassPill(
            modifier = Modifier.defaultMinSize(minWidth = 176.dp, minHeight = 44.dp)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    enabled = !pager.loading,
                    role = Role.Button,
                    onClick = pager.loadMore,
                ),
        ) {
            Text(
                text = if (pager.loading) "正在加载第 ${pager.page + 1} 页…" else "加载更多（第 ${pager.page} / $totalPages 页）",
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

internal fun resolveShelfColumnCount(
    sizeClass: LiquidWindowSizeClass,
    aspect: PosterAspect,
): Int = when (aspect) {
    PosterAspect.Portrait -> when (sizeClass) {
        LiquidWindowSizeClass.Compact -> 3
        LiquidWindowSizeClass.Medium -> 4
        LiquidWindowSizeClass.Expanded -> 5
    }

    PosterAspect.LandscapeStill,
    PosterAspect.LiveLandscape,
    -> when (sizeClass) {
        LiquidWindowSizeClass.Compact -> 2
        LiquidWindowSizeClass.Medium -> 3
        LiquidWindowSizeClass.Expanded -> 4
    }
}
