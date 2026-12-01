package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvDetailScreen(
    detail: FfiMediaDetail?,
    isLoading: Boolean,
    error: String?,
    isFavorite: Boolean,
    isResolvingEpisode: Boolean,
    onToggleFavorite: (FfiMediaDetail) -> Unit,
    onPlayEpisode: (FfiMediaDetail, FfiPlayLine, FfiEpisodeItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    isProbingLines: Boolean = false,
    selectedLineIndex: Int = 0,
    onSelectLine: (Int) -> Unit = {},
) {
    val palette = IrisTheme.palette

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvFocusButton(
                text = "返回",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                onClick = onBack,
            )
            if (detail != null) {
                TvFocusButton(
                    text = if (isFavorite) "已收藏" else "加入收藏",
                    icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    primary = isFavorite,
                    onClick = { onToggleFavorite(detail) },
                )
            }
        }

        when {
            isLoading -> TvNoticeBox("正在加载影片详情…")
            error != null -> TvNoticeBox("详情加载失败：$error")
            detail == null -> TvNoticeBox("暂无详情数据，请返回重试。")
            else -> {
                var selectedLineIdx by rememberSaveable(detail.mediaKey.itemId) {
                    mutableIntStateOf(selectedLineIndex)
                }
                LaunchedEffect(detail.mediaKey.itemId, selectedLineIndex) {
                    selectedLineIdx = selectedLineIndex
                }
                var reverseEpisodes by rememberSaveable(detail.mediaKey.itemId) { mutableStateOf(false) }

                val safeLineIdx = selectedLineIdx.coerceIn(0, (detail.lines.size - 1).coerceAtLeast(0))
                val activeLine = detail.lines.getOrNull(safeLineIdx)
                val episodes = remember(activeLine, reverseEpisodes) {
                    val base = activeLine?.episodes.orEmpty()
                    if (reverseEpisodes) base.reversed() else base
                }
                val seed = detail.title.hashCode()

                // Top header: Left poster + Right metadata & play action
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.bgElev,
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Surface(
                            modifier = Modifier
                                .width(196.dp)
                                .aspectRatio(2f / 3f),
                            shape = RoundedCornerShape(14.dp),
                            color = tvArchivalToneColor(seed),
                            border = BorderStroke(1.dp, palette.line2),
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                IrisPosterImage(
                                    url = detail.posterUrl,
                                    contentDescription = detail.title,
                                    fallbackTone = tvArchivalToneColor(seed),
                                    fallbackTitle = detail.title,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (!detail.remarks.isNullOrBlank()) {
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(10.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.bgSunk.copy(alpha = 0.88f),
                                        border = BorderStroke(1.dp, palette.accentLine),
                                    ) {
                                        Text(
                                            text = detail.remarks!!,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = detail.title,
                                fontSize = 32.sp,
                                lineHeight = 38.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.tx,
                            )
                            val meta = listOfNotNull(
                                detail.year?.takeIf { it.isNotBlank() },
                                detail.area?.takeIf { it.isNotBlank() },
                                detail.remarks?.takeIf { it.isNotBlank() },
                                "来源：${detail.mediaKey.siteKey}",
                            ).joinToString(" · ")
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.accent,
                            )
                            if (!detail.director.isNullOrBlank()) {
                                Text(
                                    text = "导演：${detail.director}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.tx2,
                                )
                            }
                            if (!detail.actors.isNullOrBlank()) {
                                Text(
                                    text = "主演：${detail.actors}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.tx2,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!detail.description.isNullOrBlank()) {
                                Text(
                                    text = detail.description!!,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.tx2,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val firstEp = activeLine?.episodes?.firstOrNull()
                            if (activeLine != null && firstEp != null) {
                                Row(
                                    modifier = Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    TvFocusButton(
                                        text = if (isResolvingEpisode) "解析中…" else "立即播放 · ${firstEp.name}",
                                        icon = Icons.Rounded.PlayArrow,
                                        primary = true,
                                        enabled = !isResolvingEpisode,
                                        onClick = { onPlayEpisode(detail, activeLine, firstEp) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Play lines with live probe status indicators
                if (detail.lines.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val lineHint = when {
                            isProbingLines -> "正在探测可用线路…"
                            lineProbeMap.isNotEmpty() -> {
                                val okCount = detail.lines.count { line ->
                                    val st = (lineProbeMap[line.key] ?: lineProbeMap[line.name])?.status
                                    st == IrisUiState.LINE_PROBE_STATUS_OK || st == IrisUiState.LINE_PROBE_STATUS_SLOW
                                }
                                "已探测 · $okCount 条可用 · 方向键选择线路"
                            }
                            else -> "方向键选择线路"
                        }
                        TvSectionTitleRow(
                            title = "播放线路 (${detail.lines.size})",
                            trailingHint = lineHint,
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                        ) {
                            itemsIndexed(detail.lines, key = { idx, line -> "tv-line-$idx-${line.key}" }) { idx, line ->
                                val probe = lineProbeMap[line.key] ?: lineProbeMap[line.name]
                                val dotColor = when (probe?.status) {
                                    IrisUiState.LINE_PROBE_STATUS_OK -> palette.ok
                                    IrisUiState.LINE_PROBE_STATUS_SLOW -> palette.warn
                                    IrisUiState.LINE_PROBE_STATUS_FAILED -> palette.err
                                    else -> if (isProbingLines) palette.tx3.copy(alpha = 0.55f) else null
                                }
                                val probeSuffix = when (probe?.status) {
                                    IrisUiState.LINE_PROBE_STATUS_OK -> probe.latencyMs?.let { " · ${it}ms" } ?: " · 可用"
                                    IrisUiState.LINE_PROBE_STATUS_SLOW -> probe.latencyMs?.let { " · 慢 ${it}ms" } ?: " · 慢速"
                                    IrisUiState.LINE_PROBE_STATUS_FAILED -> " · 不可用"
                                    else -> ""
                                }
                                TvFocusChip(
                                    text = line.name,
                                    leadingDotColor = dotColor,
                                    trailingText = "${line.episodes.size} 集$probeSuffix",
                                    selected = idx == safeLineIdx,
                                    onClick = {
                                        selectedLineIdx = idx
                                        onSelectLine(idx)
                                    },
                                )
                            }
                        }
                    }
                }

                // Episodes
                if (activeLine != null && episodes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvSectionTitleRow(
                                title = "选集 (${episodes.size})",
                                trailingHint = "按确认键解析并播放",
                            )
                            TvFocusButton(
                                text = if (reverseEpisodes) "倒序" else "正序",
                                icon = Icons.Rounded.SwapVert,
                                onClick = { reverseEpisodes = !reverseEpisodes },
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            episodes.forEach { ep ->
                                TvFocusChip(
                                    text = ep.name,
                                    selected = false,
                                    onClick = { onPlayEpisode(detail, activeLine, ep) },
                                )
                            }
                        }
                    }
                } else {
                    TvNoticeBox("当前站点未返回该影片的可播放剧集。")
                }
            }
        }
    }
}
