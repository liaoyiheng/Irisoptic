package app.irisoptic.uimobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileDetailScreen(
    detail: FfiMediaDetail?,
    isLoading: Boolean,
    error: String?,
    isFavorite: Boolean,
    isResolvingEpisode: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: (FfiMediaDetail) -> Unit,
    onPlayEpisode: (FfiMediaDetail, FfiPlayLine, FfiEpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    isProbingLines: Boolean = false,
    selectedLineIndex: Int = 0,
    onSelectLine: (Int) -> Unit = {},
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    val backdropTint = detail?.let { archivalToneColor(it.title.hashCode()) } ?: palette.accent

    Box(modifier = modifier.fillMaxSize()) {
        IrisOpticBackdrop(
            darkMode = isDark,
            accentTint = backdropTint,
            modifier = Modifier.fillMaxSize(),
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky translucent header
            val backInteraction = remember { MutableInteractionSource() }
            val backPressed by backInteraction.collectIsPressedAsState()
            val backScale by animateFloatAsState(
                targetValue = if (backPressed) 0.92f else 1f,
                animationSpec = tween(IrisMotionTokens.durPressMs),
                label = "detailBackPressScale",
            )
            val favInteraction = remember { MutableInteractionSource() }
            val favPressed by favInteraction.collectIsPressedAsState()
            val favScale by animateFloatAsState(
                targetValue = if (favPressed) 0.92f else 1f,
                animationSpec = tween(IrisMotionTokens.durPressMs),
                label = "detailFavPressScale",
            )
            val favBg by animateColorAsState(
                targetValue = if (isFavorite) palette.accentSoft else palette.bgElev,
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "detailFavBg",
            )
            val favBorder by animateColorAsState(
                targetValue = if (isFavorite) palette.accentLine else palette.line2,
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "detailFavBorder",
            )
            val favTint by animateColorAsState(
                targetValue = if (isFavorite) palette.accent else palette.tx2,
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "detailFavTint",
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bg.copy(alpha = 0.84f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .size(36.dp)
                        .graphicsLayer { scaleX = backScale; scaleY = backScale }
                        .clickable(
                            interactionSource = backInteraction,
                            indication = null,
                            onClick = onBack,
                        ),
                    shape = RoundedCornerShape(8.dp),
                    color = palette.bgElev,
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = palette.tx,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = detail?.title ?: "影片详情",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (detail != null) {
                    Surface(
                        modifier = Modifier
                            .size(36.dp)
                            .graphicsLayer { scaleX = favScale; scaleY = favScale }
                            .clickable(
                                interactionSource = favInteraction,
                                indication = null,
                                onClick = { onToggleFavorite(detail) },
                            ),
                        shape = RoundedCornerShape(8.dp),
                        color = favBg,
                        border = BorderStroke(1.dp, favBorder),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "收藏",
                                tint = favTint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = palette.line)

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingBlock("正在加载详情…")
                    }
                }
                error != null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        EmptyStateCard(title = "加载详情失败", subtitle = error)
                    }
                }
                detail == null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        EmptyStateCard(title = "暂无详情数据", subtitle = "请返回重试或切换其他站点")
                    }
                }
                else -> {
                    var selectedLineIdx by rememberSaveable(detail.mediaKey.itemId) {
                        mutableIntStateOf(selectedLineIndex)
                    }
                    LaunchedEffect(detail.mediaKey.itemId, selectedLineIndex) {
                        selectedLineIdx = selectedLineIndex
                    }
                    var reverseOrder by rememberSaveable(detail.mediaKey.itemId) { mutableStateOf(false) }
                    var expandSynopsis by remember { mutableStateOf(false) }

                    val safeLineIdx = selectedLineIdx.coerceIn(0, (detail.lines.size - 1).coerceAtLeast(0))
                    val activeLine = detail.lines.getOrNull(safeLineIdx)
                    val episodes = remember(activeLine, reverseOrder) {
                        val list = activeLine?.episodes.orEmpty()
                        if (reverseOrder) list.reversed() else list
                    }
                    val firstEp = activeLine?.episodes?.firstOrNull()

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            MobilePosterFrame(
                                posterUrl = detail.posterUrl,
                                title = detail.title,
                                toneIndex = detail.title.hashCode(),
                                badge = detail.remarks,
                                modifier = Modifier
                                    .width(108.dp)
                                    .aspectRatio(2f / 3f),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = detail.title,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.tx,
                                )
                                val meta = listOfNotNull(
                                    detail.year?.takeIf { it.isNotBlank() },
                                    detail.area?.takeIf { it.isNotBlank() },
                                    detail.remarks?.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(text = meta, fontSize = 13.sp, color = palette.accent)
                                }
                                if (!detail.director.isNullOrBlank()) {
                                    Text(
                                        text = "导演：${detail.director}",
                                        fontSize = 12.sp,
                                        color = palette.tx2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!detail.actors.isNullOrBlank()) {
                                    Text(
                                        text = "主演：${detail.actors}",
                                        fontSize = 12.sp,
                                        color = palette.tx2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "来源站点：${detail.mediaKey.siteKey}",
                                    fontSize = 11.sp,
                                    color = palette.tx3,
                                )
                            }
                        }

                        // Synopsis with subtle press feedback
                        if (!detail.description.isNullOrBlank()) {
                            val synopsisInteraction = remember { MutableInteractionSource() }
                            val synopsisPressed by synopsisInteraction.collectIsPressedAsState()
                            val synopsisScale by animateFloatAsState(
                                targetValue = if (synopsisPressed) 0.985f else 1f,
                                animationSpec = tween(IrisMotionTokens.durPressMs),
                                label = "synopsisPressScale",
                            )
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { scaleX = synopsisScale; scaleY = synopsisScale }
                                    .clickable(
                                        interactionSource = synopsisInteraction,
                                        indication = null,
                                        onClick = { expandSynopsis = !expandSynopsis },
                                    ),
                                shape = RoundedCornerShape(12.dp),
                                color = palette.bgElev.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, palette.line),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = detail.description!!,
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = palette.tx2,
                                        maxLines = if (expandSynopsis) 12 else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (expandSynopsis) "收起简介" else "展开简介",
                                        fontSize = 11.sp,
                                        color = palette.tx3,
                                    )
                                }
                            }
                        }

                        // Play lines with live probe status indicators
                        if (detail.lines.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "播放线路 (${detail.lines.size})",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.tx3,
                                    )
                                    if (isProbingLines) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.5.dp,
                                                color = palette.accent,
                                            )
                                            Text(
                                                text = "正在探测可用线路…",
                                                fontSize = 11.sp,
                                                color = palette.tx3,
                                            )
                                        }
                                    } else if (lineProbeMap.isNotEmpty()) {
                                        val okCount = detail.lines.count { line ->
                                            val st = lookupLineProbeStatus(line, lineProbeMap)?.status
                                            st == IrisUiState.LINE_PROBE_STATUS_OK || st == IrisUiState.LINE_PROBE_STATUS_SLOW
                                        }
                                        Text(
                                            text = "已探测 · $okCount 条可用",
                                            fontSize = 11.sp,
                                            color = if (okCount > 0) palette.ok else palette.tx3,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    detail.lines.forEachIndexed { idx, line ->
                                        val probe = lookupLineProbeStatus(line, lineProbeMap)
                                        MobileLineProbeChip(
                                            label = "${line.name} (${line.episodes.size})",
                                            selected = idx == safeLineIdx,
                                            probe = probe,
                                            isProbing = isProbingLines && probe == null,
                                            onClick = {
                                                selectedLineIdx = idx
                                                onSelectLine(idx)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Episodes grid
                        if (activeLine != null && episodes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "选集 (${episodes.size})",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.tx,
                                    )
                                    Surface(
                                        modifier = Modifier.clickable { reverseOrder = !reverseOrder },
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.bgElev,
                                        border = BorderStroke(1.dp, palette.line),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.SwapVert,
                                                contentDescription = "排序",
                                                tint = palette.tx2,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = if (reverseOrder) "倒序" else "正序",
                                                fontSize = 12.sp,
                                                color = palette.tx2,
                                            )
                                        }
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    episodes.forEach { ep ->
                                        MobileChipButton(
                                            label = ep.name,
                                            selected = false,
                                            onClick = { onPlayEpisode(detail, activeLine, ep) },
                                        )
                                    }
                                }
                            }
                        } else {
                            EmptyStateCard(
                                title = "暂无可播放剧集",
                                subtitle = "当前站点未返回该影片的播放线路。",
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Immersive Bottom Action Bar
                    if (activeLine != null && firstEp != null) {
                        val playInteraction = remember { MutableInteractionSource() }
                        val playPressed by playInteraction.collectIsPressedAsState()
                        val playScale by animateFloatAsState(
                            targetValue = if (playPressed) 0.97f else 1f,
                            animationSpec = tween(IrisMotionTokens.durPressMs),
                            label = "detailPlayBarScale",
                        )

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = palette.bgElev.copy(alpha = 0.95f),
                            border = BorderStroke(1.dp, palette.line2),
                            shadowElevation = 12.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = { onPlayEpisode(detail, activeLine, firstEp) },
                                    enabled = !isResolvingEpisode,
                                    interactionSource = playInteraction,
                                    modifier = Modifier
                                        .weight(1f)
                                        .graphicsLayer { scaleX = playScale; scaleY = playScale },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.priBg,
                                        contentColor = palette.priTx,
                                    ),
                                    contentPadding = PaddingValues(vertical = 13.dp),
                                ) {
                                    if (isResolvingEpisode) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = palette.priTx,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("正在解析播放地址…", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "立即播放 · ${firstEp.name}",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Surface(
                                    modifier = Modifier
                                        .height(46.dp)
                                        .graphicsLayer { scaleX = favScale; scaleY = favScale }
                                        .clickable(
                                            interactionSource = favInteraction,
                                            indication = null,
                                            onClick = { onToggleFavorite(detail) },
                                        ),
                                    shape = RoundedCornerShape(12.dp),
                                    color = favBg,
                                    border = BorderStroke(1.dp, favBorder),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = favTint,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = if (isFavorite) "已收藏" else "收藏",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = favTint,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun lookupLineProbeStatus(
    line: FfiPlayLine,
    probeMap: Map<String, FfiLineProbeStatus>,
): FfiLineProbeStatus? = probeMap[line.key] ?: probeMap[line.name]

@Composable
private fun MobileLineProbeChip(
    label: String,
    selected: Boolean,
    probe: FfiLineProbeStatus?,
    isProbing: Boolean,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val dotColor = when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> palette.ok
        IrisUiState.LINE_PROBE_STATUS_SLOW -> palette.warn
        IrisUiState.LINE_PROBE_STATUS_FAILED -> palette.err
        else -> if (isProbing) palette.tx3.copy(alpha = 0.55f) else null
    }
    val statusBadge = when (probe?.status) {
        IrisUiState.LINE_PROBE_STATUS_OK -> probe.latencyMs?.let { "${it}ms" } ?: "可用"
        IrisUiState.LINE_PROBE_STATUS_SLOW -> probe.latencyMs?.let { "慢 ${it}ms" } ?: "慢速"
        IrisUiState.LINE_PROBE_STATUS_FAILED -> "不可用"
        else -> null
    }
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accentSoft else palette.bgElev,
        border = BorderStroke(1.dp, if (selected) palette.accentLine else palette.line),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) palette.accent else palette.tx2,
                maxLines = 1,
            )
            if (statusBadge != null) {
                Text(
                    text = statusBadge,
                    fontSize = 10.sp,
                    color = dotColor ?: palette.tx3,
                    maxLines = 1,
                )
            }
        }
    }
}
