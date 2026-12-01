package app.irisoptic.uimobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiWatchHistoryRecord

@Composable
fun MobileHomeScreen(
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
    onOpenHistoryTab: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var subMode by rememberSaveable { mutableIntStateOf(0) } // 0=发现首页, 1=站点片库
    var showFilterSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MobileSegmentedControl(
            options = listOf("首页推荐", "站点片库"),
            selectedIndex = subMode,
            onSelect = { subMode = it },
        )

        if (subMode == 0) {
            MobileDiscoverSection(
                state = state,
                onSelectDoubanCategory = onSelectDoubanCategory,
                onRefreshDouban = onRefreshDouban,
                onClickDoubanCard = onClickDoubanCard,
                onOpenDetail = onOpenDetail,
                onOpenHistoryTab = onOpenHistoryTab,
                onOpenSourceSheet = onOpenSourceSheet,
            )
        } else {
            MobileCatalogSection(
                state = state,
                onSelectSite = onSelectSite,
                onSelectCategory = onSelectCategory,
                onOpenFilterSheet = { showFilterSheet = true },
                onLoadMoreCatalog = onLoadMoreCatalog,
                onOpenDetail = onOpenDetail,
                onClickDoubanCard = onClickDoubanCard,
            )
        }
    }

    if (showFilterSheet && state.canFilter) {
        MobileCatalogFilterSheet(
            filterGroups = state.currentCategoryFilters,
            selectedFilters = state.selectedFilters,
            onUpdateFilter = onUpdateFilter,
            onClearFilters = onClearFilters,
            onDismiss = { showFilterSheet = false },
        )
    }
}

@Composable
private fun MobileDiscoverSection(
    state: IrisUiState,
    onSelectDoubanCategory: (String) -> Unit,
    onRefreshDouban: () -> Unit,
    onClickDoubanCard: (String) -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenHistoryTab: () -> Unit,
    onOpenSourceSheet: () -> Unit,
) {
    val palette = IrisTheme.palette

    // Continue watching (real SQLite watchHistory only)
    if (state.watchHistory.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "继续观看",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                Text(
                    text = "全部记录 ›",
                    fontSize = 13.sp,
                    color = palette.tx2,
                    modifier = Modifier.clickable(onClick = onOpenHistoryTab),
                )
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = state.watchHistory,
                    key = { "${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                ) { record ->
                    ContinueWatchCard(
                        record = record,
                        onClick = { onOpenDetail(record.mediaKey.siteKey, record.mediaKey.itemId) },
                    )
                }
            }
        }
    }

    when (state.homeRecommendMode) {
        IrisUiState.HOME_MODE_DOUBAN -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "豆瓣热门",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.tx,
                    )
                    Surface(
                        modifier = Modifier.clickable(onClick = onRefreshDouban),
                        shape = RoundedCornerShape(8.dp),
                        color = palette.bgElev,
                        border = BorderStroke(1.dp, palette.line),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "刷新",
                                tint = palette.tx2,
                                modifier = Modifier.size(14.dp),
                            )
                            Text("刷新", fontSize = 12.sp, color = palette.tx2)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IrisUiState.DOUBAN_CATEGORIES.forEach { (key, label) ->
                        MobileChipButton(
                            label = label,
                            selected = state.doubanCategory == key,
                            onClick = { onSelectDoubanCategory(key) },
                        )
                    }
                }

                val featuredDouban = remember(state.doubanRecommendations) {
                    state.doubanRecommendations.take(IrisUiState.HOME_RECOMMEND_LIMIT)
                }
                val doubanErr = state.doubanError
                when {
                    state.isLoadingDouban -> LoadingBlock("正在加载豆瓣热门…")
                    doubanErr != null -> EmptyStateCard(
                        title = "豆瓣推荐加载失败",
                        subtitle = doubanErr,
                        actionLabel = "重试",
                        onAction = onRefreshDouban,
                    )
                    featuredDouban.isEmpty() -> EmptyStateCard(
                        title = "暂无推荐内容",
                        subtitle = "请检查网络或切换分类后重试",
                        actionLabel = "重新加载",
                        onAction = onRefreshDouban,
                    )
                    else -> MediaCardGrid(
                        items = featuredDouban,
                        subtitleHint = "点击跨站搜索",
                        onClick = { card -> onClickDoubanCard(card.title) },
                    )
                }
            }
        }

        IrisUiState.HOME_MODE_SITE -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = state.selectedSite?.name?.let { "$it · 站点推荐" } ?: "站点推荐",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                val siteRecs = state.siteHome?.recommendations.orEmpty()
                val siteErr = state.siteHomeError
                when {
                    state.selectedSite == null -> EmptyStateCard(
                        title = "尚未配置点播站点",
                        subtitle = "导入配置源后即可浏览当前站点推荐",
                        actionLabel = "导入配置源",
                        onAction = onOpenSourceSheet,
                    )
                    state.isLoadingSiteHome -> LoadingBlock("正在加载站点推荐…")
                    siteErr != null -> EmptyStateCard(
                        title = "站点推荐加载失败",
                        subtitle = siteErr,
                    )
                    siteRecs.isEmpty() -> EmptyStateCard(
                        title = "当前站点暂无首页推荐",
                        subtitle = "可切换到「站点片库」按分类浏览，或在设置中切回豆瓣推荐",
                    )
                    else -> MediaCardGrid(
                        items = siteRecs,
                        subtitleHint = null,
                        onClick = { card -> onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId) },
                    )
                }
            }
        }

        else -> {
            EmptyStateCard(
                title = "已关闭首页推荐",
                subtitle = "可在「设置 -> 首页推荐来源」中重新开启豆瓣或站点推荐，或切换到「站点片库」浏览。",
            )
        }
    }
}

