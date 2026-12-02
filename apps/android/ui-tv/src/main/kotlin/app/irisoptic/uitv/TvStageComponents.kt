package app.irisoptic.uitv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.popoverEnter
import app.irisoptic.designsystem.popoverExit
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import kotlin.math.roundToInt
import app.irisoptic.featurestate.IrisUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiFilterOption
import uniffi.iris_ffi.FfiMediaCard

@Composable
internal fun Modifier.tvStageReveal(
    identity: Any?,
    distance: Dp,
    initialAlpha: Float = 0f,
    duration: Int = IrisMotionTokens.durFastMs,
): Modifier {
    val reduced = rememberReducedMotion()
    val progress = remember(identity, reduced) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, IrisMotion.tween(duration, reduced)) }
    return graphicsLayer {
        alpha = initialAlpha + (1f - initialAlpha) * progress.value
        translationY = distance.toPx() * (1f - progress.value)
    }
}

@Composable
internal fun TvGlassControl(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: IrisGlassVariant = IrisGlassVariant.Surface,
    fill: Color = Color.Transparent,
    glass: Boolean = true,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Row(
        modifier
            .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f)
            .irisPrismFocusRing(focused = focused, shape = CircleShape)
            .then(if (glass) Modifier.irisGlass(variant, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(fill)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(padding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun <T> TvSlidingSegments(
    items: List<T>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    cinema: Boolean = false,
    label: (T) -> String,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .focusGroup()
            .padding(horizontal = 3.dp, vertical = 4.dp)
            .irisGlass(if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface, CircleShape)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = index == selected
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusedAsState()
            val pillBg by animateColorAsState(
                targetValue = when {
                    isSelected && cinema -> Color.White
                    isSelected -> palette.priBg
                    else -> Color.Transparent
                },
                animationSpec = IrisMotion.fast(reduced),
                label = "tvSegmentBg",
            )
            val ink by animateColorAsState(
                targetValue = when {
                    isSelected && cinema -> Color(0xFF0B0D14L)
                    isSelected -> palette.priTx
                    cinema && focused -> Color.White
                    cinema -> Color.White.copy(alpha = 0.78f)
                    focused -> palette.tx
                    else -> palette.tx2
                },
                animationSpec = IrisMotion.fast(reduced),
                label = "tvSegmentInk",
            )
            Box(
                modifier = Modifier
                    .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.96f)
                    .irisPrismFocusRing(focused = focused, shape = CircleShape, isCta = isSelected)
                    .clip(CircleShape)
                    .background(pillBg, CircleShape)
                    .selectable(
                        selected = isSelected,
                        interactionSource = interactions,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = label(item),
                    color = ink,
                    fontSize = 15.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun TvCatalogStage(
    state: IrisUiState,
    onSelectCategory: (String) -> Unit,
    onUpdateFilter: (groupKey: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenTmdbDetail: (FfiMediaCard) -> Unit,
    onOpenTmdbSettings: () -> Unit,
    fillParentHeight: Boolean = false,
) {
    val palette = IrisTheme.palette
    val gridState = rememberLazyGridState()
    val maxPage = state.catalogPageCount
    val hasMore = maxPage == null || state.catalogPage < maxPage

    LaunchedEffect(gridState, state.catalogItems.size, state.isLoadingCatalog, hasMore) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.distinctUntilChanged().collect { (lastVisible, totalCount) ->
            if (state.catalogItems.isNotEmpty() && hasMore && !state.isLoadingCatalog && totalCount > 0 && lastVisible >= totalCount - 6) {
                onLoadMoreCatalog()
            }
        }
    }

    val containerModifier = if (fillParentHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(720.dp)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        state = gridState,
        modifier = containerModifier.tvStageReveal("catalog", 6.dp),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item(key = "catalog-header", contentType = "tv_catalog_header", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TvCatalogTopBar(state)
                TvCatalogFilterBar(state, onSelectCategory, onUpdateFilter, onClearFilters)
            }
        }
        when {
            state.tmdbMissingKey ->
                item(key = "catalog-missing-key", contentType = "tv_catalog_notice", span = { GridItemSpan(maxLineSpan) }) {
                    TvTmdbCatalogMissingKeyBox(onOpenTmdbSettings)
                }
            state.isLoadingSiteHome || (state.isLoadingCatalog && state.catalogItems.isEmpty()) ->
                item(key = "catalog-loading", contentType = "tv_catalog_notice", span = { GridItemSpan(maxLineSpan) }) { TvNoticeBox("正在加载 TMDB 影库…") }
            state.siteHomeError != null ->
                item(key = "catalog-site-error", contentType = "tv_catalog_notice", span = { GridItemSpan(maxLineSpan) }) { TvNoticeBox("TMDB 影库分类加载失败：${state.siteHomeError}") }
            state.catalogError != null ->
                item(key = "catalog-error", contentType = "tv_catalog_notice", span = { GridItemSpan(maxLineSpan) }) { TvNoticeBox("TMDB 发现列表加载失败：${state.catalogError}") }
            state.catalogItems.isEmpty() ->
                item(key = "catalog-empty", contentType = "tv_catalog_notice", span = { GridItemSpan(maxLineSpan) }) { TvCatalogEmpty(state.selectedFilters.isNotEmpty(), onClearFilters) }
            else -> {
                itemsIndexed(
                    items = state.catalogItems,
                    key = { index, card -> "${card.mediaKey.siteKey}:${card.mediaKey.itemId}:$index" },
                    contentType = { _, _ -> "tv_poster_card" },
                ) { _, card ->
                    TvPosterCard(
                        title = card.title,
                        posterUrl = card.posterUrl,
                        badge = tvCatalogCardBadge(card),
                        subtitle = tvCatalogCardMetadata(card),
                        cardWidth = Dp.Unspecified,
                        onClick = { onOpenTmdbDetail(card) },
                    )
                }
                item(key = "catalog-footer", contentType = "tv_catalog_footer", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                        when {
                            state.isLoadingCatalog -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
                                Text("正在加载更多作品…", color = palette.tx3, fontSize = 14.sp)
                            }
                            hasMore -> TvFocusButton("加载下一页 (第 ${state.catalogPage + 1u} 页)", onLoadMoreCatalog)
                            else -> Text("已展示当前全部 ${state.catalogItems.size} 部作品", color = palette.tx3, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvTmdbCatalogMissingKeyBox(onOpenSettings: () -> Unit) {
    val palette = IrisTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("尚未配置 TMDB API Key", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.tx)
            Text(
                text = "片库现已切换为 TMDB Discover 多维筛选，配置 API Key / Token 后即可浏览电影、剧集、动漫、纪录片与综艺。",
                fontSize = 14.5.sp,
                color = palette.tx2,
            )
        }
        TvFocusButton("前往设置配置 TMDB", onOpenSettings, primary = true)
    }
}

@Composable
private fun TvCatalogTopBar(state: IrisUiState) {
    val palette = IrisTheme.palette
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("TMDB 影库", fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.title, color = palette.tx)
            Text("TMDB Discover 4 维筛选 · 类型 / 地区 / 年代 / 排序 · 点击作品先看详情再搜全站", fontSize = 15.sp, color = palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!state.tmdbMissingKey && !state.isLoadingSiteHome && state.siteHomeError == null && state.catalogError == null && (!state.isLoadingCatalog || state.catalogItems.isNotEmpty())) {
            Text("已加载 ${state.catalogItems.size} 部", style = MaterialTheme.typography.bodyMedium.merge(TabularNums), color = palette.tx3, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvCatalogFilterBar(
    state: IrisUiState,
    onSelectCategory: (String) -> Unit,
    onUpdateFilter: (String, String) -> Unit,
    onClearFilters: () -> Unit,
) {
    val palette = IrisTheme.palette
    val categories = state.siteHome?.categories.orEmpty()
    if (categories.isEmpty() && !state.canFilter) return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (categories.isNotEmpty()) {
            val selected = categories.indexOfFirst { it.id == state.selectedCategoryId }
            TvSlidingSegments(categories, selected, { if (it != selected) onSelectCategory(categories[it].id) }, Modifier.weight(1f, fill = false)) { it.name }
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (state.canFilter) {
            FlowRow(
                modifier = Modifier.irisGlass(shape = RoundedCornerShape(24.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                state.currentCategoryFilters.filter { it.options.isNotEmpty() }.forEach { group ->
                    key(state.selectedCategoryId, group.key) {
                        TvCatalogFilterMenu(group, state.selectedFilters[group.key].orEmpty()) { onUpdateFilter(group.key, it) }
                    }
                }
                if (state.selectedFilters.isNotEmpty()) {
                    TvGlassControl(onClearFilters, Modifier.size(40.dp), glass = false, padding = PaddingValues(0.dp)) {
                        Icon(Icons.Rounded.Refresh, "重置筛选条件", tint = palette.tx3, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TvCatalogEmpty(canReset: Boolean, onClear: () -> Unit) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        Text("当前筛选条件下暂无片源", color = palette.tx2, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        if (canReset) {
            TvFocusButton("重置筛选条件", onClear, primary = true)
        }
    }
}

@Composable
internal fun TvCatalogFilterMenu(group: FfiFilterGroup, value: String, onSelect: (String) -> Unit) {
    val options = remember(group.options) { tvCatalogFilterOptions(group.options) }
    val selectedLabel = options.firstOrNull { it.value == value }?.label
    val triggerLabel = if (value.isBlank() || selectedLabel == null) group.name else "${group.name} · $selectedLabel"
    TvGlassDropdownMenu(triggerLabel, null, value.isNotBlank(), options, value, { if (it != value) onSelect(it) }, glassTrigger = false)
}

@Composable
private fun TvGlassDropdownMenu(
    triggerLabel: String,
    leadingIcon: ImageVector?,
    active: Boolean,
    options: List<FfiFilterOption>,
    selectedValue: String,
    onSelect: (String) -> Unit,
    glassTrigger: Boolean = true,
) {
    val palette = IrisTheme.palette
    val trigger = remember { FocusRequester() }
    val visibility = remember { MutableTransitionState(false) }
    val expanded = visibility.targetState
    val angle by animateFloatAsState(if (expanded) 180f else 0f, IrisMotion.fast(rememberReducedMotion()), label = "tvDropdownArrow")
    val highlighted = expanded || active
    val ink = if (highlighted && !glassTrigger) palette.accent else palette.tx
    var restoreTrigger by remember { mutableStateOf(false) }
    LaunchedEffect(visibility.isIdle, expanded) {
        if (restoreTrigger && visibility.isIdle && !expanded) {
            withFrameNanos { }
            runCatching { trigger.requestFocus() }
            restoreTrigger = false
        }
    }
    Box {
        TvGlassControl(
            onClick = { visibility.targetState = true; restoreTrigger = true },
            modifier = Modifier.height(40.dp).focusRequester(trigger),
            glass = glassTrigger,
            fill = if (!glassTrigger && highlighted) palette.accentSoft else Color.Transparent,
            padding = PaddingValues(horizontal = 16.dp),
        ) {
            if (leadingIcon != null) Icon(leadingIcon, null, Modifier.size(16.dp), tint = palette.accent)
            Text(triggerLabel, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp).rotate(angle), tint = ink)
        }
        if (visibility.currentState || expanded) {
            val close = { visibility.targetState = false }
            val spacing = with(LocalDensity.current) { 8.dp.roundToPx() }
            val position = remember(spacing) {
                object : PopupPositionProvider {
                    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                        val below = anchorBounds.bottom + spacing
                        val above = anchorBounds.top - spacing - popupContentSize.height
                        val y = if (below + popupContentSize.height <= windowSize.height) below else above
                        return IntOffset(
                            anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
                        )
                    }
                }
            }
            Popup(position, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
                AnimatedVisibility(visibleState = visibility, enter = popoverEnter(.96f), exit = popoverExit(.97f)) {
                    TvCatalogFilterOptions(options, selectedValue, expanded) { close(); onSelect(it) }
                }
            }
        }
    }
}

@Composable
private fun TvCatalogFilterOptions(options: List<FfiFilterOption>, value: String, expanded: Boolean, onSelect: (String) -> Unit) {
    val palette = IrisTheme.palette
    val initialFocus = remember { FocusRequester() }
    val selectedIndex = options.indexOfFirst { it.value == value }.coerceAtLeast(0)
    LaunchedEffect(expanded) {
        if (expanded) {
            withFrameNanos { }
            runCatching { initialFocus.requestFocus() }
        }
    }
    Column(
        Modifier
            .widthIn(min = 148.dp, max = 320.dp)
            .heightIn(max = 280.dp)
            .irisGlass(IrisGlassVariant.Strong, RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState())
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { index, option ->
            val selected = option.value == value
            val ink = if (selected) palette.accent else palette.tx
            TvGlassControl(
                onClick = { if (expanded) onSelect(option.value) },
                modifier = if (index == selectedIndex) Modifier.fillMaxWidth().focusRequester(initialFocus) else Modifier.fillMaxWidth(),
                glass = false,
                fill = if (selected) palette.accentSoft else Color.Transparent,
                padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(option.label, Modifier.weight(1f), color = ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Icon(Icons.Rounded.Check, "已选中", Modifier.size(14.dp), tint = ink)
            }
        }
    }
}

@Composable
fun TvFocusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val fgColor = when {
        !enabled -> palette.tx3
        primary -> palette.priTx
        else -> palette.tx
    }
    val surfaceModifier = when {
        !enabled -> Modifier.background(palette.fill, shape).border(1.dp, palette.line, shape)
        primary -> Modifier.background(palette.priBg, shape)
        else -> Modifier.irisGlass(IrisGlassVariant.Surface, shape)
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.97f)
            .irisPrismFocusRing(focused = focused && enabled, shape = shape, isCta = primary)
            .then(surfaceModifier)
            .clip(shape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.55f)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = fgColor, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TvWorkspacePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.5.sp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 9.dp),
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val fgColor = when {
        !enabled -> palette.tx3
        primary -> palette.priTx
        else -> palette.tx
    }
    val surfaceModifier = when {
        !enabled -> Modifier.background(palette.fill, CircleShape).border(1.dp, palette.line, CircleShape)
        primary -> Modifier.background(palette.priBg, CircleShape)
        else -> Modifier.irisGlass(IrisGlassVariant.Surface, CircleShape)
    }

    Row(
        modifier = modifier
            .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.97f)
            .irisPrismFocusRing(focused = focused && enabled, shape = CircleShape, isCta = primary)
            .then(surfaceModifier)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.55f)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = fgColor, modifier = Modifier.size(17.dp))
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun TvFocusChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingDotColor: Color? = null,
    trailingText: String? = null,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val bgColor = when {
        selected -> palette.accentSoft
        focused -> palette.bgElev2
        else -> palette.bgElev
    }
    val fgColor = when {
        selected -> palette.accent
        focused -> palette.tx
        else -> palette.tx2
    }
    val border = if (selected) BorderStroke(1.dp, palette.accentLine) else BorderStroke(1.dp, palette.line)

    Row(
        modifier = modifier
            .height(42.dp)
            .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.97f)
            .irisPrismFocusRing(focused = focused, shape = shape)
            .clip(shape)
            .background(bgColor, shape)
            .then(if (!focused) Modifier.border(border, shape) else Modifier)
            .clickable(
                interactionSource = interactions,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingDotColor != null) Box(Modifier.size(8.dp).clip(CircleShape).background(leadingDotColor))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            color = fgColor,
            maxLines = 1,
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused || selected) palette.accent else palette.tx3,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TvQrVisualBox(payload: String, size: Dp = 112.dp, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    val cleanPayload = payload.trim()
    val matrix = remember(cleanPayload) {
        if (cleanPayload.isEmpty()) null else TvQrEncoder.encode(cleanPayload)
    }
    val quietZone = (size * 0.08f).coerceAtLeast(8.dp)
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, palette.line2),
    ) {
        if (matrix != null) {
            Canvas(Modifier.fillMaxSize().padding(quietZone)) {
                val n = matrix.size
                if (n <= 0) return@Canvas
                val side = this.size.minDimension
                val offsetX = (this.size.width - side) / 2f
                val offsetY = (this.size.height - side) / 2f
                for (r in 0 until n) {
                    val y0 = offsetY + (r * side / n).roundToInt().toFloat()
                    val y1 = offsetY + ((r + 1) * side / n).roundToInt().toFloat()
                    val row = matrix[r]
                    for (c in 0 until n) {
                        if (row[c]) {
                            val x0 = offsetX + (c * side / n).roundToInt().toFloat()
                            val x1 = offsetX + ((c + 1) * side / n).roundToInt().toFloat()
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x0, y0),
                                size = Size((x1 - x0).coerceAtLeast(1f), (y1 - y0).coerceAtLeast(1f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun tvOutlinedTextFieldColors(): TextFieldColors {
    val palette = IrisTheme.palette
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.tx,
        unfocusedTextColor = palette.tx,
        disabledTextColor = palette.tx3,
        focusedContainerColor = palette.bgElev,
        unfocusedContainerColor = palette.bgElev.copy(alpha = 0.72f),
        disabledContainerColor = palette.bgElev.copy(alpha = 0.45f),
        cursorColor = palette.accent,
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.line2,
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.tx2,
        focusedPlaceholderColor = palette.tx3,
        unfocusedPlaceholderColor = palette.tx3,
        focusedSupportingTextColor = palette.tx3,
        unfocusedSupportingTextColor = palette.tx3,
    )
}

@Composable
internal fun TvNoticeBox(message: String) {
    val palette = IrisTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(16.dp))
            .padding(20.dp),
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = palette.tx2)
    }
}
