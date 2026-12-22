package app.irisoptic.designsystem

import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.request.Disposable
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest

internal fun planPrefetchWindow(lastVisibleIndex: Int, itemCount: Int, prefetchCount: Int): IntRange {
    if (lastVisibleIndex !in 0 until itemCount || prefetchCount <= 0) return IntRange.EMPTY
    val first = lastVisibleIndex + 1
    return first until first + minOf(prefetchCount, itemCount - first)
}

internal fun shouldTriggerThresholdLoadMore(
    lastVisibleIndex: Int,
    itemCount: Int,
    threshold: Int,
    enabled: Boolean,
    lastTriggeredCount: Int?,
): Boolean = enabled && itemCount != lastTriggeredCount && lastVisibleIndex in 0 until itemCount &&
    itemCount - 1 - lastVisibleIndex <= threshold.coerceAtLeast(0)

@Composable
fun LazyListPrefetchAheadEffect(
    listState: LazyListState,
    itemCount: Int,
    prefetchCount: Int = 8,
    resolveUrl: (Int) -> String?,
    usage: IrisImageUsage = IrisImageUsage.PosterCard,
    targetWidthPx: Int = 500,
    targetHeightPx: Int = 0,
) {
    PrefetchAhead(listState, itemCount, prefetchCount, resolveUrl, usage, targetWidthPx, targetHeightPx) {
        Viewport(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, listState.isScrollInProgress)
    }
}

@Composable
fun LazyGridPrefetchAheadEffect(
    gridState: LazyGridState,
    itemCount: Int,
    prefetchCount: Int = 10,
    resolveUrl: (Int) -> String?,
    usage: IrisImageUsage = IrisImageUsage.PosterCard,
    targetWidthPx: Int = 500,
    targetHeightPx: Int = 0,
) {
    PrefetchAhead(gridState, itemCount, prefetchCount, resolveUrl, usage, targetWidthPx, targetHeightPx) {
        Viewport(gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, gridState.isScrollInProgress)
    }
}

@Composable
fun LazyStaggeredGridPrefetchAheadEffect(
    gridState: LazyStaggeredGridState,
    itemCount: Int,
    prefetchCount: Int = 10,
    resolveUrl: (Int) -> String?,
    usage: IrisImageUsage = IrisImageUsage.PosterCard,
    targetWidthPx: Int = 500,
    targetHeightPx: Int = 0,
) {
    PrefetchAhead(gridState, itemCount, prefetchCount, resolveUrl, usage, targetWidthPx, targetHeightPx) {
        Viewport(gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1, gridState.isScrollInProgress)
    }
}

private data class Viewport(val last: Int, val scrolling: Boolean)

internal class FlingGate {
    private var last = -1
    private var changedAt = 0L
    private var fast = false
    private var wasScrolling = false

    fun shouldPause(index: Int, scrolling: Boolean, now: Long): Boolean {
        if (!scrolling || last < 0 || index < 0) {
            fast = false
        } else if (index != last) {
            // More than 20 items/s. A grid can advance a full row in one layout.
            fast = now - changedAt < 50L * abs(index - last)
        }
        if (index != last || !wasScrolling) changedAt = now
        wasScrolling = scrolling
        last = index
        return fast
    }
}

@Composable
private fun PrefetchAhead(
    state: Any,
    itemCount: Int,
    prefetchCount: Int,
    resolveUrl: (Int) -> String?,
    usage: IrisImageUsage,
    width: Int,
    height: Int,
    viewport: () -> Viewport,
) {
    val context = LocalContext.current
    val resolver by rememberUpdatedState(resolveUrl)
    val count by rememberUpdatedState(itemCount)
    val ahead by rememberUpdatedState(prefetchCount)
    LaunchedEffect(context, state, usage, width, height) {
        val window = PrefetchWindow(context, usage, width, height)
        window.watch(viewport) { last ->
            window.urls(planPrefetchWindow(last, count, ahead), resolver)
        }
    }
}

private class PrefetchWindow(
    private val context: Context,
    private val usage: IrisImageUsage,
    private val width: Int,
    private val height: Int,
) {
    private val active = mutableMapOf<String, Disposable>()

    fun urls(indices: IntRange, resolve: (Int) -> String?): Set<String> =
        indices.mapNotNullTo(linkedSetOf()) { sizeTmdbUrl(resolve(it), usage, width) }

    suspend fun watch(viewport: () -> Viewport, resolve: (Int) -> Set<String>) {
        val gate = FlingGate()
        try {
            snapshotFlow(viewport).collectLatest { view ->
                if (gate.shouldPause(view.last, view.scrolling, SystemClock.uptimeMillis())) delay(100)
                snapshotFlow { resolve(view.last) }.collect { update(it) }
            }
        } finally {
            update(emptySet())
        }
    }

    private fun update(urls: Set<String>) {
        // Keep overlapping downloads alive as the window moves by one item.
        for (url in active.keys - urls) active.remove(url)?.dispose()
        for (url in urls - active.keys) {
            active[url] = IrisImagePrefetcher.prefetchImages(context, listOf(url), usage, width, height).single()
        }
    }
}

@Composable
fun LazyListThresholdLoadMoreEffect(
    listState: LazyListState,
    itemCount: Int,
    threshold: Int = 6,
    enabled: Boolean = true,
    onLoadMore: () -> Unit,
) {
    ThresholdLoadMore(listState, itemCount, threshold, enabled, onLoadMore) {
        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
    }
}

@Composable
fun LazyGridThresholdLoadMoreEffect(
    gridState: LazyGridState,
    itemCount: Int,
    threshold: Int = 8,
    enabled: Boolean = true,
    onLoadMore: () -> Unit,
) {
    ThresholdLoadMore(gridState, itemCount, threshold, enabled, onLoadMore) {
        gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
    }
}

@Composable
private fun ThresholdLoadMore(
    state: Any,
    itemCount: Int,
    threshold: Int,
    enabled: Boolean,
    onLoadMore: () -> Unit,
    lastIndex: () -> Int,
) {
    val loadMore by rememberUpdatedState(onLoadMore)
    val isEnabled by rememberUpdatedState(enabled)
    val distance by rememberUpdatedState(threshold)
    LaunchedEffect(state, itemCount) {
        var triggered: Int? = null
        snapshotFlow { Triple(lastIndex(), distance, isEnabled) }.collect { (last, limit, allowed) ->
            if (!shouldTriggerThresholdLoadMore(last, itemCount, limit, allowed, triggered)) return@collect
            triggered = itemCount
            loadMore()
        }
    }
}
