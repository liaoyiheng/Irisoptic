package app.irisoptic.uimobile.person

import app.irisoptic.uimobile.detail.GridLine
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.LazyListThresholdLoadMoreEffect
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.navigation.MobileRoute

@Composable
fun PersonScreen(
    route: MobileRoute.Person,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenSources: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val catalogState by model.catalog.state.collectAsStateWithLifecycle()
    val coreError by model.container.error.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val colors = IrisLiquidTheme.colors

    val (provider, kind) = remember(route.source, route.entityKind) {
        resolvePersonProviderAndKind(route.source, route.entityKind)
    }
    var loadingPerson by remember(provider, kind, route.id) { mutableStateOf(true) }
    var retryNonce by remember(provider, kind, route.id) { mutableIntStateOf(0) }

    var lightboxIndex by remember(provider, kind, route.id) { mutableStateOf<Int?>(null) }
    val person = catalogState.personFor(provider, kind, route.id)
        ?: catalogState.tmdbPerson?.takeIf { provider != "bangumi" && matchesPersonId(it, route.id) }
    val personReady = person != null
    LaunchedEffect(provider, kind, route.id, retryNonce) {
        loadingPerson = !personReady
        model.catalog.openPerson(provider, kind, route.id)
    }

    val initialCoreError = remember(provider, kind, route.id, retryNonce) { coreError }
    val freshCoreError = coreError?.takeIf { it != initialCoreError }
    LaunchedEffect(personReady, freshCoreError) {
        if (personReady || freshCoreError != null) {
            loadingPerson = false
        }
    }

    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 72 }
    }

    val detail = remember(route, person) { parsePersonDetail(route, catalogState) }
    val isLoadingPrimary = loadingPerson && !personReady
    val activeError = freshCoreError?.takeIf { !personReady && !loadingPerson }

    val openCredit: (PersonCreditUi) -> Unit = { credit ->
        openPersonCredit(credit, onOpenDetail, onOpenSources)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        SubPageTopBar(
            title = "人物与角色",
            onBack = onBack,
            scrolled = scrolled,
            overHero = false,
        )

        PersonList(
            route, listState, detail, isLoadingPrimary, activeError?.let { it.message ?: "网络请求失败，请重试。" },
            onRetry = { retryNonce++ }, onPhoto = { lightboxIndex = it },
            openCredit = openCredit, onOpenSources = onOpenSources,
        )
    }

    lightboxIndex?.let { index ->
        PersonPhotoLightbox(
            photos = detail.photos,
            initialIndex = index,
            onDismiss = { lightboxIndex = null },
        )
    }
}

