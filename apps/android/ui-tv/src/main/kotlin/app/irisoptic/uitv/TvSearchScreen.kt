package app.irisoptic.uitv

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility as IrisAnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.irisoptic.designsystem.IrisGlassBackdrop
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPipelinePulse
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.cardImageZoom
import app.irisoptic.designsystem.cardLift
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.listItemEnter
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchGroup
import app.irisoptic.featurestate.SiteSearchState
import uniffi.iris_ffi.FfiMediaCard

private const val TV_OSK_KEYS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
private val DefaultHotSearchTerms = listOf("漫长的季节", "流浪地球", "三体")
private val SearchTileShape = RoundedCornerShape(14.dp)
private const val SearchProgressMs = 250
private const val FastResponseMs = 90L

@Composable
fun TvSearchScreen(
    state: IrisUiState,
    lanRemoteUrl: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSiteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var keyboardOpen by rememberSaveable { mutableStateOf(false) }
    var submittedQuery by rememberSaveable { mutableStateOf(state.searchQuery) }
    val groups = state.searchResults
    val selected = groups.firstOrNull { it.siteKey == selectedSiteKey }
    val results = remember(groups, submittedQuery) { rankedResults(groups, submittedQuery) }
    val arrivals = rememberSearchArrivals(results)

    val keyboardToggle = remember { FocusRequester() }
    val historyEntry = remember { FocusRequester() }
    val keyboardEntry = remember { FocusRequester() }
    val queueEntry = remember { FocusRequester() }
    val resultsEntry = remember { FocusRequester() }
    val ime = LocalSoftwareKeyboardController.current

    val submit: (String) -> Unit = { raw ->
        val cleaned = raw.trim()
        if (cleaned.isNotEmpty()) {
            submittedQuery = cleaned
            selectedSiteKey = null
            onQueryChange(cleaned)
            keyboardOpen = false
            ime?.hide()
            onSearch(cleaned)
        }
    }
    val closeKeyboard: () -> Unit = {
        keyboardOpen = false
        ime?.hide()
        runCatching { keyboardToggle.requestFocus() }
    }
    BackHandler(enabled = keyboardOpen) {
        closeKeyboard()
    }

    val queryBarDownTarget = when {
        state.searchHistory.isNotEmpty() -> historyEntry
        keyboardOpen -> keyboardEntry
        groups.isNotEmpty() -> queueEntry
        else -> null
    }
    val reduced = rememberReducedMotion()
    val entry = remember { MutableTransitionState(reduced).apply { targetState = true } }
    val rise = with(LocalDensity.current) { 6.dp.roundToPx() }
    IrisAnimatedVisibility(
        visibleState = entry,
        modifier = modifier.fillMaxSize(),
        enter = if (reduced) fadeIn(IrisMotion.fast(true)) else fadeIn(IrisMotion.fast()) + slideInVertically(IrisMotion.fast()) { rise },
    ) {
        IrisGlassBackdrop(
            modifier = Modifier.fillMaxSize(),
            alignment = Alignment.TopCenter,
            shape = CircleShape,
            glassModifier = Modifier.padding(horizontal = 48.dp).fillMaxWidth(),
            background = {
                TvSearchWorkspace(
                    state = state,
                    selected = selected,
                    results = results,
                    arrivals = arrivals,
                    submittedQuery = submittedQuery,
                    keyboardOpen = keyboardOpen,
                    keyboardToggle = keyboardToggle,
                    historyEntry = historyEntry,
                    keyboardEntry = keyboardEntry,
                    queueEntry = queueEntry,
                    resultsEntry = resultsEntry,
                    lanRemoteUrl = lanRemoteUrl,
                    onQueryChange = onQueryChange,
                    onSearch = submit,
                    onCloseKeyboard = closeKeyboard,
                    onClearHistory = onClearHistory,
                    onOpenDetail = onOpenDetail,
                    onSelect = {
                        selectedSiteKey = it.takeUnless { k -> k == selected?.siteKey }
                    },
                )
            },
        ) {
            TvSearchQueryBar(
                query = state.searchQuery,
                keyboardOpen = keyboardOpen,
                keyboardToggle = keyboardToggle,
                downTarget = queryBarDownTarget,
                onQueryChange = onQueryChange,
                onSearch = { submit(state.searchQuery) },
                onBack = if (keyboardOpen) closeKeyboard else { { ime?.hide(); onBack() } },
                onRerun = if (groups.isNotEmpty() && submittedQuery.isNotBlank()) { { submit(submittedQuery) } } else null,
                isSearching = state.isSearching,
                onToggle = { ime?.hide(); keyboardOpen = !keyboardOpen },
            )
        }
    }
}

