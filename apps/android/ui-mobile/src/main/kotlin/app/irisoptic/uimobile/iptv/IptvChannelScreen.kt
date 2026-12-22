package app.irisoptic.uimobile.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.player.engine.DeliveryMode
import app.irisoptic.player.engine.MediaFormatHint
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.player.CinemaDarkTheme
import app.irisoptic.uimobile.player.theaterPanelWidth
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

private const val HUD_AUTO_HIDE_MS = 4_500L
private const val CHANNEL_EPG_TICK_MS = 30_000L
private val CHANNEL_SIDE_TABS = listOf("节目单", "快速选台")

@Immutable
private data class ResolvedChannelScreenMeta(
    val selectedChannelId: String,
    val activeChannel: IptvChannelUi?,
    val title: String,
    val sourceId: String?,
    val groupName: String,
    val lineIndex: Int,
    val lineName: String,
    val isFavorite: Boolean,
)

@Composable
fun IptvChannelScreen(
    route: MobileRoute.Channel,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onSelectChannel: (MobileRoute.Channel) -> Unit,
    onOpenCast: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val theaterConfig = IrisLiquidTheme.config.copy(darkTheme = true)
    IrisLiquidTheme(config = theaterConfig) {
        IptvChannelScreenContent(
            route = route,
            model = model,
            onBack = onBack,
            onSelectChannel = onSelectChannel,
            onOpenCast = onOpenCast,
            modifier = modifier,
        )
    }
}

