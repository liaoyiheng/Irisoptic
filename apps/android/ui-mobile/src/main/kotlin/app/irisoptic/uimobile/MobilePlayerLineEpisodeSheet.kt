package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private val SheetBg = Color(0xEB121216)
private val SheetHairline = Color(0x26FFFFFF)
private val SheetAccent = Color(0xFF0A84FF)
private val SheetStatusOk = Color(0xFF30D158)
private val SheetStatusSlow = Color(0xFFFFD60A)
private val SheetStatusFailed = Color(0xFFFF453A)
private val SheetTextPrimary = Color(0xFFF5F5F7)
private val SheetTextSecondary = Color(0xFFA1A1AA)
private val SheetTextMuted = Color(0xFF71717A)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobilePlayerLineEpisodeSheet(
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeName: String,
    onSelectLineEpisode: (lineIndex: Int, episodeIndex: Int) -> Unit,
    onClose: () -> Unit,
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
) {
    val safeLineIndex = currentLineIndex.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
    val activeLine = lines.getOrNull(safeLineIndex)
    val activeEpisodeIndex = activeLine?.let { line ->
        IrisAppViewModel.matchEpisodeIndexForLine(line, currentEpisodeName, 0).coerceAtLeast(0)
    } ?: 0

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .fillMaxHeight(0.68f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = SheetBg,
        border = BorderStroke(1.dp, SheetHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "线路与选集",
                        color = SheetTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (activeLine != null) {
                        val epSuffix = currentEpisodeName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Text(
                            text = "当前：${activeLine.name.ifBlank { "线路${safeLineIndex + 1}" }}$epSuffix",
                            color = SheetTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭线路与选集面板",
                            tint = SheetTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "切换线路（${lines.size}）",
                    color = SheetTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    lines.forEachIndexed { idx, line ->
                        val selected = idx == safeLineIndex
                        val label = line.name.ifBlank { "线路${idx + 1}" }
                        val countLabel = if (line.episodes.isNotEmpty()) " (${line.episodes.size})" else ""
                        val probe = lineProbeMap[line.key] ?: lineProbeMap[line.name]
                        val dotColor = when (probe?.status) {
                            IrisUiState.LINE_PROBE_STATUS_OK -> SheetStatusOk
                            IrisUiState.LINE_PROBE_STATUS_SLOW -> SheetStatusSlow
                            IrisUiState.LINE_PROBE_STATUS_FAILED -> SheetStatusFailed
                            else -> null
                        }
                        val statusBadge = when (probe?.status) {
                            IrisUiState.LINE_PROBE_STATUS_OK -> probe.latencyMs?.let { "${it}ms" } ?: "可用"
                            IrisUiState.LINE_PROBE_STATUS_SLOW -> probe.latencyMs?.let { "慢 ${it}ms" } ?: "慢速"
                            IrisUiState.LINE_PROBE_STATUS_FAILED -> "不可用"
                            else -> null
                        }
                        LineSheetChip(
                            label = "$label$countLabel",
                            selected = selected,
                            statusDotColor = dotColor,
                            statusBadge = statusBadge,
                            onClick = {
                                if (line.episodes.isNotEmpty()) {
                                    val targetEpIdx = IrisAppViewModel.matchEpisodeIndexForLine(
                                        line = line,
                                        targetEpisodeName = currentEpisodeName,
                                        fallbackIndex = activeEpisodeIndex,
                                    ).coerceAtLeast(0)
                                    onSelectLineEpisode(idx, targetEpIdx)
                                }
                            },
                        )
                    }
                }

                if (activeLine != null) {
                    Text(
                        text = "选集 · ${activeLine.name.ifBlank { "线路${safeLineIndex + 1}" }}（${activeLine.episodes.size}）",
                        color = SheetTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (activeLine.episodes.isEmpty()) {
                        Text(
                            text = "该线路暂无可选剧集",
                            color = SheetTextMuted,
                            fontSize = 12.sp,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            activeLine.episodes.forEachIndexed { epIdx, episode ->
                                val isCurrentEp = if (currentEpisodeName.isNotBlank()) {
                                    episode.name == currentEpisodeName || epIdx == activeEpisodeIndex
                                } else {
                                    epIdx == activeEpisodeIndex
                                }
                                LineSheetChip(
                                    label = episode.name.ifBlank { "第${epIdx + 1}集" },
                                    selected = isCurrentEp,
                                    onClick = { onSelectLineEpisode(safeLineIndex, epIdx) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LineSheetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    statusDotColor: Color? = null,
    statusBadge: String? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) SheetAccent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, if (selected) SheetAccent else SheetHairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (statusDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
            }
            Text(
                text = label,
                color = if (selected) SheetTextPrimary else SheetTextSecondary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (statusBadge != null) {
                Text(
                    text = statusBadge,
                    color = statusDotColor ?: SheetTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