@Composable
private fun TvSearchWorkspace(
    state: IrisUiState,
    selected: SiteSearchGroup?,
    results: List<TvSearchHit>,
    arrivals: SearchArrivals,
    submittedQuery: String,
    keyboardOpen: Boolean,
    keyboardToggle: FocusRequester,
    historyEntry: FocusRequester,
    keyboardEntry: FocusRequester,
    queueEntry: FocusRequester,
    resultsEntry: FocusRequester,
    lanRemoteUrl: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onCloseKeyboard: () -> Unit,
    onClearHistory: () -> Unit,
    onOpenDetail: (String, String) -> Unit,
    onSelect: (String?) -> Unit,
) {
    val palette = IrisTheme.palette
    val groups = state.searchResults
    val sortedGroups = remember(groups) { sortSearchQueueGroups(groups) }
    val query = state.searchQuery.trim()
    val visibleHits = remember(results, selected?.siteKey) { results.filter { selected == null || it.site.siteKey == selected.siteKey } }
    val popular = remember(state.searchResults, state.isSearching, state.tmdbHomeFeed, query) {
        if (state.searchResults.isEmpty() && !state.isSearching) {
            (state.tmdbHomeFeed.trending + state.tmdbHomeFeed.nowPlaying).asSequence()
                .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
                .distinctBy { it.mediaKey.siteKey to it.mediaKey.itemId }.take(6).toList()
        } else {
            emptyList()
        }
    }
    val hasRightFocusable = visibleHits.isNotEmpty() || popular.isNotEmpty()
    val upFromLeftPane = if (state.searchHistory.isNotEmpty()) historyEntry else keyboardToggle
    val downFromHistory = when {
        keyboardOpen -> keyboardEntry
        groups.isNotEmpty() -> queueEntry
        hasRightFocusable -> resultsEntry
        else -> null
    }
    val quickTerms = remember(state.searchHistory) { state.searchHistory.take(3).ifEmpty { DefaultHotSearchTerms } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 48.dp, end = 48.dp, top = 66.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (groups.isNotEmpty()) {
            TvSearchProgress(groups, results.size, state.isSearching)
        } else {
            Column {
                Text("聚合检索", color = palette.tx, style = IrisTypography.pageTitle.copy(fontSize = 38.sp))
                Text("支持遥控器输入拼音首字母或片名，跨站并发搜索", color = palette.tx3, style = IrisTypography.body.copy(fontSize = 15.sp))
            }
        }
        TvSearchHistory(state.searchHistory, historyEntry, keyboardToggle, downFromHistory, onSearch, onClearHistory)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            if (keyboardOpen) {
                TvSearchKeyboardPane(
                    query = state.searchQuery,
                    quickTerms = quickTerms,
                    lanRemoteUrl = lanRemoteUrl,
                    siteCount = groups.size,
                    firstKey = keyboardEntry,
                    upTarget = upFromLeftPane,
                    rightTarget = resultsEntry.takeIf { hasRightFocusable },
                    onQueryChange = onQueryChange,
                    onSearchTerm = onSearch,
                    onSubmit = { onSearch(state.searchQuery) },
                    onShowSiteQueue = onCloseKeyboard,
                )
            } else if (sortedGroups.isNotEmpty()) {
                TvSearchSiteQueue(sortedGroups, selected, results.size, queueEntry, upFromLeftPane, resultsEntry.takeIf { hasRightFocusable }, onSelect)
            }
            TvSearchResults(state, selected, visibleHits, popular, submittedQuery, arrivals, resultsEntry, onSearch, onOpenDetail, { onSelect(null) }, Modifier.weight(1f))
        }
    }
}

