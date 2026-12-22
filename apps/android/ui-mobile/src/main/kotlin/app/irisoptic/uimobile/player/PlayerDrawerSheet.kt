package app.irisoptic.uimobile.player


import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.components.controls.LiquidSwitch
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject

internal enum class PlayerDrawerTab { EPISODES, SETTINGS }

private const val EpisodeSegmentSize = 24

@Composable
internal fun PlayerDrawerSheet(
    initialTab: PlayerDrawerTab,
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    sourceDetail: JsonObject?,
    sessionRate: Float,
    isProtectedSurface: Boolean,
    onSelectSessionRate: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val drawer = cinemaDrawer()
    var dragOffsetPx by remember(drawer.docked) { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 80.dp.toPx() }
    val title = if (initialTab == PlayerDrawerTab.EPISODES) "选集与换线" else "播放设置"

    CinemaDarkTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.48f))
                .clickable(onClick = onDismiss),
            contentAlignment = drawer.alignment,
        ) {
            PlayerAdaptiveHudSurface(
                isHardwareProtectedSurface = isProtectedSurface,
                isSheet = true,
                shape = drawer.shape,
                modifier = drawer.frame
                    .offset { IntOffset(0, dragOffsetPx.roundToInt().coerceAtLeast(0)) }
                    .clickable(enabled = false) {},
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinemaTopInset().navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DrawerHeader(
                        title = title,
                        docked = drawer.docked,
                        onDragDelta = { dy -> dragOffsetPx = (dragOffsetPx + dy).coerceAtLeast(0f) },
                        onDragEnd = {
                            if (dragOffsetPx > dismissThresholdPx) onDismiss() else dragOffsetPx = 0f
                        },
                        onClose = onDismiss,
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (initialTab == PlayerDrawerTab.EPISODES) {
                            EpisodesAndLinesTab(model, playbackState, sourceDetail, onDismiss)
                        } else {
                            PlaybackSettingsTab(
                                model = model,
                                playbackState = playbackState,
                                sessionRate = sessionRate,
                                onSelectSessionRate = onSelectSessionRate,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerHeader(
    title: String,
    docked: Boolean,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(docked) {
                if (docked) return@pointerInput
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount -> onDragDelta(dragAmount) },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                )
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!docked) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.34f)),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "点播播放",
                    color = DarkLiquidColors.muted,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .tactilePress(TactilePressScale.Icon, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LiquidIcons.Close, contentDescription = "关闭面板", modifier = Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodesAndLinesTab(
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    sourceDetail: JsonObject?,
    onDismiss: () -> Unit,
) {
    val targetMediaKey = playbackState.target.child("mediaKey")
    val lines = remember(sourceDetail, targetMediaKey) {
        sourceDetail?.takeIf { it.child("mediaKey") == targetMediaKey }?.items("lines").orEmpty()
    }
    val currentLineKey = playbackState.target.text("lineKey")
    val currentEpisodeKey = playbackState.target.text("episodeKey")
    val historyScope = playbackState.target.text("historyScope", "drama")

    if (playbackState.ambiguousEpisodes.isNotEmpty()) {
        DrawerSectionTitle("确认对应剧集")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            playbackState.ambiguousEpisodes.forEach { candidate ->
                val label = candidate.text("episodeName", candidate.text("name", "候选剧集"))
                DrawerChoiceChip(label = label, selected = false) {
                    model.playback.chooseAmbiguousEpisode(candidate)
                    onDismiss()
                }
            }
        }
    }

    if (lines.isEmpty()) {
        Text(
            text = "当前播放项暂无可切换线路或选集。",
            color = DarkLiquidColors.muted,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        DrawerLinesSelector(
            lines = lines,
            currentLineKey = currentLineKey,
            onSelectLine = { line ->
                model.sourceSearch.switchLine(line)
                onDismiss()
            },
        )

        val activeLine = lines.firstOrNull { it.text("lineKey") == currentLineKey } ?: lines.first()
        val episodes = activeLine.items("episodes")
        if (episodes.isNotEmpty()) {
            EpisodeSegmentedGrid(
                episodes = episodes,
                currentEpisodeKey = currentEpisodeKey,
                onSelectEpisode = { episode ->
                    model.sourceSearch.selectEpisode(activeLine, episode, historyScope)
                    onDismiss()
                },
            )
        }
    }

    DrawerToggleRow(
        title = "自动连播下一集",
        subtitle = "当前集播放完毕后自动衔接下一集",
        checked = playbackState.autoNext,
        onCheckedChange = model.playback::setAutoNext,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeSegmentedGrid(
    episodes: List<JsonObject>,
    currentEpisodeKey: String,
    onSelectEpisode: (JsonObject) -> Unit,
) {
    val totalPages = (episodes.size + EpisodeSegmentSize - 1) / EpisodeSegmentSize
    val currentIndex = episodes.indexOfFirst { it.text("episodeKey") == currentEpisodeKey }.coerceAtLeast(0)
    var selectedPage by remember(episodes.size, currentIndex) {
        mutableIntStateOf((currentIndex / EpisodeSegmentSize).coerceIn(0, (totalPages - 1).coerceAtLeast(0)))
    }

    DrawerSectionTitle("分集列表（共 ${episodes.size} 集）")
    if (totalPages > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (page in 0 until totalPages) {
                val start = page * EpisodeSegmentSize + 1
                val end = minOf((page + 1) * EpisodeSegmentSize, episodes.size)
                DrawerChoiceChip(label = "$start–$end", selected = page == selectedPage) {
                    selectedPage = page
                }
            }
        }
    }

    val startIdx = selectedPage * EpisodeSegmentSize
    val slice = episodes.subList(startIdx, minOf(startIdx + EpisodeSegmentSize, episodes.size))
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cols = ((maxWidth.value + 7f) / (120f + 7f)).toInt().coerceAtLeast(2)
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            slice.chunked(cols).forEachIndexed { row, entries ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    entries.forEachIndexed { index, episode ->
                        val fallback = "第 " + (startIdx + row * cols + index + 1) + " 集"
                        DrawerChoiceChip(
                            label = episode.text("episodeName", episode.text("name", fallback)),
                            selected = episode.text("episodeKey") == currentEpisodeKey,
                            modifier = Modifier.weight(1f),
                        ) { onSelectEpisode(episode) }
                    }
                    repeat(cols - entries.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DrawerLinesSelector(
    lines: List<JsonObject>,
    currentLineKey: String,
    onSelectLine: (JsonObject) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val activeIdx = lines.indexOfFirst { it.text("lineKey") == currentLineKey }.coerceAtLeast(0)
    val activeLine = lines[activeIdx]
    val activeName = activeLine.text("lineName", activeLine.text("name", "线路 ${activeIdx + 1}"))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        DrawerSectionTitle("播放线路（${lines.size} 条）")
        if (lines.size > 6) {
            Box {
                DrawerChoiceChip(label = "$activeName ▾", selected = true) {
                    menuExpanded = true
                }
                val items = lines.mapIndexed { idx, line ->
                    LiquidDropdownItem(
                        id = line.text("lineKey").ifBlank { "line_$idx" },
                        label = line.text("lineName", line.text("name", "线路 ${idx + 1}")),
                    )
                }
                LiquidDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    items = items,
                    selectedId = currentLineKey,
                    onSelect = { item ->
                        menuExpanded = false
                        lines.firstOrNull {
                            it.text("lineKey") == item.id ||
                                it.text("lineName", it.text("name")) == item.label
                        }?.let(onSelectLine)
                    },
                )
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        lines.forEachIndexed { idx, line ->
            val lineKey = line.text("lineKey")
            val lineName = line.text("lineName", line.text("name", "线路 ${idx + 1}"))
            DrawerChoiceChip(
                label = lineName,
                selected = lineKey == currentLineKey,
            ) { onSelectLine(line) }
        }
    }
}

@Composable
internal fun DrawerSectionTitle(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.84f),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun DrawerChoiceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) Color(0xE6132031) else Color.White.copy(alpha = 0.10f)
    val border = if (selected) Color(0x990A84FF) else Color.White.copy(alpha = 0.14f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .tactilePress(TactilePressScale.Pill, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DrawerToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, color = DarkLiquidColors.muted, style = MaterialTheme.typography.labelSmall)
        }
        LiquidSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
