package app.irisoptic.uitv

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.LocalIrisPalette
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisAppViewModel
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiWatchHistoryRecord

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvTitleDetailPage(
    detail: FfiMediaDetail?,
    isLoading: Boolean,
    error: String?,
    isFavorite: Boolean,
    isResolvingEpisode: Boolean,
    onToggleFavorite: (FfiMediaDetail) -> Unit,
    onPlayEpisode: (FfiMediaDetail, FfiPlayLine, FfiEpisodeItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    fromSearch: Boolean = false,
    siteMatches: List<TvDetailSiteMatch> = emptyList(),
    activeSiteKey: String? = null,
    onSelectSiteMatch: ((siteKey: String, itemId: String) -> Unit)? = null,
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    isProbingLines: Boolean = false,
    selectedLineIndex: Int = 0,
    onSelectLine: (Int) -> Unit = {},
    siteName: String? = null,
    watchHistory: List<FfiWatchHistoryRecord> = emptyList(),
    onReprobeLines: (() -> Unit)? = null,
    onRetryLoad: (() -> Unit)? = null,
    castDevices: List<FfiDlnaDevice> = emptyList(),
    isDiscoveringCast: Boolean = false,
    onDiscoverCastDevices: (() -> Unit)? = null,
    onCastEpisode: ((FfiDlnaDevice, FfiPlayLine, FfiEpisodeItem) -> Unit)? = null,
    panNotice: FfiPanNotice? = null,
    isPlayPanNotice: Boolean = false,
    panBusyIds: Set<String> = emptySet(),
    onOpenPanSettings: () -> Unit = {},
    onCleanupPanTemp: (String) -> Unit = {},
    onDismissPanNotice: () -> Unit = {},
    siteUnplayable: Boolean = false,
) {
    val ready = detail?.takeUnless { isLoading || error != null }
    var castOpen by remember { mutableStateOf(false) }
    val backFocus = remember { FocusRequester() }
    val castFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(ready?.mediaKey, isLoading, error, onRetryLoad != null) {
        withFrameNanos { }
        when {
            ready != null -> runCatching { primaryFocus.requestFocus() }
            error != null && onRetryLoad != null -> runCatching { retryFocus.requestFocus() }
            else -> runCatching { backFocus.requestFocus() }
        }
    }
    BackHandler(enabled = !castOpen, onBack = onBack)

    var activePlayLine by remember(ready?.mediaKey) { mutableStateOf<FfiPlayLine?>(null) }
    var activePlayEpisode by remember(ready?.mediaKey) { mutableStateOf<FfiEpisodeItem?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvCinemaDeepBg)
            .semantics { paneTitle = ready?.title?.let { "$it · 详情与选集" } ?: "影片详情" }
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        TvDetailBackdropLayer(ready?.title ?: siteName.orEmpty(), ready?.backdropUrl, ready?.posterUrl, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            TvDetailTopBar(
                title = ready?.title,
                siteName = siteName,
                lineCount = ready?.lines?.size,
                fromSearch = fromSearch,
                onBack = onBack,
                onToggleCast = {
                    val next = !castOpen
                    castOpen = next
                    if (next && castDevices.isEmpty() && !isDiscoveringCast) onDiscoverCastDevices?.invoke()
                },
                backFocus = backFocus,
                castFocus = castFocus,
            )
            if (ready != null) {
                key(ready.mediaKey) {
                    TvTitleDetailBody(
                        detail = ready, siteName = siteName, watchHistory = watchHistory, isFavorite = isFavorite,
                        isResolving = isResolvingEpisode, probes = lineProbeMap, isProbing = isProbingLines,
                        preferredLineIndex = selectedLineIndex, siteMatches = siteMatches,
                        activeSiteKey = activeSiteKey ?: ready.mediaKey.siteKey, primaryFocus = primaryFocus,
                        panNotice = panNotice, isPlayPanNotice = isPlayPanNotice, panBusyIds = panBusyIds,
                        onSelectSiteMatch = onSelectSiteMatch, onSelectLine = onSelectLine, onReprobeLines = onReprobeLines,
                        onToggleFavorite = onToggleFavorite, onPlayEpisode = onPlayEpisode,
                        onOpenPanSettings = onOpenPanSettings, onCleanupPanTemp = onCleanupPanTemp,
                        onRetryLoad = onRetryLoad, onDismissPanNotice = onDismissPanNotice,
                        onActiveSelectionChange = { line, ep -> activePlayLine = line; activePlayEpisode = ep },
                        siteUnplayable = siteUnplayable,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                TvDetailStatusPanel(
                    isLoading = isLoading, error = error, retryFocus = retryFocus, panNotice = panNotice,
                    panBusyIds = panBusyIds, siteMatches = siteMatches, activeSiteKey = activeSiteKey,
                    onSelectSiteMatch = onSelectSiteMatch, onRetryLoad = onRetryLoad,
                    onOpenPanSettings = onOpenPanSettings, onCleanupPanTemp = onCleanupPanTemp,
                    onDismissPanNotice = onDismissPanNotice, modifier = Modifier.weight(1f),
                )
            }
        }
        if (castOpen) {
            TvDetailCastPopover(
                devices = castDevices, isDiscovering = isDiscoveringCast,
                canCast = activePlayLine != null && activePlayEpisode != null && onCastEpisode != null && !isResolvingEpisode,
                onDiscover = onDiscoverCastDevices,
                onCast = { dev ->
                    val line = activePlayLine
                    val ep = activePlayEpisode
                    if (line != null && ep != null) onCastEpisode?.invoke(dev, line, ep)
                    castOpen = false
                    runCatching { castFocus.requestFocus() }
                },
                onDismiss = { castOpen = false; runCatching { castFocus.requestFocus() } },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 74.dp, end = 56.dp),
            )
        }
    }
}

@Composable
private fun TvTitleDetailBody(
    detail: FfiMediaDetail, siteName: String?, watchHistory: List<FfiWatchHistoryRecord>,
    isFavorite: Boolean, isResolving: Boolean, probes: Map<String, FfiLineProbeStatus>,
    isProbing: Boolean, preferredLineIndex: Int, siteMatches: List<TvDetailSiteMatch>,
    activeSiteKey: String?, primaryFocus: FocusRequester, panNotice: FfiPanNotice?,
    isPlayPanNotice: Boolean, panBusyIds: Set<String>,
    onSelectSiteMatch: ((String, String) -> Unit)?, onSelectLine: (Int) -> Unit,
    onReprobeLines: (() -> Unit)?, onToggleFavorite: (FfiMediaDetail) -> Unit,
    onPlayEpisode: (FfiMediaDetail, FfiPlayLine, FfiEpisodeItem) -> Unit,
    onOpenPanSettings: () -> Unit, onCleanupPanTemp: (String) -> Unit,
    onRetryLoad: (() -> Unit)?, onDismissPanNotice: () -> Unit,
    onActiveSelectionChange: (FfiPlayLine?, FfiEpisodeItem?) -> Unit,
    siteUnplayable: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val matchedHistory = remember(detail.mediaKey, watchHistory) {
        watchHistory.firstOrNull { it.mediaKey == detail.mediaKey || (it.mediaKey.siteKey == detail.mediaKey.siteKey && it.mediaKey.itemId == detail.mediaKey.itemId) }
    }
    val historyLineIndex = remember(detail.lines, matchedHistory) {
        matchedHistory?.let { h -> detail.lines.indexOfFirst { it.key == h.lineKey || it.name == h.lineKey }.takeIf { it >= 0 } }
    }
    var pickedLineIndex by rememberSaveable { mutableIntStateOf(-1) }
    var pickedEpisodeIndex by rememberSaveable { mutableIntStateOf(-1) }
    var pickedEpisodeName by rememberSaveable { mutableStateOf("") }
    var reversed by rememberSaveable { mutableStateOf(false) }

    val activeIndex = (pickedLineIndex.takeIf { it in detail.lines.indices } ?: historyLineIndex ?: preferredLineIndex)
        .coerceIn(0, detail.lines.lastIndex.coerceAtLeast(0))
    val activeLine = if (siteUnplayable) null else detail.lines.getOrNull(activeIndex)
    val historyEpisodeIndex = remember(activeLine, matchedHistory) {
        if (activeLine == null || matchedHistory == null) return@remember -1
        activeLine.episodes.indexOfFirst { it.key == matchedHistory.episodeKey }.takeIf { it >= 0 }
            ?: activeLine.episodes.indexOfFirst { it.name == matchedHistory.episodeName }.takeIf { it >= 0 } ?: -1
    }
    val currentEpisodeIndex = activeLine?.let { line ->
        when {
            pickedEpisodeIndex in line.episodes.indices && pickedEpisodeName.isNotEmpty() ->
                IrisAppViewModel.matchEpisodeIndexForLine(line, pickedEpisodeName, pickedEpisodeIndex)
            historyEpisodeIndex in line.episodes.indices -> historyEpisodeIndex
            else -> IrisAppViewModel.matchEpisodeIndexForLine(line, matchedHistory?.episodeName.orEmpty(), pickedEpisodeIndex.coerceAtLeast(0))
        }
    } ?: -1
    val currentEpisode = if (siteUnplayable) null else activeLine?.episodes?.getOrNull(currentEpisodeIndex)
    LaunchedEffect(activeLine, currentEpisode) { onActiveSelectionChange(activeLine, currentEpisode) }

    fun play(line: FfiPlayLine, index: Int) {
        if (siteUnplayable || isResolving) return
        val ep = line.episodes.getOrNull(index) ?: return
        pickedEpisodeIndex = index
        pickedEpisodeName = ep.name
        onPlayEpisode(detail, line, ep)
    }

    val activeProbe = activeLine?.let { probes[it.key] ?: probes[it.name] }
    val historyProgress = remember(matchedHistory) { matchedHistory?.let(::tvWatchProgress) }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 56.dp, end = 56.dp, top = 12.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        TvDetailHeroLockup(detail, siteName, matchedHistory, activeLine, activeProbe, currentEpisode, activeLine?.episodes.orEmpty().size > 1, isFavorite, isResolving, primaryFocus, { activeLine?.let { play(it, currentEpisodeIndex) } }, { onToggleFavorite(detail) })
        if (panNotice != null) {
            TvPanNoticeBanner(panNotice, panNotice.pan?.let { it in panBusyIds } ?: panBusyIds.isNotEmpty(), onOpenPanSettings, onCleanupPanTemp, {
                if (isPlayPanNotice && activeLine != null && currentEpisode != null) play(activeLine, currentEpisodeIndex) else onRetryLoad?.invoke()
            }, onDismissPanNotice, cinema = true)
        }
        if (siteUnplayable) {
            TvNoticeBox("该站暂不可用，请切换其他片源站。")
            if (siteMatches.isNotEmpty()) {
                TvDetailSiteAndLineBand(emptyList(), 0, null, emptyMap(), false, siteMatches, activeSiteKey, onSelectSiteMatch, null) {}
            }
        } else {
            if (detail.lines.isNotEmpty() || siteMatches.isNotEmpty()) {
                TvDetailSiteAndLineBand(detail.lines, activeIndex, historyLineIndex, probes, isProbing, siteMatches, activeSiteKey, onSelectSiteMatch, onReprobeLines) { idx ->
                    pickedLineIndex = idx
                    onSelectLine(idx)
                }
            }
            if (activeLine != null && currentEpisode != null) {
                TvDetailEpisodeBand("${detail.mediaKey.siteKey}:${detail.mediaKey.itemId}:$activeIndex", activeLine.episodes, currentEpisodeIndex, historyEpisodeIndex.takeIf { it >= 0 }, historyProgress, reversed, { reversed = !reversed }) { play(activeLine, it) }
            } else {
                TvNoticeBox("当前站点未返回该影片的可播放剧集。")
            }
        }
    }
}