private fun sortSearchQueueGroups(groups: List<SiteSearchGroup>): List<SiteSearchGroup> =
    groups.sortedWith(
        compareBy<SiteSearchGroup>(
            { group ->
                when {
                    group.items.isNotEmpty() -> 0
                    group.status == SiteSearchState.Loading || group.status == SiteSearchState.Idle -> 1
                    group.status != SiteSearchState.Error -> 2
                    else -> 3
                }
            },
            { group ->
                if (group.items.isEmpty() && (group.status == SiteSearchState.Loading || group.status == SiteSearchState.Idle)) 0L
                else group.elapsedMs
            },
        ),
    )

@Composable
private fun TvSearchQueryBar(
    query: String,
    keyboardOpen: Boolean,
    keyboardToggle: FocusRequester,
    downTarget: FocusRequester?,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onRerun: (() -> Unit)?,
    isSearching: Boolean,
    onToggle: () -> Unit,
) {
    val palette = IrisTheme.palette
    val input = remember { MutableInteractionSource() }
    val inputFocused by input.collectIsFocusedAsState()
    val down = if (downTarget != null) Modifier.focusProperties { down = downTarget } else Modifier
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvSearchAction("返回", onBack, down, icon = Icons.AutoMirrored.Rounded.ArrowBack)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            interactionSource = input,
            modifier = Modifier
                .weight(1f)
                .then(down)
                .irisPrismFocusRing(focused = inputFocused, shape = CircleShape)
                .clip(CircleShape),
            textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, color = palette.tx, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { field ->
                Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    if (query.isEmpty()) Text("输入首字母或片名…", color = palette.tx3, fontSize = 20.sp)
                    field()
                }
            },
        )
        TvSearchAction(if (keyboardOpen) "收起键盘" else "屏幕键盘", onToggle, down.focusRequester(keyboardToggle))
        TvSearchAction("搜索", onSearch, down, selected = query.isNotBlank())
        if (onRerun != null) TvSearchAction("重新并发", onRerun, down, icon = Icons.Rounded.Refresh, spinning = isSearching)
    }
}

@Composable
private fun TvSearchProgress(groups: List<SiteSearchGroup>, count: Int, searching: Boolean) {
    val palette = IrisTheme.palette
    val completed = groups.count { it.status != SiteSearchState.Loading && it.status != SiteSearchState.Idle }
    val progress by animateFloatAsState(
        targetValue = completed.toFloat() / groups.size.coerceAtLeast(1),
        animationSpec = IrisMotion.tween(SearchProgressMs, rememberReducedMotion()),
        label = "子站检索进度",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (searching) TvSearchSpinner(palette.accent) else Icon(Icons.Rounded.Layers, null, Modifier.size(14.dp), tint = palette.ok)
            Text(
                text = if (searching) "并发请求子站中 ($completed / ${groups.size}) · 已返回 $count 部" else "已完成 $completed 个子站检索 · 聚合 $count 部",
                color = palette.tx2,
                style = MaterialTheme.typography.bodySmall.merge(TabularNums),
            )
        }
        Box(Modifier.fillMaxWidth()) {
            IrisPrismProgressBar(
                progress = progress,
                modifier = Modifier.fillMaxWidth(),
                height = 3.dp,
                trackColor = palette.line,
            )
            if (searching) IrisPipelinePulse(palette.prismEnd.copy(alpha = 0.85f), Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TvSearchHistory(
    history: List<String>,
    entry: FocusRequester,
    upTarget: FocusRequester,
    downTarget: FocusRequester?,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) return
    val navModifier = Modifier.focusProperties { up = upTarget; if (downTarget != null) down = downTarget }
    Row(Modifier.fillMaxWidth().focusGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("搜索历史", style = MaterialTheme.typography.labelLarge, color = IrisTheme.palette.tx2)
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                items = history,
                key = { index, term -> "$index:$term" },
                contentType = { _, _ -> "tv_search_history" },
            ) { index, term ->
                TvSearchAction(term, { onSearch(term) }, if (index == 0) navModifier.focusRequester(entry) else navModifier)
            }
        }
        TvSearchAction("清空历史", onClear, navModifier)
    }
}

