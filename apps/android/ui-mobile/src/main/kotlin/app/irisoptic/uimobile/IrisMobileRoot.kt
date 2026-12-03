package app.irisoptic.uimobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import app.irisoptic.designsystem.EaseApple
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.NavTab
import app.irisoptic.featurestate.TMDB_CONFIG_ID
import app.irisoptic.featurestate.TMDB_SITE_KEY
import app.irisoptic.featurestate.isUnplayableSite
import app.irisoptic.featurestate.parseTmdbItemId
import java.util.Locale
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey

@Composable
fun IrisMobileRoot(
    viewModel: IrisAppViewModel,
    onInstallApk: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSourceSheet by remember { mutableStateOf(false) }
    var showCatalog by rememberSaveable { mutableStateOf(false) }
    var mineSection by rememberSaveable { mutableStateOf(MobileMineSection.History) }
    var searchOriginTab by rememberSaveable { mutableStateOf(NavTab.Vod) }
    var searchOriginCatalog by rememberSaveable { mutableStateOf(false) }
    var pendingCastDevice by remember { mutableStateOf<FfiDlnaDevice?>(null) }
    var lastPanQrId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var detailFromSearch by rememberSaveable { mutableStateOf(false) }
    var detailSiteMatches by remember { mutableStateOf<List<SearchSiteMatch>>(emptyList()) }
    var cachedDetail by remember { mutableStateOf<FfiMediaDetail?>(null) }
    var cachedDetailSiteKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.detailSiteKey, state.detail, state.isLoadingDetail) {
        if (state.detailSiteKey != null) {
            cachedDetailSiteKey = state.detailSiteKey
            if (state.detail != null) {
                cachedDetail = state.detail
            } else if (state.isLoadingDetail) {
                cachedDetail = null
            }
        }
    }

    val localVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            viewModel.launchDirectPlayback(resolveDocumentDisplayName(context, uri), uri.toString())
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

    fun rememberSearchOrigin() {
        if (state.selectedTab == NavTab.Search) return
        searchOriginTab = state.selectedTab
        searchOriginCatalog = showCatalog
    }

    fun openDestination(tab: NavTab, catalog: Boolean = false) {
        if (tab == NavTab.Search) rememberSearchOrigin()
        showCatalog = catalog
        viewModel.selectTab(tab)
    }

    fun openDetailFrom(
        siteKey: String,
        itemId: String,
        fromSearch: Boolean = false,
        matches: List<SearchSiteMatch> = emptyList(),
    ) {
        detailFromSearch = fromSearch
        detailSiteMatches = matches
        viewModel.openDetail(siteKey, itemId)
    }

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

    val isDark = palette == IrisDarkPalette
    val theater = state.selectedTab == NavTab.Vod && !showCatalog && state.detailSiteKey == null && !state.tmdbDetailOpen
    val detailDarkHero = state.detailSiteKey != null || state.tmdbDetailOpen
    MobileStatusBar(darkIcons = showSplash || (!isDark && !theater && !detailDarkHero && state.activePlayback == null))

    Surface(modifier = modifier.fillMaxSize(), color = palette.bg) {
        val backdropAccentTint = when (state.selectedTab) {
            NavTab.Vod -> palette.accent
            NavTab.Live -> palette.ok
            NavTab.Search -> palette.info
            NavTab.Mine -> palette.warn
            NavTab.Settings -> Color.Unspecified
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            val activeTab = if (!useRail && state.selectedTab == NavTab.Settings) NavTab.Mine else state.selectedTab
            val reducedMotion = rememberReducedMotion()
            val pageOffset = with(LocalDensity.current) { 6.dp.roundToPx() }

            val settingsContent: @Composable (Boolean) -> Unit = { standalone ->
                MobileSettingsScreen(
                    state = state,
                    prefs = state.playbackPrefs,
                    onUpdatePrefs = viewModel::updatePlaybackPrefs,
                    onSetHomeRecommendMode = viewModel::setHomeRecommendMode,
                    onSaveTmdbConfig = viewModel::saveTmdbConfig,
                    onTestTmdbConnection = viewModel::testTmdbConnection,
                    onOpenSourceSheet = { showSourceSheet = true },
                    onRefreshCore = viewModel::refreshCoreStatus,
                    onExportBackup = viewModel::exportLocalBackup,
                    onRestoreBackup = viewModel::restoreLocalBackup,
                    onAddMount = viewModel::addMount,
                    onRemoveMount = viewModel::removeMount,
                    onShowMessage = ::showToast,
                    standalone = standalone,
                    onSetDarkTheme = viewModel::setDarkTheme,
                    onInstallOrUpdateSourcePack = viewModel::installOrUpdateSourcePack,
                    onCheckSourcePackUpdate = viewModel::checkSourcePackUpdate,
                    onUninstallSourcePack = viewModel::uninstallSourcePack,
                    onRefreshPanState = viewModel::refreshPanAccountsAndCapabilities,
                    onSavePanCreds = viewModel::savePanCreds,
                    onVerifyPanCreds = viewModel::verifyPanCreds,
                    onCleanupPanTemp = viewModel::cleanupPanTemp,
                    onDeletePanCreds = viewModel::deletePanCreds,
                    onStartPanQrLogin = { panId ->
                        lastPanQrId = panId
                        viewModel.startPanQrLogin(panId)
                    },
                    onCheckAppUpdate = { viewModel.checkAppUpdate(includeIgnored = true) },
                    onStartAppUpdateDownload = viewModel::startAppUpdateDownload,
                    onCancelAppUpdateDownload = viewModel::cancelAppUpdateDownload,
                    onResetAppUpdateDownload = viewModel::resetAppUpdateDownload,
                    onInstallAppUpdateApk = onInstallApk,
                    onIgnoreAppUpdateVersion = viewModel::ignoreAppUpdateVersion,
                    onSaveAppUpdateConfig = viewModel::saveAppUpdateConfig,
                )
            }

            @Composable
            fun TabBody(innerModifier: Modifier) {
                AnimatedContent(
                    modifier = innerModifier.fillMaxSize(),
                    targetState = activeTab to (activeTab == NavTab.Vod && showCatalog),
                    transitionSpec = {
                        when {
                            reducedMotion -> EnterTransition.None togetherWith ExitTransition.None
                            useRail -> (fadeIn(tween(IrisMotionTokens.durMediumMs)) +
                                slideInVertically(tween(IrisMotionTokens.durMediumMs)) { it / 28 }) togetherWith
                                fadeOut(tween(IrisMotionTokens.durFastMs))
                            else -> {
                                val enteringTheater = targetState.first == NavTab.Vod && !targetState.second
                                val duration = if (enteringTheater) IrisMotionTokens.durFastMs else 180
                                (fadeIn(IrisMotion.tween(duration)) +
                                    slideInVertically(IrisMotion.tween(duration)) { pageOffset }) togetherWith
                                    fadeOut(IrisMotion.tween(duration))
                            }
                        }
                    },
                    label = "mobileTabTransition",
                ) { (targetTab, catalog) ->
                    val isTheaterTab = targetTab == NavTab.Vod && !catalog
                    Column(if (isTheaterTab) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding()) {
                        when (targetTab) {
                            NavTab.Vod -> MobileHomeScreen(
                                state = state,
                                showCatalog = catalog,
                                onRefreshTmdbHome = viewModel::refreshTmdbHomeFeed,
                                onRefreshTmdbCatalog = viewModel::refreshTmdbCatalogHome,
                                onOpenTmdbDetailFromCard = viewModel::openTmdbDetailFromCard,
                                onSearchFromTmdb = { title ->
                                    rememberSearchOrigin()
                                    viewModel.searchFromTmdbDetail(title)
                                },
                                onOpenTmdbCatalogPreset = { catId, sort ->
                                    showCatalog = true
                                    viewModel.openTmdbCatalogPreset(catId, sort)
                                },
                                onSelectCategory = viewModel::selectCategory,
                                onUpdateFilter = viewModel::updateFilter,
                                onClearFilters = viewModel::clearFilters,
                                onLoadMoreCatalog = viewModel::loadMoreCatalog,
                                onOpenHistoryTab = { mineSection = MobileMineSection.History; openDestination(NavTab.Mine) },
                                onOpenSourceSheet = { showSourceSheet = true },
                                onOpenSettings = {
                                    mineSection = MobileMineSection.Settings
                                    openDestination(NavTab.Settings)
                                },
                                darkTheme = state.darkTheme,
                                onToggleTheme = viewModel::toggleDarkTheme,
                                onOpenSearch = { openDestination(NavTab.Search) },
                                onResumeHistory = { rec ->
                                    detailFromSearch = false
                                    detailSiteMatches = emptyList()
                                    viewModel.resumeWatchHistory(rec)
                                },
                                onToggleFavoriteHero = { card ->
                                    toggleTmdbFavorite(
                                        state = state,
                                        viewModel = viewModel,
                                        itemId = card.mediaKey.itemId,
                                        title = card.title,
                                        posterUrl = card.posterUrl,
                                        remarks = card.remarks,
                                    )
                                },
                                onOpenCatalog = { openDestination(NavTab.Vod, catalog = true) },
                            )

                            NavTab.Live -> LiveTabScreen(
                                state = state,
                                onLoadLiveChannels = viewModel::loadLiveChannels,
                                onSelectLiveGroup = viewModel::selectLiveGroup,
                                onPlayLiveChannel = viewModel::playLiveChannel,
                                onAddCustomChannel = viewModel::addCustomLiveChannel,
                                onRemoveCustomChannel = viewModel::removeCustomLiveChannel,
                                onOpenSourceSheet = { showSourceSheet = true },
                                modifier = Modifier.fillMaxSize(),
                            )

                            NavTab.Search -> MobileSearchScreen(
                                state = state,
                                onQueryChange = viewModel::updateSearchQuery,
                                onSearch = viewModel::search,
                                onClearHistory = viewModel::clearSearchHistory,
                                onOpenDetail = { siteKey, itemId -> openDetailFrom(siteKey, itemId) },
                                onOpenSourceSheet = { showSourceSheet = true },
                                onBack = if (useRail) null else ({ openDestination(searchOriginTab, searchOriginCatalog) }),
                                onOpenDetailWithMatches = { siteKey, itemId, matches ->
                                    openDetailFrom(siteKey, itemId, fromSearch = true, matches = matches)
                                },
                            )

                            NavTab.Mine -> MobileMineScreen(
                                state = state,
                                onOpenDetail = { siteKey, itemId ->
                                    if (siteKey == TMDB_SITE_KEY) {
                                        parseTmdbItemId(itemId)?.let { (mediaType, tmdbId) ->
                                            viewModel.openTmdbDetail(mediaType, tmdbId)
                                        }
                                    } else {
                                        openDetailFrom(siteKey, itemId)
                                    }
                                },
                                onResumeWatchHistory = { rec ->
                                    detailFromSearch = false
                                    detailSiteMatches = emptyList()
                                    viewModel.resumeWatchHistory(rec)
                                },
                                onDeleteWatchHistoryItem = { siteKey, itemId ->
                                    IrisHistoryThumbStore.deleteThumb(context, siteKey, itemId)
                                    viewModel.deleteWatchHistoryItem(siteKey, itemId)
                                },
                                onClearWatchHistory = {
                                    IrisHistoryThumbStore.clearAll(context)
                                    viewModel.clearWatchHistory()
                                },
                                onRemoveFavorite = viewModel::removeFavorite,
                                onPickLocalVideo = { localVideoLauncher.launch(arrayOf("video/*", "audio/*")) },
                                onAddMount = viewModel::addMount,
                                onRemoveMount = viewModel::removeMount,
                                onOpenSourceSheet = { showSourceSheet = true },
                                section = if (!useRail && state.selectedTab == NavTab.Settings) MobileMineSection.Settings else mineSection,
                                onSelectSection = { section ->
                                    mineSection = section
                                    if (state.selectedTab == NavTab.Settings) openDestination(NavTab.Mine)
                                },
                                onSetDarkTheme = viewModel::setDarkTheme,
                                settings = if (useRail) null else ({ settingsContent(false) }),
                            )

                            NavTab.Settings -> settingsContent(true)
                        }
                    }
                }
            }

            val heroBackdropActive = activeTab == NavTab.Vod && !showCatalog
            if (useRail) {
                IrisOpticBackdrop(isDark, backdropAccentTint, Modifier.fillMaxSize(), isHero = heroBackdropActive)
                Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
                    Row(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
                        NavigationRail(containerColor = palette.bgElev.copy(alpha = 0.92f), contentColor = palette.tx) {
                            Spacer(Modifier.height(12.dp))
                            (mobileDestinations + settingsDestination).forEach { destination ->
                                NavigationRailItem(
                                    selected = destination.isSelected(state.selectedTab, showCatalog),
                                    onClick = { openDestination(destination.tab, destination.catalog) },
                                    icon = { Icon(destination.icon, contentDescription = null) },
                                    label = { Text(destination.label, fontSize = 11.sp) },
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
                        TabBody(Modifier.weight(1f))
                    }
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    MobileFloatingDock(
                        destinations = mobileDestinations,
                        selectedIndex = mobileDestinations.indexOfFirst { it.isSelected(activeTab, showCatalog) },
                        onSelect = { openDestination(it.tab, it.catalog) },
                        reducedMotion = reducedMotion,
                        background = {
                            IrisOpticBackdrop(isDark, backdropAccentTint, Modifier.fillMaxSize(), isHero = heroBackdropActive)
                            TabBody(Modifier.fillMaxSize())
                        },
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
                    )
                }
            }

            if (state.activePlayback == null) {
                state.playerPanNotice?.let { notice ->
                    val panBusy = state.isResolvingEpisode ||
                        (notice.pan?.let { it in state.panBusyIds } == true)
                    MobilePanNoticeBanner(
                        notice = notice,
                        busy = panBusy,
                        onOpenSettings = {
                            mineSection = MobileMineSection.Settings
                            openDestination(NavTab.Settings)
                        },
                        onCleanup = viewModel::cleanupPanTemp,
                        onRetry = { viewModel.dismissPanNotice() },
                        onDismiss = viewModel::dismissPanNotice,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .widthIn(max = 540.dp),
                    )
                }
            }
        }

        if (showSourceSheet) {
            MobileSourceSheet(
                state = state,
                onToggleSiteEnabled = viewModel::setSiteEnabled,
                onSwitchConfig = viewModel::switchConfig,
                onPreviewConfig = viewModel::previewConfig,
                onImportConfig = { viewModel.importAndActivateConfig(it) },
                onDismiss = { showSourceSheet = false },
                onBenchmarkSites = viewModel::benchmarkAllSites,
            )
        }

        MobilePanQrDialog(
            state = state,
            fallbackPanId = lastPanQrId,
            onStartQrLogin = { panId ->
                lastPanQrId = panId
                viewModel.startPanQrLogin(panId)
            },
            onDismiss = viewModel::dismissPanQrDialog,
        )

        MobileMandatoryUpdateDialog(
            state = state,
            onStartDownload = viewModel::startAppUpdateDownload,
            onCancelDownload = viewModel::cancelAppUpdateDownload,
            onInstallApk = onInstallApk,
        )

        val detailReducedMotion = rememberReducedMotion()
        val detailSlideSpec = tween<IntOffset>(220, easing = EaseApple)
        val detailFadeSpec = tween<Float>(220, easing = EaseApple)
        androidx.compose.animation.AnimatedVisibility(
            visible = state.tmdbDetailOpen,
            enter = if (detailReducedMotion) EnterTransition.None else fadeIn(detailFadeSpec) + slideInHorizontally(detailSlideSpec) { (it * 0.18f).roundToInt() },
            exit = if (detailReducedMotion) ExitTransition.None else fadeOut(detailFadeSpec) + slideOutHorizontally(detailSlideSpec) { (it * 0.18f).roundToInt() },
            modifier = Modifier.fillMaxSize(),
        ) {
            MobileTmdbDetailScreen(
                state = state,
                onBack = { viewModel.goBackOrCloseTmdbDetail() },
                onCloseAll = viewModel::closeTmdbDetail,
                onOpenSettings = {
                    viewModel.closeTmdbDetail()
                    mineSection = MobileMineSection.Settings
                    openDestination(NavTab.Settings)
                },
                onSearchTitle = { query ->
                    rememberSearchOrigin()
                    viewModel.searchFromTmdbDetail(query)
                },
                onSelectSeason = viewModel::selectTmdbSeason,
                onOpenTmdbCard = viewModel::openTmdbDetailFromCard,
                onToggleFavorite = { detail ->
                    toggleTmdbFavorite(
                        state = state,
                        viewModel = viewModel,
                        itemId = detail.itemId,
                        title = detail.title,
                        posterUrl = detail.posterUrl,
                        remarks = detail.voteAverage.takeIf { it > 0.0 }?.let { String.format(Locale.US, "TMDB %.1f", it) },
                    )
                },
                onShowMessage = ::showToast,
                modifier = Modifier.fillMaxSize(),
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = state.detailSiteKey != null,
            enter = if (detailReducedMotion) EnterTransition.None else fadeIn(detailFadeSpec) + slideInHorizontally(detailSlideSpec) { (it * 0.18f).roundToInt() },
            exit = if (detailReducedMotion) ExitTransition.None else fadeOut(detailFadeSpec) + slideOutHorizontally(detailSlideSpec) { (it * 0.18f).roundToInt() },
            modifier = Modifier.fillMaxSize(),
        ) {
            val activeNotice = state.detailPanNotice ?: state.playerPanNotice
            val detailPanBusy = state.isLoadingDetail || state.isResolvingEpisode ||
                (activeNotice?.pan?.let { it in state.panBusyIds } == true)
            val displayDetail = state.detail ?: if (state.detailSiteKey == null) cachedDetail else null
            val displaySiteKey = state.detailSiteKey ?: cachedDetailSiteKey
            val detailSiteUnplayable = remember(displaySiteKey, state.activeSites) {
                displaySiteKey?.let { key ->
                    state.activeSites.firstOrNull { it.key == key }?.isUnplayableSite() == true
                } == true
            }
            MobileTitleDetailPage(
                detail = displayDetail,
                currentSiteKey = displaySiteKey,
                siteUnplayable = detailSiteUnplayable,
                isLoading = state.isLoadingDetail,
                error = state.detailError,
                isFavorite = state.detailIsFavorite,
                isResolvingEpisode = state.isResolvingEpisode,
                fromSearch = detailFromSearch,
                siteMatches = detailSiteMatches,
                onSwitchSite = { siteKey, itemId -> viewModel.openDetail(siteKey, itemId) },
                onOpenMultiSite = if (!detailFromSearch) {
                    { title ->
                        viewModel.closeDetail()
                        rememberSearchOrigin()
                        viewModel.searchFromTmdbDetail(title)
                    }
                } else null,
                onBack = viewModel::closeDetail,
                onToggleFavorite = viewModel::toggleFavorite,
                onPlayEpisode = viewModel::playEpisode,
                lineProbeMap = state.detailLineProbeMap,
                isProbingLines = state.isProbingDetailLines,
                selectedLineIndex = state.detailPreferredLineIndex,
                onSelectLine = viewModel::selectDetailLine,
                watchHistory = state.watchHistory,
                onReprobeLines = viewModel::reprobeActiveLines,
                castDevices = state.castDevices,
                isDiscoveringCast = state.castDiscovering,
                onDiscoverCastDevices = viewModel::discoverCastDevices,
                onCastEpisode = { device, line, episode ->
                    val targetDetail = displayDetail ?: return@MobileTitleDetailPage
                    pendingCastDevice = device
                    viewModel.playEpisode(targetDetail, line, episode)
                },
                panNotice = activeNotice,
                panBusy = detailPanBusy,
                onOpenPanSettings = {
                    viewModel.closeDetail()
                    mineSection = MobileMineSection.Settings
                    openDestination(NavTab.Settings)
                },
                onCleanupPanTemp = viewModel::cleanupPanTemp,
                onRetryPanNotice = if (state.detailPanNotice != null) {
                    {
                        val targetDetail = displayDetail
                        if (targetDetail != null) {
                            viewModel.openDetail(targetDetail.mediaKey.siteKey, targetDetail.mediaKey.itemId)
                        } else {
                            viewModel.dismissPanNotice()
                        }
                    }
                } else null,
                onDismissPanNotice = viewModel::dismissPanNotice,
                modifier = Modifier.fillMaxSize(),
            )
        }

        state.activePlayback?.let { req ->
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MobileTestPlayerScreen(
                    onBack = viewModel::closePlayback,
                    initialUrl = req.url.ifBlank { null },
                    initialTitle = req.title,
                    autoPlay = req.url.isNotBlank(),
                    initialHeaders = req.headers,
                    initialStartPositionMs = req.startPositionMs,
                    effectiveStartMs = req.effectiveStartMs,
                    playbackRequestId = req.requestId,
                    isLive = req.isLive,
                    historySiteKey = req.siteKey,
                    historyItemId = req.itemId,
                    skipIntroMs = req.skipIntroMs,
                    skipOutroMs = req.skipOutroMs,
                    playbackPrefs = state.playbackPrefs,
                    onUpdatePlaybackPrefs = viewModel::updatePlaybackPrefs,
                    onReportProgress = viewModel::reportPlaybackProgress,
                    onSaveSkipIntroOutro = viewModel::saveSkipIntroOutro,
                    onShouldSkipOutro = viewModel::shouldSkipOutro,
                    onPlayNextEpisode = viewModel::playNextEpisode,
                    onReprobeLines = viewModel::reprobeActiveLines,
                    isProbingLines = state.isProbingDetailLines,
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
                    candidateId = req.candidateId,
                    onPlaybackStarted = viewModel::reportPlaybackStarted,
                    castState = state,
                    onDiscoverCastDevices = viewModel::discoverCastDevices,
                    onCastCurrent = viewModel::castCurrent,
                    qualityOptions = state.visiblePlayerQualityOptions,
                    activeQualityIndex = state.activePlayerQualityIndex,
                    activeQualityLabel = state.activePlayerQualityLabel,
                    adaptiveSingleStream = state.isAdaptiveSingleQualityStream,
                    onSelectQuality = viewModel::selectPlayerQuality,
                )
                state.playerPanNotice?.let { notice ->
                    val panBusy = state.isResolvingEpisode ||
                        (notice.pan?.let { it in state.panBusyIds } == true)
                    MobilePanNoticeBanner(
                        notice = notice,
                        busy = panBusy,
                        onOpenSettings = {
                            viewModel.closePlayback()
                            viewModel.closeDetail()
                            mineSection = MobileMineSection.Settings
                            openDestination(NavTab.Settings)
                        },
                        onCleanup = viewModel::cleanupPanTemp,
                        onRetry = {
                            val activeLine = state.activePlayerLines.getOrNull(state.activePlayerLineIndex)
                            if (activeLine != null) {
                                val epIdx = activeLine.episodes
                                    .indexOfFirst { it.name == state.activePlayerEpisodeName }
                                    .takeIf { it >= 0 } ?: 0
                                viewModel.switchPlayerLineAndEpisode(state.activePlayerLineIndex, epIdx)
                            } else {
                                viewModel.dismissPanNotice()
                            }
                        },
                        onDismiss = viewModel::dismissPanNotice,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                            .widthIn(max = 540.dp),
                    )
                }
            }
        }

        if (showSplash) {
            val homeReady = state.coreReady && when (state.homeRecommendMode) {
                IrisUiState.HOME_MODE_TMDB ->
                    state.tmdbMissingKey ||
                        !state.tmdbConfig.isConfigured ||
                        (!state.tmdbHomeLoading && (!state.tmdbHomeFeed.isEmpty || state.tmdbHomeError != null))
                else -> true
            }
            MobileSplashScreen(
                homeReady = homeReady,
                onFinished = { showSplash = false },
            )
        }
    }
}

private fun toggleTmdbFavorite(
    state: IrisUiState,
    viewModel: IrisAppViewModel,
    itemId: String,
    title: String,
    posterUrl: String?,
    remarks: String?,
) {
    val existing = state.favorites.firstOrNull {
        it.mediaKey.siteKey == TMDB_SITE_KEY && it.mediaKey.itemId == itemId
    }
    if (existing != null) {
        viewModel.removeFavorite(existing.mediaKey)
    } else if (!state.detailIsFavorite) {
        viewModel.toggleFavorite(
            FfiMediaDetail(
                mediaKey = FfiMediaKey(TMDB_CONFIG_ID, TMDB_SITE_KEY, itemId),
                title = title,
                posterUrl = posterUrl,
                remarks = remarks,
                year = null,
                area = null,
                actors = null,
                director = null,
                description = null,
                lines = emptyList(),
            ),
        )
    }
}

private fun resolveDocumentDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull()
    return queried?.trim()?.takeIf { it.isNotEmpty() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "本地视频"
}

@Composable
private fun MobileStatusBar(darkIcons: Boolean) {
    val view = LocalView.current
    val activity = remember(view) {
        generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>()
            .firstOrNull()
    }
    LaunchedEffect(activity, view, darkIcons) {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkIcons
        }
    }
}

private val mobileDestinations = listOf(
    MobileDestination(NavTab.Vod, "首页", Icons.Rounded.Explore),
    MobileDestination(NavTab.Vod, "片库", Icons.Rounded.Movie, catalog = true),
    MobileDestination(NavTab.Live, "直播", Icons.Rounded.Radio),
    MobileDestination(NavTab.Search, "检索", Icons.Rounded.Search),
    MobileDestination(NavTab.Mine, "我的", Icons.Rounded.Person),
)
private val settingsDestination = MobileDestination(NavTab.Settings, "设置", Icons.Rounded.Settings)
