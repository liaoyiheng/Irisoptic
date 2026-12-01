package app.irisoptic.uitv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiMediaCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvHomeScreen(
    state: IrisUiState,
    onSelectDoubanCategory: (String) -> Unit,
    onRefreshDouban: () -> Unit,
    onClickDoubanCard: (String) -> Unit,
    onSelectSite: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onUpdateFilter: (groupKey: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onFocusAccentChange: ((Color?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var subMode by rememberSaveable { mutableIntStateOf(0) } // 0=首页推荐, 1=站点片库

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Sub-mode switcher row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusChip(
                    text = "首页推荐",
                    selected = subMode == 0,
                    onClick = { subMode = 0 },
                )
                TvFocusChip(
                    text = "站点片库",
                    selected = subMode == 1,
                    onClick = { subMode = 1 },
                )
            }
            TvFocusButton(
                text = state.selectedSite?.name ?: "源管理",
                icon = Icons.Rounded.Tune,
                onClick = onOpenSourceDrawer,
            )
        }

        if (subMode == 0) {
            TvDiscoverStage(
                state = state,
                onSelectDoubanCategory = onSelectDoubanCategory,
                onRefreshDouban = onRefreshDouban,
                onClickDoubanCard = onClickDoubanCard,
                onOpenDetail = onOpenDetail,
                onOpenSourceDrawer = onOpenSourceDrawer,
                onFocusAccentChange = onFocusAccentChange,
            )
        } else {
            TvCatalogStage(
                state = state,
                onSelectSite = onSelectSite,
                onSelectCategory = onSelectCategory,
                onUpdateFilter = onUpdateFilter,
                onClearFilters = onClearFilters,
                onLoadMoreCatalog = onLoadMoreCatalog,
                onOpenDetail = onOpenDetail,
                onClickDoubanCard = onClickDoubanCard,
            )
        }
    }
}

