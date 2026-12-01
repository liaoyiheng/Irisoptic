package app.irisoptic.uitv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchState

private val TV_OSK_KEYS = listOf(
    "A", "B", "C", "D", "E", "F",
    "G", "H", "I", "J", "K", "L",
    "M", "N", "O", "P", "Q", "R",
    "S", "T", "U", "V", "W", "X",
    "Y", "Z", "0", "1", "2", "3",
    "4", "5", "6", "7", "8", "9",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvSearchScreen(
    state: IrisUiState,
    lanRemoteUrl: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var selectedSiteFilter by rememberSaveable { mutableStateOf<String?>(null) }

    val totalCount = remember(state.searchResults) {
        state.searchResults.sumOf { it.items.size }
    }
    val visibleItems = remember(state.searchResults, selectedSiteFilter) {
        state.searchResults
            .filter { selectedSiteFilter == null || it.siteKey == selectedSiteFilter }
            .flatMap { group -> group.items.map { group.siteName to it } }
    }

    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // Left column: Cinema Atelier 10-ft On-Screen Keyboard (2-group / 6x6 compact remote grid)
        Column(
            modifier = Modifier
                .width(316.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "聚合搜索",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
                color = palette.tx,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = palette.bgElev,
                border = BorderStroke(1.dp, if (state.searchQuery.isNotBlank()) palette.accentLine else palette.line2),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = state.searchQuery.ifBlank { "使用软键盘输入或豆瓣卡片直达" },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (state.searchQuery.isBlank()) palette.tx3 else palette.tx,
                        maxLines = 1,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvFocusButton(
                    text = "搜索",
                    icon = Icons.Rounded.Search,
                    primary = true,
                    onClick = {
                        selectedSiteFilter = null
                        onSearch(state.searchQuery)
                    },
                    modifier = Modifier.weight(1.1f),
                )
                TvFocusButton(
                    text = "退格",
                    icon = Icons.AutoMirrored.Rounded.Backspace,
                    onClick = {
                        if (state.searchQuery.isNotEmpty()) {
                            onQueryChange(state.searchQuery.dropLast(1))
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                TvFocusButton(
                    text = "清空",
                    icon = Icons.Rounded.ClearAll,
                    onClick = {
                        selectedSiteFilter = null
                        onQueryChange("")
                    },
                    modifier = Modifier.weight(0.9f),
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.bgElev,
                border = BorderStroke(1.dp, palette.line),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TV_OSK_KEYS.chunked(6).forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowKeys.forEach { key ->
                                TvKeyTile(
                                    label = key,
                                    onClick = { onQueryChange(state.searchQuery + key) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = palette.bgElev,
                border = BorderStroke(1.dp, palette.line),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("手机扫码遥控输入", style = MaterialTheme.typography.labelLarge, color = palette.tx)
                        Text(lanRemoteUrl, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                }
            }
        }

        // Right column: Real search history + multi-site status + real results
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (state.searchHistory.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TvSectionTitleRow(title = "搜索历史")
                        TvFocusChip(
                            text = "清空历史",
                            selected = false,
                            onClick = onClearHistory,
                        )
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    ) {
                        items(state.searchHistory, key = { "tv-hist-$it" }) { keyword ->
                            TvFocusChip(
                                text = keyword,
                                selected = state.searchQuery == keyword,
                                onClick = {
                                    selectedSiteFilter = null
                                    onSearch(keyword)
                                },
                            )
                        }
                    }
                }
            }

            if (state.searchResults.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvSectionTitleRow(
                        title = "多站聚合状态",
                        trailingHint = "${state.searchResults.size} 站 · 共 $totalCount 条结果",
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    ) {
                        item(key = "tv-search-all") {
                            TvFocusChip(
                                text = "全部站点",
                                trailingText = "$totalCount",
                                selected = selectedSiteFilter == null,
                                onClick = { selectedSiteFilter = null },
                            )
                        }
                        items(state.searchResults, key = { "tv-search-${it.siteKey}" }) { group ->
                            val dotColor = when (group.status) {
                                SiteSearchState.Done -> palette.ok
                                SiteSearchState.Loading -> palette.accent
                                SiteSearchState.Error -> palette.err
                                SiteSearchState.Empty, SiteSearchState.Idle -> palette.tx3
                            }
                            val trail = when (group.status) {
                                SiteSearchState.Loading -> "搜索中"
                                SiteSearchState.Done -> "${group.items.size} · ${group.elapsedMs}ms"
                                SiteSearchState.Empty -> "0"
                                SiteSearchState.Error -> "失败"
                                SiteSearchState.Idle -> ""
                            }
                            TvFocusChip(
                                text = group.siteName,
                                leadingDotColor = dotColor,
                                trailingText = trail,
                                selected = selectedSiteFilter == group.siteKey,
                                onClick = {
                                    selectedSiteFilter = if (selectedSiteFilter == group.siteKey) null else group.siteKey
                                },
                            )
                        }
                    }
                }
            }

            when {
                state.activeSites.none { it.enabled && it.searchable } -> {
                    TvNoticeBox("暂无可搜索的启用站点，请先在右上角「源管理」导入或启用配置。")
                }
                state.isSearching && visibleItems.isEmpty() -> {
                    TvNoticeBox("正在并发搜索全部启用站点…")
                }
                state.searchQuery.isBlank() && state.searchResults.isEmpty() -> {
                    TvNoticeBox("使用左侧软键盘输入关键词，或在首页点击豆瓣推荐卡片一键跨站搜索。")
                }
                visibleItems.isEmpty() -> {
                    TvNoticeBox("未找到与「${state.searchQuery}」匹配的影片。")
                }
                else -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        visibleItems.forEach { (siteName, card) ->
                            TvMediaPosterCard(
                                card = card,
                                cardWidth = 152.dp,
                                subtitleOverride = siteName,
                                onClick = { onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvKeyTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    var focused by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvKeyScale",
    )
    val elevation by animateDpAsState(
        targetValue = if (focused) 12.dp else 0.dp,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvKeyElevation",
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) palette.priBg else palette.bgElev2,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvKeyBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (focused) palette.priTx else palette.tx,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvKeyFg",
    )

    Surface(
        modifier = modifier
            .height(40.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (focused) 3.dp else 1.dp,
            color = if (focused) tvFocusRingColor(isDark) else palette.line,
        ),
        shadowElevation = elevation,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = fgColor,
            )
        }
    }
}
