package app.irisoptic.uitv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility as IrisAnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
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
import app.irisoptic.designsystem.IrisGlassBackdrop
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisPipelinePulse
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SearchRankingUtils
import app.irisoptic.featurestate.SiteSearchGroup
import app.irisoptic.featurestate.SiteSearchState
import uniffi.iris_ffi.FfiMediaCard

private val DefaultHotSearchTerms = listOf("漫长的季节", "流浪地球", "三体")
private const val SearchProgressMs = 250

internal data class TvSearchHit(val site: SiteSearchGroup, val card: FfiMediaCard) {
    val key: String get() = "${site.siteKey.length}:${site.siteKey}${card.mediaKey.itemId}"
}

internal fun rankedResults(groups: List<SiteSearchGroup>, query: String): List<TvSearchHit> =
    SearchRankingUtils.rankAggregatedResults(groups, query)
        .map { TvSearchHit(it.group, it.card) }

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
    val matchTarget = submittedQuery.ifBlank { state.searchQuery }.trim()
    val results = remember(groups, matchTarget) { rankedResults(groups, matchTarget) }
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
    val query = state.searchQuery.trim()
    val matchTarget = submittedQuery.ifBlank { query }
    val sortedGroups = remember(groups, matchTarget) { SearchRankingUtils.sortQueueGroups(groups, matchTarget) }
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
internal fun TvSearchAction(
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

@Composable
internal fun TvSearchSpinner(color: Color, modifier: Modifier = Modifier.size(14.dp)) {
    if (rememberReducedMotion()) Icon(Icons.Rounded.Refresh, null, modifier, tint = color)
    else CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = 2.dp)
}
