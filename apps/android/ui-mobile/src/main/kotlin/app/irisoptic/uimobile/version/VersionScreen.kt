package app.irisoptic.uimobile.version

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlin.math.roundToInt

@Composable
fun VersionScreen(
    route: MobileRoute.Version,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenPlayer: (MobileRoute.Player) -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sourceState by model.sourceSearch.state.collectAsStateWithLifecycle()
    val libraryState by model.library.state.collectAsStateWithLifecycle()
    val playbackState by model.playback.state.collectAsStateWithLifecycle()
    val detail = rememberVersionDetail(route, sourceState, libraryState)

    val routeScopeKey = route.detailKey ?: "${route.kind}:${route.id}"
    var selectedLineIndex by rememberSaveable(routeScopeKey, detail.lines.size) { mutableIntStateOf(0) }
    var selectedRangeIndex by rememberSaveable(routeScopeKey, selectedLineIndex) { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable(routeScopeKey, selectedLineIndex) { mutableStateOf("") }
    var isExpandedSheet by rememberSaveable(routeScopeKey) { mutableStateOf(false) }
    var detailLoadTriggered by remember(route) { mutableStateOf(false) }

    VersionDetailLoadEffect(route, model) { detailLoadTriggered = true }
    LaunchedEffect(detail.activeLineKey, detail.lines) {
        val activeIdx = detail.lines.indexOfFirst { it.key == detail.activeLineKey }
        if (activeIdx >= 0) selectedLineIndex = activeIdx
    }

    val safeLineIndex = selectedLineIndex.coerceIn(0, (detail.lines.lastIndex).coerceAtLeast(0))
    val activeLine = detail.lines.getOrNull(safeLineIndex)
    val listState = rememberLazyListState()
    LaunchedEffect(activeLine?.key, selectedRangeIndex, searchQuery) { listState.scrollToItem(0) }

    val launch = rememberVersionLaunchController(
        routeScopeKey, model, detail, activeLine, sourceState, playbackState, onOpenPlayer,
    )
    val sourceQuery = route.title.ifBlank { detail.title }.takeUnless { it == "片源版本" }.orEmpty()

    VersionSheetContainer(detail.posterUrl, detail.title, isExpandedSheet, { isExpandedSheet = it }, onBack, modifier) {
        VersionSheetHeader(detail, model, launch, onBack) {
            launch.clearTransientState()
            onOpenSources(sourceQuery)
        }
        Spacer(modifier = Modifier.height(14.dp))
        VersionSheetBody(
            loading = isVersionDetailLoading(route, sourceState, detail, detailLoadTriggered),
            detail = detail,
            listState = listState,
            selectedLineIndex = safeLineIndex,
            activeLine = activeLine,
            selectedRangeIndex = selectedRangeIndex,
            searchQuery = searchQuery,
            resolvingItemKey = launch.pendingLaunch?.itemKey,
            onSelectLine = { index ->
                launch.clearTransientState()
                selectedLineIndex = index; selectedRangeIndex = 0; searchQuery = ""
                detail.lines.getOrNull(index)?.let { model.sourceSearch.switchLine(it.raw) }
            },
            onSelectRange = { selectedRangeIndex = it },
            onSearchQueryChange = { searchQuery = it },
            onPlayEpisode = { episode -> launch.startEpisode(detail, activeLine, episode) },
            onChooseFile = { file -> launch.startFile(detail, file) },
            onRetryDetail = {
                val current = model.sourceSearch.state.value
                val key = resolveVersionMediaKey(route, current)
                if (key != null && key != current.detailKey) model.sourceSearch.openDetail(key)
                else model.sourceSearch.retryDetail()
            },
            onOpenSources = { launch.clearTransientState(); onOpenSources(sourceQuery) },
            onOpenSettings = { section -> launch.clearTransientState(); onOpenSettings(section) },
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun rememberVersionDetail(
    route: MobileRoute.Version,
    source: SourceSearchState,
    library: LibraryState,
): VersionDetailUi {
    val cachedDetail = route.detailKey?.let(source::sourceDetailFor)
    val routeMediaKey = resolveVersionMediaKey(route, source)
    val matchedCache = routeMediaKey?.toDetailCacheKey()?.let(source::sourceDetailFor)
    return remember(
        route, routeMediaKey, cachedDetail, matchedCache, source.pack, source.detail,
        source.detailKey, source.detailSeed, source.loadingDetail, source.detailError,
        source.selection, source.files, source.auth, library.history, library.sourceFavorites,
    ) { parseVersionDetail(source, library, route, cachedDetail) }
}

@Composable
private fun VersionSheetHeader(
    detail: VersionDetailUi,
    model: IrisAppViewModel,
    launch: VersionLaunchController,
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
) {
    VersionHeaderSection(
        detail = detail,
        onToggleFavorite = { detail.favoritePayload?.let { model.library.setSourceFavorite(it, !detail.isFavorited) } },
        onClose = onBack,
        modifier = Modifier.padding(horizontal = 18.dp),
    )
    VersionStatusBanners(
        pendingLaunch = launch.pendingLaunch,
        launchErrorMessage = launch.launchErrorMessage,
        canSwitchLine = detail.lines.size > 1,
        onRetry = launch.retryAction,
        onOpenSources = { onOpenSources() },
        onDismissError = launch.dismissError,
    )
}

@Composable
private fun VersionDetailLoadEffect(
    route: MobileRoute.Version,
    model: IrisAppViewModel,
    onTriggered: () -> Unit,
) {
    LaunchedEffect(route) {
        val current = model.sourceSearch.state.value
        val key = resolveVersionMediaKey(route, current)
        if (key != null && shouldRequestVersionDetail(key, current)) {
            model.sourceSearch.openDetail(key)
        }
        onTriggered()
    }
}

@Composable
private fun VersionSheetContainer(
    posterUrl: String?,
    title: String,
    isExpandedSheet: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val size = versionSheetSize(metrics.viewportWidthDp.value, metrics.viewportHeightDp.value, isExpandedSheet)
    val isWideScreen = size.drawerWidth != null
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var panelHeightPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val sheetCorner = size.corner.dp

    Box(modifier = modifier.fillMaxSize()) {
        VersionBackgroundStage(posterUrl = posterUrl, title = title)
        Box(
            modifier = Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onBack,
            ),
        )
        val panelShape = if (isWideScreen) RoundedCornerShape(sheetCorner)
        else RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner)
        val columnModifier = if (isWideScreen) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().navigationBarsPadding()
        LiquidGlassSheet(
            modifier = sheetPanelModifier(size, dragOffsetPx)
                .onSizeChanged { panelHeightPx = it.height.toFloat() },
            shape = panelShape,
        ) {
            Column(modifier = columnModifier) {
                if (!isWideScreen) {
                    VersionSheetDragHandle(
                        isExpanded = isExpandedSheet,
                        onToggleExpand = { onExpandedChange(!isExpandedSheet) },
                        onDragDelta = { delta -> dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(-180f) },
                        onDragEnd = { velocityY ->
                            dragOffsetPx = resolveCompactSheetDrag(
                                dragOffsetPx, velocityY, panelHeightPx, density,
                                onExpand = { onExpandedChange(true) }, onClose = onBack,
                            )
                        },
                    )
                } else {
                    Spacer(modifier = Modifier.height(18.dp))
                }
                content()
            }
        }
    }
}

internal data class VersionSheetSize(val drawerWidth: Float?, val heightFraction: Float?, val maxHeight: Float) {
    val inset get() = if (drawerWidth == null) 0 else 16
    val corner get() = if (drawerWidth == null) 32 else 28
}

internal fun versionSheetSize(width: Float, height: Float, expanded: Boolean = false): VersionSheetSize = when {
    width >= 760f -> VersionSheetSize(minOf(width * 0.49f, 470f), 1f, height)
    width > height && height <= 520f -> VersionSheetSize(
        drawerWidth = null,
        heightFraction = if (expanded) 1f else 0.92f,
        maxHeight = if (expanded) height else height * 0.92f,
    )
    expanded -> VersionSheetSize(null, 1f, height)
    else -> VersionSheetSize(null, null, minOf(height * 0.75f, 640f))
}

private fun BoxScope.sheetPanelModifier(size: VersionSheetSize, dragOffsetPx: Float): Modifier {
    if (size.drawerWidth != null) {
        return Modifier
            .align(Alignment.CenterEnd)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(size.inset.dp)
            .width(size.drawerWidth.dp)
            .fillMaxHeight()
    }
    val panel = Modifier
        .align(Alignment.BottomCenter)
        .statusBarsPadding()
        .padding(top = 8.dp)
        .fillMaxWidth()
        .offset { IntOffset(0, dragOffsetPx.roundToInt().coerceAtLeast(0)) }
    return if (size.heightFraction != null) panel.fillMaxHeight(size.heightFraction)
    else panel.heightIn(max = size.maxHeight.dp)
}
