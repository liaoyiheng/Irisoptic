package app.irisoptic.uimobile.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.text
import app.irisoptic.uimobile.library.LibraryHistoryItem
import app.irisoptic.uimobile.library.rememberHistoryResume
import app.irisoptic.uimobile.library.rememberSiteNames
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.StatusView
import app.irisoptic.designsystem.liquid.components.media.HeroCarousel
import app.irisoptic.designsystem.liquid.components.media.HeroSlideModel
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.resolveTopBarScrolled
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.collection.FeaturedTmdbCollectionIds
import app.irisoptic.uimobile.collection.extractCollectionIndex
import app.irisoptic.uimobile.collection.matchesCollectionId
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

private val AnimeWeekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private data class DiscoverQuickLink(val id: String, val label: String, val icon: ImageVector)

/**
 * Primary discovery home screen for `movie`, `tv`, and `anime` tabs.
 */
@Composable
fun MobileDiscoverScreen(
    kind: String,
    model: IrisAppViewModel,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSearch: (query: String, focusSources: Boolean) -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
    onHasHeroHeaderChanged: (Boolean) -> Unit = {},
    onOpenSources: (String) -> Unit = { query -> onOpenSearch(query, true) },
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val coreError by model.container.error.collectAsStateWithLifecycle()
    val isAnime = kind == "anime"
    val loadingShelves = if (kind == "tv") catalog.loadingTvShelves else catalog.loadingMovieShelves
    val reloadAction: () -> Unit = {
        when (kind) {
            "anime" -> model.catalog.loadAnime(forceRefresh = true)
            "tv" -> model.catalog.loadTvShelves()
            else -> model.catalog.loadMovieShelves()
        }
    }
    val shelves = if (kind == "tv") catalog.tvShelves else catalog.movieShelves
    LaunchedEffect(kind, model, catalog.configRevision, catalog.tmdbKeyMissing) {
        if (isAnime) {
            if (catalog.anime.isEmpty() && catalog.calendar.isEmpty() && !catalog.loadingAnime) model.catalog.loadAnime()
        } else if (shelves.isEmpty() && !loadingShelves && !catalog.tmdbKeyMissing) reloadAction()
    }
    val favoriteIds = remember(library.catalogFavorites) {
        MobileCatalogMapper.extractFavoriteIds(library.catalogFavorites)
    }
    val base = rememberDiscoveryFeed(kind, catalog, model, favoriteIds)
    val feed = rememberMovieCollections(kind, base, catalog, model)
    val animeHeroIds = remember(isAnime, feed.heroSlides) {
        if (!isAnime) emptyList() else feed.heroSlides.mapNotNull { it.id.toLongOrNull() }.distinct()
    }
    LaunchedEffect(model, catalog.configRevision, animeHeroIds) {
        if (animeHeroIds.isNotEmpty()) model.catalog.loadBangumiArtBatch(animeHeroIds, includeEpisodeStills = false)
    }
    val status = resolveDiscoverStatus(
        isAnime, loadingShelves, catalog.loadingAnime,
        catalog.tmdbKeyMissing, feed.isEmpty, coreError != null,
    )
    val sites = rememberSiteNames(model)
    val recent = remember(kind, library.dramaContinue, library.animeContinue, sites) {
        continueItems(kind, library, sites)
    }
    val resume = rememberHistoryResume(model, onNavigate, onOpenSources)
    val hasHero = status == StatusKind.Content && feed.heroSlides.isNotEmpty()
    LaunchedEffect(kind, hasHero) { onHasHeroHeaderChanged(hasHero) }

    StatusView(
        kind = if (recent.isEmpty()) status else StatusKind.Content,
        modifier = modifier.fillMaxSize(),
        loadingContent = { DiscoverLoadingSkeleton(contentPadding) },
        emptyContent = { DiscoverEmptyPanel(isAnime, !isAnime && catalog.tmdbKeyMissing, onOpenSettings, reloadAction) },
        errorContent = { DiscoverErrorPanel(isAnime, coreError?.message, reloadAction, onOpenSettings) },
    ) {
        DiscoverFeedBody(
            kind, catalog.weekday, feed, contentPadding, tabScrollState,
            onTopBarScrolledChanged, model, onNavigate, onOpenSources, recent, resume.resume,
        ) {
            when (status) {
                StatusKind.Content -> Unit
                StatusKind.Loading -> Unit
                StatusKind.Error -> DiscoverErrorPanel(isAnime, coreError?.message, reloadAction, onOpenSettings)
                else -> DiscoverEmptyPanel(isAnime, !isAnime && catalog.tmdbKeyMissing, onOpenSettings, reloadAction)
            }
        }
    }
}

