package app.irisoptic.uimobile.version

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private const val MAX_INLINE_RANGE_CHIPS = 6

@Composable
internal fun VersionEpisodeToolbar(
    totalCount: Int,
    rangeLabels: List<String>,
    selectedRangeIndex: Int,
    onSelectRange: (Int) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (totalCount <= VERSION_EPISODE_PAGE_SIZE) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (searchQuery.isBlank() && rangeLabels.size <= MAX_INLINE_RANGE_CHIPS) {
            FilterChipBar(
                items = rangeLabels.mapIndexed { index, label ->
                    FilterChipItem(id = index.toString(), label = label, selected = index == selectedRangeIndex)
                },
                onSelect = { chip -> chip.id.toIntOrNull()?.let(onSelectRange) },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
            )
        } else if (searchQuery.isBlank()) {
            EpisodeRangeStepper(
                rangeLabels = rangeLabels,
                selectedIndex = selectedRangeIndex,
                onSelectRange = onSelectRange,
            )
        }

        LiquidSearchField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = "筛选集数或文件名…",
            onClear = { onSearchQueryChange("") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EpisodeRangeStepper(
    rangeLabels: List<String>,
    selectedIndex: Int,
    onSelectRange: (Int) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val safeIndex = selectedIndex.coerceIn(0, rangeLabels.lastIndex)
    val groupCount = rangeLabels.size
    val dropdownItems = remember(rangeLabels) {
        rangeLabels.mapIndexed { idx, label ->
            LiquidDropdownItem(id = idx.toString(), label = "第 $label 集 · 共 $groupCount 组")
        }
    }
    val menuOffsetY = with(LocalDensity.current) { 42.dp.roundToPx() }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StepperCircleButton(
            icon = LiquidIcons.Back,
            description = "上一组",
            enabled = safeIndex > 0,
            onClick = { onSelectRange((safeIndex - 1).coerceAtLeast(0)) },
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            LiquidGlassPill(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .tactilePress(role = Role.Button, onClick = { menuExpanded = true }),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "第 ${rangeLabels[safeIndex]} 集 · 共 $groupCount 组",
                        color = colors.fg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = LiquidIcons.ChevronDown,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            LiquidDropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                items = dropdownItems,
                selectedId = safeIndex.toString(),
                offset = IntOffset(0, menuOffsetY),
                onSelect = { item ->
                    menuExpanded = false
                    item.id.toIntOrNull()?.let(onSelectRange)
                },
            )
        }
        StepperCircleButton(
            icon = LiquidIcons.ChevronRight,
            description = "下一组",
            enabled = safeIndex < rangeLabels.lastIndex,
            onClick = { onSelectRange((safeIndex + 1).coerceAtMost(rangeLabels.lastIndex)) },
        )
    }
}

@Composable
private fun StepperCircleButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.ctrlBorder, CircleShape)
            .alpha(if (enabled) 1f else 0.34f)
            .tactilePress(enabled = enabled, scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = colors.fg,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun VersionSheetBody(
    loading: Boolean,
    detail: VersionDetailUi,
    listState: LazyListState,
    selectedLineIndex: Int,
    activeLine: VersionLineUi?,
    selectedRangeIndex: Int,
    searchQuery: String,
    resolvingItemKey: String?,
    onSelectLine: (Int) -> Unit,
    onSelectRange: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onPlayEpisode: (VersionEpisodeUi) -> Unit,
    onChooseFile: (VersionFileUi) -> Unit,
    onRetryDetail: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allEpisodes = activeLine?.episodes.orEmpty()
    val rangeLabels = remember(allEpisodes.size) { buildEpisodeRangeLabels(allEpisodes.size) }
    val filteredEpisodes = remember(allEpisodes, searchQuery, selectedRangeIndex) {
        filterVersionEpisodes(allEpisodes, searchQuery, selectedRangeIndex)
    }
    val entries: LazyListScope.() -> Unit = {
        if (detail.auth != null) {
            item(key = "pan-auth", contentType = "pan-auth") {
                VersionPanAuthBanner(auth = detail.auth, onOpenPanSettings = { onOpenSettings("pans") })
            }
        }
        if (!versionStatusOrEmpty(loading, detail, onRetryDetail, onOpenSources, onOpenSettings)) {
            versionFileEntries(detail.files, detail.activeFileId, resolvingItemKey, onChooseFile)
            versionEpisodeEntries(
                lines = detail.lines,
                selectedLineIndex = selectedLineIndex,
                activeLine = activeLine,
                activeEpisodeKey = detail.activeEpisodeKey,
                rangeLabels = rangeLabels,
                selectedRangeIndex = selectedRangeIndex,
                searchQuery = searchQuery,
                filteredEpisodes = filteredEpisodes,
                hasFiles = detail.files.isNotEmpty(),
                resolvingItemKey = resolvingItemKey,
                onSelectLine = onSelectLine,
                onSelectRange = onSelectRange,
                onSearchQueryChange = onSearchQueryChange,
                onPlayEpisode = onPlayEpisode,
            )
        }
    }
    val list: @Composable () -> Unit = {
        LazyColumn(
            state = listState, modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = entries,
        )
    }
    if (loading && detail.lines.isEmpty() && detail.files.isEmpty()) ProvideLiquidSkeletonPhase(list) else list()
}

private fun LazyListScope.versionStatusOrEmpty(
    loading: Boolean,
    detail: VersionDetailUi,
    onRetryDetail: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSettings: (String?) -> Unit,
): Boolean {
    if (loading && detail.lines.isEmpty() && detail.files.isEmpty()) {
        items(count = 6, key = { "skeleton-$it" }, contentType = { "skeleton" }) {
            LiquidSkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(14.dp))
        }
        return true
    }
    if (detail.needsSourceSearch) {
        item(key = "needs-source-search", contentType = "needs-source-search") {
            LiquidEmptyState(
                title = "尚未选择片源版本",
                description = "当前影片尚未匹配具体站点的线路，可前往聚合搜源挑选片源版本。",
                icon = LiquidIcons.Search,
                actionLabel = "前往聚合搜源",
                onAction = onOpenSources,
            )
        }
        return true
    }
    val emptyReason = detail.unavailable ?: if (detail.lines.isEmpty() && detail.files.isEmpty() && detail.auth == null) {
        VersionUnavailableReason("暂无片源目录", "未能获取该片源的线路信息，可重试或重新搜源。")
    } else null
    if (emptyReason != null) {
        item(key = "unavailable", contentType = "unavailable") {
            VersionUnavailableCard(
                reason = emptyReason,
                onOpenSources = onOpenSources,
                onOpenPackSettings = { onOpenSettings("pack") },
                onRetry = onRetryDetail,
            )
        }
        return true
    }
    return false
}

