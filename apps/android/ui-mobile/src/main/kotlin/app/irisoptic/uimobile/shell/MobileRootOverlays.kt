package app.irisoptic.uimobile.shell

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import app.irisoptic.uimobile.library.refreshLibraryOnEntry
import app.irisoptic.uimobile.settings.refreshSettingsScreen
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.components.feedback.IrisToastHost
import app.irisoptic.designsystem.liquid.components.feedback.IrisToastMessage
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.designsystem.liquid.motion.EdgeSwipeBackContainerWithProgress
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisSection
import app.irisoptic.uimobile.cast.CastSheetOverlay
import app.irisoptic.uimobile.cast.MiniCastFloatingBar
import app.irisoptic.uimobile.navigation.BackStackEntry
import app.irisoptic.uimobile.navigation.MobileNavigationState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal fun resolveToastTopOffsetDp(isWideLayout: Boolean, statusBarTopDp: Dp): Dp =
    if (isWideLayout) statusBarTopDp + 72.dp else maxOf(30.dp, statusBarTopDp)

@Composable
internal fun BoxScope.RootOverlayLayers(
    navState: MobileNavigationState,
    reducedMotion: Boolean,
    model: IrisAppViewModel,
    glassTransparency: Float,
    renderTierOverride: LiquidRenderTierOverride,
    showCastOverlay: Boolean,
    onShowCastOverlayChange: (Boolean) -> Unit,
    activeToast: IrisToastMessage?,
) {
    NonDestructiveSettingsOverlay(
        settingsRoute = navState.settingsOverlay,
        reducedMotion = reducedMotion,
        model = model,
        glassTransparency = glassTransparency,
        renderTierOverride = renderTierOverride,
        onDismiss = { navState.closeSettings() },
    )

    RootMiniCastBarLayer(
        currentRoute = navState.currentRoute,
        settingsOpen = navState.settingsOverlay != null,
        showsRootChrome = navState.showsRootChrome,
        model = model,
        onOpenRemote = { onShowCastOverlayChange(true) },
    )

    CastSheetOverlay(
        visible = showCastOverlay,
        model = model,
        onDismiss = { onShowCastOverlayChange(false) },
    )

    MobileSourceAuthHost(model = model)

    val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    IrisToastHost(
        toast = activeToast,
        onDismiss = { model.container.dismissToast() },
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(horizontal = 16.dp)
            .padding(top = resolveToastTopOffsetDp(IrisLiquidTheme.metrics.isWideLayout, statusBarTopDp)),
    )
}