@Composable
internal fun rememberCatalogImages(model: IrisAppViewModel): CatalogImages {
    val settings by model.settings.state.collectAsStateWithLifecycle()
    val tmdb = settings.tmdb.text("imageBase")
    val bangumi = settings.bangumi.text("imageBase")
    return remember(tmdb, bangumi) { CatalogImages(tmdb, bangumi) }
}

@Composable
internal fun rememberDiscoveryFeed(
    kind: String,
    catalog: CatalogState,
    model: IrisAppViewModel,
    favoriteIds: Set<CatalogKey> = emptySet(),
): DiscoveryFeedModel {
    val images = rememberCatalogImages(model)
    val mapper = remember(images) { CatalogFeedMapper(images) }
    val normalized = MobileCatalogMapper.normalizeCatalogKind(kind)
    if (normalized == "anime") {
        return remember(mapper, catalog.anime, catalog.calendar, catalog.weekday, catalog.bangumiArtMap, favoriteIds) {
            mapper.mapFeed(normalized, catalog, favoriteIds)
        }
    }
    val shelves = if (normalized == "tv") catalog.tvShelves else catalog.movieShelves
    val fallback = if (shelves.isEmpty()) catalog.drama else emptyList()
    return remember(mapper, normalized, shelves, fallback, favoriteIds) {
        mapper.mapFeed(normalized, catalog, favoriteIds)
    }
}

internal fun openDiscoveryDetail(
    model: IrisAppViewModel,
    feed: DiscoveryFeedModel,
    route: MobileRoute.Detail,
    navigate: (MobileRoute.Detail) -> Unit,
) {
    val raw = feed.rawLookup[route.id]
    if (raw != null) {
        val key = MobileCatalogMapper.detailSeedKey(route)
        model.catalog.rememberDetailSeed(key, raw)
        // Publish the full seed before the detail route is composed.
        // The presenter coalesces the same key. Only an explicit click selects the detail slot.
        model.catalog.openDetail(key)
    }
    navigate(route)
}

