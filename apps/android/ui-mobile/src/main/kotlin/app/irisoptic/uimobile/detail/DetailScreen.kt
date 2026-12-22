package app.irisoptic.uimobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.MediaPosterShelf
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.library.LibraryMapper
import app.irisoptic.uimobile.library.rememberHistoryResume
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.shell.MobileStatusBar
import app.irisoptic.uimobile.version.resolveVersionMediaKey

/**
 * Full 1:1 Liquid Glass Work Detail screen (`detail.mjs` + `episode.mjs` + TMDB `reviews`).
 */
@Composable
fun DetailScreen(
    route: MobileRoute.Detail,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenVersion: (MobileRoute.Version) -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    onOpenPerson: (MobileRoute.Person) -> Unit,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
    modifier: Modifier = Modifier,
    managesStatusBar: Boolean = true,
) {
    var selectedTmdbEpisode by remember(route.kind, route.id) { mutableStateOf<Pair<Int, Int>?>(null) }

    val ui = rememberDetailUi(route, model, selectedTmdbEpisode)
    val resume = rememberHistoryResume(model, onOpenPlayer, onOpenSources)
    val onResumePlay: (DetailContinueRecord) -> Unit = { record ->
        resume.resume(LibraryMapper.toHistoryItem(record.raw, emptyMap()))
    }
    DetailPage(
        route, model, ui, onBack, onOpenSources, onOpenVersion,
        onOpenDetail, onOpenCollection, onOpenPerson, onResumePlay,
        onSelectTmdbEpisode = { seasonNum, episodeNum ->
            if (!ui.isAnime) {
                selectedTmdbEpisode = seasonNum to episodeNum
                route.id.toLongOrNull()?.let { tmdbId ->
                    model.catalog.openTmdbEpisode(tmdbId, seasonNum, episodeNum)
                }
            }
        },
        modifier = modifier,
        managesStatusBar = managesStatusBar,
    )
}

@Composable
private fun rememberDetailUi(
    route: MobileRoute.Detail,
    model: IrisAppViewModel,
    selectedEpisode: Pair<Int, Int>?,
): DetailUiModel {
    val key = remember(route.kind, route.id) { DetailMapper.buildCatalogKey(route) }
    LaunchedEffect(model, key) {
        // Keep the card's cached payload. The mapper supplies the route fallback for display.
        model.catalog.openDetail(key)
    }
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val detailEntry = catalog.detailFor(key.text("provider"), key.text("kind"), route.id)
    val isActive = DetailMapper.keysMatch(catalog.detailKey, key)
    val art = if (key.text("provider") == "bangumi") DetailMapper.catalogArt(route.id, catalog) else null
    val favorite = remember(key, library.catalogFavorites) {
        library.catalogFavorites.any { DetailMapper.keysMatch(it.child("key"), key) }
    }
    val base = remember(
        route, detailEntry, art, isActive, catalog.detailSeed.takeIf { isActive },
        catalog.detailLoadingCore && isActive, catalog.detailLoadingSections.takeIf { isActive },
        catalog.detailError?.message.takeIf { isActive }, library.history, library.dramaContinue, library.animeContinue,
    ) { DetailMapper.map(route, catalog, library) }
    val episode = DetailMapper.resolveActiveEpisode(catalog, route.id, base.isAnime, selectedEpisode)
    return remember(base, episode, favorite) {
        base.copy(activeTmdbEpisode = parseTmdbEpisodeDetail(episode), isFavorite = favorite)
    }
}

