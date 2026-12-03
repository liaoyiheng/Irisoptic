package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.TMDB_DEFAULT_REGION
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiWatchHistoryRecord

private val ScoreRegex = Regex("(\\d+(?:\\.\\d+)?)")
private val PureScoreRegex = Regex("^\\s*(\\d\\.\\d|10(?:\\.0)?)\\s*分?\\s*$")
private val ExplicitScoreRegex = Regex("(?:评分\\s*)?(\\d(?:\\.\\d)?|10(?:\\.0)?)\\s*分")
private val YearRegex = Regex("(19|20)\\d{2}")

private data class TmdbHomeRailSpec(
    val key: String,
    val title: String,
    val items: List<FfiMediaCard>,
    val categoryId: String,
    val sortValue: String,
)

@Composable
fun MobileHomeScreen(
    state: IrisUiState,
    showCatalog: Boolean,
    onRefreshTmdbHome: () -> Unit,
    onRefreshTmdbCatalog: () -> Unit,
    onOpenTmdbDetailFromCard: (FfiMediaCard) -> Unit,
    onSearchFromTmdb: (String) -> Unit,
    onOpenTmdbCatalogPreset: (categoryId: String, sortValue: String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onUpdateFilter: (groupKey: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenHistoryTab: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = state.darkTheme,
    onToggleTheme: () -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    onResumeHistory: (FfiWatchHistoryRecord) -> Unit = {},
    onToggleFavoriteHero: ((FfiMediaCard) -> Unit)? = null,
    onOpenCatalog: (() -> Unit)? = null,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    if (showCatalog) {
        var localSort by rememberSaveable(IrisUiState.CATALOG_SITE_KEY, state.selectedCategoryId) {
            mutableStateOf(MobileLocalCatalogSort.Default)
        }
        MobileCatalogFilterLayer(
            state = state,
            onUpdateFilter = onUpdateFilter,
            modifier = modifier.fillMaxSize(),
            localSort = localSort,
            onSelectLocalSort = { localSort = it },
        ) { onOpenFilter, openFilter ->
            MobileCatalogGrid(
                state = state,
                localSort = localSort,
                bottomPadding = navBottom + 96.dp,
                onResetLocalSort = { localSort = MobileLocalCatalogSort.Default },
                onSelectCategory = onSelectCategory,
                onClearFilters = onClearFilters,
                onLoadMoreCatalog = onLoadMoreCatalog,
                onOpenTmdbDetailFromCard = onOpenTmdbDetailFromCard,
                onRefreshTmdbCatalog = onRefreshTmdbCatalog,
                onOpenSettings = onOpenSettings,
                onOpenFilter = onOpenFilter,
                openFilter = openFilter,
            )
        }
        return
    }

    val isTmdbMode = state.homeRecommendMode == IrisUiState.HOME_MODE_TMDB
    val missingKey = isTmdbMode && (state.tmdbMissingKey || !state.tmdbConfig.isConfigured)
    val heroCandidates = remember(state.tmdbHomeFeed.hero, isTmdbMode, missingKey) {
        if (isTmdbMode && !missingKey) {
            state.tmdbHomeFeed.hero.asSequence().filterNot { it.isFolder }.distinctBy { it.mediaKey }.take(6).toList()
        } else {
            emptyList()
        }
    }
    val heroCategories = remember(state.siteHome?.categories) {
        state.siteHome?.categories.orEmpty().map { it.id to it.name }
    }
    val railSpecs = remember(state.tmdbHomeFeed) {
        listOf(
            TmdbHomeRailSpec("trending", "本周热门趋势", state.tmdbHomeFeed.trending, "movie", "popularity.desc"),
            TmdbHomeRailSpec("now_playing", "院线正在热映", state.tmdbHomeFeed.nowPlaying, "movie", "release_date.desc"),
            TmdbHomeRailSpec("on_the_air", "热播剧集", state.tmdbHomeFeed.onTheAir, "tv", "popularity.desc"),
            TmdbHomeRailSpec("top_rated", "口碑高分典藏", state.tmdbHomeFeed.topRated, "movie", "vote_average.desc"),
            TmdbHomeRailSpec("upcoming", "即将上映", state.tmdbHomeFeed.upcoming, "movie", "release_date.desc"),
        ).filter { it.items.isNotEmpty() }
    }
    val gridState = rememberLazyGridState()

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = gridState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = navBottom + 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "home_hero", contentType = "home_hero", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fullBleedHorizontal(16.dp)) {
                MobileCinemaStage(
                    candidates = heroCandidates,
                    categories = heroCategories,
                    selectedCategoryId = null,
                    onSelectCategory = { catId -> onOpenTmdbCatalogPreset(catId, "") },
                    siteName = state.activeConfig?.name ?: "多仓站源",
                    siteHealthy = state.coreReady && state.activeSites.any { it.enabled },
                    kenBurnsPaused = state.activePlayback != null,
                    darkTheme = darkTheme,
                    onToggleTheme = onToggleTheme,
                    categoryHint = "TMDB 放映室",
                    favorites = state.favorites,
                    onOpenSourceSheet = onOpenSourceSheet,
                    onOpenSearch = onOpenSearch ?: onOpenSourceSheet,
                    onOpenItem = onOpenTmdbDetailFromCard,
                    onSearchItem = { card -> onSearchFromTmdb(card.title) },
                    onToggleFavoriteHero = onToggleFavoriteHero,
                )
            }
        }
        if (state.watchHistory.isNotEmpty()) {
            item(key = "home_continue_watching", contentType = "home_continue_watching", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fullBleedHorizontal(16.dp).padding(top = 4.dp)) {
                    MobileContinueWatching(state, onOpenHistoryTab, onResumeHistory)
                }
            }
        }
        mobileTmdbHomeItems(
            state = state,
            isTmdbMode = isTmdbMode,
            missingKey = missingKey,
            railSpecs = railSpecs,
            onRefreshTmdbHome = onRefreshTmdbHome,
            onOpenTmdbDetailFromCard = onOpenTmdbDetailFromCard,
            onOpenTmdbCatalogPreset = onOpenTmdbCatalogPreset,
            onOpenSettings = onOpenSettings,
            onOpenCatalog = onOpenCatalog,
        )
    }
}