@Composable
private fun DiscoverFeedBody(
    kind: String,
    weekday: Int,
    feed: DiscoveryFeedModel,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    model: IrisAppViewModel,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSources: (String) -> Unit,
    recent: List<LibraryHistoryItem>,
    resume: (LibraryHistoryItem) -> Unit,
    fallback: @Composable () -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val isWideScreen = IrisLiquidTheme.windowSizeClass != LiquidWindowSizeClass.Compact
    val listState = rememberLazyListState()
    var heroHeightDp by remember { mutableStateOf(460.dp) }
    SyncDiscoverScrollChrome(listState, heroHeightDp, isWideScreen, tabScrollState, onTopBarScrolledChanged)

    val quickChips = remember(kind) { buildDiscoverChips(kind) }
    val hasHero = feed.heroSlides.isNotEmpty()
    val sidebarInset = LocalSidebarContentInsetDp.current
    DiscoverShelfPrefetch(feed.shelves, listState, listOf(hasHero, recent.isNotEmpty()).count { it })
    val renderShelf: @Composable (DiscoveryShelfModel) -> Unit = { shelf ->
        val collections = shelf.id == "collections"
        DiscoverMediaShelf(
            shelf = shelf,
            onSeeAllClick = {
                if (collections) onNavigate(MobileRoute.Collection(id = "", title = shelf.title))
                else onNavigate(MobileRoute.Shelf(kind = kind, shelfId = shelf.id, title = shelf.title))
            },
            onItemClick = { card ->
                if (collections) onNavigate(MobileRoute.Collection(
                    id = card.id, title = card.title, backdropUrl = card.imageUrl, sharedKey = card.sharedKey,
                )) else {
                    val route = MobileCatalogMapper.detailRoute(kind, card, feed.rawLookup[card.id])
                    openDiscoveryDetail(model, feed, route, onNavigate)
                }
            },
            inlineAccessory = if (kind == "anime" && shelf.id == "calendar") {
                { DiscoverWeekdays(weekday, model.catalog::chooseWeekday) }
            } else null,
        )
    }
    LazyColumn(
        state = listState,
        modifier = if (hasHero) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            top = if (hasHero) 0.dp else contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.rowGap),
    ) {
        if (hasHero) {
            item(key = "hero-$kind", contentType = "hero") {
                DiscoverHero(kind, feed, model, onNavigate, onOpenSources) { heroHeightDp = it }
            }
        }
        if (recent.isNotEmpty()) item(key = "continue-$kind") { ContinueShelf(recent, resume) }
        if (feed.isEmpty) {
            item(key = "status-$kind") { fallback() }
            return@LazyColumn
        }
        val first = feed.shelves.firstOrNull()
        if (first != null) item(key = "$kind-" + first.id, contentType = first.aspect) { renderShelf(first) }
        item(key = "chips-$kind", contentType = "chips") {
            DiscoverQuickLinksRow(
                links = quickChips,
                startPadding = metrics.pageMargin + sidebarInset,
                endPadding = metrics.pageMargin,
                onSelect = { chip ->
                    val route = if (chip.id == "collection") MobileRoute.Collection(id = "", title = "电影系列")
                    else MobileRoute.Explore(kind = kind, mode = chip.id)
                    onNavigate(route)
                },
            )
        }
        items(feed.shelves.drop(1), key = { "$kind-" + it.id }, contentType = { it.aspect }) { renderShelf(it) }
    }
}