@Composable
private fun IptvChannelScreenContent(
    route: MobileRoute.Channel,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onSelectChannel: (MobileRoute.Channel) -> Unit,
    onOpenCast: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iptvState by model.iptv.state.collectAsStateWithLifecycle()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudToken by remember { mutableIntStateOf(0) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSwitcherSheet by rememberSaveable { mutableStateOf(false) }
    var activeCatchupProgramme by remember(route.channelId) { mutableStateOf<IptvProgrammeUi?>(null) }
    var catchupReqId by remember { mutableLongStateOf(900_000L) }
    var lastDispatchedKey by remember { mutableStateOf<String?>(null) }

    val (ignoredStaleKey, effectiveSelection) = rememberEffectiveChannelSelection(route, iptvState)
    val snapshot = rememberGuideSnapshot(iptvState, nowMs)
    val epgTimeline = remember(iptvState.epg, iptvState.epgProgrammes, nowMs) {
        mapIptvEpgTimeline(iptvState.epg, iptvState.epgProgrammes, nowMs)
    }
    val meta = remember(route, iptvState.favoriteChannels, snapshot, effectiveSelection) {
        resolveChannelScreenMeta(route, iptvState, snapshot, effectiveSelection)
    }

    ChannelRouteSyncEffects(route, model, iptvState, snapshot, meta, ignoredStaleKey, lastDispatchedKey, { lastDispatchedKey = it }, onSelectChannel)
    ChannelTimerAndHudEffects(model, hudVisible, hudToken, showSwitcherSheet, { nowMs = System.currentTimeMillis() }, { hudVisible = false })
    ChannelFullscreenEffect(fullscreen = fullscreen)
    BackHandler(enabled = fullscreen || showSwitcherSheet) {
        if (showSwitcherSheet) showSwitcherSheet = false else fullscreen = false
    }

    val revealHud: () -> Unit = { hudVisible = true; hudToken++ }
    val handlePickChannel: (IptvChannelUi) -> Unit = { ch ->
        activeCatchupProgramme = null
        lastDispatchedKey = "${ch.sourceId}::${ch.channelId}"
        model.iptv.selectChannel(ch.sourceId, ch.groupName, ch.channelId)
        onSelectChannel(MobileRoute.Channel(ch.channelId, ch.name, ch.sourceId.ifBlank { null }))
        revealHud()
    }
    val handlePlayCatchup: (IptvProgrammeUi) -> Unit = { programme ->
        if (startCatchupPlayback(model, programme, ++catchupReqId)) {
            activeCatchupProgramme = programme
            revealHud()
        }
    }
    val handleReturnToLive: () -> Unit = {
        activeCatchupProgramme = null
        returnChannelToLive(model, meta)
        revealHud()
    }

    Box(modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
        ChannelTheaterBody(
            model = model, meta = meta, snapshot = snapshot, epgTimeline = epgTimeline,
            activeCatchupProgramme = activeCatchupProgramme, fullscreen = fullscreen, hudVisible = hudVisible,
            selectedTab = selectedTab, onSelectTab = { selectedTab = it },
            onToggleHud = { hudVisible = !hudVisible; hudToken++ },
            onBack = if (fullscreen) { { fullscreen = false } } else onBack,
            onToggleFavorite = { toggleChannelScreenFavorite(model, meta); hudToken++ },
            onPlayCatchup = handlePlayCatchup, onReturnToLive = handleReturnToLive,
            onCast = { revealHud(); onOpenCast() },
            onToggleFullscreen = { fullscreen = !fullscreen; hudToken++ },
            onStepChannel = { delta -> activeCatchupProgramme = null; model.iptv.stepChannel(delta); hudToken++ },
            onOpenSwitcher = { showSwitcherSheet = true; hudToken++ },
            onPickChannel = handlePickChannel,
        )
        if (showSwitcherSheet) ChannelQuickSwitchSheetOverlay(
            snapshot, meta.selectedChannelId, meta.groupName, handlePickChannel,
            meta.activeChannel?.lines.orEmpty(), meta.lineIndex,
            onSelectLine = { activeCatchupProgramme = null; model.iptv.selectLine(it) },
            onDismiss = { showSwitcherSheet = false; revealHud() },
        )
    }
}

private fun returnChannelToLive(model: IrisAppViewModel, meta: ResolvedChannelScreenMeta) {
    if (!meta.sourceId.isNullOrBlank() && meta.selectedChannelId.isNotBlank()) {
        model.iptv.selectChannel(meta.sourceId, meta.groupName, meta.selectedChannelId, meta.lineIndex)
    }
}

@Composable
private fun rememberEffectiveChannelSelection(
    route: MobileRoute.Channel,
    iptvState: IptvState,
): Pair<String?, JsonObject?> {
    val rawKey = iptvState.selection?.let { "${it.text("sourceId")}::${it.text("channelId")}" }
    val matchesRoute = iptvState.selection?.text("channelId") == route.channelId &&
        (route.sourceId.isNullOrBlank() || iptvState.selection?.text("sourceId") == route.sourceId)
    var ignoredStaleKey by remember { mutableStateOf(if (matchesRoute) null else rawKey) }
    if (matchesRoute || rawKey != ignoredStaleKey) {
        ignoredStaleKey = null
    }
    val effective = if (rawKey != null && rawKey == ignoredStaleKey) null else iptvState.selection
    return ignoredStaleKey to effective
}

private fun startCatchupPlayback(
    model: IrisAppViewModel,
    programme: IptvProgrammeUi,
    requestId: Long,
): Boolean {
    val url = programme.catchupUrl?.takeIf { it.isNotBlank() } ?: return false
    model.playback.controller?.load(PlaybackMediaSpec(requestId, url, DeliveryMode.DIRECT, MediaFormatHint.AUTO, isLive = false))
    return true
}

@Composable
private fun ChannelRouteSyncEffects(
    route: MobileRoute.Channel,
    model: IrisAppViewModel,
    iptvState: IptvState,
    snapshot: IptvGuideSnapshotUi,
    meta: ResolvedChannelScreenMeta,
    ignoredStaleSelectionKey: String?,
    lastDispatchedKey: String?,
    onDispatchedChannel: (String) -> Unit,
    onSelectChannel: (MobileRoute.Channel) -> Unit,
) {
    var hasAttemptedInitialLoad by rememberSaveable { mutableStateOf(false) }
    var lastSyncedSelectionKey by remember {
        mutableStateOf(iptvState.selection?.let { "${it.text("sourceId")}::${it.text("channelId")}" })
    }

    LaunchedEffect(Unit) {
        if (shouldTriggerInitialIptvLoad(hasAttemptedInitialLoad, iptvState.sources.isEmpty(), iptvState.loading)) {
            hasAttemptedInitialLoad = true
            model.iptv.load(restore = false, forceRefresh = false)
        }
    }
    LaunchedEffect(route.sourceId, route.channelId, iptvState.snapshots) {
        val desiredSource = route.sourceId?.takeIf { it.isNotBlank() }
            ?: resolveChannelSourceById(route.channelId, iptvState)
        if (!desiredSource.isNullOrBlank() && iptvState.sourceId != desiredSource) {
            model.iptv.selectSource(desiredSource, forceRefresh = false)
        }
    }
    LaunchedEffect(route.channelId, route.sourceId, snapshot.allChannels, iptvState.sourceId) {
        val desiredSource = route.sourceId?.takeIf { it.isNotBlank() }
        if (desiredSource != null && iptvState.sourceId != desiredSource) return@LaunchedEffect
        val target = snapshot.allChannels.firstOrNull { it.channelId == route.channelId } ?: return@LaunchedEffect
        val targetKey = "${target.sourceId}::${target.channelId}"
        val currentSel = iptvState.selection
        val alreadySelected = currentSel?.text("channelId") == target.channelId &&
            currentSel.text("sourceId") == target.sourceId
        if (!alreadySelected && lastDispatchedKey != targetKey) {
            onDispatchedChannel(targetKey)
            model.iptv.selectChannel(target.sourceId, target.groupName, target.channelId)
        }
    }
    LaunchedEffect(iptvState.selection) {
        val sel = iptvState.selection ?: return@LaunchedEffect
        val selChannelId = sel.text("channelId").ifBlank { return@LaunchedEffect }
        val selSourceId = sel.text("sourceId").ifBlank { null }
        val selKey = "${selSourceId.orEmpty()}::$selChannelId"
        if (selKey == ignoredStaleSelectionKey || selKey == lastSyncedSelectionKey) return@LaunchedEffect
        lastSyncedSelectionKey = selKey
        if (selChannelId != route.channelId || (selSourceId != null && selSourceId != route.sourceId)) {
            val selTitle = sel.text("channelName", sel.text("title")).ifBlank { route.title }
            onSelectChannel(MobileRoute.Channel(selChannelId, selTitle, selSourceId))
        }
    }
    LaunchedEffect(iptvState.selection) {
        val selected = iptvState.selection ?: return@LaunchedEffect
        if (selected.text("channelId") != meta.selectedChannelId || selected.text("sourceId") != meta.sourceId) return@LaunchedEffect
        if (!meta.sourceId.isNullOrBlank() && meta.selectedChannelId.isNotBlank()) {
            model.iptv.loadEpgRange(meta.sourceId, meta.groupName, meta.selectedChannelId, days = 7, forceRefresh = false)
        }
    }
}

@Composable
private fun ChannelTimerAndHudEffects(
    model: IrisAppViewModel,
    hudVisible: Boolean,
    hudToken: Int,
    showSwitcherSheet: Boolean,
    onNowTick: () -> Unit,
    onAutoHideHud: () -> Unit,
) {
    LaunchedEffect(Unit) {
        while (true) {
            delay(CHANNEL_EPG_TICK_MS)
            onNowTick()
        }
    }
    LaunchedEffect(hudVisible, hudToken, showSwitcherSheet) {
        if (hudVisible && !showSwitcherSheet) {
            delay(HUD_AUTO_HIDE_MS)
            onAutoHideHud()
        }
    }
    DisposableEffect(model) {
        onDispose { model.iptv.leave() }
    }
}

@Composable
private fun ChannelTheaterBody(
    model: IrisAppViewModel,
    meta: ResolvedChannelScreenMeta,
    snapshot: IptvGuideSnapshotUi,
    epgTimeline: IptvEpgTimelineUi,
    activeCatchupProgramme: IptvProgrammeUi?,
    fullscreen: Boolean,
    hudVisible: Boolean,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onToggleHud: () -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayCatchup: (IptvProgrammeUi) -> Unit,
    onReturnToLive: () -> Unit,
    onCast: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onOpenSwitcher: () -> Unit,
    onPickChannel: (IptvChannelUi) -> Unit,
) {
    val stageCanvas: @Composable (Modifier) -> Unit = { stageModifier ->
        ChannelPlayerCanvas(
            model = model,
            title = meta.title,
            groupName = meta.groupName,
            logoUrl = meta.activeChannel?.logoUrl,
            channelNumber = meta.activeChannel?.number,
            lineName = meta.lineName,
            qualityBadge = meta.activeChannel?.qualityBadge,
            epg = epgTimeline,
            fullscreen = fullscreen,
            hudVisible = hudVisible,
            isFavorite = meta.isFavorite,
            catchupTitle = activeCatchupProgramme?.title,
            onToggleHud = onToggleHud,
            onBack = onBack,
            onToggleFavorite = onToggleFavorite,
            onReturnToLive = onReturnToLive,
            onCast = onCast,
            onToggleFullscreen = onToggleFullscreen,
            onStepChannel = onStepChannel,
            onOpenSwitcher = onOpenSwitcher,
            modifier = stageModifier,
        )
    }
    if (fullscreen) {
        stageCanvas(Modifier.fillMaxSize())
        return
    }
    ChannelSplitTheaterLayout(
        stageCanvas = stageCanvas,
        selectedTab = selectedTab,
        onSelectTab = onSelectTab,
        epgTimeline = epgTimeline,
        activeCatchupProgramme = activeCatchupProgramme,
        snapshot = snapshot,
        selectedChannelId = meta.selectedChannelId,
        activeGroupName = meta.groupName,
        onPlayCatchup = onPlayCatchup,
        onReturnToLive = onReturnToLive,
        onPickChannel = onPickChannel,
    )
}

@Composable
private fun ChannelSplitTheaterLayout(
    stageCanvas: @Composable (Modifier) -> Unit,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    epgTimeline: IptvEpgTimelineUi,
    activeCatchupProgramme: IptvProgrammeUi?,
    snapshot: IptvGuideSnapshotUi,
    selectedChannelId: String,
    activeGroupName: String,
    onPlayCatchup: (IptvProgrammeUi) -> Unit,
    onReturnToLive: () -> Unit,
    onPickChannel: (IptvChannelUi) -> Unit,
) {
    val sideTabs: @Composable (Modifier) -> Unit = { tabsModifier ->
        ChannelSideTabsColumn(
            selectedTab = selectedTab,
            onSelectTab = onSelectTab,
            epg = epgTimeline,
            activeCatchupProgramme = activeCatchupProgramme,
            snapshot = snapshot,
            activeChannelId = selectedChannelId,
            activeGroupName = activeGroupName,
            onPlayCatchup = onPlayCatchup,
            onReturnToLive = onReturnToLive,
            onPickChannel = onPickChannel,
            modifier = tabsModifier,
        )
    }
    val metrics = IrisLiquidTheme.metrics
    val panelWidth = theaterPanelWidth(metrics.viewportWidthDp, metrics.viewportHeightDp)
    val panelHairline = Color.White.copy(alpha = 0.08f)
    if (panelWidth != null) {
        Row(Modifier.fillMaxSize()) {
            stageCanvas(Modifier.weight(1f).fillMaxHeight())
            CinemaDarkTheme {
                sideTabs(
                    Modifier
                        .width(panelWidth)
                        .fillMaxHeight()
                        .background(Color(0xFF0D0D10))
                        .drawBehind {
                            drawLine(panelHairline, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                        }
                        .statusBarsPadding()
                        .padding(top = 10.dp),
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            stageCanvas(Modifier.fillMaxWidth().statusBarsPadding().aspectRatio(16f / 9f))
            CinemaDarkTheme {
                sideTabs(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF0D0D10))
                        .drawBehind {
                            drawLine(panelHairline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                        }
                        .padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ChannelSideTabsColumn(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    epg: IptvEpgTimelineUi,
    activeCatchupProgramme: IptvProgrammeUi?,
    snapshot: IptvGuideSnapshotUi,
    activeChannelId: String,
    activeGroupName: String,
    onPlayCatchup: (IptvProgrammeUi) -> Unit,
    onReturnToLive: () -> Unit,
    onPickChannel: (IptvChannelUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidSegmentedControl(
            items = CHANNEL_SIDE_TABS,
            selectedIndex = selectedTab,
            onSelect = onSelectTab,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (selectedTab == 0) {
                ChannelEpgTimelinePanel(epg, activeCatchupProgramme, onPlayCatchup, onReturnToLive)
            } else {
                ChannelQuickSwitcherPanel(snapshot, activeChannelId, activeGroupName, onPickChannel)
            }
        }
    }
}

private fun resolveChannelScreenMeta(
    route: MobileRoute.Channel,
    iptvState: IptvState,
    snapshot: IptvGuideSnapshotUi,
    effectiveSelection: JsonObject?,
): ResolvedChannelScreenMeta {
    val selectedChannelId = effectiveSelection?.text("channelId")?.ifBlank { null } ?: route.channelId
    val activeChannel = snapshot.allChannels.firstOrNull { it.channelId == selectedChannelId }
    val title = activeChannel?.name
        ?: effectiveSelection?.text("channelName")?.ifBlank { null }
        ?: route.title.ifBlank { "电视频道" }
    val sourceId = activeChannel?.sourceId
        ?: effectiveSelection?.text("sourceId")?.ifBlank { null }
        ?: route.sourceId?.ifBlank { null }
        ?: snapshot.activeSourceId
    val groupName = activeChannel?.groupName ?: effectiveSelection?.text("groupName")?.ifBlank { null } ?: ""
    val lineIndex = effectiveSelection?.number("lineIndex", 0L)?.toInt() ?: 0
    val lineName = activeChannel?.lines?.getOrNull(lineIndex)?.name
        ?: effectiveSelection?.text("lineName")?.ifBlank { null }
        ?: "主线路"
    val isFavorite = iptvState.favoriteChannels.any { it.text("channelId") == selectedChannelId }
    return ResolvedChannelScreenMeta(selectedChannelId, activeChannel, title, sourceId, groupName, lineIndex, lineName, isFavorite)
}

private fun toggleChannelScreenFavorite(model: IrisAppViewModel, meta: ResolvedChannelScreenMeta) {
    if (model.iptv.isChannelFavorite(meta.selectedChannelId)) {
        model.iptv.unfavoriteChannel(meta.selectedChannelId)
    } else {
        model.iptv.favoriteChannel(
            channelId = meta.selectedChannelId,
            name = meta.title,
            group = meta.groupName.ifBlank { null },
            logo = meta.activeChannel?.logoUrl,
            url = meta.activeChannel?.primaryUrl,
        )
    }
}
