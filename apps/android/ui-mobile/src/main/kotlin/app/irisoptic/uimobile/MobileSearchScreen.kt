package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCrossfadeBackdrop
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPipelinePulse
import app.irisoptic.designsystem.IrisRadiusTokens
import app.irisoptic.designsystem.IrisSlidingPill
import app.irisoptic.designsystem.IrisStageVeil
import app.irisoptic.designsystem.IrisStageVeilVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.listItemEnter
import app.irisoptic.designsystem.overlayFade
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchGroup
import app.irisoptic.featurestate.SiteSearchState
import uniffi.iris_ffi.FfiMediaCard

private val SearchHeaderInset = 16.dp
private val SearchHeaderTop = 12.dp
private val SearchControlSize = 40.dp
private val SearchControlGap = 10.dp
private const val SearchProgressMs = IrisMotionTokens.durProgressMs
private const val SearchSpinMs = IrisMotionTokens.durSpinMs

@Composable
fun MobileSearchScreen(
    state: IrisUiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenSourceSheet: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenDetailWithMatches: ((siteKey: String, itemId: String, matches: List<SearchSiteMatch>) -> Unit)? = null,
) {
    var selectedSiteFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val groups = state.searchResults
    val sortedGroups = remember(groups) { sortSearchQueueGroups(groups) }
    var activeQuery by rememberSaveable { mutableStateOf(state.searchQuery) }
    LaunchedEffect(state.isSearching) {
        if (state.isSearching) activeQuery = state.searchQuery.trim()
    }
    val selectedSite = selectedSiteFilter?.takeIf { key -> groups.any { it.siteKey == key } }
    val matchTarget = (activeQuery.ifBlank { state.searchQuery }).trim()
    val results = remember(groups, matchTarget) {
        groups.flatMap { group -> group.items.map { SearchResult(group, it) } }
            .distinctBy { it.key }
            .sortedWith(
                compareBy<SearchResult>(
                    { !it.isExactMatch(matchTarget) },
                    { it.group.elapsedMs },
                ),
            )
    }
    val visibleItems = remember(results, selectedSite) {
        results.filter { selectedSite == null || it.group.siteKey == selectedSite }
    }
    val backdrop = visibleItems.firstOrNull()?.card?.posterUrl
        ?: results.firstOrNull()?.card?.posterUrl
    val hasSearchableSite = state.activeSites.any { it.enabled && it.searchable }
    val keyboard = LocalSoftwareKeyboardController.current
    val submit: (String) -> Unit = { keyword ->
        val cleaned = keyword.trim()
        if (cleaned.isNotEmpty()) {
            selectedSiteFilter = null
            activeQuery = cleaned
            keyboard?.hide()
            onSearch(cleaned)
        }
    }
    val effectiveRefreshQuery = state.searchQuery.trim().ifEmpty { activeQuery.trim() }
    val reducedMotion = rememberReducedMotion()
    val rotation = rememberSearchRotation(state.isSearching && !reducedMotion)
    val workspace: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            SearchBackdrop(backdrop)
            Column(Modifier.fillMaxSize()) {
                SearchHeader(
                    query = state.searchQuery,
                    onQueryChange = onQueryChange,
                    onSubmitInput = { submit(state.searchQuery) },
                    groups = groups,
                    totalCount = results.size,
                    isSearching = state.isSearching,
                    reducedMotion = reducedMotion,
                    rotation = rotation,
                    canSearch = hasSearchableSite && effectiveRefreshQuery.isNotEmpty(),
                    onBack = onBack,
                    onRefresh = { submit(effectiveRefreshQuery) },
                )
                if (sortedGroups.isNotEmpty()) {
                    SearchSiteRail(sortedGroups, results.size, selectedSite, rotation) { selectedSiteFilter = it }
                }
                SearchResultsGrid(
                    allResults = results,
                    visibleResults = visibleItems,
                    state = state,
                    activeQuery = activeQuery,
                    selectedSite = selectedSite,
                    hasSearchableSite = hasSearchableSite,
                    rotation = rotation,
                    onOpenDetail = onOpenDetail,
                    onOpenDetailWithMatches = onOpenDetailWithMatches,
                    onOpenSourceSheet = onOpenSourceSheet,
                    onShowAll = { selectedSiteFilter = null },
                    onClearHistory = onClearHistory,
                    onSearch = submit,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (onBack != null) {
        Box(modifier) { workspace() }
    } else {
        val pageVisibility = remember { MutableTransitionState(reducedMotion).apply { targetState = true } }
        AnimatedVisibility(visibleState = pageVisibility, enter = overlayFade().first, modifier = modifier) {
            workspace()
        }
    }
}

@Composable
private fun SearchBackdrop(posterUrl: String?) {
    if (posterUrl.isNullOrBlank()) return
    val palette = IrisTheme.palette
    Box(Modifier.fillMaxSize().background(palette.bg)) {
        IrisCrossfadeBackdrop(
            src = posterUrl,
            ambientHue = Color.Transparent,
            blurStage = true,
            modifier = Modifier.fillMaxSize(),
        )
        IrisStageVeil(
            variant = IrisStageVeilVariant.Workspace,
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun SearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val textStyle = LocalTextStyle.current.copy(fontSize = 14.sp, color = palette.tx)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .height(SearchControlSize)
            .clip(CircleShape)
            .background(palette.bgElev)
            .border(1.dp, palette.line2, CircleShape)
            .semantics { contentDescription = "多站并发检索关键词" },
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(palette.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        decorationBox = { innerTextField ->
            Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(16.dp), tint = palette.tx3)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    if (query.isEmpty()) {
                        Text(
                            "片名或首字母（支持多站并发）",
                            style = textStyle,
                            color = palette.tx3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, "清空关键词", Modifier.size(16.dp), tint = palette.tx3)
                    }
                }
            }
        },
    )
}

@Composable
private fun SearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitInput: () -> Unit,
    groups: List<SiteSearchGroup>,
    totalCount: Int,
    isSearching: Boolean,
    reducedMotion: Boolean,
    rotation: () -> Float,
    canSearch: Boolean,
    onBack: (() -> Unit)?,
    onRefresh: () -> Unit,
) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().padding(horizontal = SearchHeaderInset, vertical = SearchHeaderTop)) {
        if (onBack == null) {
            Text(
                text = "聚合检索",
                modifier = Modifier.padding(bottom = 10.dp),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SearchControlGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(SearchControlSize).irisGlass(IrisGlassVariant.Surface, CircleShape),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", Modifier.size(16.dp), tint = palette.tx)
                }
            }
            SearchInput(
                query = query,
                onQueryChange = onQueryChange,
                onSubmit = onSubmitInput,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(SearchControlSize)
                    .pressScale(interaction, hoverScale = 1.03f, pressedScale = .95f)
                    .irisGlass(IrisGlassVariant.Surface, CircleShape)
                    .clickable(interaction, indication = null, enabled = canSearch, role = Role.Button, onClick = onRefresh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    if (groups.isEmpty()) "并发请求全部子站" else "重新并发请求全部子站",
                    Modifier.size(16.dp).graphicsLayer { rotationZ = rotation() },
                    tint = if (canSearch) palette.tx else palette.tx3,
                )
            }
        }
        if (groups.isNotEmpty()) SearchProgress(groups, totalCount, isSearching, reducedMotion)
    }
    HorizontalDivider(color = palette.line)
}