private fun LazyGridScope.mobileTmdbHomeItems(
    state: IrisUiState,
    isTmdbMode: Boolean,
    missingKey: Boolean,
    railSpecs: List<TmdbHomeRailSpec>,
    onRefreshTmdbHome: () -> Unit,
    onOpenTmdbDetailFromCard: (FfiMediaCard) -> Unit,
    onOpenTmdbCatalogPreset: (categoryId: String, sortValue: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCatalog: (() -> Unit)?,
) {
    when {
        !isTmdbMode -> item(key = "home_rec_off", contentType = "home_rec_status", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                EmptyStateCard(
                    title = "已关闭首页推荐",
                    subtitle = "可在「设置 -> 首页推荐来源」中重新开启 TMDB 放映室，或切换到「片库」浏览。",
                    actionLabel = if (onOpenCatalog != null) "进入片库" else null,
                    onAction = onOpenCatalog,
                )
            }
        }

        state.tmdbHomeLoading && state.tmdbHomeFeed.isEmpty -> item(key = "home_tmdb_loading", contentType = "home_rec_status", span = { GridItemSpan(maxLineSpan) }) {
            LoadingBlock("正在加载 TMDB 放映室…")
        }

        missingKey && state.tmdbHomeFeed.isEmpty -> item(key = "home_tmdb_missing_key", contentType = "home_rec_status", span = { GridItemSpan(maxLineSpan) }) {
            TmdbSetupGuideCard(onOpenSettings = onOpenSettings)
        }

        state.tmdbHomeError != null && state.tmdbHomeFeed.isEmpty -> item(key = "home_tmdb_error", contentType = "home_rec_status", span = { GridItemSpan(maxLineSpan) }) {
            EmptyStateCard(
                title = "TMDB 放映室加载失败",
                subtitle = state.tmdbHomeError.orEmpty(),
                actionLabel = "重试",
                onAction = onRefreshTmdbHome,
            )
        }

        railSpecs.isEmpty() -> item(key = "home_tmdb_empty", contentType = "home_rec_status", span = { GridItemSpan(maxLineSpan) }) {
            EmptyStateCard(
                title = "暂无 TMDB 推荐内容",
                subtitle = "请检查网络连接或反代配置后重试。",
                actionLabel = "重新加载",
                onAction = onRefreshTmdbHome,
            )
        }

        else -> railSpecs.forEach { rail ->
            item(key = "home_rail_${rail.key}", contentType = "tmdb_home_rail", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fullBleedHorizontal(16.dp).padding(top = 6.dp)) {
                    TmdbHomeSectionRail(
                        title = rail.title,
                        items = rail.items,
                        onSeeAll = { onOpenTmdbCatalogPreset(rail.categoryId, rail.sortValue) },
                        onClickCard = onOpenTmdbDetailFromCard,
                    )
                }
            }
        }
    }
}

