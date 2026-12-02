package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.SiteSearchState
import uniffi.iris_ffi.*

internal const val TV_DETAIL_EPISODE_PAGE_SIZE = 20
internal const val TV_DETAIL_EPISODE_COLUMNS = 10
internal val TvCinemaDeepBg = Color(0xFF08090C)
internal val TvCinemaInk = Color(0xFF090A0E)
internal val TvCinemaCyan = Color(0xFF7AE2EC)

data class TvDetailSiteMatch(
    val siteKey: String,
    val siteName: String,
    val itemId: String,
    val elapsedMs: Long = 0L,
    val status: SiteSearchState = SiteSearchState.Done,
)

@Composable
internal fun TvDetailHeroLockup(
    detail: FfiMediaDetail, siteName: String?, matchedHistory: FfiWatchHistoryRecord?,
    activeLine: FfiPlayLine?, activeProbe: FfiLineProbeStatus?, currentEpisode: FfiEpisodeItem?,
    hasMultipleEpisodes: Boolean, isFavorite: Boolean, isResolving: Boolean,
    primaryFocus: FocusRequester, onPlay: () -> Unit, onToggleFavorite: () -> Unit,
) {
    val posterShape = RoundedCornerShape(16.dp)
    val totalEps = activeLine?.episodes?.size ?: 0
    val highlight = detail.remarks?.takeIf(String::isNotBlank) ?: siteName?.takeIf(String::isNotBlank)
    val metaItems = listOfNotNull(
        detail.year?.takeIf(String::isNotBlank),
        detail.area?.takeIf(String::isNotBlank),
        detail.director?.takeIf(String::isNotBlank),
        if (totalEps > 1) "全 $totalEps 集" else "院线正片",
    )
    val synopsis = detail.description?.takeIf(String::isNotBlank)
        ?: detail.actors?.takeIf(String::isNotBlank)?.let { "主演：$it" }
        ?: "高清正片资源已就绪，选择线路与分集即可立即播放。"

    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(32.dp), Alignment.Bottom) {
        IrisPosterImage(
            url = detail.posterUrl,
            contentDescription = detail.title,
            fallbackTone = tvArchivalToneColor(detail.title.hashCode()),
            fallbackTitle = detail.title,
            modifier = Modifier
                .size(width = 166.dp, height = 246.dp)
                .shadow(20.dp, posterShape, clip = false)
                .clip(posterShape)
                .border(1.dp, Color.White.copy(alpha = 0.22f), posterShape),
        )
        Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (highlight != null) {
                    Text(highlight, color = TvCinemaCyan, style = IrisTypography.sectionTitle.tabularNums().copy(fontSize = 22.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
                if (metaItems.isNotEmpty()) {
                    val prefix = if (highlight != null) "· " else ""
                    Text(prefix + metaItems.joinToString(" · "), color = Color.White.copy(alpha = 0.84f), style = IrisTypography.body.tabularNums().copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(detail.title, Modifier.padding(top = 8.dp), color = Color.White, fontSize = 46.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(synopsis, Modifier.padding(top = 12.dp).widthIn(max = 896.dp), color = Color.White.copy(alpha = 0.78f), fontSize = 17.sp, lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TvDetailHeroActions(matchedHistory, activeLine, activeProbe, currentEpisode, hasMultipleEpisodes, isFavorite, isResolving, primaryFocus, onPlay, onToggleFavorite)
        }
    }
}

@Composable
private fun TvDetailHeroActions(
    matchedHistory: FfiWatchHistoryRecord?, activeLine: FfiPlayLine?, activeProbe: FfiLineProbeStatus?,
    currentEpisode: FfiEpisodeItem?, hasMultipleEpisodes: Boolean, isFavorite: Boolean,
    isResolving: Boolean, primaryFocus: FocusRequester, onPlay: () -> Unit, onToggleFavorite: () -> Unit,
) {
    Row(Modifier.padding(top = 20.dp).focusGroup(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        if (currentEpisode != null) {
            val isResume = matchedHistory != null && (currentEpisode.key == matchedHistory.episodeKey || currentEpisode.name == matchedHistory.episodeName)
            val ctaLabel = when {
                isResolving -> "解析中…"
                isResume -> "继续播放 ${currentEpisode.name}"
                hasMultipleEpisodes -> "立即播放 ${currentEpisode.name}"
                else -> "立即播放正片"
            }
            IrisCinemaButton(
                onClick = onPlay,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                enabled = !isResolving,
                modifier = Modifier.height(52.dp).focusRequester(primaryFocus).widthIn(max = 280.dp),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp))
                Text(ctaLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IrisCinemaButton(
            onClick = onToggleFavorite,
            variant = IrisCinemaButtonVariant.CinemaGlass,
            modifier = Modifier.height(52.dp).then(if (currentEpisode == null) Modifier.focusRequester(primaryFocus) else Modifier),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
        ) {
            Icon(if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null, Modifier.size(18.dp), tint = if (isFavorite) TvCinemaCyan else Color.White)
            Text(if (isFavorite) "已在片单" else "加入片单", color = if (isFavorite) TvCinemaCyan else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        if (activeLine != null) {
            val msPart = activeProbe?.latencyMs?.let { " · ${it}ms" }.orEmpty()
            Text("当前线路：${activeLine.name.ifBlank { activeLine.key }} (${activeLine.episodes.size}集$msPart)", color = Color.White.copy(alpha = 0.62f), style = IrisTypography.caption.tabularNums().copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun TvDetailSiteAndLineBand(
    lines: List<FfiPlayLine>, activeIndex: Int, historyLineIndex: Int?,
    probes: Map<String, FfiLineProbeStatus>, isProbing: Boolean, siteMatches: List<TvDetailSiteMatch>,
    activeSiteKey: String?, onSelectSiteMatch: ((String, String) -> Unit)?,
    onReprobeLines: (() -> Unit)?, onSelectLine: (Int) -> Unit,
) {
    val lineListState = rememberLazyListState()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(end = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("站源与线路", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (siteMatches.isNotEmpty() && onSelectSiteMatch != null) {
                    TvDetailSiteMatchesStrip(siteMatches, activeSiteKey, onSelectSiteMatch)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("共 ${lines.size} 条线路", color = Color.White.copy(alpha = 0.65f), style = IrisTypography.caption.tabularNums().copy(fontSize = 15.sp), modifier = Modifier.padding(end = 4.dp))
                if (onReprobeLines != null) {
                    TvDetailInteractiveChip(onClick = onReprobeLines, enabled = !isProbing, shape = CircleShape, fill = Color.White.copy(alpha = 0.10f), modifier = Modifier.height(38.dp)) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp), tint = Color.White)
                        Text(if (isProbing) "测速中…" else "重新测速", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        LazyRow(state = lineListState, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
            itemsIndexed(
                items = lines,
                key = { idx, line -> "$idx:${line.key}:${line.name}" },
                contentType = { _, _ -> "tv_detail_route" },
            ) { index, line ->
                TvDetailRouteCard(line, probes[line.key] ?: probes[line.name], isProbing, index == activeIndex, index == historyLineIndex) { onSelectLine(index) }
            }
        }
    }
}

@Composable
private fun TvDetailSiteMatchesStrip(
    siteMatches: List<TvDetailSiteMatch>,
    activeSiteKey: String?,
    onSelectSiteMatch: (String, String) -> Unit,
) {
    val palette = IrisTheme.palette
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(
            items = siteMatches,
            key = { idx, m -> "$idx:${m.siteKey}:${m.itemId}" },
            contentType = { _, _ -> "tv_detail_site_match" },
        ) { _, match ->
            val selected = match.siteKey == activeSiteKey
            val dotColor = when {
                match.status == SiteSearchState.Error -> palette.err
                match.elapsedMs in 1..149 -> palette.ok
                else -> palette.warn
            }
            TvDetailInteractiveChip(
                onClick = { if (!selected) onSelectSiteMatch(match.siteKey, match.itemId) },
                selected = selected,
                shape = CircleShape,
                fill = if (selected) Color.White else Color.White.copy(alpha = 0.10f),
                modifier = Modifier.height(40.dp),
                padding = PaddingValues(horizontal = 16.dp),
            ) {
                Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                Text(match.siteName, color = if (selected) TvCinemaInk else Color.White.copy(alpha = 0.85f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (match.elapsedMs > 0) {
                    Text("${match.elapsedMs}ms", color = (if (selected) TvCinemaInk else Color.White).copy(alpha = 0.70f), style = IrisTypography.caption.tabularNums().copy(fontSize = 14.sp))
                }
            }
        }
    }
}

@Composable
private fun TvDetailRouteCard(
    line: FfiPlayLine, probe: FfiLineProbeStatus?, isProbing: Boolean,
    selected: Boolean, lastWatched: Boolean, onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(16.dp)
    val (statusLabel, statusColor) = when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> "极速可用" to palette.ok
        IrisUiState.LINE_PROBE_STATUS_SLOW -> "缓冲较慢" to palette.warn
        IrisUiState.LINE_PROBE_STATUS_FAILED -> "暂不可用" to palette.err
        else -> (if (isProbing) "测速中" else "待测速") to Color.White.copy(alpha = 0.55f)
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fill = if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f)
    val borderColor = if (selected) palette.prismStart.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.16f)

    Column(
        modifier = Modifier
            .width(296.dp)
            .zIndex(if (focused) 1f else 0f)
            .pressScale(interaction, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.97f)
            .irisPrismFocusRing(focused = focused, shape = shape, isCta = false)
            .clip(shape)
            .background(fill)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(line.name.ifBlank { line.key }, Modifier.weight(1f), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (lastWatched || selected) {
                Text(if (lastWatched) "上次" else "当前", color = TvCinemaCyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Text("共 ${line.episodes.size} 集 · $statusLabel", color = Color.White.copy(alpha = 0.72f), style = IrisTypography.caption.tabularNums().copy(fontSize = 14.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(probe?.reason?.takeIf(String::isNotBlank) ?: if (selected) "按确认键选择或播放" else "点击切换至该线路", Modifier.weight(1f), color = Color.White.copy(alpha = 0.60f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(probe?.latencyMs?.let { "$it ms" } ?: statusLabel, color = statusColor, style = IrisTypography.caption.tabularNums().copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
internal fun TvDetailEpisodeBand(
    detailKey: String, episodes: List<FfiEpisodeItem>, currentIndex: Int, historyIndex: Int?,
    historyProgress: Float?, reversed: Boolean, onToggleReverse: () -> Unit, onPlayEpisode: (Int) -> Unit,
) {
    val orderedIndices = remember(episodes.size, reversed) {
        if (reversed) episodes.indices.reversed().toList() else episodes.indices.toList()
    }
    val pageCount = ((orderedIndices.size + TV_DETAIL_EPISODE_PAGE_SIZE - 1) / TV_DETAIL_EPISODE_PAGE_SIZE).coerceAtLeast(1)
    val initialPage = remember(detailKey, reversed, currentIndex) {
        (orderedIndices.indexOf(currentIndex).coerceAtLeast(0) / TV_DETAIL_EPISODE_PAGE_SIZE).coerceIn(0, pageCount - 1)
    }
    var selectedPage by rememberSaveable(detailKey, reversed) { mutableIntStateOf(initialPage) }
    val safePage = selectedPage.coerceIn(0, pageCount - 1)
    val start = safePage * TV_DETAIL_EPISODE_PAGE_SIZE
    val pageIndices = remember(orderedIndices, start) {
        orderedIndices.subList(start, (start + TV_DETAIL_EPISODE_PAGE_SIZE).coerceAtMost(orderedIndices.size))
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(end = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("选集", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("· 共 ${episodes.size} 集", color = Color.White.copy(alpha = 0.55f), style = IrisTypography.body.tabularNums().copy(fontSize = 15.sp))
                }
                if (pageCount > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            count = pageCount,
                            key = { page -> "ep_page_$page" },
                            contentType = { "tv_episode_page_chip" },
                        ) { page ->
                            val chunkStart = page * TV_DETAIL_EPISODE_PAGE_SIZE
                            val chunkEnd = ((page + 1) * TV_DETAIL_EPISODE_PAGE_SIZE - 1).coerceAtMost(orderedIndices.lastIndex)
                            val label = "${orderedIndices[chunkStart] + 1}-${orderedIndices[chunkEnd] + 1}"
                            val active = page == safePage
                            TvDetailInteractiveChip(onClick = { selectedPage = page }, selected = active, shape = CircleShape, fill = if (active) Color.White else Color.White.copy(alpha = 0.10f), modifier = Modifier.height(36.dp), padding = PaddingValues(horizontal = 16.dp)) {
                                Text(label, color = if (active) TvCinemaInk else Color.White.copy(alpha = 0.80f), style = IrisTypography.label.tabularNums().copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                            }
                        }
                    }
                }
            }
            if (episodes.size > 1) {
                TvDetailInteractiveChip(onClick = onToggleReverse, shape = CircleShape, fill = Color.White.copy(alpha = 0.10f), modifier = Modifier.height(40.dp), padding = PaddingValues(horizontal = 16.dp)) {
                    Icon(Icons.Rounded.SwapVert, null, Modifier.size(16.dp), tint = Color.White)
                    Text(if (reversed) "倒序浏览" else "正序浏览", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        pageIndices.chunked(TV_DETAIL_EPISODE_COLUMNS).forEach { rowIndices ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                rowIndices.forEach { idx ->
                    key(idx) {
                        TvDetailEpisodeTile(episodes[idx], idx, idx == currentIndex, if (historyIndex == idx) historyProgress else null, Modifier.weight(1f)) { onPlayEpisode(idx) }
                    }
                }
                repeat(TV_DETAIL_EPISODE_COLUMNS - rowIndices.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TvDetailEpisodeTile(
    episode: FfiEpisodeItem, index: Int, selected: Boolean,
    resumeProgress: Float?, modifier: Modifier, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val label = episode.name.ifBlank { "第 ${(index + 1).toString().padStart(2, '0')} 集" }
    val fill = if (selected) Color.White else Color.White.copy(alpha = 0.09f)
    val textColor = if (selected) TvCinemaInk else Color.White.copy(alpha = 0.88f)

    Box(
        modifier = modifier
            .height(54.dp)
            .zIndex(if (focused) 1f else 0f)
            .pressScale(interaction, hoverScale = 1.04f, focusScale = 1.04f, pressedScale = 0.96f)
            .irisPrismFocusRing(focused = focused, shape = shape, isCta = selected)
            .clip(shape)
            .background(fill)
            .border(1.dp, if (selected) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.14f), shape)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = textColor, style = IrisTypography.label.tabularNums().copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (resumeProgress != null && resumeProgress > 0f) {
            IrisPrismProgressBar(progress = resumeProgress, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 5.dp), height = 3.dp, trackColor = if (selected) TvCinemaInk.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.20f))
        }
    }
}

@Composable
internal fun TvDetailInteractiveChip(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean? = null,
    shape: Shape = CircleShape, fill: Color = Color.White.copy(alpha = 0.10f),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    padding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp), content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val action = if (selected == null) {
        Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected, interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .pressScale(interaction, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.96f)
            .irisPrismFocusRing(focused = focused && enabled, shape = shape, isCta = selected == true)
            .clip(shape)
            .background(fill)
            .border(1.dp, if (selected == true) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.18f), shape)
            .then(action)
            .padding(padding),
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
