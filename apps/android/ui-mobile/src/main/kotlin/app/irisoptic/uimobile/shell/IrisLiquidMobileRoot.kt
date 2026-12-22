@file:OptIn(ExperimentalSharedTransitionApi::class)

package app.irisoptic.uimobile.shell

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.components.feedback.IrisToastMessage
import app.irisoptic.designsystem.liquid.components.nav.AdaptiveNavShell
import app.irisoptic.designsystem.liquid.components.nav.isTopBarOverHero
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.components.nav.SidebarLibraryShortcut
import app.irisoptic.designsystem.liquid.components.nav.rememberLiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.motion.EdgeSwipeBackContainerWithProgress
import app.irisoptic.designsystem.liquid.motion.LiquidSharedFlightHost
import app.irisoptic.designsystem.liquid.motion.ProvideLiquidAnimatedVisibilityScope
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropController
import app.irisoptic.designsystem.liquid.optics.rememberLiquidBackdropController
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassConfig
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.uimobile.navigation.BackStackEntry
import app.irisoptic.uimobile.navigation.MobileNavigationState
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.navigation.rememberMobileNavigationState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Liquid Glass mobile/tablet root shell hosting the 7-tab single-linear-stack navigator,
 * per-entry SaveableStateHolder preservation, non-destructive Settings overlay,
 * global pan-auth host, unified cast sheet, and predictive back.
 */
