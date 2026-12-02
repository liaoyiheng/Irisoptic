package app.irisoptic.uitv

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisCrossfadeBackdrop
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisStageVeil
import app.irisoptic.designsystem.IrisStageVeilVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.LocalIrisPalette
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.NavTab
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiMediaCard

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun IrisTvRoot(
    viewModel: IrisAppViewModel,
    onInstallApk: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSourceDrawer by rememberSaveable { mutableStateOf(false) }
    var showCatalog by rememberSaveable { mutableStateOf(false) }
    var showConnect by rememberSaveable { mutableStateOf(false) }
    var mineSection by rememberSaveable { mutableStateOf(TvMineSection.Library) }
    var searchOriginTab by rememberSaveable { mutableStateOf(NavTab.Vod) }
    var searchOriginCatalog by rememberSaveable { mutableStateOf(false) }
    var searchOriginConnect by rememberSaveable { mutableStateOf(false) }
    var searchOriginMineSection by rememberSaveable { mutableStateOf(TvMineSection.Library) }
    var lastDetailSiteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var lastDetailItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailFromSearch by rememberSaveable { mutableStateOf(false) }
    var detailSearchAnchorTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var settingsJumpToAccountsTick by rememberSaveable { mutableIntStateOf(0) }
    var settingsJumpToSourcesTick by rememberSaveable { mutableIntStateOf(0) }
    var localFileNotice by remember { mutableStateOf<String?>(null) }
    var pendingCastDevice by remember { mutableStateOf<FfiDlnaDevice?>(null) }

    val browseState = rememberSaveableStateHolder()
    val browseFocus = remember { FocusRequester() }
    val sourceFocus = remember { FocusRequester() }
    var restoreDetailFocus by remember { mutableStateOf(false) }
    val detailOpen = state.detailSiteKey != null
    val tmdbDetailOpen = state.tmdbDetailOpen
    val playing = state.activePlayback != null
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    val localVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            localFileNotice = null
            viewModel.launchDirectPlayback(resolveTvDocumentDisplayName(context, uri), uri.toString())
        }
    }

    fun openLocalVideoPicker() {
        runCatching {
            localVideoLauncher.launch(arrayOf("video/*", "audio/*"))
        }.onFailure {
            localFileNotice = "当前设备未安装系统文件管理器，无法打开本地视频。"
        }
    }

    LaunchedEffect(state.activePlayback?.requestId, state.activePlayback?.url, state.isResolvingEpisode, pendingCastDevice) {
        val targetDevice = pendingCastDevice ?: return@LaunchedEffect
        val playback = state.activePlayback
        if (playback != null && playback.url.isNotBlank()) {
            pendingCastDevice = null
            viewModel.castCurrent(targetDevice, playback.url)
        } else if (!state.isResolvingEpisode) {
            pendingCastDevice = null
        }
    }

    fun enterSearch() {
        if (state.selectedTab != NavTab.Search || showConnect) {
            searchOriginTab = state.selectedTab
            searchOriginCatalog = showCatalog
            searchOriginConnect = showConnect
            searchOriginMineSection = mineSection
        }
        showConnect = false
        viewModel.selectTab(NavTab.Search)
    }

    fun leaveSearch() {
        showConnect = searchOriginConnect
        showCatalog = searchOriginCatalog
        mineSection = searchOriginMineSection
        if (!searchOriginConnect) viewModel.selectTab(searchOriginTab)
    }

    fun openDetail(siteKey: String, itemId: String) {
        val fromSearchNow = !showConnect && state.selectedTab == NavTab.Search
        detailFromSearch = fromSearchNow
        detailSearchAnchorTitle = if (fromSearchNow) {
            state.searchResults
                .firstOrNull { it.siteKey == siteKey }
                ?.items
                ?.firstOrNull { it.mediaKey.itemId == itemId }
                ?.title
        } else {
            null
        }
        lastDetailSiteKey = siteKey
        lastDetailItemId = itemId
        restoreDetailFocus = browseFocus.saveFocusedChild()
        viewModel.openDetail(siteKey, itemId)
    }

    LaunchedEffect(detailOpen) {
        if (!detailOpen) {
            detailFromSearch = false
            detailSearchAnchorTitle = null
        }
    }

    fun openTmdbDetailFromCard(card: FfiMediaCard) {
        if (!tmdbDetailOpen) {
            restoreDetailFocus = browseFocus.saveFocusedChild()
        }
        viewModel.openTmdbDetailFromCard(card)
    }

    fun searchFromTmdb(query: String) {
        restoreDetailFocus = false
        enterSearch()
        viewModel.searchFromTmdbDetail(query)
    }

    fun openPanSettings() {
        viewModel.dismissPanNotice()
        if (playing) viewModel.closePlayback()
        if (detailOpen) viewModel.closeDetail()
        if (tmdbDetailOpen) viewModel.closeTmdbDetail()
        restoreDetailFocus = false
        showSourceDrawer = false
        showConnect = false
        showCatalog = false
        settingsJumpToAccountsTick += 1
        viewModel.selectTab(NavTab.Settings)
    }

    fun openTmdbSettings() {
        viewModel.dismissPanNotice()
        if (playing) viewModel.closePlayback()
        if (detailOpen) viewModel.closeDetail()
        if (tmdbDetailOpen) viewModel.closeTmdbDetail()
        restoreDetailFocus = false
        showSourceDrawer = false
        showConnect = false
        showCatalog = false
        settingsJumpToSourcesTick += 1
        viewModel.selectTab(NavTab.Settings)
    }

    LaunchedEffect(detailOpen, tmdbDetailOpen, playing, showSourceDrawer, windowFocused) {
        if (restoreDetailFocus && !detailOpen && !tmdbDetailOpen && !playing && !showSourceDrawer && windowFocused) {
            if (!browseFocus.restoreFocusedChild()) runCatching { sourceFocus.requestFocus() }
            restoreDetailFocus = false
        }
    }

    BackHandler(enabled = playing || (!detailOpen && !tmdbDetailOpen && !showSourceDrawer && (state.selectedTab == NavTab.Search || showConnect))) {
        when {
            playing -> viewModel.closePlayback()
            showConnect -> {
                showConnect = false
                showCatalog = false
                viewModel.selectTab(NavTab.Vod)
            }
            else -> leaveSearch()
        }
    }

    val homeReady = remember(
        state.coreReady,
        state.homeRecommendMode,
        state.tmdbHomeLoading,
        state.tmdbHomeFeed,
        state.tmdbHomeError,
        state.tmdbMissingKey,
    ) { isTvHomeReady(state) }

    Box(modifier = modifier.fillMaxSize()) {
        IrisTheme(darkTheme = true) {
            Surface(modifier = Modifier.fillMaxSize(), color = IrisTheme.palette.bg) {
            if (playing) {
                TvRootPlayback(state, viewModel, onOpenPanSettings = ::openPanSettings)
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties {
                            enter = { if (detailOpen || tmdbDetailOpen) FocusRequester.Cancel else FocusRequester.Default }
                        },
                ) {
                    browseState.SaveableStateProvider("tv-browse") {
                        TvBrowseStage(
                            state = state,
                            viewModel = viewModel,
                            showCatalog = showCatalog,
                            showConnect = showConnect,
                            mineSection = mineSection,
                            showSourceDrawer = showSourceDrawer,
                            settingsJumpToAccountsTick = settingsJumpToAccountsTick,
                            settingsJumpToSourcesTick = settingsJumpToSourcesTick,
                            localNotice = localFileNotice,
                            onDismissLocalNotice = { localFileNotice = null },
                            browseFocus = browseFocus,
                            sourceFocus = sourceFocus,
                            onSelectDestination = { destination ->
                                showConnect = destination.isConnect
                                destination.mineSection?.let { mineSection = it }
                                destination.tab?.let { tab ->
                                    if (tab == NavTab.Vod) showCatalog = destination.showCatalog
                                    viewModel.selectTab(tab)
                                }
                            },
                            onOpenSearch = ::enterSearch,
                            onSourceDrawerChange = { showSourceDrawer = it },
                            onOpenTmdbDetail = ::openTmdbDetailFromCard,
                            onSearchFromTmdb = ::searchFromTmdb,
                            onOpenTmdbSettings = ::openTmdbSettings,
                            onOpenCatalog = {
                                showConnect = false
                                showCatalog = true
                                viewModel.selectTab(NavTab.Vod)
                            },
                            onBackFromSearch = ::leaveSearch,
                            onOpenDetail = ::openDetail,
                            onOpenLocalPlayer = ::openLocalVideoPicker,
                            onInstallApk = onInstallApk,
                        )
                    }
                }
                if (tmdbDetailOpen && !detailOpen) {
                    TvTmdbDetailScreen(
                        state = state,
                        onSelectSeason = viewModel::selectTmdbSeason,
                        onOpenCard = ::openTmdbDetailFromCard,
                        onSearchQuery = ::searchFromTmdb,
                        onOpenTmdbSettings = ::openTmdbSettings,
                        onBack = { viewModel.goBackOrCloseTmdbDetail() },
                    )
                }
                if (detailOpen) {
                    TvRootDetail(
                        state = state,
                        viewModel = viewModel,
                        fallbackSiteKey = lastDetailSiteKey,
                        fallbackItemId = lastDetailItemId,
                        fromSearch = detailFromSearch,
                        searchAnchorTitle = detailSearchAnchorTitle,
                        onSelectSiteMatch = { nextSiteKey, nextItemId ->
                            lastDetailSiteKey = nextSiteKey
                            lastDetailItemId = nextItemId
                            viewModel.openDetail(nextSiteKey, nextItemId)
                        },
                        onRequestCastEpisode = { device, line, episode ->
                            val detail = state.detail ?: return@TvRootDetail
                            pendingCastDevice = device
                            viewModel.playEpisode(detail, line, episode)
                        },
                        onOpenPanSettings = ::openPanSettings,
                    )
                }
            }
            TvMandatoryUpdateModal(
                state = state,
                onStartDownload = viewModel::startAppUpdateDownload,
                onCancelDownload = viewModel::cancelAppUpdateDownload,
                onInstallApk = onInstallApk,
            )
            }
        }
        if (showSplash) {
            TvSplashScreen(
                homeReady = homeReady,
                onFinished = { showSplash = false },
            )
        }
    }
}