@Composable
private fun TvSearchKeyboardPane(
    query: String,
    quickTerms: List<String>,
    lanRemoteUrl: String,
    siteCount: Int,
    firstKey: FocusRequester,
    upTarget: FocusRequester,
    rightTarget: FocusRequester?,
    onQueryChange: (String) -> Unit,
    onSearchTerm: (String) -> Unit,
    onSubmit: () -> Unit,
    onShowSiteQueue: () -> Unit,
) {
    val palette = IrisTheme.palette
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstKey.requestFocus() }
    }
    val rightEscape = if (rightTarget != null) Modifier.focusProperties { right = rightTarget } else Modifier
    Column(
        Modifier
            .width(376.dp)
            .fillMaxHeight()
            .irisGlass(IrisGlassVariant.Strong, SearchTileShape)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (siteCount > 0) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("屏幕键盘", color = palette.tx2, style = MaterialTheme.typography.titleSmall)
                TvSearchAction("子站队列 ($siteCount)", onShowSiteQueue, rightEscape.focusProperties { up = upTarget }, icon = Icons.Rounded.Dns)
            }
        }
        TV_OSK_KEYS.chunked(6).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { colIndex, letter ->
                    val tile = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .then(if (letter == 'A') Modifier.focusRequester(firstKey) else Modifier)
                        .focusProperties {
                            if (rowIndex == 0 && siteCount == 0) up = upTarget
                            if (colIndex == row.lastIndex && rightTarget != null) right = rightTarget
                        }
                    TvSearchAction(letter.toString(), { onQueryChange(query + letter) }, tile, RoundedCornerShape(10.dp), keyTile = true)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvSearchAction(
                label = "空格",
                onClick = { onQueryChange("$query ") },
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(10.dp),
                icon = Icons.Rounded.SpaceBar,
            )
            TvSearchAction(
                label = "退格",
                onClick = { onQueryChange(query.dropLast(1)) },
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(10.dp),
                icon = Icons.AutoMirrored.Rounded.Backspace,
            )
            TvSearchAction(
                label = "清空",
                onClick = { onQueryChange("") },
                modifier = Modifier.weight(1f).height(44.dp).then(rightEscape),
                shape = RoundedCornerShape(10.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quickTerms.forEachIndexed { idx, term ->
                TvSearchAction(
                    label = term,
                    onClick = { onSearchTerm(term) },
                    modifier = Modifier.weight(1f).then(if (idx == quickTerms.lastIndex) rightEscape else Modifier),
                    tint = palette.accent,
                )
            }
        }
        TvSearchAction("搜索", onSubmit, Modifier.fillMaxWidth().height(44.dp).then(rightEscape), selected = query.isNotBlank())
        val remoteText = if (lanRemoteUrl.isNotBlank()) "手机遥控输入 · $lanRemoteUrl" else "连接同一 Wi-Fi 后，可在「连接 / 设置」页开启手机遥控输入"
        Text(remoteText, color = palette.tx3, style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}

@Composable
private fun TvSearchAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    icon: ImageVector? = null,
    selected: Boolean = false,
    keyTile: Boolean = false,
    spinning: Boolean = false,
    tint: Color = IrisTheme.palette.tx,
) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val color = if (selected) palette.priTx else tint
    Row(
        modifier
            .pressScale(interaction, if (keyTile) 1.05f else 1.03f, pressedScale = if (keyTile) 0.94f else 0.95f)
            .irisPrismFocusRing(focused = focused, shape = shape, isCta = selected)
            .then(
                if (selected) Modifier.background(palette.priBg, shape)
                else Modifier.irisGlass(IrisGlassVariant.Surface, shape),
            )
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (keyTile) 0.dp else 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (spinning) TvSearchSpinner(color) else if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = color)
        Text(
            text = label,
            fontSize = if (keyTile) 15.5.sp else 14.5.sp,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private class SearchArrivals(val keys: Set<String>, val newKeys: Set<String>) {
    private val publishedAt = SystemClock.uptimeMillis()
    private val played = mutableSetOf<String>()
    fun shouldAnimate(key: String): Boolean = key in newKeys && key !in played && SystemClock.uptimeMillis() - publishedAt < IrisMotionTokens.durFastMs
    fun markPlayed(key: String) { played.add(key) }
}

@Composable
private fun rememberSearchArrivals(results: List<TvSearchHit>): SearchArrivals {
    val keys = remember(results) { results.mapTo(mutableSetOf()) { it.key } }
    var previous by remember { mutableStateOf<Set<String>>(keys) }
    val arrivals = remember(keys) { SearchArrivals(keys, keys - previous) }
    SideEffect { previous = arrivals.keys }
    return arrivals
}

@Composable
private fun TvSearchResults(
    state: IrisUiState,
    selected: SiteSearchGroup?,
    hits: List<TvSearchHit>,
    popular: List<FfiMediaCard>,
    submittedQuery: String,
    arrivals: SearchArrivals,
    firstItemFocus: FocusRequester,
    onSearch: (String) -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val query = state.searchQuery.trim()
    val title = selected?.siteName ?: when {
        popular.isNotEmpty() && query.isBlank() -> "热门点播片源"
        popular.isNotEmpty() -> "“$query” 的匹配结果"
        submittedQuery.isNotBlank() && state.searchResults.isNotEmpty() -> "“$submittedQuery” 的匹配结果"
        else -> "聚合搜索结果"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = IrisTypography.sectionTitle.copy(fontSize = 22.sp), color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${hits.size + popular.size} 部", color = palette.tx3, style = IrisTypography.body.tabularNums())
        }
        when {
            hits.isNotEmpty() -> TvSearchGrid(5) {
                itemsIndexed(
                    items = hits,
                    key = { _, hit -> hit.key },
                    contentType = { _, _ -> "tv_search_hit" },
                ) { index, hit ->
                    val visible = remember { MutableTransitionState(!arrivals.shouldAnimate(hit.key)).apply { targetState = true } }
                    SideEffect { arrivals.markPlayed(hit.key) }
                    IrisAnimatedVisibility(visibleState = visible, enter = listItemEnter()) {
                        TvSearchPoster(hit.card, hit.site, if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier) {
                            onOpenDetail(hit.card.mediaKey.siteKey, hit.card.mediaKey.itemId)
                        }
                    }
                }
            }
            popular.isNotEmpty() -> TvSearchGrid(3) {
                itemsIndexed(
                    items = popular,
                    key = { idx, c -> "popular:${c.mediaKey.siteKey}:${c.mediaKey.itemId}:$idx" },
                    contentType = { _, _ -> "tv_search_popular" },
                ) { index, card ->
                    TvSearchPoster(card, null, if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier) { onSearch(card.title) }
                }
            }
            else -> TvSearchEmpty(state, selected, submittedQuery, onShowAll)
        }
    }
}

@Composable
private fun TvSearchGrid(maxColumns: Int, content: LazyGridScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = ((maxWidth + 12.dp) / 122.dp).toInt().coerceIn(1, maxColumns)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
private fun TvSearchEmpty(state: IrisUiState, selected: SiteSearchGroup?, submittedQuery: String, onShowAll: () -> Unit) {
    val palette = IrisTheme.palette
    val pending = selected?.status == SiteSearchState.Loading || selected?.status == SiteSearchState.Idle || (selected == null && state.isSearching)
    val text = when {
        pending -> "正在并发拉取各子站搜索结果"
        selected?.status == SiteSearchState.Error -> selected.error?.takeIf { it.isNotBlank() } ?: "该子站请求失败"
        selected != null -> "该子站暂未返回相关作品"
        state.activeSites.none { it.enabled && it.searchable } -> "暂无可搜索的站点，请在源管理中启用配置"
        state.searchResults.isEmpty() -> "输入关键词后开始检索"
        else -> "未在已启用子站中检索到 “$submittedQuery”"
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pending) TvSearchSpinner(palette.accent, Modifier.size(28.dp))
            Text(text, fontSize = 15.sp, color = palette.tx)
            if (pending) Text("最快响应的子站封面将优先呈现", color = palette.tx3, fontSize = 13.sp)
            else if (selected != null) TvSearchAction("查看全部子站结果", onShowAll, selected = true)
        }
    }
}