@Composable
private fun TmdbHomeSectionRail(
    title: String,
    items: List<FfiMediaCard>,
    onSeeAll: () -> Unit,
    onClickCard: (FfiMediaCard) -> Unit,
) {
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "查看全部 ›",
                modifier = Modifier.clickable(onClick = onSeeAll).padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                color = palette.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { index, card -> "rail_${title}:${card.mediaKey.itemId}:$index" },
                contentType = { _, _ -> "tmdb_poster_rail_card" },
            ) { _, card ->
                MobilePosterGridItem(
                    card = card,
                    subtitleHint = null,
                    onClick = { onClickCard(card) },
                    modifier = Modifier.width(114.dp),
                )
            }
        }
    }
}

@Composable
internal fun TmdbSetupGuideCard(onOpenSettings: () -> Unit) {
    val palette = IrisTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.accentLine),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("配置 TMDB 影库数据源", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = palette.tx)
                    Text("解锁影院级海报墙、演职员表、分季分集与全站搜片源", fontSize = 12.sp, color = palette.tx3)
                }
            }
            Text(
                text = "请在「设置 -> TMDB 影库配置」中填写你的 TMDB v3 API Key 或 v4 Read Access Token（支持自定义地区与反代地址）。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = palette.tx2,
            )
            MobilePrimaryButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp), tint = LocalContentColor.current)
                Spacer(Modifier.width(6.dp))
                Text("前往设置配置 TMDB", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalContentColor.current)
            }
        }
    }
}

private fun Modifier.fullBleedHorizontal(inset: Dp = 16.dp): Modifier = layout { measurable, constraints ->
    val insetPx = inset.roundToPx()
    val expandedWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + insetPx * 2 else constraints.maxWidth
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = if (constraints.hasBoundedWidth) expandedWidth else constraints.minWidth,
            maxWidth = expandedWidth,
        ),
    )
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-insetPx, 0)
    }
}

@Composable
private fun MobileContinueWatching(
    state: IrisUiState,
    onOpenHistoryTab: () -> Unit,
    onResumeHistory: (FfiWatchHistoryRecord) -> Unit,
) {
    if (state.watchHistory.isEmpty()) return
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("继续观看", fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.heading, color = palette.tx)
            Text(
                text = state.activeConfig?.name.orEmpty(),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                color = palette.tx3,
                fontSize = 11.sp,
                style = LocalTextStyle.current.merge(TabularNums),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("全部记录 ›", Modifier.clickable(onClick = onOpenHistoryTab), color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(
                items = state.watchHistory,
                key = { index, rec -> "cw:${rec.mediaKey.configId}:${rec.mediaKey.siteKey}:${rec.mediaKey.itemId}:$index" },
                contentType = { _, _ -> "continue_watch_card" },
            ) { _, record ->
                ContinueWatchCard(record) { onResumeHistory(record) }
            }
        }
    }
}

