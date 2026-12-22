package app.irisoptic.uimobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun DetailEpisodesSection(
    ui: DetailUiModel,
    selectedGroupIndex: Int,
    onSelectGroup: (Int) -> Unit,
    onSearchEpisode: (String) -> Unit,
    onSelectTmdbEpisode: (Int, Int) -> Unit = { _, _ -> },
    onOpenPerson: (DetailPersonItem) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val groups = ui.episodeGroups
    if (groups.isEmpty() && !ui.loadingEpisodes) return
    val sectionTitle = if (ui.isAnime) "章节" else "分集"

    var selectedRangeIndex by rememberSaveable(ui.id, ui.kind, selectedGroupIndex) { mutableIntStateOf(0) }
    var expandedGrid by rememberSaveable(ui.id, ui.kind) { mutableStateOf(false) }
    var expandedEpisodeId by remember(ui.id, selectedGroupIndex, selectedRangeIndex) { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (groups.isEmpty()) {
            ProvideLiquidSkeletonPhase { EpisodeSkeletonBlock(title = sectionTitle) }
            return
        }

        val safeGroupIndex = selectedGroupIndex.coerceIn(0, groups.lastIndex)
        val activeGroup = groups[safeGroupIndex]
        val ranges = remember(activeGroup, ui.isAnime) { buildEpisodeRanges(activeGroup.entries, ui.isAnime, activeGroup.label) }
        val safeRangeIndex = selectedRangeIndex.coerceIn(0, ranges.lastIndex)
        val visibleEntries = ranges[safeRangeIndex].entries
        val rowState = rememberLazyListState()

        EpisodeSectionHeader(
            title = sectionTitle,
            count = visibleEntries.size,
            expandedGrid = expandedGrid,
            listState = rowState.takeIf { !expandedGrid },
            onToggleLayout = { expandedGrid = !expandedGrid },
        )

        EpisodeSelectors(
            groups, ranges, safeGroupIndex, safeRangeIndex, ui.isAnime,
            onSelectGroup = {
                onSelectGroup(it)
                selectedRangeIndex = 0
            },
            onSelectRange = { selectedRangeIndex = it },
        )
        EpisodeEntriesLayout(
            entries = visibleEntries,
            fallbackTitle = ui.title,
            expandedGrid = expandedGrid,
            rowState = rowState,
            expandedEpisodeId = expandedEpisodeId,
            activeTmdbEpisode = ui.activeTmdbEpisode,
            onToggleEpisode = { episode ->
                val expanding = expandedEpisodeId != episode.id
                expandedEpisodeId = if (expanding) episode.id else null
                if (expanding && !ui.isAnime) {
                    val seasonNum = episode.seasonNumber ?: activeGroup.seasonNumber ?: 1
                    onSelectTmdbEpisode(seasonNum, episode.number.roundToInt().coerceAtLeast(1))
                }
            },
            onSearchEpisode = onSearchEpisode,
            onOpenPerson = onOpenPerson,
        )
    }
}

@Composable
private fun EpisodeSectionHeader(
    title: String,
    count: Int,
    expandedGrid: Boolean,
    listState: LazyListState?,
    onToggleLayout: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassPill(
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onToggleLayout),
            ) {
                Text(
                    text = if (expandedGrid) "收起横滑" else "展开本组 ($count)",
                    color = colors.fg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                )
            }
            if (metrics.isWideLayout && listState != null && (listState.canScrollBackward || listState.canScrollForward)) {
                EpisodeShelfArrows(listState)
            }
        }
    }
}

@Composable
private fun EpisodeShelfArrows(state: LazyListState) {
    val scope = rememberCoroutineScope()
    fun step(delta: Int) {
        val distancePx = delta * state.layoutInfo.viewportSize.width * 0.78f
        if (distancePx == 0f) return
        scope.launch { state.animateScrollBy(distancePx) }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        EpisodeArrowButton(LiquidIcons.Back, "上一页", state.canScrollBackward) { step(-1) }
        EpisodeArrowButton(LiquidIcons.ChevronRight, "下一页", state.canScrollForward) { step(1) }
    }
}

@Composable
private fun EpisodeArrowButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .alpha(if (enabled) 1f else 0.34f)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.ctrlBorder, CircleShape)
            .tactilePress(scale = TactilePressScale.Icon, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = colors.fg, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun EpisodeEntriesLayout(
    entries: List<DetailEpisodeItem>,
    fallbackTitle: String,
    expandedGrid: Boolean,
    rowState: LazyListState,
    expandedEpisodeId: String?,
    activeTmdbEpisode: DetailTmdbEpisodeDetail?,
    onToggleEpisode: (DetailEpisodeItem) -> Unit,
    onSearchEpisode: (String) -> Unit,
    onOpenPerson: (DetailPersonItem) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    fun matchedDetail(ep: DetailEpisodeItem): DetailTmdbEpisodeDetail? = activeTmdbEpisode?.takeIf {
        it.seasonNumber == (ep.seasonNumber ?: it.seasonNumber) && it.episodeNumber == ep.number.roundToInt()
    }
    if (expandedGrid) {
        Box(Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)) {
            DetailGrid(entries, episodeColumns(metrics.viewportWidthDp.value.toInt()), 12.dp) { episode ->
                DetailEpisodeCard(
                    episode = episode,
                    fallbackTitle = fallbackTitle,
                    expanded = expandedEpisodeId == episode.id,
                    tmdbDetail = matchedDetail(episode),
                    onToggleExpand = { onToggleEpisode(episode) },
                    onSearchEpisode = { onSearchEpisode(episode.searchQuery) },
                    onOpenPerson = onOpenPerson,
                    modifier = Modifier.fillMaxWidth(),
                    compact = true,
                )
            }
        }
    } else {
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(entries, key = { _, ep -> ep.id }, contentType = { _, _ -> "episode" }) { _, episode ->
                DetailEpisodeCard(
                    episode = episode,
                    fallbackTitle = fallbackTitle,
                    expanded = expandedEpisodeId == episode.id,
                    tmdbDetail = matchedDetail(episode),
                    onToggleExpand = { onToggleEpisode(episode) },
                    onSearchEpisode = { onSearchEpisode(episode.searchQuery) },
                    onOpenPerson = onOpenPerson,
                    modifier = Modifier.width((metrics.viewportWidthDp * 0.76f).coerceIn(256.dp, 316.dp)),
                )
            }
        }
    }
}

@Composable
private fun EpisodeSkeletonBlock(title: String) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )
        LazyRow(
            userScrollEnabled = false,
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        ) {
            items(3, key = { "episode-skeleton-$it" }, contentType = { "episode-skeleton" }) {
                EpisodeSkeletonCard()
            }
        }
    }
}

@Composable
private fun EpisodeSkeletonCard() {
    val metrics = IrisLiquidTheme.metrics
    Column(modifier = Modifier.width((metrics.viewportWidthDp * 0.76f).coerceIn(256.dp, 316.dp)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LiquidSkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(14.dp))
        LiquidSkeletonBox(Modifier.width(96.dp).height(13.dp), RoundedCornerShape(4.dp))
        LiquidSkeletonBox(Modifier.fillMaxWidth(0.85f).height(15.dp), RoundedCornerShape(4.dp))
    }
}