@Composable
private fun TvSearchPoster(card: FfiMediaCard, site: SiteSearchGroup?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(if (site == null) 12.dp else 14.dp)
    Column(
        modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (site == null) 16f / 10f else 2f / 3f)
                .cardLift(interaction, shape, lift = 4.dp, liftedScale = 1.02f, tvFocusRing = false)
                .irisPrismFocusRing(focused = focused, shape = shape)
                .then(if (!focused) Modifier.border(1.dp, palette.line2, shape) else Modifier)
                .clip(shape),
        ) {
            IrisPosterImage(card.posterUrl, null, Modifier.matchParentSize().cardImageZoom(interaction))
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.48f),
                            0.28f to Color.Transparent,
                            0.66f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.78f),
                        ),
                    ),
            )
            if (site != null) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SearchPosterBadge(site.siteName, Color.White, Modifier.weight(1f, fill = false))
                    if (site.elapsedMs > 0) SearchPosterBadge("${site.elapsedMs}ms", if (site.elapsedMs < FastResponseMs) palette.ok else palette.warn)
                }
            }
            card.remarks?.takeIf(String::isNotBlank)?.let {
                Text(it, Modifier.align(Alignment.BottomStart).padding(8.dp), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TabularNums)
            }
        }
        Text(
            text = card.title,
            color = if (focused) palette.accent else palette.tx,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        card.year?.takeIf(String::isNotBlank)?.let { Text(it, color = palette.tx3, fontSize = 12.5.sp, style = TabularNums) }
    }
}

