package app.irisoptic.uimobile.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidFilterChip
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.live.BroadcastDot
import app.irisoptic.uimobile.navigation.MobileRoute
import coil.compose.AsyncImage

internal const val IPTV_LOGO_WIDTH_PX = 192

internal fun channelLogoFontDp(monogram: String, innerWidthDp: Float): Float {
    val units = monogram.sumOf { if (it.code < 128) 0.75 else 1.0 }.toFloat().coerceAtLeast(1f)
    return (innerWidthDp * 0.92f / units).coerceIn(0f, 24f)
}

@Composable
internal fun ChannelLogoMark(
    name: String,
    groupName: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    cornerRadius: Dp = 12.dp,
    logoHeight: Dp = size,
) {
    val style = remember(name, groupName) { channelMarkGradient(name, groupName) }
    var imageFailed by remember(logoUrl) { mutableStateOf(false) }
    var loaded by remember(logoUrl) { mutableStateOf(false) }
    val showImage = !logoUrl.isNullOrBlank() && !imageFailed
    val shape = RoundedCornerShape(cornerRadius)
    val gradient = remember(style) {
        Brush.linearGradient(listOf(style.startColor, style.endColor))
    }

    BoxWithConstraints(
        modifier = modifier
            .size(size, logoHeight)
            .clip(shape)
            .background(if (loaded) Color(0xFF10121A) else Color.Transparent)
            .then(if (loaded) Modifier else Modifier.background(gradient))
            .border(1.dp, Color(0x2EFFFFFF), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (showImage) {
            val context = LocalContext.current
            AsyncImage(
                model = remember(context, logoUrl) {
                    buildIrisImageRequest(context, logoUrl, IrisImageUsage.Logo, IPTV_LOGO_WIDTH_PX)
                },
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { loaded = false; imageFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp),
            )
        }
        if (!loaded) {
            val fallback = name.take(2).ifBlank { "TV" }
            val displayText = style.monogram.replace("CCTV ", "CCTV-").ifBlank { fallback }
            val fontDp = channelLogoFontDp(displayText, maxWidth.value - 4f)
            val fontSize = with(LocalDensity.current) { fontDp.dp.toSp() }
            Text(
                text = displayText,
                color = Color.White,
                fontSize = fontSize,
                lineHeight = fontSize * 1.15f,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
internal fun ChannelNumberBadge(
    number: Int?,
    modifier: Modifier = Modifier,
    onDarkSurface: Boolean = false,
) {
    val label = formatIptvChannelNumber(number) ?: return
    val colors = IrisLiquidTheme.colors
    Text(
        text = label,
        color = if (onDarkSurface) Color.White.copy(alpha = 0.78f) else colors.muted,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = modifier
            .widthIn(min = 24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (onDarkSurface) Color.White.copy(alpha = 0.14f) else colors.ctrlBg)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

@Composable
internal fun LivePillBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xBF120E16))
            .border(1.dp, Color(0x36FFFFFF), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BroadcastDot(6.dp, Color(0xFFFF5060))
        Text(
            text = "LIVE",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
        )
    }
}

@Composable
internal fun QualityPillBadge(
    label: String,
    modifier: Modifier = Modifier,
    onDarkSurface: Boolean = false,
) {
    val colors = IrisLiquidTheme.colors
    val bg = if (onDarkSurface) Color.White.copy(alpha = 0.18f) else colors.ctrlBg
    val fg = if (onDarkSurface) Color.White else colors.fg
    val border = if (onDarkSurface) Color.White.copy(alpha = 0.24f) else colors.hairline
    Text(
        text = label,
        color = fg,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

internal fun guideSourceLabels(sources: List<IptvSourceUi>) = sources.map { it.name } + "收藏频道"

internal fun guideRowColumns(width: Dp): Int = if (width >= 880.dp) 4 else 3

@Composable
internal fun IptvBrowserControls(
    snapshot: IptvGuideSnapshotUi,
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    favorites: Boolean,
    onSelectSource: (String?) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val labels = guideSourceLabels(snapshot.sources)
    val index = if (favorites) labels.lastIndex
        else snapshot.sources.indexOfFirst { it.id == snapshot.activeSourceId }.coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().padding(horizontal = metrics.pageMargin),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BrowserSearchRow(searchQuery, onQueryChange)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                GuideSourceSegments(labels, index) { onSelectSource(snapshot.sources.getOrNull(it)?.id) }
            }
            Icon(LiquidIcons.Settings, "订阅源管理", Modifier.size(34.dp)
                .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onOpenSettings)
                .padding(6.dp), tint = IrisLiquidTheme.colors.muted)
        }
    }
}

@Composable
private fun GuideSourceSegments(labels: List<String>, index: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, title ->
            LiquidFilterChip(label = title, selected = index == i, onClick = { onSelect(i) })
        }
    }
}

