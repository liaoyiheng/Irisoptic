package app.irisoptic.uitv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.NavTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private const val DEFAULT_TV_LAN_REMOTE_URL = "http://192.168.1.108:9978"

@Composable
fun IrisTvRoot(
    viewModel: IrisAppViewModel,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSourceDrawer by rememberSaveable { mutableStateOf(false) }
    var homeFocusAccent by remember { mutableStateOf<Color?>(null) }

    val backdropTint = when {
        state.detailSiteKey != null -> state.detail?.let { tvArchivalAccentColor(it.title.hashCode()) } ?: palette.accent
        state.selectedTab == NavTab.Vod -> homeFocusAccent ?: palette.accent
        state.selectedTab == NavTab.Live -> palette.ok
        state.selectedTab == NavTab.Search -> palette.info
        state.selectedTab == NavTab.Mine -> palette.warn
        else -> Color.Unspecified
    }

    BackHandler(enabled = state.activePlayback != null || showSourceDrawer || state.detailSiteKey != null) {
        when {
            state.activePlayback != null -> viewModel.closePlayback()
            showSourceDrawer -> showSourceDrawer = false
            state.detailSiteKey != null -> viewModel.closeDetail()
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = palette.bg,
    ) {
        // Real Player overlay
        state.activePlayback?.let { req ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.bgSunk)
                    .padding(24.dp),
            ) {
                TvTestPlayerScreen(
                    onBack = viewModel::closePlayback,
                    initialUrl = req.url.ifBlank { null },
                    initialTitle = req.title,
                    autoPlay = req.url.isNotBlank(),
                    initialHeaders = req.headers,
                    initialStartPositionMs = req.startPositionMs,
                    playbackRequestId = req.requestId,
                    lines = state.activePlayerLines,
                    lineProbeMap = state.activePlayerLineProbeMap,
                    currentLineIndex = state.activePlayerLineIndex,
                    currentEpisodeName = state.activePlayerEpisodeName,
                    switchNotice = state.playerSwitchNotice,
                    danmakuEnabled = state.danmakuEnabled,
                    danmakuItems = state.activeDanmakuItems,
                    isLoadingDanmaku = state.isLoadingDanmaku,
                    onDanmakuEnabledChange = viewModel::setDanmakuEnabled,
                    onReloadDanmaku = viewModel::reloadActiveDanmaku,
                    onTryAutoFallbackLine = viewModel::tryAutoFallbackNextLine,
                    onSwitchLineEpisode = viewModel::switchPlayerLineAndEpisode,
                    onClearSwitchNotice = viewModel::clearPlayerSwitchNotice,
                )
            }
            return@Surface
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Crossfade(
                targetState = backdropTint,
                animationSpec = tween(IrisMotionTokens.durSlowMs),
                label = "tvBackdropCrossfade",
            ) { tint ->
                IrisOpticBackdrop(
                    darkMode = isDark,
                    accentTint = tint,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Cinema Atelier 10-ft Top Capsule Dock
                TvTopCapsuleDock(
                    selectedTab = state.selectedTab,
                    activeSiteName = state.selectedSite?.name ?: "未选站点",
                    activeConfigName = state.activeConfig?.name ?: "未导入配置",
                    siteHealthy = state.coreReady && state.selectedSite?.enabled == true,
                    onSelectTab = { tab ->
                        viewModel.closeDetail()
                        viewModel.selectTab(tab)
                    },
                    onOpenSourceDrawer = { showSourceDrawer = true },
                )

                // Status message banner if present
                state.statusMessage?.let { msg ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = palette.accentSoft,
                        border = BorderStroke(1.dp, palette.accentLine),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.tx,
                            )
                            Text(
                                text = "关闭",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent,
                                modifier = Modifier.clickable(onClick = viewModel::clearStatusMessage),
                            )
                        }
                    }
                }

                // Main Content Stage (translucent to reveal Cinema Atelier optical backdrop)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = palette.bgSunk.copy(alpha = if (isDark) 0.78f else 0.84f),
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    ) {
                        if (state.detailSiteKey != null) {
                            TvDetailScreen(
                                detail = state.detail,
                                isLoading = state.isLoadingDetail,
                                error = state.detailError,
                                isFavorite = state.detailIsFavorite,
                                isResolvingEpisode = state.isResolvingEpisode,
                                lineProbeMap = state.detailLineProbeMap,
                                isProbingLines = state.isProbingDetailLines,
                                selectedLineIndex = state.detailPreferredLineIndex,
                                onSelectLine = viewModel::selectDetailLine,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onPlayEpisode = viewModel::playEpisode,
                                onBack = viewModel::closeDetail,
                            )
                        } else {
                            when (state.selectedTab) {
                                NavTab.Vod -> TvHomeScreen(
                                    state = state,
                                    onSelectDoubanCategory = viewModel::selectDoubanCategory,
                                    onRefreshDouban = { viewModel.loadDoubanRecommendations() },
                                    onClickDoubanCard = viewModel::searchFromDouban,
                                    onSelectSite = viewModel::selectSite,
                                    onSelectCategory = viewModel::selectCategory,
                                    onUpdateFilter = viewModel::updateFilter,
                                    onClearFilters = viewModel::clearFilters,
                                    onLoadMoreCatalog = viewModel::loadMoreCatalog,
                                    onOpenDetail = viewModel::openDetail,
                                    onOpenSourceDrawer = { showSourceDrawer = true },
                                    onFocusAccentChange = { homeFocusAccent = it },
                                )

                                NavTab.Live -> Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    TvLiveTabScreen(
                                        onOpenTestPlayer = {
                                            viewModel.launchDirectPlayback("TV 直播播放器", "")
                                        },
                                    )
                                }

                                NavTab.Search -> TvSearchScreen(
                                    state = state,
                                    lanRemoteUrl = "$DEFAULT_TV_LAN_REMOTE_URL/remote",
                                    onQueryChange = viewModel::updateSearchQuery,
                                    onSearch = viewModel::search,
                                    onClearHistory = viewModel::clearSearchHistory,
                                    onOpenDetail = viewModel::openDetail,
                                )

                                NavTab.Mine -> TvMineScreen(
                                    state = state,
                                    onOpenDetail = viewModel::openDetail,
                                    onClearWatchHistory = viewModel::clearWatchHistory,
                                    onOpenLocalPlayer = {
                                        viewModel.launchDirectPlayback("本地视频播放器", "")
                                    },
                                )

                                NavTab.Settings -> TvSettingsScreen(
                                    state = state,
                                    lanRemoteUrl = DEFAULT_TV_LAN_REMOTE_URL,
                                    onSetHomeRecommendMode = viewModel::setHomeRecommendMode,
                                    onSetDanmakuEnabled = viewModel::setDanmakuEnabled,
                                    onRefreshCore = viewModel::refreshCoreStatus,
                                    onRunDemoResolve = { viewModel.runDemoResolvePlay() },
                                    onOpenTestPlayer = {
                                        viewModel.launchDirectPlayback("TV 调试播放器", "")
                                    },
                                    onOpenSourceDrawer = { showSourceDrawer = true },
                                )
                            }
                        }
                    }
                }
            }

            if (showSourceDrawer) {
                TvSourceDrawer(
                    state = state,
                    lanPushUrl = "$DEFAULT_TV_LAN_REMOTE_URL/push",
                    onSwitchConfig = viewModel::switchConfig,
                    onSelectSite = viewModel::selectSite,
                    onImportConfig = { viewModel.importAndActivateConfig(it) },
                    onDismiss = { showSourceDrawer = false },
                )
            }
        }
    }
}

