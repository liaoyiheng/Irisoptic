package app.irisoptic.uimobile.live

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.LazyListThresholdLoadMoreEffect
import app.irisoptic.featurestate.LivePresenter

internal const val MODE_RECOMMENDED = 0
internal const val MODE_CATEGORIES = 1
internal const val MODE_FOLLOWING = 2
internal const val MODE_SEARCH = 3

internal class LivePlazaFilters(
    mode: Int = MODE_RECOMMENDED,
    platformId: String = LivePlatforms.All.id,
    categoryId: String = "",
    query: String = "",
    searchScope: Int = 0,
    page: Int = 1,
    requestedAtSize: Int = 0,
) {
    var mode by mutableIntStateOf(mode)
        private set
    var platformId by mutableStateOf(platformId)
        private set
    var categoryId by mutableStateOf(categoryId)
        private set
    var query by mutableStateOf(query)
    var searchScope by mutableIntStateOf(searchScope)

    private var page by mutableIntStateOf(page)
    private var requestedAtSize by mutableIntStateOf(requestedAtSize)
    var revision by mutableIntStateOf(0)
        private set

    private fun resetPages() {
        page = 1
        requestedAtSize = 0
        revision++
    }

    fun reload(presenter: LivePresenter) {
        resetPages()
        when {
            platformId == LivePlatforms.All.id -> presenter.loadHome(autoplay = false)
            categoryId.isNotEmpty() && presenter.state.value.platform == platformId -> presenter.browseCategory(categoryId)
            else -> {
                categoryId = ""
                presenter.browsePlatform(platformId)
            }
        }
    }

    fun selectMode(next: Int, listState: LazyListState, presenter: LivePresenter) {
        if (next == mode) return
        listState.requestScrollToItem(0)
        mode = next
        if (next == MODE_CATEGORIES && platformId == LivePlatforms.All.id) {
            platformId = LivePlatforms.Bilibili.id
            reload(presenter)
        } else if (next == MODE_RECOMMENDED && categoryId.isNotEmpty()) {
            categoryId = ""
            resetPages()
            presenter.loadRecommended(platformId)
        }
    }

    fun selectPlatform(next: String, listState: LazyListState, presenter: LivePresenter, loadedPlatform: String?) {
        if (next == platformId && categoryId.isEmpty() && (loadedPlatform ?: LivePlatforms.All.id) == next) return
        listState.requestScrollToItem(0)
        platformId = next
        categoryId = ""
        reload(presenter)
    }

    fun selectCategory(next: String, listState: LazyListState, presenter: LivePresenter) {
        if (next == categoryId) return
        listState.requestScrollToItem(0)
        categoryId = next
        resetPages()
        if (next.isNotBlank()) presenter.browseCategory(next) else presenter.loadRecommended(platformId)
    }

    fun canAppend(count: Int): Boolean = count > requestedAtSize &&
        (mode == MODE_RECOMMENDED || (mode == MODE_CATEGORIES && categoryId.isNotBlank()))

    fun append(presenter: LivePresenter, count: Int) {
        val state = presenter.state.value
        if (!canAppend(count) || (state.platform ?: LivePlatforms.All.id) != platformId) return
        val nextPage = nextLivePage(page, state.loadingMore, state.loadingRooms) ?: return
        requestedAtSize = count
        page = nextPage
        when {
            mode == MODE_CATEGORIES -> presenter.browseCategory(categoryId, page = nextPage, append = true)
            platformId == LivePlatforms.All.id -> presenter.loadHome(autoplay = false, page = nextPage, append = true)
            else -> presenter.loadRecommended(platformId, page = nextPage, append = true)
        }
    }

    companion object {
        val Saver = listSaver<LivePlazaFilters, Any>(
            save = { listOf(it.mode, it.platformId, it.categoryId, it.query, it.searchScope, it.page, it.requestedAtSize) },
            restore = { LivePlazaFilters(it[0] as Int, it[1] as String, it[2] as String, it[3] as String, it[4] as Int, it[5] as Int, it[6] as Int) },
        )
    }
}

internal fun nextLivePage(page: Int, loadingMore: Boolean, loadingRooms: Boolean = false): Int? =
    if (loadingMore || loadingRooms || page !in 1 until Int.MAX_VALUE) null else page + 1

@Composable
internal fun liveCoverSize(): IntSize {
    val configuration = LocalConfiguration.current
    return with(LocalDensity.current) {
        IntSize(configuration.screenWidthDp.dp.roundToPx(), liveHeroHeight(configuration.screenWidthDp.dp, configuration.screenHeightDp.dp).roundToPx())
    }
}

@Composable
internal fun LivePlazaPagingEffects(
    listState: LazyListState,
    filters: LivePlazaFilters,
    rooms: List<LiveRoomUi>,
    columns: Int,
    presenter: LivePresenter,
    loadingRooms: Boolean,
    loadingMore: Boolean,
) {
    if (rooms.isEmpty()) return
    if (filters.mode != MODE_RECOMMENDED && !(filters.mode == MODE_CATEGORIES && filters.categoryId.isNotEmpty())) return
    val total by remember(listState) { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    // Both modes end with rows of 2–4 cards. Shelves and the hero are variable-length prefixes.
    val firstRow = total - (rooms.size + columns - 1) / columns
    val size = liveCoverSize()
    repeat(columns) { column ->
        LazyListPrefetchAheadEffect(
            listState, total, prefetchCount = 3,
            resolveUrl = { row -> rooms.getOrNull((row - firstRow) * columns + column)?.coverUrl },
            usage = IrisImageUsage.LiveCover,
            targetWidthPx = size.width,
            targetHeightPx = size.height,
        )
    }
    // Reset the threshold latch for equal-sized replacement feeds and partially filled last rows.
    key(filters.revision, filters.mode, rooms.size) {
        LazyListThresholdLoadMoreEffect(
            listState, total, threshold = 3,
            enabled = !loadingRooms && !loadingMore && filters.canAppend(rooms.size),
        ) { filters.append(presenter, rooms.size) }
    }
}