@Composable
fun IrisLiquidMobileRoot(model: IrisAppViewModel) {
    val glassConfig by remember(model) {
        model.settings.state.map { it.rootGlassConfig() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.settings.state.value.rootGlassConfig())
    val library by remember(model) {
        model.library.state.map { it.sidebarCounts() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.library.state.value.sidebarCounts())
    val containerToast by model.container.toast.collectAsStateWithLifecycle()
    val predictiveBackProgress = remember { mutableFloatStateOf(Float.NaN) }
    var showCastOverlay by remember { mutableStateOf(false) }

    val navState = rememberMobileNavigationState(initialTab = LiquidRootTab.Movie)
    val saveableStateHolder = rememberSaveableStateHolder()
    val tabScrollState = rememberLiquidTabBarScrollState()
    val backdropController = rememberLiquidBackdropController()
    val routeTransition = updateTransition(targetState = navState.currentEntry, label = "mobileRouteTransition")

    LaunchedEffect(Unit) { model.settings.refresh() }
    SyncTabDataLoading(activeTab = navState.activeTab, model = model)
    SyncPoppedEntryLifecycle(navState, model, saveableStateHolder, routeTransition)
    LaunchedEffect(navState.currentRoute) {
        if (navState.currentRoute is MobileRoute.Player) showCastOverlay = false
    }

    PredictiveBackHandler(enabled = navState.canPopActiveStack && navState.settingsOverlay == null) { progress ->
        try {
            progress.collect { event -> predictiveBackProgress.floatValue = event.progress }
            predictiveBackProgress.floatValue = Float.NaN
            navState.pop()
        } catch (_: CancellationException) {
            predictiveBackProgress.floatValue = Float.NaN
        }
    }

    val sidebarShortcuts = remember(library) { buildSidebarShortcuts(library) }
    val activeToast = remember(containerToast) { containerToast?.toLiquidToastMessage() }

    IrisLiquidTheme(config = glassConfig) {
        CompositionLocalProvider(LocalLiquidBackdropController provides backdropController) {
            LiquidSharedFlightHost(modifier = Modifier.fillMaxSize()) {
                RootShellScaffold(
                    model = model,
                    navState = navState,
                    routeTransition = routeTransition,
                    saveableStateHolder = saveableStateHolder,
                    tabScrollState = tabScrollState,
                    sidebarShortcuts = sidebarShortcuts,
                    darkTheme = glassConfig.darkTheme,
                    reducedMotion = glassConfig.reducedMotion,
                    glassTransparency = glassConfig.glassTransparency,
                    renderTierOverride = glassConfig.renderTierOverride,
                    showCastOverlay = showCastOverlay,
                    onShowCastOverlayChange = { showCastOverlay = it },
                    predictiveProgress = { predictiveBackProgress.floatValue.takeUnless { it.isNaN() } },
                    activeToast = activeToast,
                )
            }
        }
    }
}

internal fun SettingsState.rootGlassConfig() = LiquidGlassConfig(
    darkTheme = darkTheme,
    glassTransparency = glassTransparency.coerceIn(0f, 1f),
    reducedMotion = reducedMotion,
    renderTierOverride = parseRenderTierOverride(renderTierOverride),
)

@Composable
private fun RootShellScaffold(
    model: IrisAppViewModel,
    navState: MobileNavigationState,
    routeTransition: Transition<BackStackEntry>,
    saveableStateHolder: SaveableStateHolder,
    tabScrollState: LiquidTabBarScrollState,
    sidebarShortcuts: List<SidebarLibraryShortcut>,
    darkTheme: Boolean,
    reducedMotion: Boolean,
    glassTransparency: Float,
    renderTierOverride: LiquidRenderTierOverride,
    showCastOverlay: Boolean,
    onShowCastOverlayChange: (Boolean) -> Unit,
    predictiveProgress: () -> Float?,
    activeToast: IrisToastMessage?,
) {
    var topBarScrolled by remember(navState.activeTab) { mutableStateOf(false) }
    var hasHeroHeader by remember(navState.activeTab) { mutableStateOf(false) }

    LaunchedEffect(navState.activeTab) {
        tabScrollState.expand()
    }
    val settingsOpen = navState.settingsOverlay != null
    val showsRootHero = resolveRootHeroImmersive(
        showsRootChrome = navState.showsRootChrome,
        route = navState.currentRoute,
        hasHeroHeader = hasHeroHeader,
        viewportWidthDp = IrisLiquidTheme.metrics.viewportWidthDp.value,
    )
    // The active detail entry owns the status bar while Settings is closed.
    if (settingsOpen || navState.currentRoute !is MobileRoute.Detail) {
        MobileStatusBar(darkTheme, overDarkHero = isTopBarOverHero(showsRootHero, topBarScrolled), settingsOpen = settingsOpen)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        RootAdaptiveNavContainer(
            model = model,
            navState = navState,
            routeTransition = routeTransition,
            saveableStateHolder = saveableStateHolder,
            tabScrollState = tabScrollState,
            sidebarShortcuts = sidebarShortcuts,
            darkTheme = darkTheme,
            reducedMotion = reducedMotion,
            glassTransparency = glassTransparency,
            topBarScrolled = topBarScrolled,
            hasHeroHeader = showsRootHero,
            predictiveProgress = predictiveProgress,
            onTopBarScrolledChanged = { topBarScrolled = it },
            onHasHeroHeaderChanged = { hasHeroHeader = it },
            onOpenCast = { onShowCastOverlayChange(true) },
        )

        RootOverlayLayers(
            navState = navState,
            reducedMotion = reducedMotion,
            model = model,
            glassTransparency = glassTransparency,
            renderTierOverride = renderTierOverride,
            showCastOverlay = showCastOverlay,
            onShowCastOverlayChange = onShowCastOverlayChange,
            activeToast = activeToast,
        )
    }
}

@Composable
private fun RootAdaptiveNavContainer(
    model: IrisAppViewModel,
    navState: MobileNavigationState,
    routeTransition: Transition<BackStackEntry>,
    saveableStateHolder: SaveableStateHolder,
    tabScrollState: LiquidTabBarScrollState,
    sidebarShortcuts: List<SidebarLibraryShortcut>,
    darkTheme: Boolean,
    reducedMotion: Boolean,
    glassTransparency: Float,
    topBarScrolled: Boolean,
    hasHeroHeader: Boolean,
    predictiveProgress: () -> Float?,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onOpenCast: () -> Unit,
) {
    val wideLayout = IrisLiquidTheme.metrics.isWideLayout
    AdaptiveNavShell(
        activeTab = navState.activeTab,
        onSelectTab = { tab ->
            navState.selectTab(tab)
            tabScrollState.expand()
        },
        onOpenSettings = { navState.openSettings() },
        // AdaptiveNavShell forwards this flag to LiquidBackdropSource.enabled.
        showChrome = navState.showsRootChrome && !navState.currentRoute.isPlaybackSurfaceRoute(),
        showTopBar = true,
        hasHeroHeader = hasHeroHeader,
        tabScrollState = tabScrollState,
        heroTopBarScrolled = topBarScrolled,
        topBarTitle = navState.activeTab.label,
        sidebarShortcuts = sidebarShortcuts,
        activeSidebarShortcutId = (navState.currentRoute as? MobileRoute.Library)?.section,
        onSelectSidebarShortcut = { shortcutId ->
            navState.openLibraryShortcut(shortcutId)
            tabScrollState.expand()
        },
        onToggleDarkTheme = { model.settings.setDarkTheme(!darkTheme) },
        onToggleGlassMode = {
            val next = if (glassTransparency <= LiquidGlassConfig.TINTED_THRESHOLD) 0.55f else 0.20f
            model.settings.setGlassTransparency(next)
        },
    ) { contentPadding ->
        RootStackContentHost(
            navState = navState,
            routeTransition = routeTransition,
            saveableStateHolder = saveableStateHolder,
            predictiveProgress = predictiveProgress,
            reducedMotion = reducedMotion,
            model = model,
            contentPadding = contentPadding,
            tabScrollState = tabScrollState,
            onTopBarScrolledChanged = onTopBarScrolledChanged,
            onHasHeroHeaderChanged = onHasHeroHeaderChanged,
            onOpenCast = onOpenCast,
        )
    }
}

@Composable
private fun RootStackContentHost(
    navState: MobileNavigationState,
    routeTransition: Transition<BackStackEntry>,
    saveableStateHolder: SaveableStateHolder,
    predictiveProgress: () -> Float?,
    reducedMotion: Boolean,
    model: IrisAppViewModel,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onOpenCast: () -> Unit,
) {
    val isTransitionSettled = routeTransition.currentState.id == routeTransition.targetState.id
    val prevEntry = navState.previousEntry?.takeIf {
        isTransitionSettled && it.id != navState.currentEntry.id
    }

    val isWideLayout = IrisLiquidTheme.metrics.isWideLayout
    val density = LocalDensity.current.density
    EdgeSwipeBackContainerWithProgress(
        enabled = navState.canPopActiveStack && navState.settingsOverlay == null,
        onBack = { navState.pop() },
        externalProgress = if (navState.settingsOverlay == null) predictiveProgress else ({ null }),
        backgroundContent = prevEntry?.let { entry ->
            {
                RootEntry(
                    saveableStateHolder, entry, model, navState, contentPadding, tabScrollState,
                    onTopBarScrolledChanged = {}, onHasHeroHeaderChanged = {}, onOpenCast = {}, isPreviewBehind = true,
                )
            }
        },
    ) {
        routeTransition.AnimatedContent(
            transitionSpec = {
                routeTransitionSpec(
                    from = initialState.route,
                    to = targetState.route,
                    direction = navState.lastDirection,
                    reducedMotion = reducedMotion,
                    isWideLayout = isWideLayout,
                    density = density,
                )
            },
            contentKey = { it.id },
        ) { entry ->
            ProvideLiquidAnimatedVisibilityScope(this) {
                RootEntry(
                    saveableStateHolder, entry, model, navState, contentPadding, tabScrollState,
                    onTopBarScrolledChanged, onHasHeroHeaderChanged, onOpenCast,
                )
            }
        }
    }
}

@Composable
private fun RootEntry(
    holder: SaveableStateHolder,
    entry: BackStackEntry,
    model: IrisAppViewModel,
    navState: MobileNavigationState,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onOpenCast: () -> Unit,
    isPreviewBehind: Boolean = false,
) {
    val isCurrentEntry = { !isPreviewBehind && entry.id == navState.currentEntry.id }
    holder.SaveableStateProvider(key = entry.id) {
        MobileRouteDestination(
            route = entry.route,
            model = model,
            navState = navState,
            contentPadding = contentPadding,
            tabScrollState = tabScrollState,
            onTopBarScrolledChanged = { if (isCurrentEntry()) onTopBarScrolledChanged(it) },
            onHasHeroHeaderChanged = { if (isCurrentEntry()) onHasHeroHeaderChanged(it) },
            onOpenCast = onOpenCast,
            isPreviewBehind = isPreviewBehind,
            managesStatusBar = isCurrentEntry() && navState.settingsOverlay == null,
        )
    }
}
