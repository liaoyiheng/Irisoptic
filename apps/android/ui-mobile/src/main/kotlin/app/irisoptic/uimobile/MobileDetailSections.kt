package app.irisoptic.uimobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.*

private const val EPISODE_PAGE_SIZE = 36
private const val PHONE_EPISODE_CHUNK = 15

@Composable
internal fun detailNumericStyle() = LocalTextStyle.current.merge(TabularNums)

internal fun episodeLabel(episode: FfiEpisodeItem) =
    episode.name.toIntOrNull()?.let { "第 $it 集" } ?: " ${episode.name}"

private fun probeRank(probe: FfiLineProbeStatus?): Int = when (probe?.status) {
    IrisUiState.LINE_PROBE_STATUS_OK -> 0
    IrisUiState.LINE_PROBE_STATUS_SLOW -> 1
    else -> 2
}

private fun recommendedLineIndex(lines: List<FfiPlayLine>, probes: List<FfiLineProbeStatus?>): Int? =
    lines.indices.asSequence().filter { lines[it].episodes.isNotEmpty() && probeRank(probes[it]) < 2 }
        .minWithOrNull(compareBy({ probeRank(probes[it]) }, { probes[it]?.latencyMs ?: ULong.MAX_VALUE }))

@Composable
private fun probeDisplay(probe: FfiLineProbeStatus?): Pair<Color, String?> {
    val palette = IrisTheme.palette
    val color = when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> palette.ok
        IrisUiState.LINE_PROBE_STATUS_SLOW -> palette.warn
        IrisUiState.LINE_PROBE_STATUS_FAILED -> palette.err
        else -> palette.tx3
    }
    val label = probe?.latencyMs?.let { "$it ms" } ?: when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> "可用"
        IrisUiState.LINE_PROBE_STATUS_SLOW -> "慢速"
        IrisUiState.LINE_PROBE_STATUS_FAILED -> "不可用"
        else -> null
    }
    return color to label
}

@Composable
private fun Modifier.routeCardSurface(selected: Boolean, shape: Shape): Modifier {
    val palette = IrisTheme.palette
    return if (selected) clip(shape).background(palette.accentSoft, shape).border(1.dp, palette.accent, shape)
    else irisGlass(IrisGlassVariant.Surface, shape)
}

@Composable
internal fun PhoneSiteSwitcherStrip(siteMatches: List<SearchSiteMatch>, currentSiteKey: String?, onSwitchSite: (String, String) -> Unit) {
    if (siteMatches.isEmpty()) return
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Layers, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                Text("切换站源", color = palette.tx, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            }
            Text("${siteMatches.size} 个可用站", color = palette.tx3, fontSize = 11.sp, style = detailNumericStyle())
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            siteMatches.forEach { match ->
                val active = match.siteKey == currentSiteKey
                val fg = if (active) palette.priTx else palette.tx2
                val border = if (active) Modifier else Modifier.border(1.dp, palette.line, CircleShape)
                Row(
                    Modifier.height(36.dp).clip(CircleShape).background(if (active) palette.priBg else palette.fill).then(border)
                        .clickable(role = Role.Tab) { if (!active) onSwitchSite(match.siteKey, match.itemId) }.padding(horizontal = 14.dp),
                    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).background(if (match.healthy) palette.ok else palette.warn, CircleShape))
                    Text(match.siteName, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (match.elapsedMs > 0L) Text("${match.elapsedMs}ms", color = fg.copy(alpha = 0.72f), fontSize = 10.5.sp, style = detailNumericStyle())
                }
            }
        }
    }
}

