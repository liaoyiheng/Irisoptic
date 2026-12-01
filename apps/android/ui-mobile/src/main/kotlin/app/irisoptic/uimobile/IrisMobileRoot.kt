package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.NavTab
import kotlinx.coroutines.launch

@Composable
fun IrisMobileRoot(
    viewModel: IrisAppViewModel,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSourceSheet by remember { mutableStateOf(false) }
    var playbackPrefs by remember { mutableStateOf(MobilePlaybackPrefs()) }

    fun showToast(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val currentSiteName = state.selectedSite?.name ?: "未选站点"
    val currentRepoName = state.activeConfig?.name ?: "未导入配置"
    val siteHealthy = state.coreReady && state.selectedSite?.enabled == true

    Surface(
        modifier = modifier.fillMaxSize(),
        color = palette.bg,
    ) {
        // Real Player overlay
        state.activePlayback?.let { req ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.bg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                MobileTestPlayerScreen(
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

        // Real Detail overlay
        if (state.detailSiteKey != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                MobileDetailScreen(
                    detail = state.detail,
                    isLoading = state.isLoadingDetail,
                    error = state.detailError,
                    isFavorite = state.detailIsFavorite,
                    isResolvingEpisode = state.isResolvingEpisode,
                    lineProbeMap = state.detailLineProbeMap,
                    isProbingLines = state.isProbingDetailLines,
                    selectedLineIndex = state.detailPreferredLineIndex,
                    onSelectLine = viewModel::selectDetailLine,
                    onBack = viewModel::closeDetail,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onPlayEpisode = viewModel::playEpisode,
                )
            }
            return@Surface
        }

        val isDark = palette == IrisDarkPalette
        val backdropAccentTint = when (state.selectedTab) {
            NavTab.Vod -> palette.accent
            NavTab.Live -> palette.ok
            NavTab.Search -> palette.info
            NavTab.Mine -> palette.warn
            NavTab.Settings -> Color.Unspecified
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            IrisOpticBackdrop(
                darkMode = isDark,
                accentTint = backdropAccentTint,
                modifier = Modifier.fillMaxSize(),
            )

            @Composable
            fun TabBody(innerModifier: Modifier) {
                Column(modifier = innerModifier.fillMaxSize()) {
                    MobileTopBar(
                        currentSiteName = currentSiteName,
                        currentRepoName = currentRepoName,
                        siteHealthy = siteHealthy,
                        onOpenSourceSheet = { showSourceSheet = true },
                        onOpenSearch = { viewModel.selectTab(NavTab.Search) },
                    )
                    HorizontalDivider(thickness = 1.dp, color = palette.line)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        AnimatedContent(
                            targetState = state.selectedTab,
                            transitionSpec = {
                                (fadeIn(tween(IrisMotionTokens.durMediumMs)) +
                                    slideInVertically(tween(IrisMotionTokens.durMediumMs)) { it / 28 }) togetherWith
                                    fadeOut(tween(IrisMotionTokens.durFastMs))
                            },
                            label = "mobileTabTransition",
                        ) { targetTab ->
                            when (targetTab) {
                                NavTab.Vod -> MobileHomeScreen(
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
                                    onOpenHistoryTab = { viewModel.selectTab(NavTab.Mine) },
                                    onOpenSourceSheet = { showSourceSheet = true },
                                )

                                NavTab.Live -> Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .padding(bottom = 96.dp),
                                ) {
                                    LiveTabScreen(
                                        onOpenTestPlayer = {
                                            viewModel.launchDirectPlayback("直播频道播放器", "")
                                        },
                                    )
                                }

                                NavTab.Search -> MobileSearchScreen(
                                    state = state,
                                    onQueryChange = viewModel::updateSearchQuery,
                                    onSearch = viewModel::search,
                                    onClearHistory = viewModel::clearSearchHistory,
                                    onOpenDetail = viewModel::openDetail,
                                    onOpenSourceSheet = { showSourceSheet = true },
                                )

                                NavTab.Mine -> MobileMineScreen(
                                    state = state,
                                    onOpenDetail = viewModel::openDetail,
                                    onClearWatchHistory = viewModel::clearWatchHistory,
                                    onRemoveFavorite = viewModel::removeFavorite,
                                    onOpenLocalPlayer = {
                                        viewModel.launchDirectPlayback("本地视频播放器", "")
                                    },
                                )

                                NavTab.Settings -> MobileSettingsScreen(
                                    state = state,
                                    prefs = playbackPrefs.copy(danmakuEnabled = state.danmakuEnabled),
                                    onUpdatePrefs = { updated ->
                                        playbackPrefs = updated
                                        if (updated.danmakuEnabled != state.danmakuEnabled) {
                                            viewModel.setDanmakuEnabled(updated.danmakuEnabled)
                                        }
                                    },
                                    onSetHomeRecommendMode = viewModel::setHomeRecommendMode,
                                    onOpenSourceSheet = { showSourceSheet = true },
                                    onRefreshCore = viewModel::refreshCoreStatus,
                                    onRunDemoResolve = { viewModel.runDemoResolvePlay() },
                                    onShowMessage = ::showToast,
                                )
                            }
                        }
                    }
                }
            }

            if (useRail) {
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        NavigationRail(
                            containerColor = palette.bgElev.copy(alpha = 0.92f),
                            contentColor = palette.tx,
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            NavTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = state.selectedTab == tab,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                    label = { Text(tab.label, fontSize = 11.sp) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = palette.priTx,
                                        selectedTextColor = palette.tx,
                                        indicatorColor = palette.priBg,
                                        unselectedIconColor = palette.tx3,
                                        unselectedTextColor = palette.tx3,
                                    ),
                                )
                            }
                        }
                        VerticalDivider(thickness = 1.dp, color = palette.line)
                        TabBody(innerModifier = Modifier.weight(1f))
                    }
                }
            } else {
                // Cinema Atelier Phone layout: full-bleed matte body + floating bottom island dock
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                ) {
                    TabBody(innerModifier = Modifier.fillMaxSize())

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
                    )

                    // Floating Island Navigation Dock
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = palette.bgElev.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, palette.line2),
                        shadowElevation = 12.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NavTab.entries.forEach { tab ->
                                MobileFloatingDockItem(
                                    tab = tab,
                                    selected = state.selectedTab == tab,
                                    onClick = { viewModel.selectTab(tab) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSourceSheet) {
            MobileSourceSheet(
                state = state,
                onSelectSite = viewModel::selectSite,
                onToggleSiteEnabled = viewModel::setSiteEnabled,
                onSwitchConfig = viewModel::switchConfig,
                onPreviewConfig = viewModel::previewConfig,
                onImportConfig = { viewModel.importAndActivateConfig(it) },
                onDismiss = { showSourceSheet = false },
            )
        }
    }
}

@Composable
private fun MobileFloatingDockItem(
    tab: NavTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = if (selected) palette.priBg else Color.Transparent,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "mobileDockItemBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) palette.priTx else palette.tx3,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "mobileDockItemFg",
    )
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.94f
            selected -> 1.03f
            else -> 1f
        },
        animationSpec = tween(if (pressed) IrisMotionTokens.durPressMs else IrisMotionTokens.durFastMs),
        label = "mobileDockItemScale",
    )

    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = tabIcon(tab),
            contentDescription = tab.label,
            tint = contentColor,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = tab.label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = contentColor,
        )
    }
}

private fun tabIcon(tab: NavTab): ImageVector = when (tab) {
    NavTab.Vod -> Icons.Rounded.Movie
    NavTab.Live -> Icons.Rounded.LiveTv
    NavTab.Search -> Icons.Rounded.Search
    NavTab.Mine -> Icons.Rounded.Person
    NavTab.Settings -> Icons.Rounded.Settings
}