@Composable
private fun TvDetailBackdropLayer(titleSeed: String, backdropUrl: String?, posterUrl: String?, modifier: Modifier = Modifier) {
    val landscape = backdropUrl?.takeIf(String::isNotBlank)
    val portrait = posterUrl?.takeIf(String::isNotBlank)
    val portraitOnly = landscape == null && portrait != null
    val canHardwareBlur = portraitOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val palette = IrisTheme.palette

    Box(modifier.background(TvCinemaDeepBg)) {
        if (landscape != null || portrait != null) {
            IrisPosterImage(
                url = landscape ?: portrait,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().then(if (canHardwareBlur) Modifier.blur(22.dp) else Modifier),
                fallbackTone = tvArchivalToneColor(titleSeed.hashCode()),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color(if (portraitOnly && !canHardwareBlur) 0xD408090EL else 0xB808090EL),
                    0.28f to Color(if (portraitOnly && !canHardwareBlur) 0x9E08090EL else 0x7508090EL),
                    0.64f to Color(0xE008090EL),
                    1.0f to TvCinemaDeepBg,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (size.width <= 0f || size.height <= 0f) return@drawWithContent
                val paint = Paint().apply { blendMode = BlendMode.Screen }
                drawIntoCanvas { canvas -> canvas.saveLayer(Rect(Offset.Zero, size), paint); drawContent(); canvas.restore() }
            },
        ) {
            CompositionLocalProvider(LocalIrisPalette provides palette.copy(bg = Color.Black)) {
                IrisOpticBackdrop(darkMode = true, accentTint = tvArchivalAccentColor(titleSeed.hashCode()), isHero = true, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun TvDetailTopBar(
    title: String?, siteName: String?, lineCount: Int?, fromSearch: Boolean,
    onBack: () -> Unit, onToggleCast: () -> Unit, backFocus: FocusRequester, castFocus: FocusRequester,
) {
    Row(Modifier.fillMaxWidth().height(84.dp).padding(start = 56.dp, end = 56.dp, top = 12.dp).focusGroup(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(Modifier.weight(1f).padding(end = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            IrisCinemaButton(onClick = onBack, variant = IrisCinemaButtonVariant.CinemaGlass, modifier = Modifier.height(44.dp).focusRequester(backFocus), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(18.dp))
                Text(if (fromSearch) "返回搜索结果" else "返回", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            val summary = listOfNotNull(siteName?.takeIf(String::isNotBlank), lineCount?.let { "$it 条线路" }).joinToString(" · ")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title?.takeIf(String::isNotBlank) ?: "正在加载影片详情…", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (summary.isNotEmpty()) {
                    Text("· $summary", color = Color.White.copy(alpha = 0.70f), style = IrisTypography.body.tabularNums().copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IrisCinemaButton(onClick = onToggleCast, variant = IrisCinemaButtonVariant.CinemaGlass, modifier = Modifier.height(44.dp).focusRequester(castFocus), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
            Icon(Icons.Rounded.Cast, null, Modifier.size(17.dp))
            Text("局域网推送", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TvDetailStatusPanel(
    isLoading: Boolean, error: String?, retryFocus: FocusRequester, panNotice: FfiPanNotice?,
    panBusyIds: Set<String>, siteMatches: List<TvDetailSiteMatch>, activeSiteKey: String?,
    onSelectSiteMatch: ((String, String) -> Unit)?, onRetryLoad: (() -> Unit)?,
    onOpenPanSettings: () -> Unit, onCleanupPanTemp: (String) -> Unit, onDismissPanNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isLoading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = TvCinemaCyan)
            Text(when { isLoading -> "正在加载影片详情…"; error != null -> "详情加载失败：$error"; else -> "暂无详情数据，请返回重试。" }, color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        if (panNotice != null) {
            TvPanNoticeBanner(panNotice, panNotice.pan?.let { it in panBusyIds } ?: panBusyIds.isNotEmpty(), onOpenPanSettings, onCleanupPanTemp, { onRetryLoad?.invoke() }, onDismissPanNotice, cinema = true)
        }
        if (siteMatches.isNotEmpty() && onSelectSiteMatch != null) {
            TvDetailSiteAndLineBand(emptyList(), 0, null, emptyMap(), false, siteMatches, activeSiteKey, onSelectSiteMatch, null) {}
        }
        if (!isLoading && error != null && onRetryLoad != null) {
            IrisCinemaButton(onClick = onRetryLoad, variant = IrisCinemaButtonVariant.PrimaryWhite, modifier = Modifier.height(48.dp).focusRequester(retryFocus), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Text("重试加载", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TvDetailCastPopover(
    devices: List<FfiDlnaDevice>, isDiscovering: Boolean, canCast: Boolean,
    onDiscover: (() -> Unit)?, onCast: (FfiDlnaDevice) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val firstFocus = remember { FocusRequester() }
    BackHandler(onBack = onDismiss)
    LaunchedEffect(devices.size, isDiscovering) { withFrameNanos { }; runCatching { firstFocus.requestFocus() } }
    Column(modifier.width(304.dp).irisGlass(IrisGlassVariant.PlayerDock, RoundedCornerShape(18.dp)).padding(14.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("选择接收设备", color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (onDiscover != null) {
                TvDetailInteractiveChip(onClick = onDiscover, enabled = !isDiscovering, modifier = if (devices.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier, shape = CircleShape, fill = Color.White.copy(alpha = 0.10f)) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(14.dp), tint = Color.White)
                    Text(if (isDiscovering) "扫描中…" else "刷新", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        when {
            isDiscovering && devices.isEmpty() -> Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = TvCinemaCyan)
                Text("正在扫描局域网 DLNA 设备…", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
            }
            devices.isEmpty() -> Text("暂未发现可推送设备，请确认电视与盒子在同一 Wi-Fi。", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
            else -> devices.forEachIndexed { index, device ->
                TvDetailInteractiveChip(onClick = { onCast(device) }, enabled = canCast, modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier), shape = RoundedCornerShape(12.dp), fill = Color.White.copy(alpha = 0.08f), horizontalArrangement = Arrangement.SpaceBetween, padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Wifi, null, Modifier.size(15.dp), tint = palette.tx3)
                        Text(device.friendlyName.ifBlank { "DLNA 设备" }, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("推送", color = if (canCast) TvCinemaCyan else Color.White.copy(alpha = 0.4f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