@Composable
private fun BrowserSearchRow(query: String, onQueryChange: (String) -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    val heading: @Composable () -> Unit = {
        Text("浏览频道", color = IrisLiquidTheme.colors.fg, fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
    }
    val field: @Composable (Modifier) -> Unit = {
        LiquidSearchField(value = query, onValueChange = onQueryChange, placeholder = "搜索频道或节目", modifier = it)
    }
    if (metrics.viewportWidthDp >= 471.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            heading()
            field(Modifier.width(300.dp))
        }
    } else {
        heading()
        field(Modifier.fillMaxWidth())
    }
}

internal fun openFavoriteChannel(
    fav: IptvFavoriteChannelUi,
    state: IptvState,
    snapshot: IptvGuideSnapshotUi,
    model: IrisAppViewModel,
    onPickChannel: (IptvChannelUi) -> Unit,
    onOpenChannel: (MobileRoute.Channel) -> Unit,
) {
    val targetSourceId = resolveFavoriteChannelSourceId(fav, state)
    val matched = snapshot.allChannels.firstOrNull {
        it.channelId == fav.channelId && (targetSourceId == null || it.sourceId == targetSourceId)
    }
    if (matched != null) {
        onPickChannel(matched)
        return
    }
    val targetGroup = resolveFavoriteChannelGroup(fav, targetSourceId, state)
    if (!targetSourceId.isNullOrBlank()) {
        if (targetSourceId != state.sourceId) model.iptv.selectSource(targetSourceId, forceRefresh = false)
        model.iptv.selectChannel(targetSourceId, targetGroup, fav.channelId)
    }
    onOpenChannel(MobileRoute.Channel(fav.channelId, fav.name, targetSourceId))
}

internal fun toggleChannelFavorite(model: IrisAppViewModel, ch: IptvChannelUi) {
    if (model.iptv.isChannelFavorite(ch.channelId)) {
        model.iptv.unfavoriteChannel(ch.channelId)
    } else {
        model.iptv.favoriteChannel(
            channelId = ch.channelId,
            name = ch.name,
            group = ch.groupName,
            logo = ch.logoUrl,
            url = ch.primaryUrl,
        )
    }
}

internal fun buildGuideGroupChips(snapshot: IptvGuideSnapshotUi, effectiveGroup: String): List<FilterChipItem> = buildList {
    add(FilterChipItem(id = "", label = "全部 (${snapshot.totalChannelCount})", selected = effectiveGroup.isEmpty()))
    snapshot.groups.forEach { group ->
        add(FilterChipItem(id = group.name, label = "${group.name} (${group.channels.size})", selected = effectiveGroup == group.name))
    }
}

internal fun resolveGuideStatus(
    hasSources: Boolean,
    hasChannels: Boolean,
    loading: Boolean,
    hasError: Boolean,
): StatusKind = when {
    loading && !hasChannels -> StatusKind.Loading
    !hasSources -> StatusKind.Empty
    !hasChannels && hasError -> StatusKind.Error
    !hasChannels -> StatusKind.Empty
    else -> StatusKind.Content
}

@Composable
internal fun SyncGuideScroll(
    listState: LazyListState,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    LaunchedEffect(listState, density) {
        var lastPx = 0
        snapshotFlow {
            listState.firstVisibleItemIndex * 220 + listState.firstVisibleItemScrollOffset
        }.collect { currentPx ->
            val deltaPx = currentPx - lastPx
            lastPx = currentPx
            val offsetDp = currentPx / density.density
            val deltaDp = deltaPx / density.density
            scrollState.onScroll(scrollOffsetDp = offsetDp, deltaYDp = deltaDp)
            onTopBarScrolledChanged(offsetDp > 24f)
        }
    }
}

@Composable
internal fun rememberGuideSnapshot(state: IptvState, nowMs: Long): IptvGuideSnapshotUi =
    remember(
        state.sources, state.sourceId, state.snapshots[state.sourceId],
        state.selection?.text("sourceId"), state.selection?.text("channelId"),
        state.epg, state.epgProgrammes, nowMs,
    ) { mapIptvGuideSnapshot(state, nowMs) }

internal fun refreshIptvGuide(model: IrisAppViewModel, state: IptvState, sourceId: String?) {
    if (sourceId == null) {
        model.iptv.load(restore = true, forceRefresh = true)
        return
    }
    if (sourceId in state.refreshing) return
    model.iptv.refreshSource(sourceId)
    val selection = state.selection ?: return
    val channelId = selection.text("channelId")
    if (selection.text("sourceId") == sourceId && channelId.isNotBlank()) {
        model.iptv.loadEpg(sourceId, selection.text("groupName"), channelId, forceRefresh = true)
    }
}