@Composable
private fun SearchProgress(
    groups: List<SiteSearchGroup>,
    totalCount: Int,
    isSearching: Boolean,
    reducedMotion: Boolean,
) {
    val palette = IrisTheme.palette
    val resolvedCount = groups.count { !it.status.isPending() }
    val progress by animateFloatAsState(
        targetValue = resolvedCount.toFloat() / groups.size,
        animationSpec = if (reducedMotion) IrisMotion.tween(SearchProgressMs, reducedMotion = true)
        else tween(SearchProgressMs, easing = LinearOutSlowInEasing),
        label = "Search progress width",
    )
    Row(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSearching) SearchSpinner(palette.accent, Modifier.size(14.dp), reducedMotion)
        else Icon(Icons.Rounded.Layers, null, Modifier.size(14.dp), tint = palette.ok)
        Text(
            text = if (isSearching) "并发请求子站中 ($resolvedCount / ${groups.size}) · 已返回 $totalCount 个结果"
            else "已完成 ${groups.size} 个子站并发检索 · 聚合 $totalCount 个结果",
            fontSize = 12.5.sp,
            color = palette.tx2,
            style = LocalTextStyle.current.merge(TabularNums),
        )
    }
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(palette.line)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(IrisTheme.prismBrush, CircleShape))
        if (isSearching) IrisPipelinePulse(palette.prismEnd, Modifier.fillMaxSize())
    }
}

