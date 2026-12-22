package app.irisoptic.uimobile.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.LazyGridPrefetchAheadEffect
import app.irisoptic.designsystem.LazyGridThresholdLoadMoreEffect
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.StatusView
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.uimobile.home.posterRequestSize

internal fun resolveExploreGridColumns(sizeClass: LiquidWindowSizeClass): Int = when (sizeClass) {
    LiquidWindowSizeClass.Compact -> 3
    LiquidWindowSizeClass.Medium -> 4
    LiquidWindowSizeClass.Expanded -> 5
}

@Composable
internal fun ExploreFilterGrid(
    items: List<ExploreCardItem>,
    status: StatusKind,
    errorMessage: String?,
    hasMore: Boolean,
    loadingMore: Boolean,
    gridState: LazyGridState,
    onCardClick: (ExploreCardItem) -> Unit,
    onLoadMore: () -> Unit,
    onResetFilters: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = resolveExploreGridColumns(IrisLiquidTheme.windowSizeClass)

    StatusView(
        kind = status,
        modifier = modifier.fillMaxSize(),
        loadingContent = {
            ExploreGridSkeleton(columns = columns, modifier = Modifier.fillMaxSize())
        },
        emptyContent = {
            LiquidEmptyState(
                title = "没有符合这些条件的作品。",
                description = "尝试放宽筛选条件或重置为全部作品。",
                icon = LiquidIcons.Filter,
                actionLabel = "重置筛选",
                onAction = onResetFilters,
                modifier = Modifier.fillMaxSize(),
            )
        },
        errorContent = {
            LiquidErrorState(
                title = "加载作品失败",
                description = errorMessage ?: "请检查网络或资料源设置后重试。",
                retryLabel = "重试",
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize(),
            )
        },
    ) {
        val size = posterRequestSize(PosterAspect.Portrait)
        LazyGridPrefetchAheadEffect(
            gridState, items.size,
            resolveUrl = { items.getOrNull(it)?.card?.imageUrl },
            targetWidthPx = size.width,
            targetHeightPx = size.height,
        )
        LazyGridThresholdLoadMoreEffect(
            gridState, items.size, threshold = 6,
            enabled = hasMore && !loadingMore,
            onLoadMore = onLoadMore,
        )
        ExplorePosterGrid(items, gridState, columns, hasMore, loadingMore, onCardClick, onLoadMore)
    }
}

@Composable
private fun ExplorePosterGrid(
    items: List<ExploreCardItem>,
    gridState: LazyGridState,
    columns: Int,
    hasMore: Boolean,
    loadingMore: Boolean,
    onCardClick: (ExploreCardItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = metrics.pageMargin,
            end = metrics.pageMargin,
            top = 8.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(items = items, key = { it.id }, contentType = { "poster" }) { item ->
            PosterCard(
                item = item.card,
                onClick = { onCardClick(item) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (hasMore) {
            item(key = "load_more_footer", contentType = "footer", span = { GridItemSpan(maxLineSpan) }) {
                ExploreLoadMoreFooter(loading = loadingMore, onLoadMore = onLoadMore)
            }
        }
    }
}

@Composable
internal fun ExploreGridSkeleton(
    columns: Int,
    modifier: Modifier = Modifier,
) = ProvideLiquidSkeletonPhase {
    val metrics = IrisLiquidTheme.metrics
    val cardShape = remember(metrics.cardCornerRadius) { RoundedCornerShape(metrics.cardCornerRadius) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        userScrollEnabled = false,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = metrics.pageMargin, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(columns * 3, key = { "skeleton-$it" }, contentType = { "skeleton" }) {
            Column(modifier = Modifier.fillMaxWidth()) {
                LiquidSkeletonBox(
                    shape = cardShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(PosterAspect.Portrait.aspectRatio),
                )
                Spacer(modifier = Modifier.height(7.dp))
                LiquidSkeletonBox(
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(14.dp),
                )
                Spacer(modifier = Modifier.height(5.dp))
                LiquidSkeletonBox(
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.56f)
                        .height(11.dp),
                )
            }
        }
    }
}

@Composable
private fun ExploreLoadMoreFooter(
    loading: Boolean,
    onLoadMore: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minWidth = 140.dp, minHeight = metrics.minTouchTarget)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    enabled = !loading,
                    role = Role.Button,
                    onClick = onLoadMore,
                ),
        ) {
            Text(
                text = if (loading) "正在加载…" else "显示更多",
                color = if (loading) colors.muted else colors.fg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }
    }
}