@Composable
private fun TvDiscoverStage(
    state: IrisUiState,
    onSelectDoubanCategory: (String) -> Unit,
    onRefreshDouban: () -> Unit,
    onClickDoubanCard: (String) -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onFocusAccentChange: ((Color?) -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    val featuredDouban = remember(state.doubanRecommendations) {
        state.doubanRecommendations.take(IrisUiState.HOME_RECOMMEND_LIMIT)
    }
    val recommendItems: List<FfiMediaCard> = when (state.homeRecommendMode) {
        IrisUiState.HOME_MODE_DOUBAN -> featuredDouban
        IrisUiState.HOME_MODE_SITE -> state.siteHome?.recommendations.orEmpty()
        else -> emptyList()
    }
    var focusedTitle by remember(recommendItems) {
        mutableStateOf(recommendItems.firstOrNull())
    }
    val heroCard = focusedTitle ?: recommendItems.firstOrNull()

    LaunchedEffect(heroCard?.title) {
        onFocusAccentChange?.invoke(heroCard?.let { tvArchivalAccentColor(it.title.hashCode()) })
    }

    val placardBaseColor by animateColorAsState(
        targetValue = heroCard?.let { tvArchivalToneColor(it.title.hashCode()) } ?: palette.bgElev,
        animationSpec = tween(IrisMotionTokens.durSlowMs),
        label = "tvPlacardBaseColor",
    )

    // Cinema Atelier Split Stage: Left Placard + Right Continue Watching
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Left Placard
        Surface(
            modifier = Modifier
                .weight(1.1f)
                .heightIn(min = 210.dp),
            shape = RoundedCornerShape(16.dp),
            color = placardBaseColor,
            border = BorderStroke(1.dp, palette.line2),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (heroCard != null) {
                    IrisPosterImage(
                        url = heroCard.posterUrl,
                        contentDescription = heroCard.title,
                        fallbackTone = placardBaseColor,
                        fallbackTitle = "",
                        modifier = Modifier.matchParentSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    palette.bgSunk.copy(alpha = 0.95f),
                                    palette.bgSunk.copy(alpha = 0.78f),
                                    palette.bgSunk.copy(alpha = 0.36f),
                                ),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val modeLabel = when (state.homeRecommendMode) {
                        IrisUiState.HOME_MODE_DOUBAN -> "豆瓣热门 · 点击跨站搜索"
                        IrisUiState.HOME_MODE_SITE -> "${state.selectedSite?.name ?: "当前站点"} · 推荐"
                        else -> "推荐已关闭"
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.accentSoft,
                        border = BorderStroke(1.dp, palette.accentLine),
                    ) {
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = heroCard?.title ?: (state.activeConfig?.name ?: "Irisoptic 影院工作台"),
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.tx,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = heroCard?.let { card ->
                            listOfNotNull(
                                card.year?.takeIf { it.isNotBlank() },
                                card.remarks?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ").ifBlank { "按确认键进入详情或跨站搜索" }
                        } ?: "导入配置源或浏览豆瓣热门影片，方向键聚焦预览。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.tx2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (heroCard != null) {
                            if (state.homeRecommendMode == IrisUiState.HOME_MODE_DOUBAN) {
                                TvFocusButton(
                                    text = "跨站搜索此片",
                                    icon = Icons.Rounded.Search,
                                    primary = true,
                                    onClick = { onClickDoubanCard(heroCard.title) },
                                )
                            } else {
                                TvFocusButton(
                                    text = "打开详情",
                                    icon = Icons.Rounded.PlayArrow,
                                    primary = true,
                                    onClick = { onOpenDetail(heroCard.mediaKey.siteKey, heroCard.mediaKey.itemId) },
                                )
                            }
                        } else {
                            TvFocusButton(
                                text = "导入配置源",
                                icon = Icons.Rounded.Tune,
                                primary = true,
                                onClick = onOpenSourceDrawer,
                            )
                        }
                    }
                }
            }
        }

        // Right Continue Watching (real SQLite watchHistory only)
        if (state.watchHistory.isNotEmpty()) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TvSectionTitleRow(
                    title = "继续观看",
                    trailingHint = "${state.watchHistory.size} 条记录",
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    items(
                        items = state.watchHistory,
                        key = { "tv-cont-${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                    ) { record ->
                        TvWideContinueCard(
                            record = record,
                            onClick = { onOpenDetail(record.mediaKey.siteKey, record.mediaKey.itemId) },
                        )
                    }
                }
            }
        }
    }

    // Recommendations section based on homeRecommendMode
    when (state.homeRecommendMode) {
        IrisUiState.HOME_MODE_DOUBAN -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvSectionTitleRow(
                        title = "豆瓣热门",
                        trailingHint = "点击任意卡片跳转聚合搜索",
                    )
                    TvFocusButton(
                        text = "刷新",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRefreshDouban,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IrisUiState.DOUBAN_CATEGORIES.forEach { (key, label) ->
                        TvFocusChip(
                            text = label,
                            selected = state.doubanCategory == key,
                            onClick = { onSelectDoubanCategory(key) },
                        )
                    }
                }
                when {
                    state.isLoadingDouban -> TvNoticeBox("正在加载豆瓣热门…")
                    state.doubanError != null -> TvNoticeBox("豆瓣推荐加载失败：${state.doubanError}")
                    featuredDouban.isEmpty() -> TvNoticeBox("暂无豆瓣推荐数据，请点击刷新重试。")
                    else -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    ) {
                        items(
                            items = featuredDouban,
                            key = { "tv-db-${it.mediaKey.itemId}" },
                        ) { card ->
                            TvMediaPosterCard(
                                card = card,
                                subtitleOverride = card.remarks?.takeIf { it.isNotBlank() } ?: "点击搜索",
                                onFocused = { focusedTitle = card },
                                onClick = { onClickDoubanCard(card.title) },
                            )
                        }
                    }
                }
            }
        }

        IrisUiState.HOME_MODE_SITE -> {
            val siteRecs = state.siteHome?.recommendations.orEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TvSectionTitleRow(
                    title = "${state.selectedSite?.name ?: "当前站点"} · 推荐",
                    trailingHint = "方向键聚焦预览 · 确认键打开详情",
                )
                when {
                    state.selectedSite == null -> TvNoticeBox("尚未配置点播站点，请先打开源管理导入配置。")
                    state.isLoadingSiteHome -> TvNoticeBox("正在加载站点推荐…")
                    state.siteHomeError != null -> TvNoticeBox("站点加载失败：${state.siteHomeError}")
                    siteRecs.isEmpty() -> TvNoticeBox("当前站点暂无首页推荐，可切换到「站点片库」按分类浏览。")
                    else -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    ) {
                        items(
                            items = siteRecs,
                            key = { "tv-site-${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                        ) { card ->
                            TvMediaPosterCard(
                                card = card,
                                onFocused = { focusedTitle = card },
                                onClick = { onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId) },
                            )
                        }
                    }
                }
            }
        }

        else -> {
            TvNoticeBox("首页推荐已关闭，可在「设置 -> 首页推荐来源」中重新开启。")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvCatalogStage(
    state: IrisUiState,
    onSelectSite: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onUpdateFilter: (groupKey: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onClickDoubanCard: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val catalogSites = state.catalogSites

    // Site switcher row (Douban catalog pinned first, search-only sites hidden)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "片库来源 (${catalogSites.size + 1})",
            style = MaterialTheme.typography.labelLarge,
            color = palette.tx3,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        ) {
            item(key = "tv-site-tab-douban") {
                TvFocusChip(
                    text = IrisUiState.DOUBAN_CATALOG_SITE_NAME,
                    selected = state.isDoubanCatalogSelected,
                    onClick = { onSelectSite(IrisUiState.DOUBAN_CATALOG_SITE_KEY) },
                )
            }
            items(catalogSites, key = { "tv-site-tab-${it.key}" }) { site ->
                TvFocusChip(
                    text = site.name,
                    selected = state.effectiveCatalogSiteKey == site.key,
                    onClick = { onSelectSite(site.key) },
                )
            }
        }
    }

    // Dynamic categories from siteHome
    val categories = state.siteHome?.categories.orEmpty()
    if (categories.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "分类",
                style = MaterialTheme.typography.labelLarge,
                color = palette.tx3,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
            ) {
                items(categories, key = { "tv-cat-${it.id}" }) { cat ->
                    TvFocusChip(
                        text = cat.name,
                        selected = state.selectedCategoryId == cat.id,
                        onClick = { onSelectCategory(cat.id) },
                    )
                }
            }
        }
    }

    // Conditional filter bar (driven directly by currentCategoryFilters.isNotEmpty())
    if (state.canFilter) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "条件筛选",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.tx,
                    )
                    if (state.selectedFilters.isNotEmpty()) {
                        TvFocusChip(
                            text = "重置筛选 (${state.selectedFilters.size})",
                            selected = false,
                            onClick = onClearFilters,
                        )
                    }
                }
                state.currentCategoryFilters.forEach { group ->
                    val activeVal = state.selectedFilters[group.key] ?: ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.tx3,
                            modifier = Modifier.width(64.dp),
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                        ) {
                            items(group.options, key = { "${group.key}-${it.value}-${it.label}" }) { opt ->
                                TvFocusChip(
                                    text = opt.label,
                                    selected = activeVal == opt.value,
                                    onClick = { onUpdateFilter(group.key, opt.value) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    when {
        state.isLoadingSiteHome || (state.isLoadingCatalog && state.catalogItems.isEmpty()) -> {
            TvNoticeBox("正在加载片库内容…")
        }
        state.siteHomeError != null -> TvNoticeBox("站点首页加载失败：${state.siteHomeError}")
        state.catalogError != null -> TvNoticeBox("分类列表加载失败：${state.catalogError}")
        state.catalogItems.isEmpty() -> TvNoticeBox("当前分类暂无影片，可尝试切换分类或站点。")
        else -> {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                state.catalogItems.forEach { card ->
                    TvMediaPosterCard(
                        card = card,
                        cardWidth = 154.dp,
                        subtitleOverride = if (state.isDoubanCatalogSelected) {
                            card.remarks?.takeIf { it.isNotBlank() } ?: "点击搜索"
                        } else {
                            null
                        },
                        onClick = {
                            if (state.isDoubanCatalogSelected) {
                                onClickDoubanCard(card.title)
                            } else {
                                onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId)
                            }
                        },
                    )
                }
            }
            val maxPage = state.catalogPageCount
            val hasMore = maxPage == null || state.catalogPage < maxPage
            if (hasMore) {
                Spacer(modifier = Modifier.width(4.dp))
                TvFocusButton(
                    text = if (state.isLoadingCatalog) "加载中…" else "加载下一页 (第 ${state.catalogPage + 1u} 页)",
                    onClick = onLoadMoreCatalog,
                    enabled = !state.isLoadingCatalog,
                )
            }
        }
    }
}

@Composable
internal fun TvNoticeBox(message: String) {
    val palette = IrisTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.tx2,
            modifier = Modifier.padding(20.dp),
        )
    }
}
