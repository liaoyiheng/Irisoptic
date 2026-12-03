package app.irisoptic.uimobile

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import uniffi.iris_ffi.*

@Immutable
data class SearchSiteMatch(
    val siteKey: String,
    val siteName: String,
    val itemId: String,
    val elapsedMs: Long,
    val healthy: Boolean,
)

private val DetailHeroAccent = Color(0xFF7AE2EC)
private val DetailScoreRegex = Regex("(?:评分\\s*)?(\\d(?:\\.\\d)?|10(?:\\.0)?)\\s*分")

@Composable
fun MobileTitleDetailPage(
    detail: FfiMediaDetail?,
    currentSiteKey: String?,
    isLoading: Boolean,
    error: String?,
    isFavorite: Boolean,
    isResolvingEpisode: Boolean,
    fromSearch: Boolean,
    siteMatches: List<SearchSiteMatch>,
    onSwitchSite: (siteKey: String, itemId: String) -> Unit,
    onOpenMultiSite: ((title: String) -> Unit)?,
    onBack: () -> Unit,
    onToggleFavorite: (FfiMediaDetail) -> Unit,
    onPlayEpisode: (FfiMediaDetail, FfiPlayLine, FfiEpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    isProbingLines: Boolean = false,
    selectedLineIndex: Int = 0,
    onSelectLine: (Int) -> Unit = {},
    watchHistory: List<FfiWatchHistoryRecord> = emptyList(),
    onReprobeLines: (() -> Unit)? = null,
    castDevices: List<FfiDlnaDevice> = emptyList(),
    isDiscoveringCast: Boolean = false,
    onDiscoverCastDevices: (() -> Unit)? = null,
    onCastEpisode: ((FfiDlnaDevice, FfiPlayLine, FfiEpisodeItem) -> Unit)? = null,
    panNotice: FfiPanNotice? = null,
    panBusy: Boolean = false,
    onOpenPanSettings: () -> Unit = {},
    onCleanupPanTemp: (String) -> Unit = {},
    onRetryPanNotice: (() -> Unit)? = null,
    onDismissPanNotice: () -> Unit = {},
    siteUnplayable: Boolean = false,
) {
    BackHandler(onBack = onBack)
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val tone = detail?.let { archivalToneColor(it.title.hashCode()) } ?: palette.accent
    val matchedHistory = remember(detail?.mediaKey, watchHistory) {
        detail?.let { d -> watchHistory.firstOrNull { it.mediaKey == d.mediaKey || (it.mediaKey.siteKey == d.mediaKey.siteKey && it.mediaKey.itemId == d.mediaKey.itemId) } }
    }
    val historyLineIndex = remember(detail?.mediaKey, detail?.lines, matchedHistory) {
        if (detail == null || matchedHistory == null) null
        else detail.lines.indexOfFirst { it.key == matchedHistory.lineKey }.takeIf { it >= 0 } ?: detail.lines.indexOfFirst { it.name == matchedHistory.lineKey }.takeIf { it >= 0 }
    }
    var historyLineApplied by rememberSaveable(detail?.mediaKey) { mutableStateOf(false) }
    LaunchedEffect(detail?.mediaKey, historyLineIndex) {
        if (!historyLineApplied && historyLineIndex != null) {
            historyLineApplied = true
            if (historyLineIndex != selectedLineIndex) onSelectLine(historyLineIndex)
        }
    }

    val safeLineIdx = selectedLineIndex.coerceIn(0, (detail?.lines?.lastIndex ?: 0).coerceAtLeast(0))
    val activeLine = detail?.lines?.getOrNull(safeLineIdx)
    var pickedEpisodeName by rememberSaveable(detail?.mediaKey) { mutableStateOf<String?>(null) }
    val historyEpisode = remember(activeLine, matchedHistory) {
        if (activeLine == null || matchedHistory == null) null
        else activeLine.episodes.firstOrNull { it.key == matchedHistory.episodeKey } ?: activeLine.episodes.firstOrNull { it.name == matchedHistory.episodeName }
    }
    val currentEpisode = activeLine?.episodes?.let { eps -> pickedEpisodeName?.let { name -> eps.firstOrNull { it.name == name } } ?: historyEpisode ?: eps.firstOrNull() }
    val historyProgress = matchedHistory?.let { rec -> rec.durationMs?.toFloat()?.takeIf { it > 0f }?.let { (rec.positionMs.toFloat() / it).coerceIn(0.12f, 0.95f) } ?: 0.5f }
    var routesExpanded by rememberSaveable(detail?.mediaKey) { mutableStateOf(false) }
    var reverseOrder by rememberSaveable(detail?.mediaKey) { mutableStateOf(false) }

    Box(modifier.fillMaxSize().background(palette.bg).clickable(remember { MutableInteractionSource() }, null, onClick = {})) {
        IrisOpticBackdrop(darkMode = dark, accentTint = tone, modifier = Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 84.dp)) {
            DetailPageHero(detail, activeLine, tone, siteMatches, currentSiteKey)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                DetailSynopsisAndNotice(detail, matchedHistory, panNotice, panBusy, onOpenPanSettings, onCleanupPanTemp, onDismissPanNotice) {
                    if (onRetryPanNotice != null) onRetryPanNotice()
                    else if (detail != null && activeLine != null && currentEpisode != null) onPlayEpisode(detail, activeLine, currentEpisode)
                }
                if (siteMatches.isNotEmpty()) PhoneSiteSwitcherStrip(siteMatches, currentSiteKey ?: detail?.mediaKey?.siteKey, onSwitchSite)
                when {
                    isLoading && detail == null -> LoadingBlock("正在加载详情…")
                    error != null -> EmptyStateCard("加载详情失败", error)
                    detail == null -> EmptyStateCard("暂无详情数据", "请返回重试或切换其他站点")
                    siteUnplayable -> EmptyStateCard("该站暂不可用", "当前站点暂不支持播放，请切换其他片源站")
                    else -> {
                        PhoneRouteSelectorSection(detail.lines, safeLineIdx, historyLineIndex, lineProbeMap, isProbingLines, routesExpanded, { routesExpanded = !routesExpanded }, onReprobeLines, onSelectLine)
                        if (activeLine != null) {
                            PhoneEpisodePickerSection("${detail.mediaKey.siteKey}:${detail.mediaKey.itemId}:${activeLine.key}", activeLine.episodes, currentEpisode, historyEpisode, historyProgress, reverseOrder, isResolvingEpisode, { reverseOrder = !reverseOrder }) { ep ->
                                pickedEpisodeName = ep.name
                                onPlayEpisode(detail, activeLine, ep)
                            }
                        }
                        PhoneCastSection(castDevices, isDiscoveringCast, activeLine != null && currentEpisode != null && !isResolvingEpisode && onCastEpisode != null, onDiscoverCastDevices) { dev ->
                            if (activeLine != null && currentEpisode != null) onCastEpisode?.invoke(dev, activeLine, currentEpisode)
                        }
                    }
                }
            }
        }
        DetailTopActionBar(fromSearch, isFavorite, !fromSearch && onOpenMultiSite != null && detail != null, onBack, { detail?.title?.let { onOpenMultiSite?.invoke(it) } }, { detail?.let(onToggleFavorite) }, Modifier.align(Alignment.TopCenter))
        if (!siteUnplayable) {
            DetailBottomPlayBar(detail, activeLine, currentEpisode, isResolvingEpisode, { if (detail != null && activeLine != null && currentEpisode != null) onPlayEpisode(detail, activeLine, currentEpisode) }, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun DetailSynopsisAndNotice(
    detail: FfiMediaDetail?, matchedHistory: FfiWatchHistoryRecord?, panNotice: FfiPanNotice?, panBusy: Boolean,
    onOpenPanSettings: () -> Unit, onCleanupPanTemp: (String) -> Unit, onDismissPanNotice: () -> Unit, onRetry: () -> Unit,
) {
    if (detail == null && panNotice == null) return
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        detail?.description?.trim()?.takeIf { it.isNotEmpty() }?.let { Text(it, color = palette.tx2, fontSize = 13.sp, lineHeight = 21.sp) }
        if (matchedHistory != null) Text("上次看到：${matchedHistory.episodeName.ifBlank { "第 1 集" }}", color = palette.tx3, fontSize = 11.sp, style = detailNumericStyle())
        if (panNotice != null) MobilePanNoticeBanner(panNotice, panBusy, onOpenPanSettings, onCleanupPanTemp, onRetry, onDismissPanNotice)
    }
}

@Composable
private fun DetailTopActionBar(
    fromSearch: Boolean, isFavorite: Boolean, canCompare: Boolean,
    onBack: () -> Unit, onCompare: () -> Unit, onToggleFavorite: () -> Unit, modifier: Modifier = Modifier,
) {
    val backInteraction = remember { MutableInteractionSource() }
    val favInteraction = remember { MutableInteractionSource() }
    val compareInteraction = remember { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(
            Modifier.height(40.dp).defaultMinSize(minWidth = 40.dp).pressScale(backInteraction, pressedScale = 0.95f)
                .irisGlass(IrisGlassVariant.Cinema, CircleShape).border(1.dp, Color.White.copy(0.22f), CircleShape)
                .clickable(backInteraction, null, role = Role.Button, onClick = onBack).padding(horizontal = if (fromSearch) 12.dp else 10.dp),
            Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White, modifier = Modifier.size(18.dp))
            if (fromSearch) Text("返回搜索", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canCompare) {
                Row(
                    Modifier.height(40.dp).pressScale(compareInteraction, pressedScale = 0.95f).irisGlass(IrisGlassVariant.Cinema, CircleShape)
                        .border(1.dp, Color.White.copy(0.22f), CircleShape).clickable(compareInteraction, null, role = Role.Button, onClick = onCompare).padding(horizontal = 12.dp),
                    Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Layers, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text("比源", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Box(
                Modifier.size(40.dp).pressScale(favInteraction, pressedScale = 0.95f).irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(0.22f), CircleShape).clickable(favInteraction, null, role = Role.Button, onClick = onToggleFavorite),
                Alignment.Center,
            ) {
                Icon(if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (isFavorite) "移出片单" else "加入片单", tint = if (isFavorite) DetailHeroAccent else Color.White, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun DetailPageHero(detail: FfiMediaDetail?, activeLine: FfiPlayLine?, backdropTone: Color, siteMatches: List<SearchSiteMatch>, currentSiteKey: String?) {
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val landscapeUrl = detail?.backdropUrl?.takeIf { it.isNotBlank() }
    val useHardwareBlur = detail != null && landscapeUrl == null && !detail.posterUrl.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(Modifier.fillMaxWidth().height(288.dp).clipToBounds().background(palette.bg)) {
        if (detail != null) {
            IrisPosterImage(
                url = landscapeUrl ?: detail.posterUrl,
                contentDescription = detail.title,
                fallbackTone = backdropTone,
                fallbackTitle = detail.title,
                modifier = Modifier.matchParentSize().then(if (useHardwareBlur) Modifier.blur(20.dp) else Modifier),
            )
            if (landscapeUrl == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) Box(Modifier.matchParentSize().background(Color.Black.copy(0.28f)))
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Color(0x88080A10),
                    0.32f to Color(0x1F080A10),
                    0.66f to Color(0x9E080A10),
                    0.86f to if (dark) Color(0xD6080A10) else Color(0x8A080A10),
                    1f to palette.bg,
                ),
            ),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp).background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.55f to palette.bg.copy(alpha = if (dark) 0.55f else 0.72f),
                    1f to palette.bg,
                ),
            ),
        )
        if (detail != null) DetailHeroInfoRow(detail, activeLine, backdropTone, siteMatches, currentSiteKey, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun DetailHeroInfoRow(detail: FfiMediaDetail, activeLine: FfiPlayLine?, backdropTone: Color, siteMatches: List<SearchSiteMatch>, currentSiteKey: String?, modifier: Modifier = Modifier) {
    val posterShape = RoundedCornerShape(10.dp)
    val totalEps = activeLine?.episodes?.size ?: 0
    val rawRemarks = detail.remarks?.trim().orEmpty()
    val scoreText = DetailScoreRegex.find(rawRemarks)?.groupValues?.getOrNull(1)?.let { "${it}分" }
    val siteLabel = siteMatches.firstOrNull { it.siteKey == (currentSiteKey ?: detail.mediaKey.siteKey) }?.siteName
    val accentMeta = scoreText ?: rawRemarks.ifBlank { siteLabel ?: "高清片源" }
    val primaryMeta = listOfNotNull(detail.year?.trim()?.takeIf { it.isNotEmpty() }, detail.area?.trim()?.takeIf { it.isNotEmpty() }, when { totalEps > 1 -> "共${totalEps}集"; totalEps == 1 -> "正片"; else -> null }).distinct().joinToString(" · ")
    val subMeta = listOfNotNull(detail.director?.trim()?.takeIf { it.isNotEmpty() }?.let { "导演 $it" }, detail.actors?.trim()?.takeIf { it.isNotEmpty() }, activeLine?.name?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" · ")
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp), Arrangement.spacedBy(14.dp), Alignment.Bottom) {
        IrisPosterImage(
            url = detail.posterUrl,
            contentDescription = detail.title,
            fallbackTone = backdropTone,
            fallbackTitle = detail.title,
            modifier = Modifier.size(76.dp, 112.dp).shadow(16.dp, posterShape).clip(posterShape).border(1.dp, Color.White.copy(0.25f), posterShape),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(detail.title, color = Color.White, fontSize = 22.sp, lineHeight = 27.sp, letterSpacing = (-0.025).em, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(0.65f), Offset(0f, 1f), 6f)))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(accentMeta, color = DetailHeroAccent, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, style = detailNumericStyle(), maxLines = 1)
                if (primaryMeta.isNotEmpty()) Text("· $primaryMeta", color = Color.White.copy(0.92f), fontSize = 11.5.sp, style = detailNumericStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (subMeta.isNotEmpty()) Text(subMeta, color = Color.White.copy(0.86f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DetailBottomPlayBar(detail: FfiMediaDetail?, activeLine: FfiPlayLine?, currentEpisode: FfiEpisodeItem?, isResolvingEpisode: Boolean, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    val reducedMotion = rememberReducedMotion()
    val canPlay = detail != null && activeLine != null && currentEpisode != null && !isResolvingEpisode
    val lineSuffix = activeLine?.name?.trim()?.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
    val label = when {
        isResolvingEpisode -> "正在解析播放地址…"
        activeLine == null || currentEpisode == null -> "暂无可播放剧集"
        activeLine.episodes.size > 1 -> "播放${episodeLabel(currentEpisode).trim()}$lineSuffix"
        else -> "立即播放$lineSuffix"
    }
    Column(modifier.fillMaxWidth().background(palette.bg.copy(alpha = 0.92f))) {
        HorizontalDivider(color = palette.line)
        Box(Modifier.fillMaxWidth().navigationBarsPadding().height(68.dp).padding(horizontal = 16.dp), Alignment.Center) {
            val interaction = remember { MutableInteractionSource() }
            val ink = if (canPlay || isResolvingEpisode) palette.priTx else palette.tx3
            Row(
                Modifier.fillMaxWidth().height(48.dp).pressScale(interaction, pressedScale = 0.98f).clip(CircleShape)
                    .background(if (canPlay || isResolvingEpisode) palette.priBg else palette.fill).clickable(interaction, null, enabled = canPlay, role = Role.Button, onClick = onPlay).padding(horizontal = 20.dp),
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                if (isResolvingEpisode && !reducedMotion) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = ink)
                else Icon(Icons.Rounded.PlayArrow, null, tint = ink, modifier = Modifier.size(18.dp))
                Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = detailNumericStyle())
            }
        }
    }
}