@Composable
internal fun PhoneRouteSelectorSection(
    lines: List<FfiPlayLine>, selectedLineIndex: Int, historyLineIndex: Int?,
    lineProbeMap: Map<String, FfiLineProbeStatus>, isProbingLines: Boolean, expanded: Boolean,
    onToggleExpand: () -> Unit, onReprobeLines: (() -> Unit)?, onSelectLine: (Int) -> Unit,
) {
    if (lines.isEmpty()) return
    val palette = IrisTheme.palette
    val probes = lines.map { lineProbeMap[it.key] ?: lineProbeMap[it.name] }
    val recommended = recommendedLineIndex(lines, probes)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                Text("播放线路", color = palette.tx, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Text("· ${lines.size} 条", color = palette.tx3, fontSize = 11.5.sp, style = detailNumericStyle())
                if (onReprobeLines != null) {
                    Text(
                        if (isProbingLines) "测速中" else "测速",
                        color = if (isProbingLines) palette.tx3 else palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(CircleShape).clickable(enabled = !isProbingLines, onClick = onReprobeLines).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(Modifier.height(30.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onToggleExpand).padding(horizontal = 6.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                Text(if (expanded) "收起列表" else "展开全部 (${lines.size})", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle())
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = palette.accent, modifier = Modifier.size(15.dp))
            }
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEachIndexed { i, line -> PhoneRouteListItem(line, probes[i], i == selectedLineIndex, i == recommended, i == historyLineIndex) { onSelectLine(i) } }
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                lines.take(6).forEachIndexed { i, line -> PhoneRouteCard(line, probes[i], i == selectedLineIndex, i == recommended) { onSelectLine(i) } }
            }
        }
    }
}

