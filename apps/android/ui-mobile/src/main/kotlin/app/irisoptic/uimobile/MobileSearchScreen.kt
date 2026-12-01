package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileSearchScreen(
    state: IrisUiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onOpenSourceSheet: () -> Unit,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Search bar row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("搜索影片名称或关键词", fontSize = 13.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.tx3,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            onQueryChange("")
                            selectedSiteFilter = null
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除",
                                tint = palette.tx3,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    selectedSiteFilter = null
                    onSearch(state.searchQuery)
                }),
            )
            Button(
                onClick = {
                    selectedSiteFilter = null
                    onSearch(state.searchQuery)
                },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.priBg,
                    contentColor = palette.priTx,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text("搜索", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Real search history from SQLite
        if (state.searchHistory.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "搜索历史",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.tx3,
                    )
                    Text(
                        text = "清空",
                        fontSize = 12.sp,
                        color = palette.tx3,
                        modifier = Modifier.clickable(onClick = onClearHistory),
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.searchHistory.forEach { keyword ->
                        MobileChipButton(
                            label = keyword,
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

        // Multi-site search status strip
        if (state.searchResults.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "多站聚合结果 (${state.searchResults.size} 站 · 共 $totalCount 条)",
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
                        label = "全部站点 ($totalCount)",
                        selected = selectedSiteFilter == null,
                        onClick = { selectedSiteFilter = null },
                    )
                    state.searchResults.forEach { group ->
                        val selected = selectedSiteFilter == group.siteKey
                        val dotColor = when (group.status) {
                            SiteSearchState.Done -> palette.ok
                            SiteSearchState.Loading -> palette.accent
                            SiteSearchState.Error -> palette.err
                            SiteSearchState.Empty, SiteSearchState.Idle -> palette.tx3
                        }
                        val suffix = when (group.status) {
                            SiteSearchState.Loading -> "搜索中"
                            SiteSearchState.Done -> "${group.items.size} · ${group.elapsedMs}ms"
                            SiteSearchState.Empty -> "0"
                            SiteSearchState.Error -> "失败"
                            SiteSearchState.Idle -> ""
                        }
                        Surface(
                            modifier = Modifier.clickable {
                                selectedSiteFilter = if (selected) null else group.siteKey
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) palette.accentSoft else palette.bgElev,
                            border = BorderStroke(1.dp, if (selected) palette.accentLine else palette.line),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(dotColor),
                                )
                                Text(
                                    text = "${group.siteName} $suffix",
                                    fontSize = 12.sp,
                                    color = if (selected) palette.accent else palette.tx2,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Results area
        when {
            state.activeSites.none { it.enabled && it.searchable } -> {
                EmptyStateCard(
                    title = "暂无可搜索站点",
                    subtitle = "导入并启用支持搜索的点播配置后，即可在此跨站聚合搜索。",
                    actionLabel = "打开源管理",
                    onAction = onOpenSourceSheet,
                )
            }
            state.isSearching && visibleItems.isEmpty() -> {
                LoadingBlock("正在并发搜索启用站点…")
            }
            state.searchQuery.isBlank() && state.searchResults.isEmpty() -> {
                EmptyStateCard(
                    title = "输入片名开始跨站搜索",
                    subtitle = "支持从豆瓣推荐卡片一键跳转搜索，自动并发查询全部启用站点。",
                )
            }
            visibleItems.isEmpty() -> {
                EmptyStateCard(
                    title = "未找到匹配影片",
                    subtitle = "可尝试更换关键词或检查各站点状态。",
                )
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    visibleItems.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { (siteName, card) ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onOpenDetail(card.mediaKey.siteKey, card.mediaKey.itemId) },
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    MobilePosterFrame(
                                        posterUrl = card.posterUrl,
                                        title = card.title,
                                        toneIndex = card.title.hashCode(),
                                        badge = card.remarks?.takeIf { it.isNotBlank() } ?: siteName,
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
                                    Text(
                                        text = siteName,
                                        fontSize = 11.sp,
                                        color = palette.tx3,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}
