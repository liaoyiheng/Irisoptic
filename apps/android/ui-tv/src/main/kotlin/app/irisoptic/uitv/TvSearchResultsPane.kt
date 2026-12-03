package app.irisoptic.uitv

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility as IrisAnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.cardImageZoom
import app.irisoptic.designsystem.cardLift
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.listItemEnter
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchGroup
import app.irisoptic.featurestate.SiteSearchState
import uniffi.iris_ffi.FfiMediaCard

private const val FastResponseMs = 90L
private val QueueTileShape = RoundedCornerShape(16.dp)

internal class SearchArrivals(val keys: Set<String>, val newKeys: Set<String>) {
    private val publishedAt = SystemClock.uptimeMillis()
    private val played = mutableSetOf<String>()
    fun shouldAnimate(key: String): Boolean = key in newKeys && key !in played && SystemClock.uptimeMillis() - publishedAt < IrisMotionTokens.durFastMs
    fun markPlayed(key: String) { played.add(key) }
}

@Composable
internal fun rememberSearchArrivals(results: List<TvSearchHit>): SearchArrivals {
    val keys = remember(results) { results.mapTo(mutableSetOf()) { it.key } }
    var previous by remember { mutableStateOf<Set<String>>(keys) }
    val arrivals = remember(keys) { SearchArrivals(keys, keys - previous) }
    SideEffect { previous = arrivals.keys }
    return arrivals
}

@Composable
internal fun TvSearchResults(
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