@Composable
private fun SearchSiteRail(
    groups: List<SiteSearchGroup>,
    totalCount: Int,
    selectedSite: String?,
    rotation: () -> Float,
    onSelect: (String?) -> Unit,
) {
    val palette = IrisTheme.palette
    val siteKeys = remember(groups) { listOf(null) + groups.map { it.siteKey } }
    val byKey = remember(groups) { groups.associateBy { it.siteKey } }
    IrisSlidingPill(
        items = siteKeys,
        selectedIndex = siteKeys.indexOf(selectedSite),
        onSelect = { onSelect(siteKeys[it]) },
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .irisGlass(IrisGlassVariant.Surface, CircleShape)
            .padding(4.dp),
        pillColor = palette.priBg,
        selectedColor = palette.priTx,
        unselectedColor = palette.tx2,
    ) { siteKey, _ ->
        SearchSiteLabel(byKey[siteKey], totalCount, rotation)
    }
    HorizontalDivider(color = palette.line)
}

@Composable
private fun SearchSiteLabel(group: SiteSearchGroup?, totalCount: Int, rotation: () -> Float) {
    val palette = IrisTheme.palette
    val ink = LocalContentColor.current
    val style = LocalTextStyle.current.merge(TabularNums)
    if (group == null) {
        Text("全部站源 ($totalCount)", style = style, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
            when (group.status) {
                SiteSearchState.Loading -> Icon(Icons.Rounded.Refresh, null,
                    Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation() }, tint = ink)
                SiteSearchState.Done -> Box(Modifier.size(6.dp).background(palette.ok, CircleShape))
                SiteSearchState.Error -> Box(Modifier.size(6.dp).background(palette.warn, CircleShape))
                SiteSearchState.Empty, SiteSearchState.Idle -> Box(Modifier.size(6.dp).background(ink.copy(alpha = .45f), CircleShape))
            }
        }
        Text(group.siteName, style = style, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(
            if (group.status.isPending()) "…" else group.items.size.toString(),
            style = style, fontSize = 12.5.sp, color = ink.copy(alpha = .65f),
            modifier = if (group.status == SiteSearchState.Error) Modifier.semantics { contentDescription = "检索失败" }
            else Modifier,
        )
    }
}

private fun SiteSearchState.isPending() = this == SiteSearchState.Idle || this == SiteSearchState.Loading

private fun sortSearchQueueGroups(groups: List<SiteSearchGroup>): List<SiteSearchGroup> =
    groups.sortedWith(
        compareBy<SiteSearchGroup>(
            { group ->
                when {
                    group.items.isNotEmpty() -> 0
                    group.status.isPending() -> 1
                    group.status != SiteSearchState.Error -> 2
                    else -> 3
                }
            },
            { group -> if (group.items.isEmpty() && group.status.isPending()) 0L else group.elapsedMs },
        ),
    )

@Composable
private fun rememberSearchRotation(active: Boolean): () -> Float {
    if (!active) return { 0f }
    val transition = rememberInfiniteTransition(label = "Search spinner")
    val angle = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(SearchSpinMs, easing = LinearEasing)),
        label = "Search rotation",
    )
    return angle::value
}

@Composable
private fun SearchSpinner(color: Color, modifier: Modifier, reducedMotion: Boolean) {
    if (reducedMotion) CircularProgressIndicator(progress = { .75f }, modifier = modifier, color = color, strokeWidth = 1.5.dp)
    else CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = 1.5.dp)
}

internal data class SearchResult(val group: SiteSearchGroup, val card: FfiMediaCard) {
    val key = "${group.siteKey.length}:${group.siteKey}${card.mediaKey.itemId}"
    fun isExactMatch(query: String): Boolean =
        query.isNotEmpty() && card.title.trim().equals(query, ignoreCase = true)
}

private fun normalizeCompareTitle(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), " ")

