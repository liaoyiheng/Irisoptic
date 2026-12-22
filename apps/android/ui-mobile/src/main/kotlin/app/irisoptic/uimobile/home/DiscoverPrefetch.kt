package app.irisoptic.uimobile.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisImagePrefetcher
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.liquid.components.media.MediaShelfHeader
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropController
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

// Match PosterCard's request dimensions, including its explicit height in the Coil key.
@Composable
internal fun posterRequestSize(aspect: PosterAspect): IntSize {
    val width = aspect.defaultWidth(IrisLiquidTheme.metrics.viewportWidthDp)
    val pixels = with(LocalDensity.current) { width.roundToPx() }
    return IntSize(pixels, (pixels / aspect.aspectRatio).roundToInt())
}

internal val PosterAspect.imageUsage: IrisImageUsage
    get() = when (this) {
        PosterAspect.Portrait -> IrisImageUsage.PosterCard
        PosterAspect.LandscapeStill -> IrisImageUsage.LandscapeCard
        PosterAspect.LiveLandscape -> IrisImageUsage.LiveCover
    }

@Composable
internal fun DiscoverShelfPrefetch(
    shelves: List<DiscoveryShelfModel>,
    listState: LazyListState,
    headerCount: Int,
) {
    val context = LocalContext.current
    val size = posterRequestSize(PosterAspect.Portrait)
    val shelvesSignature = remember(shelves) { MobileCatalogMapper.idlePosterUrls(shelves) }
    LaunchedEffect(shelvesSignature, listState, context, size) {
        if (shelvesSignature.isEmpty()) return@LaunchedEffect
        delay(300)
        snapshotFlow { listState.isScrollInProgress }.first { !it }
        val requests = IrisImagePrefetcher.prefetchImages(
            context, shelvesSignature, IrisImageUsage.PosterCard, size.width, size.height,
        )
        try {
            awaitCancellation()
        } finally {
            requests.forEach { it.dispose() }
        }
    }
    LazyListPrefetchAheadEffect(
        listState = listState,
        itemCount = headerCount + 1 + shelves.size,
        prefetchCount = 2,
        resolveUrl = { index ->
            val slot = index - headerCount
            val shelfIndex = when (slot) {
                0 -> 0
                1 -> -1 // quick filters
                else -> slot - 1
            }
            shelves.getOrNull(shelfIndex)?.takeIf { it.aspect == PosterAspect.Portrait }
                ?.items?.firstOrNull()?.imageUrl
        },
        targetWidthPx = size.width,
        targetHeightPx = size.height,
    )
}

// MediaPosterShelf owns a private list state. Keep the scroll and prefetch observers on this row.
@Composable
internal fun DiscoverMediaShelf(
    shelf: DiscoveryShelfModel,
    onSeeAllClick: () -> Unit,
    onItemClick: (PosterCardModel) -> Unit,
    headerAccessory: (@Composable () -> Unit)? = null,
    inlineAccessory: (@Composable () -> Unit)? = null,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val isInlineWide = metrics.viewportWidthDp >= 1100.dp
    val belowHeaderAccessory = headerAccessory ?: inlineAccessory?.takeIf { !isInlineWide }
    val state = rememberLazyListState()
    val size = posterRequestSize(shelf.aspect)
    val controller = LocalLiquidBackdropController.current
    LaunchedEffect(state, controller) {
        if (controller == null) return@LaunchedEffect
        try {
            snapshotFlow { state.isScrollInProgress }.collect { controller.isFastScrolling = it }
        } finally {
            if (state.isScrollInProgress) controller.isFastScrolling = false
        }
    }
    LazyListPrefetchAheadEffect(
        listState = state,
        itemCount = shelf.items.size,
        resolveUrl = { shelf.items.getOrNull(it)?.imageUrl },
        usage = shelf.aspect.imageUsage,
        targetWidthPx = size.width,
        targetHeightPx = size.height,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MediaShelfHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            onSeeAllClick = onSeeAllClick,
            seeAllLabel = "查看全部",
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            listState = state,
            inlineAccessory = inlineAccessory.takeIf { isInlineWide },
        )
        if (belowHeaderAccessory != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            ) {
                belowHeaderAccessory()
            }
        }
        if (shelf.items.isEmpty()) {
            Text(
                text = "当天暂无放送",
                modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
                color = IrisLiquidTheme.colors.muted,
            )
        }
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        ) {
            items(shelf.items, key = { it.id }, contentType = { it.aspect }) { card ->
                PosterCard(item = card, onClick = { onItemClick(card) })
            }
        }
    }
}
