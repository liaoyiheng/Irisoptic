package app.irisoptic.uitv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private val TvLinePanelBg = Color(0xEB111115)
private val TvLineHairline = Color(0x28FFFFFF)
private val TvLineAccent = Color(0xFF0A84FF)
private val TvLineStatusOk = Color(0xFF30D158)
private val TvLineStatusSlow = Color(0xFFFFD60A)
private val TvLineStatusFailed = Color(0xFFFF453A)
private val TvLineFocusRing = Color(0xFFFFFFFF)
private val TvLineTextPrimary = Color(0xFFF5F5F7)
private val TvLineTextSecondary = Color(0xFFA1A1AA)
private val TvLineTextMuted = Color(0xFF71717A)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvPlayerLineEpisodeDrawer(
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeName: String,
    initialFocus: FocusRequester,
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
            .width(400.dp)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
        color = TvLinePanelBg,
        border = BorderStroke(1.dp, TvLineHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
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
                        color = TvLineTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (activeLine != null) {
                        val epSuffix = currentEpisodeName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Text(
                            text = "当前：${activeLine.name.ifBlank { "线路${safeLineIndex + 1}" }}$epSuffix",
                            color = TvLineTextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TvDrawerCloseButton(
                    onClick = onClose,
                    modifier = Modifier.focusRequester(initialFocus),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "切换线路（${lines.size}）",
                    color = TvLineTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    lines.forEachIndexed { idx, line ->
                        val selected = idx == safeLineIndex
                        val label = line.name.ifBlank { "线路${idx + 1}" }
                        val countLabel = if (line.episodes.isNotEmpty()) " (${line.episodes.size})" else ""
                        val probe = lineProbeMap[line.key] ?: lineProbeMap[line.name]
                        val dotColor = when (probe?.status) {
                            IrisUiState.LINE_PROBE_STATUS_OK -> TvLineStatusOk
                            IrisUiState.LINE_PROBE_STATUS_SLOW -> TvLineStatusSlow
                            IrisUiState.LINE_PROBE_STATUS_FAILED -> TvLineStatusFailed
                            else -> null
                        }
                        val statusBadge = when (probe?.status) {
                            IrisUiState.LINE_PROBE_STATUS_OK -> probe.latencyMs?.let { "${it}ms" } ?: "可用"
                            IrisUiState.LINE_PROBE_STATUS_SLOW -> probe.latencyMs?.let { "慢 ${it}ms" } ?: "慢速"
                            IrisUiState.LINE_PROBE_STATUS_FAILED -> "不可用"
                            else -> null
                        }
                        TvLineOptionPill(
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
                        color = TvLineTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (activeLine.episodes.isEmpty()) {
                        Text(
                            text = "该线路暂无可选剧集",
                            color = TvLineTextMuted,
                            fontSize = 12.sp,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            activeLine.episodes.forEachIndexed { epIdx, episode ->
                                val isCurrentEp = if (currentEpisodeName.isNotBlank()) {
                                    episode.name == currentEpisodeName || epIdx == activeEpisodeIndex
                                } else {
                                    epIdx == activeEpisodeIndex
                                }
                                TvLineOptionPill(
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
private fun TvDrawerCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "tvLineCloseScale",
    )
    Surface(
        modifier = modifier
            .size(40.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = Color(0xD91A1A20),
        border = BorderStroke(
            width = if (focused) 3.dp else 1.dp,
            color = if (focused) TvLineFocusRing else TvLineHairline,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭线路与选集面板",
                tint = TvLineTextPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun TvLineOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    statusDotColor: Color? = null,
    statusBadge: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "tvLinePillScale",
    )
    Surface(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TvLineAccent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(
            width = if (focused) 3.dp else 1.dp,
            color = when {
                focused -> TvLineFocusRing
                selected -> TvLineAccent
                else -> TvLineHairline
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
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
                color = if (selected || focused) TvLineTextPrimary else TvLineTextSecondary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (statusBadge != null) {
                Text(
                    text = statusBadge,
                    color = statusDotColor ?: TvLineTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