@Composable
private fun DetailPage(
    route: MobileRoute.Detail,
    model: IrisAppViewModel,
    ui: DetailUiModel,
    onBack: () -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenVersion: (MobileRoute.Version) -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    onOpenPerson: (MobileRoute.Person) -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
    onSelectTmdbEpisode: (Int, Int) -> Unit,
    modifier: Modifier,
    managesStatusBar: Boolean,
) {
    val colors = IrisLiquidTheme.colors
    val listState = rememberLazyListState()
    val (heroHeight, topBarScrolled) = detailHeroScroll(listState)
    if (managesStatusBar) MobileStatusBar(darkTheme = colors.darkTheme, overDarkHero = !topBarScrolled)

    val clipboardManager = LocalClipboardManager.current
    var lightboxItem by remember(route.kind, route.id) { mutableStateOf<DetailStillItem?>(null) }

    Box(modifier = modifier.fillMaxSize().background(colors.bg)) {
        DetailContentList(
            route = route,
            ui = ui,
            listState = listState,
            heroHeight = heroHeight,
            onRetry = model.catalog::retryDetail,
            onOpenSources = onOpenSources,
            onOpenVersion = { openDetailVersion(route, ui, model.sourceSearch.state.value, onOpenSources, onOpenVersion) },
            onToggleFavorite = { model.library.setCatalogFavorite(ui.favoritePayload, !ui.isFavorite) },
            onResumePlay = onResumePlay,
            onOpenDetail = onOpenDetail,
            onOpenCollection = onOpenCollection,
            onOpenPerson = onOpenPerson,
            onSelectTmdbEpisode = onSelectTmdbEpisode,
            onOpenLightbox = { lightboxItem = it },
        )

        DetailTopBar(
            title = ui.title,
            scrolled = topBarScrolled,
            onBack = onBack,
            onShare = {
                val shareTarget = ui.shareUrl.ifBlank { ui.shareIdentity }
                clipboardManager.setText(AnnotatedString("${ui.title}\n$shareTarget"))
                model.container.showToast("已复制分享链接", "success")
            },
        )

        val activeLightbox = lightboxItem
        if (activeLightbox != null && activeLightbox in ui.stills) {
            val rail = remember(ui.stills, activeLightbox) { ui.stills.filter { it.isTrailer == activeLightbox.isTrailer } }
            StillLightboxDialog(
                stills = rail,
                initialIndex = rail.indexOf(activeLightbox),
                workTitle = ui.title,
                onDismiss = { lightboxItem = null },
                onSearchMain = { onOpenSources(ui.cleanSearchTitle) },
            )
        }
    }
}

private fun openDetailVersion(
    route: MobileRoute.Detail,
    ui: DetailUiModel,
    sourceSearchState: SourceSearchState,
    onOpenSources: (String) -> Unit,
    onOpenVersion: (MobileRoute.Version) -> Unit,
) {
    val detailKey = resolveMatchedSourceDetailKey(ui, sourceSearchState)
    if (detailKey == null) {
        onOpenSources(ui.cleanSearchTitle)
        return
    }
    val versionRoute = MobileRoute.Version(
        kind = ui.kind,
        id = route.id,
        title = ui.title,
        seasonNumber = ui.episodeGroups.firstOrNull()?.seasonNumber,
        detailKey = detailKey,
    )
    val mediaKey = resolveVersionMediaKey(versionRoute, sourceSearchState)
    onOpenVersion(versionRoute.copy(
        configId = mediaKey?.configId.orEmpty(),
        siteKey = mediaKey?.siteKey.orEmpty(),
        itemId = mediaKey?.itemId.orEmpty(),
    ))
}

@Composable
private fun DetailContentList(
    route: MobileRoute.Detail,
    ui: DetailUiModel,
    listState: LazyListState,
    heroHeight: Dp,
    onRetry: () -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    onOpenPerson: (MobileRoute.Person) -> Unit,
    onSelectTmdbEpisode: (Int, Int) -> Unit,
    onOpenLightbox: (DetailStillItem) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val openPersonRoute: (DetailPersonItem) -> Unit = { onOpenPerson(it.toMobileRoute()) }
    var selectedGroup by rememberSaveable(ui.kind, ui.id) { mutableIntStateOf(0) }
    val selectGroup: (Int) -> Unit = { selectedGroup = it }
    val groupIndex = selectedGroup.coerceIn(0, ui.episodeGroups.lastIndex.coerceAtLeast(0))
    DetailPrefetchEffect(ui, groupIndex)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy((metrics.viewportWidthDp * .04f).coerceIn(25.dp, 42.dp)),
    ) {
        item(key = "detail-hero", contentType = "detail-hero") {
            DetailHeroSection(
                ui = ui,
                sharedKey = route.sharedKey,
                heroHeight = heroHeight,
                onOpenVersion = onOpenVersion,
                onToggleFavorite = onToggleFavorite,
                onResumePlay = onResumePlay,
                onOpenPerson = openPersonRoute,
            )
        }
        if (ui.errorMessage != null) {
            item(key = "detail-error", contentType = "detail-error") {
                LiquidErrorState(
                    title = "无法加载作品详情", description = ui.errorMessage,
                    retryLabel = "重试加载", onRetry = onRetry,
                    modifier = Modifier.padding(start = sidebarInset),
                )
            }
            item(key = "detail-nav-spacer", contentType = "detail-nav-spacer") { Spacer(modifier = Modifier.navigationBarsPadding().height(20.dp)) }
            return@LazyColumn
        }
        if (!ui.partialWarning.isNullOrBlank()) {
            item(key = "detail-warning", contentType = "detail-warning") {
                DetailWarningBanner(ui.partialWarning, Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin))
            }
        }
        detailPrimarySections(ui, groupIndex, selectGroup, onOpenSources, onSelectTmdbEpisode, openPersonRoute, onOpenLightbox)
        detailSecondarySections(ui, onOpenCollection, onOpenDetail)
    }
}

