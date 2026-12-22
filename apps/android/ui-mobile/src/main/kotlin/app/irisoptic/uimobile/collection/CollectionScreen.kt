package app.irisoptic.uimobile.collection

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.components.nav.resolveCollectionTopBarScrolled
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

@Composable
fun CollectionScreen(
    route: MobileRoute.Collection,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val catalogState by model.catalog.state.collectAsStateWithLifecycle()

    if (route.id.isBlank()) {
        CollectionIndexView(
            model = model,
            catalogState = catalogState,
            onBack = onBack,
            onOpenCollection = onOpenCollection,
            modifier = modifier,
        )
    } else {
        CollectionDetailView(
            route = route,
            model = model,
            catalogState = catalogState,
            onBack = onBack,
            onOpenDetail = onOpenDetail,
            modifier = modifier,
        )
    }
}

@Composable
private fun CollectionIndexView(
    model: IrisAppViewModel,
    catalogState: CatalogState,
    onBack: () -> Unit,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val isWideScreen = IrisLiquidTheme.windowSizeClass != LiquidWindowSizeClass.Compact
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20 }
    }
    val fetchedCollections = remember { mutableStateMapOf<String, JsonObject>() }
    var loadingIndex by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(catalogState.tmdbCollection) {
        val raw = catalogState.tmdbCollection ?: return@LaunchedEffect
        val id = extractStableId(raw)
        if (id.isNotBlank()) fetchedCollections[id] = raw
    }

    LaunchedEffect(catalogState.tmdbKeyMissing, reloadNonce) {
        if (catalogState.tmdbKeyMissing) {
            loadingIndex = false
            return@LaunchedEffect
        }
        loadingIndex = true
        if (catalogState.movieShelves.isEmpty()) {
            model.catalog.loadMovieShelves()
        }
        try {
            for (collectionId in FeaturedTmdbCollectionIds) {
                val idText = collectionId.toString()
                if (idText in fetchedCollections) continue
                model.catalog.openTmdbCollection(collectionId)
                val loaded = withTimeoutOrNull(2_200L) {
                    model.catalog.state.first { state ->
                        state.tmdbCollection?.let { matchesCollectionId(it, idText) } == true
                    }.tmdbCollection
                }
                if (loaded != null) {
                    fetchedCollections[idText] = loaded
                }
            }
        } finally {
            loadingIndex = false
        }
    }

    val fetchedSnapshot = fetchedCollections.toMap()
    val collections = remember(
        fetchedSnapshot,
        catalogState.tmdbCollection,
        catalogState.movieShelves,
        catalogState.detail,
        catalogState.detailCache,
        catalogState.drama,
        catalogState.discover,
        catalogState.results,
    ) {
        extractCollectionIndex(catalogState, fetchedSnapshot)
    }

    Column(modifier.fillMaxSize().background(colors.bg)) {
        SubPageTopBar(title = "电影系列", onBack = onBack, scrolled = scrolled, overHero = false)
        if (collections.isEmpty()) {
            CollectionIndexStatus(loadingIndex, catalogState.tmdbKeyMissing) { reloadNonce++ }
        } else {
            CollectionRows(collections, if (isWideScreen) 3 else 2, listState, onOpenCollection)
        }
    }
}

@Composable
private fun CollectionIndexStatus(loading: Boolean, missingKey: Boolean, retry: () -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Box(
        Modifier.fillMaxSize().navigationBarsPadding().padding(start = sidebarInset),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> ProvideLiquidSkeletonPhase {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = metrics.pageMargin, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    repeat(3) {
                        LiquidSkeletonBox(modifier = Modifier.fillMaxWidth().height(176.dp), shape = RoundedCornerShape(16.dp))
                    }
                }
            }
            missingKey -> LiquidEmptyState(
                title = "尚未配置 TMDB 资料源",
                description = "配置 TMDB API Key 后即可浏览完整电影系列与专题合集。",
                icon = LiquidIcons.Collection,
            )
            else -> LiquidEmptyState(
                title = "暂无可展示的电影系列",
                description = "未能获取到电影系列数据，请检查网络连接后重试。",
                icon = LiquidIcons.Collection,
                actionLabel = "重新加载",
                onAction = retry,
            )
        }
    }
}

@Composable
private fun CollectionRows(
    collections: List<CollectionSummaryUi>,
    columns: Int,
    listState: LazyListState,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val rows = remember(collections, columns) {
        listOf(collections.take(columns - 1)) + collections.drop(columns - 1).chunked(columns)
    }
    LazyColumn(
        state = listState, modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(rows.size, key = { rows[it].first().id }) { index ->
            CollectionRow(rows[index], columns, index == 0, onOpenCollection)
        }
    }
}

internal fun collectionSpan(index: Int): Int = if (index == 0) 2 else 1