@Composable
internal fun NonDestructiveSettingsOverlay(
    settingsRoute: MobileRoute.Settings?,
    reducedMotion: Boolean,
    model: IrisAppViewModel,
    glassTransparency: Float,
    renderTierOverride: LiquidRenderTierOverride,
    onDismiss: () -> Unit,
) {
    var cachedRoute by remember { mutableStateOf<MobileRoute.Settings?>(null) }
    var dismissViaGesture by remember { mutableStateOf(false) }
    val predictiveBackProgress = remember { mutableFloatStateOf(Float.NaN) }

    val settingsState = rememberSaveableStateHolder()
    LaunchedEffect(model, settingsRoute) {
        if (settingsRoute != null) {
            refreshSettingsScreen(model)
            cachedRoute = settingsRoute
            dismissViaGesture = false
            predictiveBackProgress.floatValue = Float.NaN
        }
    }
    if (settingsRoute != null) {
        PredictiveBackHandler(enabled = true) { progress ->
            try {
                progress.collect { event -> predictiveBackProgress.floatValue = event.progress }
                predictiveBackProgress.floatValue = Float.NaN
                dismissViaGesture = true
                onDismiss()
            } catch (_: CancellationException) {
                predictiveBackProgress.floatValue = Float.NaN
            }
        }
    }

    val enterSpec = if (reducedMotion) {
        fadeIn(tween(0))
    } else {
        slideInVertically(tween(LiquidMotionTokens.PanelEnterMs, easing = LiquidMotionTokens.SheetEasing)) { it / 4 } +
            fadeIn(tween(LiquidMotionTokens.PanelEnterMs))
    }
    val exitSpec = when {
        dismissViaGesture -> ExitTransition.None
        reducedMotion -> fadeOut(tween(0))
        else -> slideOutVertically(tween(LiquidMotionTokens.PanelExitMs)) { it / 4 } +
            fadeOut(tween(LiquidMotionTokens.PanelExitMs))
    }

    AnimatedVisibility(
        visible = settingsRoute != null,
        enter = enterSpec,
        exit = exitSpec,
        modifier = Modifier.fillMaxSize(),
    ) {
        val activeSettings = settingsRoute ?: cachedRoute ?: return@AnimatedVisibility
        settingsState.SaveableStateProvider(activeSettings.section ?: "settings-root") {
            SettingsOverlaySurface(
                settingsSection = activeSettings.section,
                swipeEnabled = settingsRoute != null,
                predictiveProgress = { predictiveBackProgress.floatValue.takeUnless { it.isNaN() } },
                model = model,
                glassTransparency = glassTransparency,
                renderTierOverride = renderTierOverride,
                onSwipeDismiss = {
                    dismissViaGesture = true
                    onDismiss()
                },
                onBackDismiss = {
                    dismissViaGesture = false
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun SettingsOverlaySurface(
    settingsSection: String?,
    swipeEnabled: Boolean,
    predictiveProgress: () -> Float?,
    model: IrisAppViewModel,
    glassTransparency: Float,
    renderTierOverride: LiquidRenderTierOverride,
    onSwipeDismiss: () -> Unit,
    onBackDismiss: () -> Unit,
) {
    EdgeSwipeBackContainerWithProgress(
        enabled = swipeEnabled,
        onBack = onSwipeDismiss,
        externalProgress = predictiveProgress,
        backgroundContent = null,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(IrisLiquidTheme.colors.bg)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {},
        ) {
            MobileSettingsRouteScreen(
                initialSection = settingsSection,
                model = model,
                glassTransparency = glassTransparency,
                renderTierOverride = renderTierOverride,
                onGlassTransparencyChange = { model.settings.setGlassTransparency(it) },
                onRenderTierOverrideChange = { model.settings.setRenderTierOverride(it.toBackendValue()) },
                onBack = onBackDismiss,
            )
        }
    }
}

@Composable
internal fun BoxScope.RootMiniCastBarLayer(
    currentRoute: MobileRoute,
    settingsOpen: Boolean,
    showsRootChrome: Boolean,
    model: IrisAppViewModel,
    onOpenRemote: () -> Unit,
) {
    val isCompactBottomNav = !settingsOpen && showsRootChrome && IrisLiquidTheme.windowSizeClass == LiquidWindowSizeClass.Compact
    val hiddenOnRoute = currentRoute is MobileRoute.Player || currentRoute is MobileRoute.Local
    if (!settingsOpen && hiddenOnRoute) return
    val remoteActive by remember(model) {
        model.cast.state.map { it.remoteActive }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.cast.state.value.remoteActive)
    if (remoteActive) {
        MiniCastFloatingBar(
            model = model,
            onOpenRemote = onOpenRemote,
            modifier = Modifier
                .align(if (IrisLiquidTheme.metrics.isWideLayout) Alignment.BottomEnd else Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (isCompactBottomNav) 84.dp else 14.dp,
                )
                .widthIn(max = 460.dp),
        )
    }
}

@Composable
internal fun SyncPoppedEntryLifecycle(
    navState: MobileNavigationState,
    model: IrisAppViewModel,
    saveableStateHolder: SaveableStateHolder,
    transition: Transition<BackStackEntry>,
) {
    val pendingCleanupIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(navState.pendingRemovedEntries) {
        val removed = navState.consumeRemovedEntries()
        if (removed.isEmpty()) return@LaunchedEffect
        val currentRoute = navState.currentRoute
        if (removed.any { it.route is MobileRoute.Player || it.route is MobileRoute.Local } &&
            currentRoute !is MobileRoute.Player &&
            currentRoute !is MobileRoute.Local
        ) {
            model.playback.stop()
        }
        if (removed.any { it.route is MobileRoute.Sources } && currentRoute !is MobileRoute.Sources) {
            model.sourceSearch.cancelSearch()
        }
        removed.forEach { entry ->
            if (entry.id !in pendingCleanupIds) pendingCleanupIds.add(entry.id)
        }
    }

    LaunchedEffect(pendingCleanupIds.size, transition.currentState, transition.targetState) {
        val activeCurrentId = transition.currentState.id
        val activeTargetId = transition.targetState.id
        val readyIds = pendingCleanupIds.filter { it != activeCurrentId && it != activeTargetId }
        readyIds.forEach { id ->
            saveableStateHolder.removeState(id)
            pendingCleanupIds.remove(id)
        }
    }
}

@Composable
internal fun SyncTabDataLoading(
    activeTab: LiquidRootTab,
    model: IrisAppViewModel,
) {
    val attemptedTabs = remember(model) { mutableStateListOf<LiquidRootTab>() }

    LaunchedEffect(model, activeTab) {
        val firstVisit = activeTab !in attemptedTabs
        if (firstVisit) attemptedTabs.add(activeTab)
        loadTabOnEntry(activeTab = activeTab, firstVisit = firstVisit, model = model)
    }
}

private fun loadTabOnEntry(
    activeTab: LiquidRootTab,
    firstVisit: Boolean,
    model: IrisAppViewModel,
) {
    when (activeTab) {
        LiquidRootTab.Movie -> {
            val catalog = model.catalog.state.value
            model.openSection(IrisSection.DRAMA)
            if (firstVisit && catalog.movieShelves.isEmpty() && !catalog.loadingMovieShelves && !catalog.tmdbKeyMissing) {
                model.catalog.loadMovieShelves()
            }
        }

        LiquidRootTab.Tv -> {
            val catalog = model.catalog.state.value
            model.openSection(IrisSection.DRAMA)
            if (firstVisit && catalog.tvShelves.isEmpty() && !catalog.loadingTvShelves && !catalog.tmdbKeyMissing) {
                model.catalog.loadTvShelves()
            }
        }

        LiquidRootTab.Anime -> {
            val catalog = model.catalog.state.value
            if (firstVisit && catalog.anime.isEmpty() && catalog.calendar.isEmpty() && !catalog.loadingAnime) {
                model.openSection(IrisSection.ANIME)
            }
        }

        LiquidRootTab.Live -> {
            val live = model.live.state.value
            if (firstVisit && live.rooms.isEmpty() && live.platforms.isEmpty() && !live.loadingRooms) {
                model.openSection(IrisSection.LIVE, autoplayLive = false)
            }
        }

        LiquidRootTab.Iptv -> {
            val iptv = model.iptv.state.value
            if (firstVisit && iptv.sources.isEmpty() && iptv.snapshots.isEmpty() && !iptv.loading) {
                model.iptv.load(restore = false)
            }
        }

        LiquidRootTab.Library -> refreshLibraryOnEntry(model.library)

        LiquidRootTab.Search -> Unit
    }
}