@Composable
private fun PhoneRouteCard(line: FfiPlayLine, probe: FfiLineProbeStatus?, selected: Boolean, recommended: Boolean, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val (probeColor, probeText) = probeDisplay(probe)
    Column(Modifier.width(184.dp).routeCardSurface(selected, RoundedCornerShape(14.dp)).clickable(role = Role.Tab, onClick = onClick).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(line.name.ifBlank { line.key }, Modifier.weight(1f), color = palette.tx, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (recommended) Text("推荐", color = palette.accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(if (line.episodes.size > 1) "直连线路" else "直连正片", color = palette.tx3, fontSize = 11.sp, maxLines = 1)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(probeText ?: "待测速", color = probeColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle())
            Text(if (line.episodes.size > 1) "共 ${line.episodes.size} 集" else "正片", color = palette.tx3, fontSize = 11.sp, style = detailNumericStyle())
        }
    }
}

@Composable
private fun PhoneRouteListItem(line: FfiPlayLine, probe: FfiLineProbeStatus?, selected: Boolean, recommended: Boolean, lastWatched: Boolean, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val (probeColor, probeText) = probeDisplay(probe)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp).routeCardSurface(selected, RoundedCornerShape(14.dp))
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(line.name.ifBlank { line.key }, Modifier.weight(1f, false), color = palette.tx, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (recommended) Text("推荐", color = palette.accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                if (lastWatched) Text("上次", color = palette.ok, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("共 ${line.episodes.size} 集", color = palette.tx3, fontSize = 11.sp, style = detailNumericStyle())
        }
        if (probeText != null) Text(probeText, color = probeColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle())
        if (selected) Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun PhoneEpisodePickerSection(
    detailKey: String, episodes: List<FfiEpisodeItem>, currentEpisode: FfiEpisodeItem?, historyEpisode: FfiEpisodeItem?,
    historyProgress: Float?, reverseOrder: Boolean, isResolvingEpisode: Boolean, onToggleReverse: () -> Unit, onPlayEpisode: (FfiEpisodeItem) -> Unit,
) {
    if (episodes.isEmpty()) { EmptyStateCard("暂无可播放剧集", "当前线路未返回该影片的可播放剧集。"); return }
    if (episodes.size == 1) return
    val palette = IrisTheme.palette
    var epQuery by rememberSaveable(detailKey) { mutableStateOf("") }
    val ordered = remember(episodes, reverseOrder) { if (reverseOrder) episodes.reversed() else episodes }
    val chunkCount = (ordered.size + PHONE_EPISODE_CHUNK - 1) / PHONE_EPISODE_CHUNK
    var selectedChunk by rememberSaveable(detailKey, reverseOrder) { mutableIntStateOf(ordered.indexOfFirst { it == currentEpisode }.coerceAtLeast(0) / PHONE_EPISODE_CHUNK) }
    val safeChunk = selectedChunk.coerceIn(0, (chunkCount - 1).coerceAtLeast(0))
    val trimmed = epQuery.trim()
    val visible = remember(ordered, safeChunk, trimmed) {
        if (trimmed.isNotEmpty()) ordered.filterIndexed { i, ep -> ep.name.contains(trimmed, true) || (i + 1).toString().contains(trimmed) }
        else ordered.subList(safeChunk * PHONE_EPISODE_CHUNK, ((safeChunk + 1) * PHONE_EPISODE_CHUNK).coerceAtMost(ordered.size))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("选集", color = palette.tx, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("· 共 ${episodes.size} 集", color = palette.tx3, fontSize = 11.5.sp, style = detailNumericStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                EpisodeQuickSearchField(epQuery) { epQuery = it }
                Row(
                    Modifier.height(32.dp).clip(CircleShape).background(palette.fill).border(1.dp, palette.line, CircleShape)
                        .clickable(role = Role.Button, onClick = onToggleReverse).padding(horizontal = 10.dp),
                    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.SwapVert, null, tint = palette.tx2, modifier = Modifier.size(13.dp))
                    Text(if (reverseOrder) "倒序" else "正序", color = palette.tx2, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (chunkCount > 1 && trimmed.isEmpty()) EpisodeRangeTabs(chunkCount, safeChunk, ordered.size, PHONE_EPISODE_CHUNK, reverseOrder) { selectedChunk = it }
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxWidth().irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(14.dp)).padding(vertical = 24.dp), Alignment.Center) {
                Text("未找到第 $trimmed 集", color = palette.tx3, fontSize = 12.5.sp)
            }
        } else {
            EpisodeGrid(visible, 5, 44.dp, currentEpisode, historyEpisode, historyProgress ?: 0.5f, !isResolvingEpisode, onPlayEpisode)
        }
    }
}

@Composable
private fun EpisodeRangeTabs(chunkCount: Int, selectedChunk: Int, totalCount: Int, chunkSize: Int, reverseOrder: Boolean, onSelect: (Int) -> Unit) {
    val palette = IrisTheme.palette
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (chunk in 0 until chunkCount) {
            val s = chunk * chunkSize
            val e = (s + chunkSize).coerceAtMost(totalCount)
            val label = if (!reverseOrder) "${s + 1}-$e" else "${totalCount - s}-${totalCount - e + 1}"
            val active = chunk == selectedChunk
            Box(
                Modifier.height(32.dp).clip(CircleShape).background(if (active) palette.priBg else palette.fill)
                    .then(if (active) Modifier else Modifier.border(1.dp, palette.line, CircleShape))
                    .clickable(role = Role.Tab) { onSelect(chunk) }.padding(horizontal = 12.dp),
                Alignment.Center,
            ) { Text(label, color = if (active) palette.priTx else palette.tx2, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle()) }
        }
    }
}

@Composable
private fun EpisodeQuickSearchField(query: String, onQueryChange: (String) -> Unit) {
    val palette = IrisTheme.palette
    BasicTextField(
        value = query, onValueChange = onQueryChange, singleLine = true,
        textStyle = detailNumericStyle().copy(fontSize = 11.5.sp, color = palette.tx),
        cursorBrush = SolidColor(palette.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier.width(76.dp).height(32.dp).clip(CircleShape).background(palette.bgElev).border(1.dp, palette.line2, CircleShape),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("找集数", color = palette.tx3, fontSize = 11.5.sp, maxLines = 1)
                    inner()
                }
                if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "清空", tint = palette.tx3, modifier = Modifier.size(13.dp).clickable { onQueryChange("") })
            }
        },
    )
}