@Composable
private fun MobileCatalogSection(
    state: IrisUiState,
    onSelectSite: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onOpenFilterSheet: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onClickDoubanCard: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val catalogSites = state.catalogSites

    // Active site switcher (Douban catalog pinned first, search-only sites hidden)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "片库来源 (${catalogSites.size + 1})",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.tx3,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobileChipButton(
                label = IrisUiState.DOUBAN_CATALOG_SITE_NAME,
                selected = state.isDoubanCatalogSelected,
                onClick = { onSelectSite(IrisUiState.DOUBAN_CATALOG_SITE_KEY) },
            )
            catalogSites.forEach { site ->
                MobileChipButton(
                    label = site.name,
                    selected = state.effectiveCatalogSiteKey == site.key,
                    onClick = { onSelectSite(site.key) },
                )
            }
        }
    }

    // Dynamic categories + conditional filter trigger
    val categories = state.siteHome?.categories.orEmpty()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = state.selectedCatalogSiteName,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = palette.tx,
        )
        if (state.canFilter) {
            val activeCount = state.selectedFilters.size
            Surface(
                modifier = Modifier.clickable(onClick = onOpenFilterSheet),
                shape = RoundedCornerShape(8.dp),
                color = if (activeCount > 0) palette.accentSoft else palette.bgElev,
                border = BorderStroke(1.dp, if (activeCount > 0) palette.accentLine else palette.line),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "筛选",
                        tint = if (activeCount > 0) palette.accent else palette.tx2,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (activeCount > 0) "筛选 ($activeCount)" else "筛选",
                        fontSize = 12.sp,
                        color = if (activeCount > 0) palette.accent else palette.tx2,
                    )
                }
            }
        }
    }

    if (categories.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            categories.forEach { cat ->
                MobileChipButton(
                    label = cat.name,
                    selected = state.selectedCategoryId == cat.id,
                    onClick = { onSelectCategory(cat.id) },
                )
            }
        }
    }

    val homeErr = state.siteHomeError
    val catErr = state.catalogError
    when {
        state.isLoadingSiteHome || (state.isLoadingCatalog && state.catalogItems.isEmpty()) -> {
            LoadingBlock("正在加载片库内容…")
        }
        homeErr != null -> EmptyStateCard(
            title = "站点首页加载失败",
            subtitle = homeErr,
        )
        catErr != null -> EmptyStateCard(
            title = "分类列表加载失败",
            subtitle = catErr,
        )
        state.catalogItems.isEmpty() -> EmptyStateCard(
            title = "当前分类暂无影片",
            subtitle = "可尝试切换分类、重置筛选或切换其他站点",
        )
        else -> {
            MediaCardGrid(
                items = state.catalogItems,
                subtitleHint = if (state.isDoubanCatalogSelected) "点击跨站搜索" else null,
                onClick = { card ->
                    if (state.isDoubanCatalogSelected) {
                        onClickDoubanCard(card.title)
                    } else {
                        onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId)
                    }
                },
            )
            val maxPage = state.catalogPageCount
            val hasMore = maxPage == null || state.catalogPage < maxPage
            if (hasMore) {
                OutlinedButton(
                    onClick = onLoadMoreCatalog,
                    enabled = !state.isLoadingCatalog,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Text(
                        text = if (state.isLoadingCatalog) "加载中…" else "加载更多 (第 ${state.catalogPage + 1u} 页)",
                        fontSize = 13.sp,
                        color = palette.tx,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchCard(
    record: FfiWatchHistoryRecord,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(IrisMotionTokens.durPressMs),
        label = "continueCardPressScale",
    )
    val progress = record.durationMs?.takeIf { it > 0UL }?.let { dur ->
        (record.positionMs.toFloat() / dur.toFloat()).coerceIn(0.04f, 1f)
    } ?: 0.15f
    val baseColor = archivalToneColor(record.title.hashCode())

    Column(
        modifier = Modifier
            .width(220.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 16:9 Tape Card with real poster artwork & bottom highlighted progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(baseColor)
                .border(1.dp, palette.line2, RoundedCornerShape(12.dp)),
        ) {
            IrisPosterImage(
                url = record.posterUrl,
                contentDescription = record.title,
                fallbackTone = baseColor,
                fallbackTitle = record.title,
                modifier = Modifier.fillMaxSize(),
            )
            // Bottom cinema scrim for title & progress readability
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.42f to Color.Transparent,
                                1.0f to palette.bg.copy(alpha = 0.90f),
                            ),
                        ),
                    ),
            )
            // Top-right episode badge
            if (record.episodeName.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.bgSunk.copy(alpha = 0.88f))
                        .border(1.dp, palette.line2, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = record.episodeName,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent,
                        maxLines = 1,
                    )
                }
            }
            // Bottom Tape title + highlighted progress bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = record.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.fill3),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(palette.accent, palette.tx),
                                ),
                            ),
                    )
                }
            }
        }
        Text(
            text = "${record.episodeName} · ${record.mediaKey.siteKey}",
            fontSize = 11.sp,
            color = palette.tx2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MediaCardGrid(
    items: List<FfiMediaCard>,
    subtitleHint: String?,
    onClick: (FfiMediaCard) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowItems.forEach { card ->
                    MobilePosterGridItem(
                        card = card,
                        subtitleHint = subtitleHint,
                        onClick = { onClick(card) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MobilePosterGridItem(
    card: FfiMediaCard,
    subtitleHint: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(IrisMotionTokens.durPressMs),
        label = "posterGridPressScale",
    )

    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MobilePosterFrame(
            posterUrl = card.posterUrl,
            title = card.title,
            toneIndex = card.title.hashCode(),
            badge = card.remarks?.takeIf { it.isNotBlank() } ?: card.year,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        )
        Text(
            text = card.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = palette.tx,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = listOfNotNull(
            card.year?.takeIf { it.isNotBlank() },
            card.remarks?.takeIf { it.isNotBlank() },
            subtitleHint,
        ).firstOrNull() ?: ""
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                fontSize = 11.sp,
                color = palette.tx3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MobileCatalogFilterSheet(
    filterGroups: List<FfiFilterGroup>,
    selectedFilters: Map<String, String>,
    onUpdateFilter: (String, String) -> Unit,
    onClearFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = IrisTheme.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.bgElev,
        contentColor = palette.tx,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.fill3),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "条件筛选",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                if (selectedFilters.isNotEmpty()) {
                    Text(
                        text = "重置全部",
                        fontSize = 13.sp,
                        color = palette.accent,
                        modifier = Modifier.clickable(onClick = onClearFilters),
                    )
                }
            }

            filterGroups.forEach { group ->
                val activeVal = selectedFilters[group.key] ?: ""
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = group.name,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.tx3,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.options.forEach { opt ->
                            MobileChipButton(
                                label = opt.label,
                                selected = activeVal == opt.value,
                                onClick = { onUpdateFilter(group.key, opt.value) },
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.priBg,
                    contentColor = palette.priTx,
                ),
            ) {
                Text("完成", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun LoadingBlock(label: String) {
    val palette = IrisTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = palette.accent,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = label, fontSize = 13.sp, color = palette.tx2)
    }
}

@Composable
internal fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = palette.tx,
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = palette.tx2,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.priBg,
                        contentColor = palette.priTx,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(actionLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
