package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.pressScale
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private val SheetControl = Color.White.copy(alpha = .08f)

@Composable
internal fun MobilePlayerLineEpisodeSheet(
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeName: String,
    episodesOnly: Boolean,
    onSelectLineEpisode: (lineIndex: Int, episodeIndex: Int) -> Unit,
    onClose: () -> Unit,
    lineProbeMap: Map<String, FfiLineProbeStatus>,
    isProbingLines: Boolean = false,
    onReprobeLines: (() -> Unit)? = null,
    isSideDrawer: Boolean = false,
) {
    val activeLine = lines.getOrNull(currentLineIndex)
    val activeEpisodeIndex = activeLine?.let {
        IrisAppViewModel.matchEpisodeIndexForLine(it, currentEpisodeName, 0)
    } ?: -1
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (isSideDrawer) Modifier.fillMaxHeight() else Modifier.heightIn(max = 320.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (episodesOnly) "分集选择 · 共 ${activeLine?.episodes?.size ?: 0} 集" else "切换线路",
                    color = CinemaTextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = IrisTracking.heading,
                )
                activeLine?.let {
                    Text(
                        text = listOf(it.name, currentEpisodeName).filter(String::isNotBlank).joinToString(" · "),
                        color = CinemaTextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!episodesOnly && onReprobeLines != null && lines.isNotEmpty()) {
                PlayerTextButton(
                    label = if (isProbingLines) "测速中…" else "测速择优",
                    onClick = { if (!isProbingLines) onReprobeLines() },
                    icon = Icons.Rounded.Speed,
                )
            }
            PlayerTextButton("收起", onClose)
        }
        if (episodesOnly) {
            if (activeLine != null) {
                EpisodeGrid(
                    line = activeLine,
                    selectedIndex = activeEpisodeIndex,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) { onSelectLineEpisode(currentLineIndex, it) }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            ) {
                itemsIndexed(
                    items = lines,
                    key = { idx, line -> "${line.key}_${line.name}_$idx" },
                    contentType = { _, _ -> "player_line" },
                ) { index, line ->
                    SheetLineRow(
                        line = line,
                        index = index,
                        selected = index == currentLineIndex,
                        probe = lineProbeMap[line.key] ?: lineProbeMap[line.name],
                        showDivider = index < lines.lastIndex,
                    ) {
                        val episode = IrisAppViewModel.matchEpisodeIndexForLine(line, currentEpisodeName, activeEpisodeIndex.coerceAtLeast(0))
                        if (episode >= 0) onSelectLineEpisode(index, episode)
                    }
                }
            }
        }
    }
}

private data class LineEvidence(val label: String, val color: Color, val active: Boolean = false)

private fun probeEvidence(probe: FfiLineProbeStatus?): LineEvidence {
    val latency = probe?.latencyMs?.let { "$it ms" }
    return when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> LineEvidence(latency ?: "可用", CinemaOk, active = true)
        IrisUiState.LINE_PROBE_STATUS_SLOW -> LineEvidence(latency?.let { "慢 $it" } ?: "慢速", CinemaWarn, active = true)
        IrisUiState.LINE_PROBE_STATUS_FAILED -> LineEvidence("不可用", CinemaError)
        else -> LineEvidence("待测速", CinemaTextSecondary)
    }
}

@Composable
private fun SheetLineRow(
    line: FfiPlayLine,
    index: Int,
    selected: Boolean,
    probe: FfiLineProbeStatus?,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val evidence = probeEvidence(probe)
    IrisHairlineRow(
        title = line.name.ifBlank { "线路${index + 1}" },
        subtitle = if (line.episodes.isEmpty()) "暂无剧集" else "${line.episodes.size} 集",
        leading = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = CinemaAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else null,
        trailing = {
            if (selected) {
                Text("当前", style = IrisTypography.micro.copy(fontWeight = FontWeight.SemiBold), color = CinemaAccent)
            }
            Text(
                text = evidence.label,
                color = evidence.color,
                style = IrisTypography.caption.merge(TabularNums).copy(fontWeight = FontWeight.SemiBold),
            )
        },
        onClick = onClick,
        enabled = line.episodes.isNotEmpty(),
        showDivider = showDivider,
        cinemaStyle = true,
    )
}

@Composable
private fun EpisodeGrid(
    line: FfiPlayLine,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val palette = IrisTheme.palette
    val cellShape = RoundedCornerShape(10.dp)
    val prismBorder = Brush.linearGradient(listOf(palette.prismStart, palette.prismEnd))
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, (line.episodes.size - 1).coerceAtLeast(0)),
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 84.dp),
        state = gridState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(
            items = line.episodes,
            key = { idx, ep -> "${idx}_${ep.name}" },
            contentType = { _, _ -> "player_episode" },
        ) { index, episode ->
            val selected = index == selectedIndex
            val interactions = remember { MutableInteractionSource() }
            val cellModifier = if (selected) {
                Modifier
                    .background(IrisTheme.prismSoftBrush, cellShape)
                    .border(1.5.dp, prismBorder, cellShape)
            } else {
                Modifier
                    .background(SheetControl, cellShape)
                    .border(1.dp, CinemaHairline, cellShape)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .pressScale(interactions, pressedScale = .95f)
                    .clip(cellShape)
                    .then(cellModifier)
                    .selectable(selected, interactionSource = interactions, indication = null, role = Role.Button) { onSelect(index) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = episode.name.ifBlank { "${index + 1}" },
                    style = TabularNums,
                    color = if (selected) Color.White else CinemaTextSecondary,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