@Composable
private fun PersonList(
    route: MobileRoute.Person,
    listState: LazyListState,
    detail: PersonDetailUi,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onPhoto: (Int) -> Unit,
    openCredit: (PersonCreditUi) -> Unit,
    onOpenSources: (String) -> Unit,
) {
    var mediaFilter by rememberSaveable(route.source, route.entityKind, route.id) { mutableStateOf(PersonMediaFilter.All) }
    var roleFilter by rememberSaveable(route.source, route.entityKind, route.id) { mutableStateOf(PersonRoleFilter.All) }
    var visibleCount by rememberSaveable(route.source, route.entityKind, route.id, mediaFilter, roleFilter) {
        mutableIntStateOf(PERSON_CREDITS_BATCH_SIZE)
    }
    val timeline = rememberTimeline(detail, mediaFilter, roleFilter, visibleCount)
    val visible = visibleCount.coerceAtMost(timeline.count)
    val sections = remember(detail, loading) { profileSections(detail, loading) }
    val remaining = timeline.count - visible
    val loadMore: () -> Unit = { visibleCount = visible + PERSON_CREDITS_BATCH_SIZE }
    if (!loading && error == null && visible > 0) {
        key(route, mediaFilter, roleFilter) {
            TimelineEffects(listState, timeline, sections.size + 2, timeline.rows.size, remaining > 0, loadMore)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "person-hero", contentType = "person-hero") { PersonHeroSection(detail = detail, sharedKey = route.sharedKey) }
        if (error != null) {
            item(key = "person-error", contentType = "person-error") {
                LiquidErrorState(title = "无法加载人物资料", description = error, onRetry = onRetry, modifier = Modifier.padding(start = LocalSidebarContentInsetDp.current))
            }
            return@LazyColumn
        }
        items(sections, key = { it.name }, contentType = { it }) { PersonProfileSection(it, detail, onPhoto, openCredit, onOpenSources) }
        if (detail.allCredits.isEmpty() && !loading) return@LazyColumn
        item(key = "person-filmography-controls", contentType = "person-filmography-controls") {
            PersonFilmographyControls(timeline.count, mediaFilter, { mediaFilter = it }, roleFilter, { roleFilter = it })
        }
        when {
            loading -> item(key = "credit-skeletons", contentType = "credit-skeletons") { CreditSkeletons() }
            visible == 0 -> item(key = "person-filter-empty", contentType = "person-filter-empty") {
                EmptyFilmography { mediaFilter = PersonMediaFilter.All; roleFilter = PersonRoleFilter.All }
            }
            else -> timelineRows(timeline, timeline.rows.size, openCredit, onOpenSources)
        }
        if (remaining > 0) item(key = "person-load-more", contentType = "person-load-more") { LoadMoreCredits(remaining, loadMore) }
        item(key = "person-bottom-spacer", contentType = "person-bottom-spacer") { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

private enum class ProfileSection { Loading, Bio, Info, Photos, Works }

private fun profileSections(detail: PersonDetailUi, loading: Boolean) = buildList {
    if (loading) add(ProfileSection.Loading)
    if (!detail.biography.isNullOrBlank()) add(ProfileSection.Bio)
    if (detail.infoRows.isNotEmpty()) add(ProfileSection.Info)
    if (detail.photos.size >= 2) add(ProfileSection.Photos)
    if (detail.representativeWorks.isNotEmpty()) add(ProfileSection.Works)
}

@Composable
private fun PersonProfileSection(
    section: ProfileSection,
    detail: PersonDetailUi,
    onPhoto: (Int) -> Unit,
    openCredit: (PersonCreditUi) -> Unit,
    onOpenSources: (String) -> Unit,
) {
    when (section) {
        ProfileSection.Loading -> PersonSkeletons()
        ProfileSection.Bio -> PersonBiographySection(biography = detail.biography.orEmpty())
        ProfileSection.Info -> PersonProfileCard(rows = detail.infoRows, aliases = detail.aliases)
        ProfileSection.Photos -> PersonPhotosRail(photos = detail.photos, onOpenPhoto = onPhoto)
        ProfileSection.Works -> PersonNotableWorksSection(
            works = detail.representativeWorks,
            onOpenCredit = openCredit,
            onOpenSources = onOpenSources,
        )
    }
}

@Composable
private fun rememberTimeline(
    detail: PersonDetailUi,
    mediaFilter: PersonMediaFilter,
    roleFilter: PersonRoleFilter,
    visibleCount: Int,
): PersonTimeline {
    val columns = personColumns(IrisLiquidTheme.metrics.viewportWidthDp.value.toInt())
    val filtered = remember(detail.allCredits, mediaFilter, roleFilter) {
        filterPersonCredits(detail.allCredits, mediaFilter, roleFilter)
    }
    return remember(filtered, columns, visibleCount) { PersonTimeline(filtered, columns, visibleCount) }
}

private class PersonTimeline(credits: List<PersonCreditUi>, val columns: Int, limit: Int) {
    val count = credits.size
    val rows = buildList {
        var remaining = limit
        for (group in groupCreditsByYear(credits)) {
            if (remaining <= 0) break
            add(TimelineRow("year-${group.sortKey}", group.yearLabel, emptyList()))
            for (line in group.items.take(remaining).chunked(columns)) {
                val credit = line.first()
                val key = "credit-${credit.kind}-${credit.id.ifBlank { credit.title }}-${credit.roleCategory.id}"
                add(TimelineRow(key, null, line))
                remaining -= line.size
            }
        }
    }
}

private data class TimelineRow(val key: String, val year: String?, val credits: List<PersonCreditUi>)

@Composable
private fun TimelineEffects(
    listState: LazyListState,
    timeline: PersonTimeline,
    firstRow: Int,
    rowCount: Int,
    hasMore: Boolean,
    loadMore: () -> Unit,
) {
    // The load button and bottom spacer follow the last credit.
    val itemCount = firstRow + rowCount + if (hasMore) 2 else 1
    LazyListThresholdLoadMoreEffect(listState, itemCount, threshold = 6, enabled = hasMore, onLoadMore = loadMore)
    repeat(timeline.columns) { column ->
        LazyListPrefetchAheadEffect(
            listState, firstRow + rowCount,
            resolveUrl = { timeline.rows.getOrNull(it - firstRow)?.credits?.getOrNull(column)?.posterUrl },
        )
    }
}

private fun LazyListScope.timelineRows(
    timeline: PersonTimeline,
    rowCount: Int,
    openCredit: (PersonCreditUi) -> Unit,
    onOpenSources: (String) -> Unit,
) {
    items(
        count = rowCount,
        key = { timeline.rows[it].key },
        contentType = { if (timeline.rows[it].credits.isEmpty()) "year" else "credit" },
    ) { index ->
        val row = timeline.rows[index]
        val metrics = IrisLiquidTheme.metrics
        val sidebarInset = LocalSidebarContentInsetDp.current
        if (row.credits.isNotEmpty()) {
            Box(Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)) {
                GridLine(row.credits, timeline.columns, 8.dp) { credit ->
                    PersonCreditRowCard(
                        credit = credit,
                        onOpenDetail = { openCredit(credit) },
                        onOpenSources = { onOpenSources(credit.title) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            val colors = IrisLiquidTheme.colors
            Text(
                text = row.year.orEmpty(),
                color = colors.muted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            )
        }
    }
}

@Composable
private fun LoadMoreCredits(remainingCount: Int, onLoadMore: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LocalSidebarContentInsetDp.current, top = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minWidth = 180.dp, minHeight = 44.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                    onLoadMore()
                },
        ) {
            Text(
                text = "加载更多（还剩 $remainingCount 部）",
                color = colors.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun EmptyFilmography(reset: () -> Unit) {
    LiquidEmptyState(
        title = "该筛选条件下暂无作品",
        description = "尝试切换媒体类型或选择全部职责。",
        icon = LiquidIcons.Film,
        actionLabel = "重置筛选",
        onAction = reset,
        modifier = Modifier.padding(start = LocalSidebarContentInsetDp.current),
    )
}

@Composable
private fun PersonSkeletons() {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    ProvideLiquidSkeletonPhase {
        Column(
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidSkeletonBox(
                modifier = Modifier.fillMaxWidth().height(92.dp),
                shape = RoundedCornerShape(16.dp),
            )
            LiquidSkeletonBox(
                modifier = Modifier.fillMaxWidth().height(124.dp),
                shape = RoundedCornerShape(16.dp),
            )
        }
    }
}

@Composable
private fun CreditSkeletons() {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    ProvideLiquidSkeletonPhase {
        Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
            repeat(4) {
                LiquidSkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
                        .height(74.dp),
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
    }
}

private fun openPersonCredit(
    credit: PersonCreditUi,
    onOpenDetail: (MobileRoute.Detail) -> Unit,
    onOpenSources: (String) -> Unit,
) {
    if (credit.isInCatalog && credit.id.isNotBlank()) {
        onOpenDetail(
            MobileRoute.Detail(
                kind = credit.kind,
                id = credit.id,
                title = credit.title,
                posterUrl = credit.posterUrl,
                backdropUrl = credit.backdropUrl,
                sharedKey = credit.sharedKey,
            ),
        )
    } else {
        onOpenSources(credit.title)
    }
}