@Composable
private fun CollectionRow(
    rowItems: List<CollectionSummaryUi>,
    columns: Int,
    firstRow: Boolean,
    onOpenCollection: (MobileRoute.Collection) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val rowHeight = resolveCollectionIndexTileHeight(
        viewportWidthDp = metrics.viewportWidthDp,
        isWideLayout = metrics.isWideLayout,
        isHeroTile = firstRow,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.cardGap)) {
        rowItems.forEachIndexed { i, summary ->
            val span = collectionSpan(if (firstRow) i else i + 1)
            CollectionIndexCard(
                summary = summary,
                modifier = Modifier.weight(span.toFloat()).height(rowHeight),
                onClick = {
                    onOpenCollection(MobileRoute.Collection(
                        id = summary.id, title = summary.title,
                        backdropUrl = summary.backdropUrl ?: summary.posterUrl, sharedKey = summary.sharedKey,
                    ))
                },
            )
        }
        if (!firstRow) repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun CollectionDetailView(
    route: MobileRoute.Collection,
    model: IrisAppViewModel,
    catalogState: CatalogState,
    onBack: () -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val heroHeight = resolveCollectionHeroHeight(IrisLiquidTheme.metrics.viewportHeightDp)
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val coreError by model.container.error.collectAsStateWithLifecycle()

    val collectionId = remember(route.id) { route.id.toLongOrNull() }
    var loadingCollection by remember(route.id) { mutableStateOf(collectionId != null) }
    var retryNonce by remember(route.id) { mutableIntStateOf(0) }

    LaunchedEffect(route.id, retryNonce) {
        val numericId = collectionId ?: return@LaunchedEffect
        loadingCollection = true
        model.catalog.openTmdbCollection(numericId)
    }

    val initialCoreError = remember(route.id, retryNonce) { coreError }
    val freshCoreError = coreError?.takeIf { it != initialCoreError }
    val matchedCollection = catalogState.tmdbCollection?.let { matchesCollectionId(it, route.id) } == true
    LaunchedEffect(matchedCollection, freshCoreError) {
        if (matchedCollection || freshCoreError != null) {
            loadingCollection = false
        }
    }

    val detail = remember(route, catalogState.tmdbCollection) {
        extractCollectionDetail(route, catalogState)
    }
    val hasHero = detail.heroBackdropUrl != null || detail.heroImageUrl != null ||
        detail.heroPosterUrl != null || detail.posterUrl != null
    val scrolled by remember(heroHeight, hasHero, density) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) true
            else resolveCollectionTopBarScrolled(
                scrollOffsetDp = with(density) { listState.firstVisibleItemScrollOffset.toDp().value },
                heroHeightDp = heroHeight.value,
                hasHero = hasHero,
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        CollectionDetailList(
            listState, route.sharedKey, heroHeight, hasHero, detail, loadingCollection && !matchedCollection,
            if (!matchedCollection && collectionId != null && freshCoreError != null) {
                freshCoreError.message ?: "请检查网络连接后重试。"
            } else null,
            onRetry = { retryNonce++ },
            openMemberDetail = { onOpenDetail(it.detailRoute()) },
        )
        CollectionDetailTopBar(
            title = detail.title,
            scrolled = scrolled,
            hasHero = hasHero,
            onBack = onBack,
        )
    }
}

@Composable
private fun BoxScope.CollectionDetailTopBar(
    title: String,
    scrolled: Boolean,
    hasHero: Boolean,
    onBack: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val titleAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(220),
        label = "collectionTopBarTitleAlpha",
    )
    SubPageTopBar(
        title = "",
        onBack = onBack,
        scrolled = scrolled,
        overHero = hasHero,
        modifier = Modifier.align(Alignment.TopCenter),
    )
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(
                start = metrics.pageMargin + sidebarInset + 52.dp,
                end = metrics.pageMargin + 52.dp,
                top = if (metrics.isCompactHeightLandscape) 12.dp else 19.dp,
            )
            .alpha(titleAlpha),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = colors.fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun CollectionMemberUi.detailRoute() =
    MobileRoute.Detail(kind, id, title, posterUrl, backdropUrl, sharedKey)

@Composable
private fun CollectionDetailList(
    listState: LazyListState,
    sharedKey: String,
    heroHeight: Dp,
    hasHero: Boolean,
    detail: CollectionDetailUi,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    openMemberDetail: (CollectionMemberUi) -> Unit,
) {
    val sidebarInset = LocalSidebarContentInsetDp.current
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (hasHero) {
            item(key = "collection-hero", contentType = "collection-hero") {
                CollectionHeroHeader(
                    detail = detail,
                    sharedKey = sharedKey,
                    heroHeight = heroHeight,
                )
            }
        } else {
            item(key = "collection-top-spacer") {
                Spacer(modifier = Modifier.statusBarsPadding().height(68.dp))
            }
        }

        item(key = "collection-title") { CollectionTitle(detail) }
        if (loading) {
            item(key = "collection-loading", contentType = "collection-loading") { CollectionLoadingSkeleton() }
        } else if (error != null) {
            item(key = "collection-error", contentType = "collection-error") {
                LiquidErrorState(
                    title = "无法加载系列合集",
                    description = error,
                    onRetry = onRetry,
                    modifier = Modifier.padding(start = sidebarInset),
                )
            }
        } else if (detail.members.isEmpty()) {
            item(key = "collection-empty", contentType = "collection-empty") {
                LiquidEmptyState(
                    title = "暂无系列作品数据",
                    description = "该合集暂未收录可展示的电影条目。",
                    icon = LiquidIcons.Collection,
                    modifier = Modifier.padding(start = sidebarInset),
                )
            }
        } else {
            item(key = "collection-chronology", contentType = "collection-chronology") {
                CollectionChronologyRail(
                    members = detail.members,
                    onOpenMember = openMemberDetail,
                )
            }

        }
        if (!detail.overview.isNullOrBlank()) {
            item(key = "collection-about", contentType = "collection-about") {
                CollectionAboutSection(overview = detail.overview)
            }
        }

        item(key = "collection-bottom-spacer", contentType = "collection-bottom-spacer") {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CollectionLoadingSkeleton() = ProvideLiquidSkeletonPhase {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidSkeletonBox(
                modifier = Modifier.fillMaxWidth().height(16.dp),
                shape = RoundedCornerShape(6.dp),
            )
            LiquidSkeletonBox(
                modifier = Modifier.fillMaxWidth(0.76f).height(16.dp),
                shape = RoundedCornerShape(6.dp),
            )
        }
        LiquidShelfSkeleton(
            aspect = PosterAspect.Portrait,
            itemCount = 3,
            modifier = Modifier.padding(start = sidebarInset),
        )
    }
}