@Composable
private fun TvTopCapsuleDock(
    selectedTab: NavTab,
    activeSiteName: String,
    activeConfigName: String,
    siteHealthy: Boolean,
    onSelectTab: (NavTab) -> Unit,
    onOpenSourceDrawer: () -> Unit,
) {
    val palette = IrisTheme.palette

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: Brand identity
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = palette.accentSoft,
                border = BorderStroke(1.dp, palette.accentLine),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(20.dp),
                )
            }
            Column {
                Text(
                    text = "Irisoptic",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                Text(
                    text = "CINEMA ATELIER · TV",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.tx3,
                )
            }
        }

        // Center: Floating Top Capsule Dock
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line2),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavTab.entries.forEach { tab ->
                    TvCapsuleDockItem(
                        label = tab.label,
                        icon = tvTabIcon(tab),
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }
        }

        // Right: Active source / site pill + Real-time system clock (HH:mm, 15s refresh)
        val isDark = palette == IrisDarkPalette
        var clockText by remember {
            mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
        }
        LaunchedEffect(Unit) {
            val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
            while (true) {
                clockText = formatter.format(Date())
                delay(15_000L)
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var sourceFocused by remember { mutableStateOf(false) }
            val sourceScale by animateFloatAsState(
                targetValue = if (sourceFocused) 1.04f else 1f,
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "tvSourcePillScale",
            )
            val sourceElevation by animateDpAsState(
                targetValue = if (sourceFocused) 12.dp else 0.dp,
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "tvSourcePillElevation",
            )
            val sourceBg by animateColorAsState(
                targetValue = if (sourceFocused) palette.bgElev2 else palette.bgElev.copy(alpha = 0.92f),
                animationSpec = tween(IrisMotionTokens.durFastMs),
                label = "tvSourcePillBg",
            )
            Surface(
                modifier = Modifier
                    .graphicsLayer { scaleX = sourceScale; scaleY = sourceScale }
                    .onFocusChanged { sourceFocused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onOpenSourceDrawer),
                shape = RoundedCornerShape(999.dp),
                color = sourceBg,
                border = BorderStroke(
                    width = if (sourceFocused) 3.dp else 1.dp,
                    color = if (sourceFocused) tvFocusRingColor(isDark) else palette.line2,
                ),
                shadowElevation = sourceElevation,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (siteHealthy) palette.ok else palette.warn),
                    )
                    Text(
                        text = "$activeSiteName · $activeConfigName",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.tx,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(156.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "源管理",
                        tint = palette.tx2,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.bgElev.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, palette.line2),
            ) {
                Text(
                    text = clockText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun TvCapsuleDockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = when {
            focused -> 1.04f
            selected -> 1.02f
            else -> 1f
        },
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvDockItemScale",
    )
    val elevation by animateDpAsState(
        targetValue = if (focused) 12.dp else 0.dp,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvDockItemElevation",
    )

    val bg by animateColorAsState(
        targetValue = when {
            selected -> palette.priBg
            focused -> palette.bgElev2
            else -> Color.Transparent
        },
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvDockItemBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            selected -> palette.priTx
            focused -> palette.tx
            else -> palette.tx2
        },
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvDockItemFg",
    )

    Surface(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = if (focused) BorderStroke(3.dp, tvFocusRingColor(isDark)) else null,
        shadowElevation = elevation,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = fg,
            )
        }
    }
}

private fun tvTabIcon(tab: NavTab): ImageVector = when (tab) {
    NavTab.Vod -> Icons.Rounded.Movie
    NavTab.Live -> Icons.Rounded.LiveTv
    NavTab.Search -> Icons.Rounded.Search
    NavTab.Mine -> Icons.Rounded.Person
    NavTab.Settings -> Icons.Rounded.Settings
}