private fun LazyListScope.detailPrimarySections(
    ui: DetailUiModel,
    groupIndex: Int,
    selectGroup: (Int) -> Unit,
    onOpenSources: (String) -> Unit,
    onSelectTmdbEpisode: (Int, Int) -> Unit,
    openPersonRoute: (DetailPersonItem) -> Unit,
    onOpenLightbox: (DetailStillItem) -> Unit,
) {
    item(key = "detail-synopsis", contentType = "detail-synopsis") { DetailSynopsisSection(ui = ui) }
    if (ui.episodeGroups.isNotEmpty() || ui.loadingEpisodes) {
        item(key = "detail-episodes", contentType = "detail-episodes") {
            DetailEpisodesSection(
                ui = ui,
                selectedGroupIndex = groupIndex,
                onSelectGroup = selectGroup,
                onSearchEpisode = onOpenSources,
                onSelectTmdbEpisode = onSelectTmdbEpisode,
                onOpenPerson = openPersonRoute,
            )
        }
    }
    if (ui.people.isNotEmpty() || ui.loadingCast) {
        item(key = "detail-cast", contentType = "detail-cast") { DetailCastSection(ui = ui, onOpenPerson = openPersonRoute) }
    }
    if (ui.stills.isNotEmpty() || ui.loadingGallery) {
        item(key = "detail-gallery", contentType = "detail-gallery") { DetailGallerySection(ui = ui, onOpenLightbox = onOpenLightbox) }
    }
}

private fun DetailPersonItem.toMobileRoute() = MobileRoute.Person(
    source = source, id = id, name = name, avatarUrl = avatarUrl, sharedKey = sharedKey, entityKind = entityKind,
)

private fun LazyListScope.detailSecondarySections(
    ui: DetailUiModel,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
) {
    item(key = "detail-community-info", contentType = "detail-community-info") {
        DetailCommunityAndInfoSection(
            ui = ui,
            onOpenCollection = { col -> onOpenCollection(MobileRoute.Collection(col.id, col.title, col.backdropUrl)) },
        )
    }
    if (!ui.isAnime) {
        item(key = "detail-reviews", contentType = "detail-reviews") { DetailReviewsSection(ui = ui) }
    }
    ui.relatedGroups.forEach { group ->
        item(key = "detail-related-${group.id}", contentType = "detail-related") {
            val sidebarInset = LocalSidebarContentInsetDp.current
            MediaPosterShelf(
                title = group.title,
                items = group.cards,
                modifier = Modifier.padding(start = sidebarInset),
                onItemClick = { card ->
                    val target = group.items.firstOrNull { it.card.id == card.id } ?: return@MediaPosterShelf
                    onOpenDetail(MobileRoute.Detail(target.kind, target.id, target.card.title, target.posterUrl, target.backdropUrl, target.card.sharedKey))
                },
            )
        }
    }
    if (ui.loadingRelated && ui.relatedGroups.isEmpty()) {
        item(key = "detail-related-skel", contentType = "detail-related-skel") {
            val sidebarInset = LocalSidebarContentInsetDp.current
            ProvideLiquidSkeletonPhase {
                LiquidShelfSkeleton(aspect = PosterAspect.Portrait, modifier = Modifier.padding(start = sidebarInset))
            }
        }
    }
    item(key = "detail-nav-spacer", contentType = "detail-nav-spacer") { Spacer(modifier = Modifier.navigationBarsPadding().height(20.dp)) }
}