private fun collectSearchSiteMatches(
    allResults: List<SearchResult>,
    selected: SearchResult,
): List<SearchSiteMatch> {
    val targetTitle = normalizeCompareTitle(selected.card.title)
    val matches = allResults.filter { candidate ->
        (candidate.card.mediaKey.siteKey == selected.card.mediaKey.siteKey &&
            candidate.card.mediaKey.itemId == selected.card.mediaKey.itemId) ||
            normalizeCompareTitle(candidate.card.title) == targetTitle
    }
    val bySite = matches.associateBy { it.group.siteKey }.toMutableMap().apply {
        put(selected.group.siteKey, selected)
    }
    return matches.asSequence()
        .map { it.group.siteKey }
        .distinct()
        .mapNotNull { bySite[it] }
        .map { item ->
            SearchSiteMatch(
                siteKey = item.card.mediaKey.siteKey,
                siteName = item.group.siteName,
                itemId = item.card.mediaKey.itemId,
                elapsedMs = item.group.elapsedMs,
                healthy = item.group.status == SiteSearchState.Done,
            )
        }
        .toList()
}

@Composable
private fun SearchResultsGrid(
    allResults: List<SearchResult>,
    visibleResults: List<SearchResult>,
    state: IrisUiState,
    activeQuery: String,
    selectedSite: String?,
    hasSearchableSite: Boolean,
    rotation: () -> Float,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenDetailWithMatches: ((siteKey: String, itemId: String, matches: List<SearchSiteMatch>) -> Unit)?,
    onOpenSourceSheet: () -> Unit,
    onShowAll: () -> Unit,
    onClearHistory: () -> Unit,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Keep entrances scoped to each reply, including when a card leaves the lazy viewport or site filter.
    val revealed = remember { mutableSetOf<String>() }
    LaunchedEffect(allResults) { revealed.retainAll(allResults.mapTo(mutableSetOf()) { it.key }) }
    val reducedMotion = rememberReducedMotion()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = navBottom + 96.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (hasSearchableSite && visibleResults.isNotEmpty()) {
            items(
                items = visibleResults,
                key = { it.key },
                contentType = { "search_result" },
            ) { result ->
                val shown = remember(result.key) {
                    MutableTransitionState(result.key in revealed || reducedMotion).apply { targetState = true }
                }
                LaunchedEffect(result.key) { revealed.add(result.key) }
                AnimatedVisibility(visibleState = shown, enter = listItemEnter()) {
                    SearchResultCard(result.group, result.card) {
                        if (onOpenDetailWithMatches != null) {
                            onOpenDetailWithMatches(
                                result.card.mediaKey.siteKey,
                                result.card.mediaKey.itemId,
                                collectSearchSiteMatches(allResults, result),
                            )
                        } else {
                            onOpenDetail(result.card.mediaKey.siteKey, result.card.mediaKey.itemId)
                        }
                    }
                }
            }
        } else {
            item(key = "search_empty", contentType = "search_empty", span = { GridItemSpan(maxLineSpan) }) {
                val selectedSiteError = state.searchResults
                    .firstOrNull { it.siteKey == selectedSite && it.status == SiteSearchState.Error }
                    ?.error
                    ?.takeIf { it.isNotBlank() }
                SearchEmptyState(
                    state.isSearching,
                    hasSearchableSite,
                    state.searchResults.isNotEmpty(),
                    activeQuery,
                    selectedSite,
                    selectedSiteError,
                    rotation,
                    onOpenSourceSheet,
                    onShowAll,
                )
            }
            if (state.searchResults.isEmpty() && !state.isSearching && state.searchHistory.isNotEmpty()) {
                item(key = "search_history", contentType = "search_history", span = { GridItemSpan(maxLineSpan) }) {
                    SearchHistory(state.searchHistory, onClearHistory, onSearch)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistory(keywords: List<String>, onClear: () -> Unit, onSearch: (String) -> Unit) {
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("搜索历史", fontSize = 13.sp, color = palette.tx2)
            Text("清空", fontSize = 13.sp, color = palette.tx3, modifier = Modifier.clickable(onClick = onClear))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keywords.forEach { keyword -> MobileChipButton(label = keyword, selected = false, onClick = { onSearch(keyword) }) }
        }
    }
}

@Composable
private fun SearchEmptyState(
    isSearching: Boolean,
    hasSearchableSite: Boolean,
    hasResults: Boolean,
    activeQuery: String,
    selectedSite: String?,
    selectedSiteError: String?,
    rotation: () -> Float,
    onOpenSourceSheet: () -> Unit,
    onShowAll: () -> Unit,
) {
    val palette = IrisTheme.palette
    val verticalPadding = if (!hasResults && !isSearching && hasSearchableSite) 28.dp else 56.dp
    Column(
        Modifier.fillMaxWidth().padding(vertical = verticalPadding, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            !hasSearchableSite -> {
                SearchEmptyIconBadge(Icons.Rounded.Layers, palette.tx3)
                SearchEmptyTitle("暂无可搜索站点")
                SearchEmptySubtitle("请先在多仓与站源中启用至少一个支持搜索的站点。")
                SearchEmptyAction("打开源管理", onOpenSourceSheet)
            }
            isSearching -> {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceWell)
                        .border(1.dp, palette.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        null,
                        Modifier.size(22.dp).graphicsLayer { rotationZ = rotation() },
                        tint = palette.accent,
                    )
                }
                SearchEmptyTitle("正在并发拉取各子站搜索结果")
                SearchEmptySubtitle("最快响应的子站封面将优先呈现")
            }
            !hasResults -> {
                SearchEmptyIconBadge(Icons.Rounded.Search, palette.accent)
                SearchEmptyTitle("输入片名开始跨站搜索")
                SearchEmptySubtitle("支持片名、导演或首字母，多站源并发实时比对。")
            }
            selectedSite != null -> {
                SearchEmptyIconBadge(Icons.Rounded.SearchOff, palette.tx3)
                SearchEmptyTitle(selectedSiteError ?: "该子站暂未返回相关作品")
                SearchEmptySubtitle("可切换其他站源标签查看全部匹配结果。")
                SearchEmptyAction("查看全部子站结果", onShowAll)
            }
            else -> {
                SearchEmptyIconBadge(Icons.Rounded.SearchOff, palette.tx3)
                SearchEmptyTitle("未在已启用子站中检索到 “$activeQuery”")
                SearchEmptySubtitle("试试缩短关键词、换用别名或检查已启用站源。")
            }
        }
    }
}