private fun isTvHomeReady(state: IrisUiState): Boolean {
    if (!state.coreReady) return false
    return when (state.homeRecommendMode) {
        IrisUiState.HOME_MODE_TMDB ->
            !state.tmdbHomeLoading && (!state.tmdbHomeFeed.isEmpty || state.tmdbHomeError != null || state.tmdbMissingKey)
        else -> true
    }
}

@Composable
private fun TvBrowseStage(
    state: IrisUiState,
    viewModel: IrisAppViewModel,
    showCatalog: Boolean,
    showConnect: Boolean,
    mineSection: TvMineSection,
    showSourceDrawer: Boolean,
    settingsJumpToAccountsTick: Int,
    settingsJumpToSourcesTick: Int,
    localNotice: String?,
    onDismissLocalNotice: () -> Unit,
    browseFocus: FocusRequester,
    sourceFocus: FocusRequester,
    onSelectDestination: (TvNavDestination) -> Unit,
    onOpenSearch: () -> Unit,
    onSourceDrawerChange: (Boolean) -> Unit,
    onOpenTmdbDetail: (FfiMediaCard) -> Unit,
    onSearchFromTmdb: (String) -> Unit,
    onOpenTmdbSettings: () -> Unit,
    onOpenCatalog: () -> Unit,
    onBackFromSearch: () -> Unit,
    onOpenDetail: (String, String) -> Unit,
    onOpenLocalPlayer: () -> Unit,
    onInstallApk: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    val cinemaHome = !showConnect && state.selectedTab == NavTab.Vod && !showCatalog
    val liveCinema = !showConnect && state.selectedTab == NavTab.Live
    val cinemaScene = cinemaHome || liveCinema
    val homeState = rememberSaveableStateHolder()
    var homeArtwork by remember { mutableStateOf<Pair<String?, String>?>(null) }
    var liveChannelTitle by remember { mutableStateOf<String?>(null) }
    var restoreSourceFocus by remember { mutableStateOf(false) }

    LaunchedEffect(showSourceDrawer) {
        if (!showSourceDrawer && restoreSourceFocus) {
            runCatching { sourceFocus.requestFocus() }
            restoreSourceFocus = false
        }
    }

    val stageSrc = if (liveCinema) null else homeArtwork?.first?.takeIf(String::isNotBlank)
    val stageHue = when {
        liveCinema -> tvArchivalAccentColor((liveChannelTitle ?: "直播剧场").hashCode())
        homeArtwork != null -> tvArchivalAccentColor(homeArtwork!!.second.hashCode())
        showConnect -> palette.info
        state.selectedTab == NavTab.Search -> palette.info
        state.selectedTab == NavTab.Mine -> palette.warn
        state.selectedTab == NavTab.Vod -> palette.accent
        else -> Color.Transparent
    }

    Box(Modifier.fillMaxSize().background(if (cinemaScene) Color(0xFF08090EL) else palette.bg)) {
        IrisCrossfadeBackdrop(
            src = stageSrc,
            ambientHue = stageHue,
            blurStage = !cinemaScene,
            kenBurns = cinemaScene,
            modifier = Modifier.matchParentSize(),
        )
        IrisStageVeil(
            variant = if (cinemaScene) IrisStageVeilVariant.CinemaTv else IrisStageVeilVariant.Workspace,
            dark = cinemaScene || isDark,
            modifier = Modifier.matchParentSize(),
        )
        TvCrystalBrandWatermark(
            cinemaScene = cinemaScene,
            isDark = isDark,
            modifier = Modifier.matchParentSize(),
        )

        Column(
            modifier = Modifier.fillMaxSize().focusRequester(browseFocus).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(if (cinemaScene) 8.dp else 12.dp),
        ) {
            val enabledSites = remember(state.activeSites) { state.activeSites.filter { it.enabled } }
            val activeSiteSummary = state.activeConfig?.name?.takeIf(String::isNotBlank)
                ?.let { "$it · ${enabledSites.size}站" }
                ?: if (state.activeSites.isEmpty()) "多仓站源" else "已启用 ${enabledSites.size} 站"
            val fastestLatencyMs = remember(enabledSites, state.siteLatenciesMs) {
                enabledSites.mapNotNull { state.siteLatenciesMs[it.key]?.takeIf { ms -> ms >= 0L } }.minOrNull()
            }
            val siteHealthy = state.coreReady && enabledSites.isNotEmpty()
            TvTopCapsuleDock(
                selectedTab = state.selectedTab,
                showCatalog = showCatalog,
                mineSection = mineSection,
                showConnect = showConnect,
                cinema = cinemaScene,
                activeSiteName = activeSiteSummary,
                activeSiteLatencyMs = fastestLatencyMs,
                siteHealthy = siteHealthy,
                sourceFocus = sourceFocus,
                onSelectDestination = onSelectDestination,
                onOpenSearch = onOpenSearch,
                onOpenSourceDrawer = {
                    restoreSourceFocus = true
                    onSourceDrawerChange(true)
                },
            )

            (localNotice ?: state.statusMessage)?.let { msg ->
                TvRootStatus(
                    message = msg,
                    cinema = cinemaScene,
                    onDismiss = {
                        if (localNotice != null) onDismissLocalNotice() else viewModel.clearStatusMessage()
                    },
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (cinemaHome) {
                    homeState.SaveableStateProvider("tv-home") {
                        TvHomeScreen(
                            state = state,
                            onRefreshTmdbHome = viewModel::refreshTmdbHomeFeed,
                            onOpenTmdbDetail = onOpenTmdbDetail,
                            onSearchFromTmdb = onSearchFromTmdb,
                            onOpenTmdbSettings = onOpenTmdbSettings,
                            onOpenSourceDrawer = { onSourceDrawerChange(true) },
                            onOpenCatalog = onOpenCatalog,
                            showSourceDrawer = showSourceDrawer,
                            onArtworkChange = { homeArtwork = it },
                            onResumeHistory = viewModel::resumeWatchHistory,
                        )
                    }
                } else {
                    TvWorkspace(
                        state = state,
                        viewModel = viewModel,
                        showConnect = showConnect,
                        mineSection = mineSection,
                        onOpenDetail = onOpenDetail,
                        onOpenTmdbDetail = onOpenTmdbDetail,
                        onOpenTmdbSettings = onOpenTmdbSettings,
                        onBackFromSearch = onBackFromSearch,
                        onOpenSourceDrawer = { onSourceDrawerChange(true) },
                        onOpenLocalPlayer = onOpenLocalPlayer,
                        onInstallApk = onInstallApk,
                        settingsJumpToAccountsTick = settingsJumpToAccountsTick,
                        settingsJumpToSourcesTick = settingsJumpToSourcesTick,
                        onActiveLiveChannelChange = { liveChannelTitle = it },
                    )
                }
            }
        }

        if (showSourceDrawer) {
            TvSourceDrawer(
                state = state,
                onSwitchConfig = viewModel::switchConfig,
                onToggleSiteEnabled = viewModel::setSiteEnabled,
                onBenchmarkSites = viewModel::benchmarkAllSites,
                onImportConfig = { viewModel.importAndActivateConfig(it) },
                onDismiss = { onSourceDrawerChange(false) },
            )
        }
    }
}

@Composable
private fun TvCrystalBrandWatermark(
    cinemaScene: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val useDarkCrystal = cinemaScene || isDark
    val blendMode = if (useDarkCrystal) BlendMode.Screen else BlendMode.Multiply
    Box(
        modifier = modifier.drawWithContent {
            if (size.width <= 0f || size.height <= 0f) return@drawWithContent
            val layerPaint = Paint().apply { this.blendMode = blendMode }
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(Offset.Zero, size), layerPaint)
                drawContent()
                canvas.restore()
            }
        },
    ) {
        CompositionLocalProvider(
            LocalIrisPalette provides palette.copy(
                bg = if (useDarkCrystal) Color.Black else Color.White,
            ),
        ) {
            IrisOpticBackdrop(
                darkMode = useDarkCrystal,
                accentTint = Color.Unspecified,
                isHero = cinemaScene,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