@Composable
private fun SearchPosterBadge(label: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = label,
        modifier = modifier.background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
        color = color,
        fontSize = 11.sp,
        style = TabularNums,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val QueueTileShape = RoundedCornerShape(16.dp)

internal data class TvSearchHit(val site: SiteSearchGroup, val card: FfiMediaCard) {
    val key: String get() = "${site.siteKey.length}:${site.siteKey}${card.mediaKey.itemId}"
}

internal fun rankedResults(groups: List<SiteSearchGroup>, query: String): List<TvSearchHit> {
    val cleanQuery = query.trim()
    return groups.flatMap { site -> site.items.map { TvSearchHit(site, it) } }.distinctBy { it.key }
        .sortedWith(
            compareBy<TvSearchHit> { hit ->
                when {
                    cleanQuery.isEmpty() -> 0
                    hit.card.title.trim().equals(cleanQuery, ignoreCase = true) -> 0
                    hit.card.title.contains(cleanQuery, ignoreCase = true) -> 1
                    else -> 2
                }
            }.thenBy { it.site.elapsedMs.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE },
        )
}

@Composable
internal fun TvSearchSpinner(color: Color, modifier: Modifier = Modifier.size(14.dp)) {
    if (rememberReducedMotion()) Icon(Icons.Rounded.Refresh, null, modifier, tint = color)
    else CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = 2.dp)
}

