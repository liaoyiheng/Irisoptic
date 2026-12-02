package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private const val TV_EPISODE_GRID_COLUMNS = 6

@Composable
internal fun TvPlayerLineEpisodePanel(
    panel: TvPlayerPanel,
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeName: String,
    entryFocus: FocusRequester,
    closeFocus: FocusRequester,
    onSelectLineEpisode: (lineIndex: Int, episodeIndex: Int) -> Unit,
    onReprobeLines: () -> Unit,
    onClose: () -> Unit,
    lineProbeMap: Map<String, FfiLineProbeStatus>,
) {
    val currentLine = lines.getOrNull(currentLineIndex)
    val episodeIndex = currentLine?.let { IrisAppViewModel.matchEpisodeIndexForLine(it, currentEpisodeName, 0) } ?: 0
    val episodes = panel == TvPlayerPanel.Episodes
    val subtitle = listOfNotNull(
        currentLine?.name?.takeIf(String::isNotBlank),
        currentEpisodeName.takeIf(String::isNotBlank),
    ).joinToString(" · ")

    Column(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvPlayerPanelHeading(
            title = if (episodes) "分集选择 · 共 ${currentLine?.episodes?.size ?: 0} 集" else "线路切换",
            closeFocus = closeFocus,
            onClose = onClose,
            subtitle = subtitle,
            trailingActions = if (!episodes && lines.isNotEmpty()) {
                {
                    IrisCinemaButton(
                        onClick = onReprobeLines,
                        variant = IrisCinemaButtonVariant.CinemaGlass,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                        Text("智能测速择优", style = IrisTypography.label.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
                    }
                }
            } else null,
        )
        key(panel) {
            if (episodes && currentLine != null) {
                TvPlayerEpisodeGrid(
                    line = currentLine,
                    currentEpisode = episodeIndex,
                    entryFocus = entryFocus,
                    onSelect = { onSelectLineEpisode(currentLineIndex, it) },
                )
            } else if (!episodes) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 264.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvPlayerLinesGrid(
                        lines = lines,
                        currentLineIndex = currentLineIndex,
                        currentEpisodeName = currentEpisodeName,
                        episodeIndex = episodeIndex,
                        entryFocus = entryFocus,
                        lineProbeMap = lineProbeMap,
                        onSelectLineEpisode = onSelectLineEpisode,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvPlayerLinesGrid(
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeName: String,
    episodeIndex: Int,
    entryFocus: FocusRequester,
    lineProbeMap: Map<String, FfiLineProbeStatus>,
    onSelectLineEpisode: (lineIndex: Int, episodeIndex: Int) -> Unit,
) {
    val focusIndex = if (currentLineIndex in lines.indices) currentLineIndex else 0
    val rows = lines.withIndex().chunked(2)
    rows.forEach { pair ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            pair.forEach { (index, line) ->
                TvPlayerLineRow(
                    label = line.name.ifBlank { "线路${index + 1}" },
                    episodeCount = line.episodes.size,
                    selected = index == currentLineIndex,
                    probe = lineProbeMap[line.key] ?: lineProbeMap[line.name],
                    onClick = {
                        val target = IrisAppViewModel.matchEpisodeIndexForLine(line, currentEpisodeName, episodeIndex)
                        onSelectLineEpisode(index, target.coerceAtLeast(0))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .then(if (index == focusIndex) Modifier.focusRequester(entryFocus) else Modifier),
                )
            }
            if (pair.size == 1) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TvPlayerLineRow(
    label: String,
    episodeCount: Int,
    selected: Boolean,
    probe: FfiLineProbeStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (status, color) = when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> (probe.latencyMs?.let { "$it ms" } ?: "可用") to IrisDarkPalette.ok
        IrisUiState.LINE_PROBE_STATUS_SLOW -> (probe.latencyMs?.let { "慢 · $it ms" } ?: "慢速") to IrisDarkPalette.warn
        IrisUiState.LINE_PROBE_STATUS_FAILED -> "不可用" to IrisDarkPalette.err
        else -> "未测" to IrisDarkPalette.tx3
    }
    IrisHairlineRow(
        title = label,
        subtitle = "$episodeCount 集",
        modifier = modifier,
        cinemaStyle = true,
        tvFocusRing = true,
        enabled = episodeCount > 0,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
        onClick = onClick,
        leading = {
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = "当前线路", tint = IrisDarkPalette.ok, modifier = Modifier.size(18.dp))
            } else {
                Box(Modifier.size(8.dp).background(color, CircleShape))
            }
        },
        trailing = {
            Text(
                text = status,
                color = color,
                style = IrisTypography.label.tabularNums().copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            )
        },
        titleStyle = IrisTypography.label.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        subtitleStyle = IrisTypography.caption.copy(fontSize = 15.sp),
    )
}

@Composable
private fun TvPlayerEpisodeGrid(
    line: FfiPlayLine,
    currentEpisode: Int,
    entryFocus: FocusRequester,
    onSelect: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val focusIndex = if (currentEpisode in line.episodes.indices) currentEpisode else 0
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = focusIndex)

    LazyVerticalGrid(
        columns = GridCells.Fixed(TV_EPISODE_GRID_COLUMNS),
        state = gridState,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 264.dp),
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(
            items = line.episodes,
            key = { index, ep -> "$index:${ep.key}:${ep.name}" },
            contentType = { _, _ -> "tv_player_episode" },
        ) { index, episode ->
            val selected = index == currentEpisode
            IrisCinemaButton(
                onClick = { onSelect(index) },
                variant = if (selected) IrisCinemaButtonVariant.PrimaryWhite else IrisCinemaButtonVariant.CinemaGlass,
                shape = shape,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (index == focusIndex) Modifier.focusRequester(entryFocus) else Modifier),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
            ) {
                Text(
                    text = episode.name.ifBlank { "第 ${index + 1} 集" },
                    style = IrisTypography.label.tabularNums().copy(
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