@Composable
private fun DiscoverQuickLinksRow(
    links: List<DiscoverQuickLink>,
    startPadding: Dp,
    endPadding: Dp,
    onSelect: (DiscoverQuickLink) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        links.forEach { item ->
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(CircleShape)
                    .background(colors.ctrlBg, CircleShape)
                    .border(1.dp, colors.ctrlBorder, CircleShape)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = { onSelect(item) })
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.fg)
                Text(
                    text = item.label,
                    color = colors.fg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DiscoverWeekdays(weekday: Int, select: (Int) -> Unit) {
    LiquidSegmentedControl(
        items = AnimeWeekdays, selectedIndex = weekday - 1, onSelect = { select(it + 1) }, compactLabels = true,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
    )
}

@Composable
private fun rememberMovieCollections(
    kind: String, base: DiscoveryFeedModel, catalog: CatalogState, model: IrisAppViewModel,
): DiscoveryFeedModel {
    if (kind != "movie" || base.shelves.isEmpty()) return base
    val loaded = remember(catalog.configRevision) { mutableStateMapOf<String, JsonObject>() }
    val snapshot = loaded.toMap()
    val collections = remember(snapshot, catalog.movieShelves, catalog.detailCache, catalog.tmdbCollection) {
        extractCollectionIndex(catalog, snapshot)
    }
    LaunchedEffect(model, catalog.configRevision, catalog.tmdbKeyMissing) {
        if (catalog.tmdbKeyMissing || collections.size >= 6) return@LaunchedEffect
        for (id in FeaturedTmdbCollectionIds.take(6)) {
            if (collections.any { it.id == id.toString() }) continue
            model.catalog.openTmdbCollection(id)
            val result = withTimeoutOrNull(2200L) {
                model.catalog.state.first { it.tmdbCollection?.let { raw -> matchesCollectionId(raw, id.toString()) } == true }
            }
            result?.tmdbCollection?.let { loaded[id.toString()] = it }
        }
    }
    return remember(base, collections) { MobileCatalogMapper.withCollectionShelf(base, collections) }
}

private fun HeroSlideModel.detailRoute(kind: String) =
    MobileRoute.Detail(kind, id, title, posterUrl, backdropUrl, sharedKey)

@Composable
private fun DiscoverHero(
    kind: String,
    feed: DiscoveryFeedModel,
    model: IrisAppViewModel,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSources: (String) -> Unit,
    onHeight: (Dp) -> Unit,
) {
    var index by remember(kind) { mutableIntStateOf(0) }
    // openDetail owns the active slot. Warm only seeds until a slot-independent core API exists.
    LaunchedEffect(model, kind, feed.heroSlides, index) {
        delay(600)
        feed.heroSlides.take(3).forEach { slide ->
            val raw = feed.rawLookup[slide.id] ?: return@forEach
            model.catalog.rememberDetailSeed(MobileCatalogMapper.detailSeedKey(slide.detailRoute(kind)), raw)
        }
    }
    HeroCarousel(
        slides = feed.heroSlides,
        onPrimaryAction = { onOpenSources(it.title) },
        onToggleFavorite = { handleHeroFavorite(model, feed, it) },
        onSlideClick = { openDiscoveryDetail(model, feed, it.detailRoute(kind), onNavigate) },
        onHeightMeasured = onHeight,
        onIndexChanged = { index = it },
    )
}

@Composable
private fun SyncDiscoverScrollChrome(
    listState: LazyListState,
    heroHeightDp: Dp,
    isWideScreen: Boolean,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    LaunchedEffect(listState, heroHeightDp, isWideScreen, density) {
        var lastOffsetPx = 0
        snapshotFlow {
            val itemEstimatePx = with(density) { (heroHeightDp.value * density.density).toInt().coerceAtLeast(1) }
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            if (index == 0) offset else itemEstimatePx + (index - 1) * 320 + offset
        }.collect { currentPx ->
            val deltaPx = currentPx - lastOffsetPx
            lastOffsetPx = currentPx
            val offsetDp = currentPx / density.density
            val deltaDp = deltaPx / density.density
            tabScrollState.onScroll(scrollOffsetDp = offsetDp, deltaYDp = deltaDp)
            onTopBarScrolledChanged(
                resolveTopBarScrolled(
                    scrollOffsetDp = offsetDp,
                    heroHeightDp = heroHeightDp.value,
                    isWideScreen = isWideScreen,
                ),
            )
        }
    }
}

private fun buildDiscoverChips(kind: String): List<DiscoverQuickLink> = buildList {
    add(DiscoverQuickLink(id = "filter", label = "筛选", icon = LiquidIcons.Filter))
    add(DiscoverQuickLink(id = "calendar", label = "日历", icon = LiquidIcons.Calendar))
    if (kind == "movie") {
        add(DiscoverQuickLink(id = "collection", label = "电影系列", icon = LiquidIcons.Collection))
    }
}

internal fun resolveDiscoverStatus(
    isAnime: Boolean,
    loadingShelves: Boolean,
    loadingAnime: Boolean,
    tmdbKeyMissing: Boolean,
    feedEmpty: Boolean,
    hasError: Boolean,
): StatusKind {
    if (!isAnime && tmdbKeyMissing) return StatusKind.Empty
    val loading = if (isAnime) loadingAnime else loadingShelves
    if (loading && feedEmpty) return StatusKind.Loading
    if (feedEmpty && hasError) return StatusKind.Error
    if (feedEmpty) return StatusKind.Empty
    return StatusKind.Content
}

private fun handleHeroFavorite(
    model: IrisAppViewModel,
    feed: DiscoveryFeedModel,
    slide: HeroSlideModel,
) {
    val raw = feed.rawLookup[slide.id]
    if (raw != null && MobileCatalogMapper.favoriteKey(raw) != null) {
        model.library.setCatalogFavorite(raw, desired = !slide.isFavorite)
    } else {
        model.container.showToast("缺少作品标识，无法更改收藏", "error")
    }
}