@Composable
internal fun TvSearchSiteQueue(
    groups: List<SiteSearchGroup>,
    selected: SiteSearchGroup?,
    total: Int,
    entry: FocusRequester,
    upTarget: FocusRequester,
    rightTarget: FocusRequester?,
    onSelect: (String?) -> Unit,
) {
    val palette = IrisTheme.palette
    val rightEscape = if (rightTarget != null) Modifier.focusProperties { right = rightTarget } else Modifier
    Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Dns, null, Modifier.size(15.dp), tint = palette.tx3)
            Text("并发子站队列", color = palette.tx3, style = IrisTypography.caption.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
        }
        TvSearchQueueRow(
            null,
            total,
            selected == null,
            { onSelect(null) },
            Modifier.padding(horizontal = 2.dp).focusRequester(entry).focusProperties {
                up = upTarget
                if (rightTarget != null) right = rightTarget
            },
        )
        LazyColumn(contentPadding = PaddingValues(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(
                items = groups,
                key = { it.siteKey },
                contentType = { "tv_search_queue_row" },
            ) { group ->
                TvSearchQueueRow(group, group.items.size, selected?.siteKey == group.siteKey, { onSelect(group.siteKey) }, rightEscape)
            }
        }
    }
}

@Composable
private fun TvSearchQueueRow(
    group: SiteSearchGroup?,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val color by animateColorAsState(if (selected) palette.priTx else palette.tx, IrisMotion.press(rememberReducedMotion()))
    val fill by animateColorAsState(
        when {
            selected -> palette.priBg
            focused -> palette.line2
            else -> Color.Transparent
        },
        IrisMotion.press(rememberReducedMotion()),
    )
    Row(
        modifier.fillMaxWidth().pressScale(interaction).irisPrismFocusRing(focused = focused, shape = QueueTileShape, isCta = selected)
            .clip(QueueTileShape).background(fill).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        if (group != null) TvSearchQueueDot(group)
        Column(Modifier.weight(1f)) {
            Text(group?.siteName ?: "全部子站聚合", color = color, style = IrisTypography.label.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (group != null) {
                val msLabel = group.elapsedMs.takeIf { it > 0 }?.let { " · $it ms" }.orEmpty()
                val status = when (group.status) {
                    SiteSearchState.Idle -> "等待请求"
                    SiteSearchState.Loading -> "并发请求中"
                    SiteSearchState.Done -> if (group.items.isEmpty()) "无匹配$msLabel" else "响应$msLabel"
                    SiteSearchState.Empty -> "无匹配$msLabel"
                    SiteSearchState.Error -> "请求失败"
                }
                Text(status, color = color.copy(alpha = .70f), style = IrisTypography.caption.copy(fontSize = 13.5.sp).tabularNums(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            text = if (group?.status == SiteSearchState.Loading) "…" else if (group == null) "$count 个" else "$count",
            color = color.copy(alpha = .80f),
            style = IrisTypography.caption.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold).tabularNums(),
        )
    }
}

@Composable
private fun TvSearchQueueDot(group: SiteSearchGroup) {
    val palette = IrisTheme.palette
    if (group.status == SiteSearchState.Loading) {
        TvSearchSpinner(palette.accent, Modifier.size(12.dp))
        return
    }
    val dotColor = when {
        group.status == SiteSearchState.Error -> palette.err
        group.status == SiteSearchState.Empty || (group.status == SiteSearchState.Done && group.items.isEmpty()) -> palette.tx3.copy(alpha = 0.45f)
        group.status == SiteSearchState.Done && group.elapsedMs in 1..149 -> palette.ok
        group.status == SiteSearchState.Done -> palette.warn
        else -> palette.tx3.copy(alpha = 0.45f)
    }
    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
}