@Composable
private fun SearchEmptyIconBadge(icon: ImageVector, tint: Color) {
    val palette = IrisTheme.palette
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(palette.surfaceWell)
            .border(1.dp, palette.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SearchEmptyTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = IrisTypography.body.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.Center,
        color = IrisTheme.palette.tx)
}

@Composable
private fun SearchEmptySubtitle(text: String) {
    Text(
        text = text,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        textAlign = TextAlign.Center,
        color = IrisTheme.palette.tx3,
    )
}

@Composable
private fun SearchEmptyAction(label: String, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    Text(
        label,
        Modifier.padding(top = 12.dp).pressScale(interaction).clip(CircleShape).background(palette.priBg)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        color = palette.priTx, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SearchResultCard(group: SiteSearchGroup, card: FfiMediaCard, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(IrisRadiusTokens.card.dp)
    Column(Modifier.pressScale(interaction, hoverScale = 1f, pressedScale = .97f)
        .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).shadow(8.dp, shape).clip(shape).border(1.dp, palette.line, shape)) {
            MobilePosterFrame(
                posterUrl = card.posterUrl,
                title = card.title,
                toneIndex = card.title.hashCode(),
                modifier = Modifier.matchParentSize(),
                cornerRadius = IrisRadiusTokens.card.dp,
            )
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .48f), .28f to Color.Transparent,
                .66f to Color.Transparent, 1f to Color.Black.copy(alpha = .78f),
            )))
            Box(
                Modifier.fillMaxWidth().padding(10.dp),
            ) {
                SearchPosterTag(group.siteName)
            }
            card.remarks?.takeIf(String::isNotBlank)?.let { remarks ->
                Text(
                    remarks, Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp),
                    color = Color.White.copy(alpha = .9f), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    style = LocalTextStyle.current.merge(TabularNums), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            card.title, Modifier.padding(top = 10.dp), color = palette.tx, fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.heading,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        card.year?.takeIf(String::isNotBlank)?.let {
            Text(it, Modifier.padding(top = 2.dp), color = palette.tx3, fontSize = 11.5.sp,
                style = LocalTextStyle.current.merge(TabularNums), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchPosterTag(label: String, color: Color = Color.White) {
    Text(
        label, Modifier.background(Color.Black.copy(alpha = .55f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
        fontSize = 11.sp, color = color, fontWeight = FontWeight.Medium, maxLines = 1,
        style = LocalTextStyle.current.merge(TabularNums), overflow = TextOverflow.Ellipsis,
    )
}