@Composable
private fun VersionFilesSectionHeader(countText: String) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "文件",
            color = colors.fg,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = countText,
            color = colors.muted,
            fontSize = 12.5.sp,
        )
    }
}

private fun LazyListScope.versionFileEntries(
    files: List<VersionFileUi>,
    activeFileId: String?,
    resolvingItemKey: String?,
    onChooseFile: (VersionFileUi) -> Unit,
) {
    if (files.isEmpty()) return
    item(key = "files-header", contentType = "files-header") {
        VersionFilesSectionHeader("${files.size} 项")
    }
    itemsIndexed(items = files, key = { _, it -> "file-${it.id}-${it.index}" }, contentType = { _, _ -> "file" }) { idx, file ->
        val itemKey = "file-${file.id}-${file.index}"
        VersionMediaRow(
            index = file.index,
            name = file.name,
            sizeLabel = file.sizeLabel,
            qualityLabel = file.qualityLabel,
            durationLabel = null,
            progress = file.progress,
            isSelected = activeFileId != null && file.id == activeFileId,
            isResolving = resolvingItemKey == itemKey,
            enabled = resolvingItemKey == null,
            showDivider = idx < files.lastIndex,
            onClick = { onChooseFile(file) },
        )
    }
}

private fun LazyListScope.versionEpisodeEntries(
    lines: List<VersionLineUi>,
    selectedLineIndex: Int,
    activeLine: VersionLineUi?,
    activeEpisodeKey: String?,
    rangeLabels: List<String>,
    selectedRangeIndex: Int,
    searchQuery: String,
    filteredEpisodes: List<VersionEpisodeUi>,
    hasFiles: Boolean,
    resolvingItemKey: String?,
    onSelectLine: (Int) -> Unit,
    onSelectRange: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onPlayEpisode: (VersionEpisodeUi) -> Unit,
) {
    if (lines.isNotEmpty()) {
        item(key = "line-selector", contentType = "line-selector") {
            VersionLineSelector(lines = lines, selectedIndex = selectedLineIndex, onSelectLine = onSelectLine)
        }
    }
    val totalEpisodes = activeLine?.episodes?.size ?: 0
    if (totalEpisodes > 0) item(key = "episode-count") {
        val countText = if (searchQuery.isNotBlank()) "${filteredEpisodes.size} / $totalEpisodes 项" else "$totalEpisodes 项"
        VersionFilesSectionHeader(countText)
    }
    if (totalEpisodes > VERSION_EPISODE_PAGE_SIZE) {
        item(key = "episode-toolbar", contentType = "episode-toolbar") {
            VersionEpisodeToolbar(
                totalCount = totalEpisodes,
                rangeLabels = rangeLabels,
                selectedRangeIndex = selectedRangeIndex,
                onSelectRange = onSelectRange,
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange,
            )
        }
    }
    if (filteredEpisodes.isNotEmpty()) {
        itemsIndexed(
            items = filteredEpisodes,
            key = { _, ep -> "ep-${activeLine?.key}-${ep.key}-${ep.index}" },
            contentType = { _, _ -> "episode" },
        ) { idx, ep ->
            val itemKey = "ep-${activeLine?.key}-${ep.key}-${ep.index}"
            VersionMediaRow(
                index = ep.index,
                name = ep.name,
                sizeLabel = ep.sizeLabel,
                qualityLabel = ep.qualityLabel,
                durationLabel = ep.durationLabel,
                progress = ep.progress,
                isSelected = activeEpisodeKey != null && ep.key == activeEpisodeKey,
                isResolving = resolvingItemKey == itemKey,
                enabled = resolvingItemKey == null,
                showDivider = idx < filteredEpisodes.lastIndex,
                onClick = { onPlayEpisode(ep) },
            )
        }
    } else if (!hasFiles && searchQuery.isNotBlank()) {
        item(key = "no-match", contentType = "no-match") {
            VersionFilterEmptyPrompt(query = searchQuery.trim(), onClear = { onSearchQueryChange("") })
        }
    }
}

@Composable
private fun VersionFilterEmptyPrompt(query: String, onClear: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val shape = CircleShape
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "没有匹配“$query”的文件。",
            color = colors.muted,
            fontSize = 13.5.sp,
        )
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(shape)
                .background(colors.ctrlBg, shape)
                .border(1.dp, colors.ctrlBorder, shape)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClear)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "清空筛选",
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