@Composable
private fun EpisodeGrid(
    episodes: List<FfiEpisodeItem>, columns: Int, cellHeight: Dp, currentEpisode: FfiEpisodeItem?,
    historyEpisode: FfiEpisodeItem?, historyProgress: Float?, enabled: Boolean, onPlay: (FfiEpisodeItem) -> Unit,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(11.dp)
    episodes.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { ep ->
                val current = ep == currentEpisode
                val isHistory = historyEpisode != null && (ep.key == historyEpisode.key || ep.name == historyEpisode.name)
                val bgMod = when {
                    current -> Modifier.background(palette.priBg, shape)
                    isHistory && historyProgress == null -> Modifier.background(palette.accentSoft, shape).border(1.dp, palette.accentLine, shape)
                    else -> Modifier.background(palette.surfaceWell, shape).border(1.dp, palette.line, shape)
                }
                Box(Modifier.weight(1f).height(cellHeight).clip(shape).then(bgMod).clickable(enabled = enabled, role = Role.Button) { onPlay(ep) }.padding(horizontal = 4.dp), Alignment.Center) {
                    Text(
                        ep.name.toIntOrNull()?.toString()?.padStart(2, '0') ?: ep.name,
                        color = if (current) palette.priTx else if (isHistory && historyProgress == null) palette.accent else palette.tx,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (isHistory && historyProgress != null) {
                        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 6.dp, vertical = 4.dp).fillMaxWidth(historyProgress.coerceIn(0.12f, 0.95f)).height(2.5.dp).clip(CircleShape).background(IrisTheme.prismBrush))
                    }
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun PhoneCastSection(castDevices: List<FfiDlnaDevice>, isDiscoveringCast: Boolean, canCast: Boolean, onDiscover: (() -> Unit)?, onCast: (FfiDlnaDevice) -> Unit) {
    if (onDiscover == null && castDevices.isEmpty()) return
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Cast, null, tint = palette.accent, modifier = Modifier.size(14.dp))
            Text("局域网投屏推送", Modifier.weight(1f), color = palette.tx, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            if (onDiscover != null) DetailRefreshPill(if (isDiscoveringCast) "搜索中…" else "发现设备", !isDiscoveringCast, onDiscover)
        }
        Column(Modifier.fillMaxWidth().irisGlass(IrisGlassVariant.Surface, shape).clip(shape).padding(horizontal = 14.dp)) {
            if (castDevices.isEmpty()) {
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(if (isDiscoveringCast) "正在扫描局域网投屏设备…" else "未发现局域网投屏设备", color = palette.tx3, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    if (isDiscoveringCast) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = palette.accent)
                }
            } else {
                castDevices.take(3).forEachIndexed { idx, device ->
                    if (idx > 0) HorizontalDivider(color = palette.line)
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(enabled = canCast, role = Role.Button) { onCast(device) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Wifi, null, tint = palette.tx3, modifier = Modifier.size(14.dp))
                        Text(device.friendlyName.ifBlank { "DLNA 设备" }, Modifier.weight(1f), color = palette.tx, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("推送", color = if (canCast) palette.accent else palette.tx3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailLines(
    lines: List<FfiPlayLine>, selectedLineIndex: Int, historyLineIndex: Int?, currentEpisodeName: String?,
    lineProbeMap: Map<String, FfiLineProbeStatus>, isProbingLines: Boolean, isResolvingEpisode: Boolean,
    onReprobeLines: (() -> Unit)?, onPlay: (Int, FfiPlayLine, FfiEpisodeItem) -> Unit,
) {
    val palette = IrisTheme.palette
    val probes = lines.map { lineProbeMap[it.key] ?: lineProbeMap[it.name] }
    val recommended = recommendedLineIndex(lines, probes)
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Speed, null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Text("线路延迟与可用性比对", Modifier.weight(1f), color = palette.tx, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (onReprobeLines != null) DetailRefreshPill(if (isProbingLines) "测速中…" else "重新测速", !isProbingLines, onReprobeLines)
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
        lines.forEachIndexed { index, line ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = palette.line)
            val episode = line.episodes.firstOrNull { it.name == currentEpisodeName } ?: line.episodes.firstOrNull()
            DetailLineRow(line, probes[index], index == selectedLineIndex, index == recommended, index == historyLineIndex, episode != null && !isResolvingEpisode) {
                if (episode != null) onPlay(index, line, episode)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
    }
}

@Composable
private fun DetailLineRow(line: FfiPlayLine, probe: FfiLineProbeStatus?, selected: Boolean, recommended: Boolean, lastWatched: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val (statusColor, status) = probeDisplay(probe)
    val interaction = remember { MutableInteractionSource() }
    val rowBg = if (selected) Modifier.background(IrisTheme.prismSoftBrush).border(1.dp, Brush.linearGradient(listOf(palette.prismStart.copy(0.5f), palette.prismEnd.copy(0.5f))), RoundedCornerShape(10.dp)) else Modifier
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(rowBg).clickable(interaction, null, enabled, "播放此线路", Role.Button, onClick).padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(statusColor, CircleShape))
                Text(line.name.ifBlank { line.key }, Modifier.weight(1f, false), color = palette.tx, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (lastWatched) Text("上次观看", color = palette.ok, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                if (recommended) Text("推荐", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Text("共 ${line.episodes.size} 集" + if (selected) " · 当前已选" else "", Modifier.padding(start = 16.dp), color = palette.tx3, fontSize = 12.sp, style = detailNumericStyle())
        }
        if (status != null) Text(status, color = statusColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle())
        if (line.episodes.isNotEmpty()) DetailLinePlayIcon(interaction, enabled)
    }
}

@Composable
private fun DetailLinePlayIcon(interaction: MutableInteractionSource, enabled: Boolean) {
    val palette = IrisTheme.palette
    val hovered by interaction.collectIsHoveredAsState()
    val reduced = rememberReducedMotion()
    val highlighted = hovered && enabled
    val fill by animateColorAsState(if (highlighted) palette.accent else palette.bgElev, IrisMotion.press(reduced), label = "LinePlayFill")
    val ink by animateColorAsState(if (highlighted) Color.White else if (enabled) palette.tx else palette.tx3, IrisMotion.press(reduced), label = "LinePlayInk")
    Box(Modifier.size(30.dp).pressScale(interaction, 1.05f, pressedScale = .95f).background(fill, CircleShape).border(1.dp, if (highlighted) palette.accent else palette.line2, CircleShape), Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, tint = ink, modifier = Modifier.size(12.dp))
    }
}

@Composable
internal fun DetailEpisodes(
    detailKey: String, episodes: List<FfiEpisodeItem>, currentEpisode: FfiEpisodeItem, historyEpisode: FfiEpisodeItem?,
    reverseOrder: Boolean, isResolvingEpisode: Boolean, onReverse: () -> Unit, onPlay: (FfiEpisodeItem) -> Unit,
) {
    val palette = IrisTheme.palette
    val pageCount = ((episodes.size + EPISODE_PAGE_SIZE - 1) / EPISODE_PAGE_SIZE).coerceAtLeast(1)
    var selectedPage by rememberSaveable(detailKey, reverseOrder) { mutableIntStateOf(episodes.indexOfFirst { it == currentEpisode }.coerceAtLeast(0) / EPISODE_PAGE_SIZE) }
    val safePage = selectedPage.coerceIn(0, pageCount - 1)
    val visible = remember(episodes, safePage) { episodes.subList(safePage * EPISODE_PAGE_SIZE, ((safePage + 1) * EPISODE_PAGE_SIZE).coerceAtMost(episodes.size)) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("分集定位 · 共 ${episodes.size} 集", color = palette.tx, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = detailNumericStyle())
            Surface(onClick = onReverse, shape = CircleShape, color = palette.fill) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SwapVert, null, modifier = Modifier.size(14.dp), tint = palette.tx2)
                    Text(if (reverseOrder) "倒序" else "正序", color = palette.tx2, fontSize = 12.sp)
                }
            }
        }
        if (pageCount > 1) EpisodeRangeTabs(pageCount, safePage, episodes.size, EPISODE_PAGE_SIZE, false) { selectedPage = it }
        EpisodeGrid(visible, 6, 36.dp, currentEpisode, historyEpisode, null, !isResolvingEpisode, onPlay)
    }
}

@Composable
internal fun DetailCastSection(castDevices: List<FfiDlnaDevice>, isDiscoveringCast: Boolean, canCast: Boolean, onDiscover: (() -> Unit)?, onCast: (FfiDlnaDevice) -> Unit) =
    PhoneCastSection(castDevices, isDiscoveringCast, canCast, onDiscover, onCast)

@Composable
private fun DetailRefreshPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(interactions, pressedScale = .95f).irisGlass(shape = CircleShape).clickable(interactions, null, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.Refresh, null, tint = if (enabled) palette.accent else palette.tx3, modifier = Modifier.size(13.dp))
        Text(label, color = if (enabled) palette.tx else palette.tx3, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