@Composable
private fun MobileCatalogGrid(
    state: IrisUiState,
    localSort: MobileLocalCatalogSort,
    bottomPadding: Dp,
    onResetLocalSort: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenTmdbDetailFromCard: (FfiMediaCard) -> Unit,
    onRefreshTmdbCatalog: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFilter: (String, Rect) -> Unit,
    openFilter: String?,
) {
    val palette = IrisTheme.palette
    val gridState = rememberLazyGridState()
    val useLocalSort = state.currentCategoryFilters.none { it.options.isNotEmpty() }
    val displayItems = remember(state.catalogItems, localSort, useLocalSort) {
        if (useLocalSort) applyLocalCatalogSort(state.catalogItems, localSort) else state.catalogItems
    }
    val hasMore = state.catalogPageCount == null || state.catalogPage < state.catalogPageCount!!
    val homeErr = state.siteHomeError
    val catErr = state.catalogError
    val missingKey = state.tmdbMissingKey || !state.tmdbConfig.isConfigured

    LaunchedEffect(gridState, displayItems.size, hasMore, state.isLoadingCatalog, catErr, homeErr, missingKey) {
        if (missingKey || displayItems.isEmpty() || !hasMore || state.isLoadingCatalog || catErr != null || homeErr != null) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }.distinctUntilChanged().filter { it }.collect { onLoadMoreCatalog() }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "catalog_header", contentType = "catalog_header", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IrisCrystalIcon(size = 24.dp, cornerRadius = 6.dp, cinemaDark = palette == IrisDarkPalette)
                        Text("片库", color = palette.tx, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.heading)
                    }
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .irisGlass(IrisGlassVariant.Surface, CircleShape)
                            .clip(CircleShape)
                            .clickable(onClick = if (missingKey) onOpenSettings else onRefreshTmdbCatalog)
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).background(if (missingKey) palette.warn else palette.ok, CircleShape))
                        Text(
                            text = if (missingKey) "配置 TMDB" else "TMDB · ${state.tmdbConfig.region.ifBlank { TMDB_DEFAULT_REGION }}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.tx,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = if (missingKey) Icons.Rounded.Settings else Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = palette.tx2,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                MobileCatalogFilterBar(state, onSelectCategory, onClearFilters, onOpenFilter, openFilter, localSort, onResetLocalSort)
            }
        }

        when {
            missingKey && displayItems.isEmpty() && !state.isLoadingCatalog ->
                item(key = "catalog_missing_key", contentType = "catalog_status", span = { GridItemSpan(maxLineSpan) }) {
                    TmdbSetupGuideCard(onOpenSettings = onOpenSettings)
                }
            state.isLoadingSiteHome || (state.isLoadingCatalog && displayItems.isEmpty()) ->
                item(key = "catalog_loading", contentType = "catalog_status", span = { GridItemSpan(maxLineSpan) }) {
                    LoadingBlock("正在加载 TMDB 片库…")
                }
            homeErr != null -> item(key = "catalog_home_err", contentType = "catalog_status", span = { GridItemSpan(maxLineSpan) }) {
                EmptyStateCard("片库分类加载失败", homeErr, actionLabel = "重试", onAction = onRefreshTmdbCatalog)
            }
            catErr != null -> item(key = "catalog_err", contentType = "catalog_status", span = { GridItemSpan(maxLineSpan) }) {
                EmptyStateCard("片库列表加载失败", catErr, actionLabel = "重试", onAction = { state.selectedCategoryId?.let(onSelectCategory) ?: onRefreshTmdbCatalog() })
            }
            displayItems.isEmpty() -> item(key = "catalog_empty", contentType = "catalog_status", span = { GridItemSpan(maxLineSpan) }) {
                CatalogEmptyState(state.selectedFilters.isNotEmpty() || localSort != MobileLocalCatalogSort.Default) {
                    onClearFilters()
                    onResetLocalSort()
                }
            }
            else -> {
                itemsIndexed(
                    items = displayItems,
                    key = { index, card -> "cat:${card.mediaKey.configId}:${card.mediaKey.siteKey}:${card.mediaKey.itemId}:$index" },
                    contentType = { _, _ -> "poster_card" },
                ) { _, card ->
                    MobilePosterGridItem(card, subtitleHint = null, onClick = { onOpenTmdbDetailFromCard(card) })
                }
                if (hasMore) {
                    item(key = "catalog_load_more", contentType = "catalog_load_more", span = { GridItemSpan(maxLineSpan) }) {
                        if (state.isLoadingCatalog) {
                            LoadingBlock("正在加载第 ${state.catalogPage + 1u} 页…")
                        } else {
                            OutlinedButton(onClick = onLoadMoreCatalog, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), shape = CircleShape, border = BorderStroke(1.dp, palette.line2)) {
                                Text("加载更多 (第 ${state.catalogPage + 1u} 页)", fontSize = 13.sp, color = palette.tx)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun applyLocalCatalogSort(items: List<FfiMediaCard>, sort: MobileLocalCatalogSort): List<FfiMediaCard> = when (sort) {
    MobileLocalCatalogSort.Default -> items
    MobileLocalCatalogSort.Score -> items.sortedByDescending { extractCardScore(it) }
    MobileLocalCatalogSort.Year -> items.sortedByDescending { extractCardYear(it) }
}

private fun extractCardScore(card: FfiMediaCard): Double {
    val value = ScoreRegex.find(card.remarks.orEmpty())?.groupValues?.get(1)?.toDoubleOrNull() ?: return 0.0
    return if (value in 0.1..10.0) value else 0.0
}

private fun extractCardYear(card: FfiMediaCard): Int =
    card.year?.let { YearRegex.find(it)?.value?.toIntOrNull() }
        ?: card.remarks?.let { YearRegex.find(it)?.value?.toIntOrNull() }
        ?: 0

@Composable
private fun ContinueWatchCard(record: FfiWatchHistoryRecord, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val context = LocalContext.current
    val thumbRevision = IrisHistoryThumbStore.thumbRevision
    val artworkUrl = remember(
        context,
        record.mediaKey.siteKey,
        record.mediaKey.itemId,
        record.posterUrl,
        thumbRevision,
    ) {
        IrisHistoryThumbStore.resolvePreferredArtworkUrl(
            context = context,
            siteKey = record.mediaKey.siteKey,
            itemId = record.mediaKey.itemId,
            fallbackPosterUrl = record.posterUrl,
        )
    }
    val interactionSource = remember { MutableInteractionSource() }
    val duration = record.durationMs?.takeIf { it > 0UL }
    val progress = duration?.let { (record.positionMs.toDouble() / it.toDouble()).toFloat().coerceIn(0f, 1f) } ?: 0.18f
    val baseColor = archivalToneColor(record.title.hashCode())
    val shape = RoundedCornerShape(10.dp)

    Box(
        modifier = Modifier
            .width(162.dp)
            .aspectRatio(16f / 9f)
            .pressScale(interactionSource, pressedScale = 0.97f)
            .clip(shape)
            .background(palette.surfaceWell)
            .border(1.dp, palette.line, shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
    ) {
        IrisPosterImage(url = artworkUrl, contentDescription = record.title, fallbackTone = baseColor, fallbackTitle = record.title, modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.35f), 1f to Color.Black.copy(alpha = 0.88f)))
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(record.title, Modifier.weight(1f), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(record.episodeName.ifBlank { "正片" }, style = LocalTextStyle.current.merge(TabularNums), color = Color.White.copy(alpha = 0.78f), fontSize = 10.sp, maxLines = 1)
            }
            IrisPrismProgressBar(progress = progress, height = 2.5.dp, trackColor = Color.White.copy(alpha = 0.25f), modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun MobilePosterGridItem(
    card: FfiMediaCard,
    subtitleHint: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val interactionSource = remember { MutableInteractionSource() }
    val (badge, scoreText) = remember(card.remarks) { resolvePosterTags(card.remarks) }
    Column(
        modifier = modifier.pressScale(interactionSource, pressedScale = 0.97f).clickable(interactionSource, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MobilePosterFrame(
            posterUrl = card.posterUrl,
            title = card.title,
            toneIndex = card.title.hashCode(),
            badge = badge,
            scoreText = scoreText,
            cornerRadius = 10.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        )
        Text(card.title, Modifier.padding(top = 2.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val formattedRemark = when {
            scoreText.isNotEmpty() && card.remarks?.trim()?.let { PureScoreRegex.matches(it) } == true -> "${scoreText}分"
            else -> card.remarks
        }
        val sub = listOfNotNull(formattedRemark, card.year).map(String::trim).filter(String::isNotEmpty).distinct().joinToString(" · ").ifBlank { subtitleHint.orEmpty() }
        if (sub.isNotBlank()) {
            Text(sub, fontSize = 10.5.sp, style = LocalTextStyle.current.merge(TabularNums), color = palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun resolvePosterTags(remarks: String?): Pair<String?, String> {
    val trimmed = remarks?.trim()?.takeIf(String::isNotEmpty) ?: return null to ""
    PureScoreRegex.matchEntire(trimmed)?.let { match ->
        return null to match.groupValues[1]
    }
    ExplicitScoreRegex.find(trimmed)?.let { match ->
        val score = match.groupValues[1]
        val remaining = trimmed.replace(ExplicitScoreRegex, "").trim(' ', '·', '/', '|')
        val badge = remaining.takeIf { it.isNotEmpty() && it.length <= 8 }
        return badge to score
    }
    return trimmed.takeIf { it.length <= 8 } to ""
}

@Composable
private fun CatalogEmptyState(canReset: Boolean, onClearFilters: () -> Unit) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text("暂无符合条件的影片", color = palette.tx2, fontSize = 14.sp)
        if (canReset) {
            val interactions = remember { MutableInteractionSource() }
            Text(
                text = "重置筛选",
                modifier = Modifier.pressScale(interactions).clip(CircleShape).background(palette.priBg).clickable(interactions, indication = null, role = Role.Button, onClick = onClearFilters).padding(horizontal = 16.dp, vertical = 7.dp),
                color = palette.priTx,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun LoadingBlock(label: String) {
    val palette = IrisTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), Arrangement.Center, Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.sp, color = palette.tx2)
    }
}

@Composable
internal fun EmptyStateCard(title: String, subtitle: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val palette = IrisTheme.palette
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(8.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.tx)
            Text(subtitle, fontSize = 13.sp, color = palette.tx2)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                IrisCinemaButton(
                    onClick = onAction,
                    variant = IrisCinemaButtonVariant.SurfaceGlass,
                    tvFocusRing = false,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(actionLabel, style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}
