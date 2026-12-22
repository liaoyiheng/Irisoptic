package app.irisoptic.uimobile.shell

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.home.MobileDiscoverScreen
import app.irisoptic.uimobile.home.MobileShelfScreen
import app.irisoptic.uimobile.navigation.MobileNavigationState
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.navigation.NavigationDirection
import app.irisoptic.uimobile.navigation.RoutePresentation

/**
 * Resolves a [MobileRoute] into its concrete screen composable, wiring either active
 * navigation callbacks or no-op preview handlers when rendered behind an edge swipe.
 */
@Composable
internal fun MobileRouteDestination(
    route: MobileRoute,
    model: IrisAppViewModel,
    navState: MobileNavigationState,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onOpenCast: () -> Unit,
    isPreviewBehind: Boolean,
    managesStatusBar: Boolean,
) {
    if (isPreviewBehind && route.isPlaybackSurfaceRoute()) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF040406)))
        return
    }

    val onBack: () -> Unit = if (isPreviewBehind) ({}) else ({ navState.pop() })
    val onNavigate: (MobileRoute) -> Unit = if (isPreviewBehind) ({}) else ({ navState.push(it) })
    val onReplaceTop: (MobileRoute) -> Unit = if (isPreviewBehind) ({}) else ({ navState.replaceTop(it) })
    val onOpenSearch: (String, Boolean) -> Unit = if (isPreviewBehind) {
        { _, _ -> }
    } else {
        { query, focusSources -> navState.openSearch(query = query, focusSources = focusSources) }
    }
    val onOpenSources: (String) -> Unit = if (isPreviewBehind) {
        {}
    } else {
        { query -> navState.push(MobileRoute.Sources(query = query)) }
    }
    val onOpenSettings: (String?) -> Unit = if (isPreviewBehind) {
        {}
    } else {
        { section -> navState.openSettings(section = section) }
    }
    val onSwitchTab: (LiquidRootTab) -> Unit = if (isPreviewBehind) {
        {}
    } else {
        { tab ->
            navState.selectTab(tab)
            tabScrollState.expand()
        }
    }

    MobileRouteScreenSwitch(
        route = route,
        model = model,
        contentPadding = contentPadding,
        tabScrollState = tabScrollState,
        onBack = onBack,
        onNavigate = onNavigate,
        onReplaceTop = onReplaceTop,
        onOpenSearch = onOpenSearch,
        onOpenSources = onOpenSources,
        onOpenSettings = onOpenSettings,
        onSwitchTab = onSwitchTab,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
        onHasHeroHeaderChanged = onHasHeroHeaderChanged,
        onOpenCast = onOpenCast,
        managesStatusBar = managesStatusBar,
    )
}

@Composable
private fun MobileRouteScreenSwitch(
    route: MobileRoute,
    model: IrisAppViewModel,
    contentPadding: PaddingValues,
    tabScrollState: LiquidTabBarScrollState,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onReplaceTop: (MobileRoute) -> Unit,
    onOpenSearch: (String, Boolean) -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenSettings: (String?) -> Unit,
    onSwitchTab: (LiquidRootTab) -> Unit,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onOpenCast: () -> Unit,
    managesStatusBar: Boolean,
) {
    when (route) {
        MobileRoute.Movie,
        MobileRoute.Tv,
        MobileRoute.Anime,
        -> MobileDiscoverScreen(
            kind = when (route) {
                MobileRoute.Movie -> "movie"
                MobileRoute.Tv -> "tv"
                else -> "anime"
            },
            model = model,
            contentPadding = contentPadding,
            tabScrollState = tabScrollState,
            onTopBarScrolledChanged = onTopBarScrolledChanged,
            onHasHeroHeaderChanged = onHasHeroHeaderChanged,
            onNavigate = onNavigate,
            onOpenSearch = onOpenSearch,
            onOpenSettings = onOpenSettings,
            onOpenSources = onOpenSources,
        )

        is MobileRoute.Shelf -> MobileShelfScreen(route, model, onBack, onNavigate)
        is MobileRoute.Explore -> ExploreRouteScreen(route, model, onBack, onNavigate)
        is MobileRoute.Detail -> DetailRouteScreen(
            route, model, onBack, onNavigate, onOpenSources,
            managesStatusBar = managesStatusBar,
        )
        is MobileRoute.Version -> VersionRouteScreen(route, model, onBack, onNavigate, onOpenSources, onOpenSettings)
        is MobileRoute.Collection -> CollectionRouteScreen(route, model, onBack, onNavigate)
        is MobileRoute.Person -> PersonRouteScreen(route, model, onBack, onNavigate, onOpenSources)
        MobileRoute.Live -> LiveRouteScreen(model, tabScrollState, onTopBarScrolledChanged, onHasHeroHeaderChanged, onNavigate)
        is MobileRoute.Room -> RoomRouteScreen(route, model, onBack, onReplaceTop)
        MobileRoute.Iptv -> IptvRouteScreen(model, contentPadding, tabScrollState, onTopBarScrolledChanged, onNavigate, onOpenSettings)
        is MobileRoute.Channel -> ChannelRouteScreen(route, model, onBack, onReplaceTop, onOpenCast)
        is MobileRoute.Library -> LibraryRouteScreen(
            route, model, tabScrollState, onTopBarScrolledChanged, onNavigate, onOpenSettings, onSwitchTab,
            contentPadding = contentPadding,
        )
        is MobileRoute.Local -> LocalRouteScreen(route, model, onBack)
        is MobileRoute.Search -> SearchRouteScreen(
            route, model, contentPadding, tabScrollState, onTopBarScrolledChanged, onNavigate,
            onOpenSettings = onOpenSettings,
        )
        is MobileRoute.Sources -> SourcesRouteScreen(route, model, onBack, onNavigate, onOpenSettings)
        is MobileRoute.Player -> PlayerRouteScreen(route, model, onBack, onOpenSources)
        is MobileRoute.Settings -> Unit
    }
}

internal fun resolveTabTransitionDirectionSign(from: MobileRoute, to: MobileRoute): Int {
    val fromTab = from.rootTab ?: return 1
    val toTab = to.rootTab ?: return 1
    return if (toTab.ordinal >= fromTab.ordinal) 1 else -1
}

internal fun routeTransitionSpec(
    from: MobileRoute,
    to: MobileRoute,
    direction: NavigationDirection,
    reducedMotion: Boolean,
    isWideLayout: Boolean = false,
    density: Float = 1f,
): ContentTransform {
    if (reducedMotion) return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
    if (direction == NavigationDirection.TabSwitch ||
        direction == NavigationDirection.Replace ||
        (from.presentation == RoutePresentation.RootTab && to.presentation == RoutePresentation.RootTab)
    ) {
        val sign = resolveTabTransitionDirectionSign(from, to)
        val enterPx = (26f * density).roundToInt() * sign
        val exitPx = (-16f * density).roundToInt() * sign
        val ease = LiquidMotionTokens.StandardEasing
        return (
            slideInHorizontally(tween(280, easing = ease)) { enterPx } +
                scaleIn(tween(280, easing = ease), initialScale = 0.988f) +
                fadeIn(tween(280))
            ) togetherWith (
            slideOutHorizontally(tween(280, easing = ease)) { exitPx } +
                scaleOut(tween(280, easing = ease), targetScale = 0.992f) +
                fadeOut(tween(240))
            )
    }
    if (direction == NavigationDirection.Push) {
        if (to.presentation == RoutePresentation.Sheet || to.presentation == RoutePresentation.Panel) {
            val enterMs = if (to.presentation == RoutePresentation.Sheet) {
                LiquidMotionTokens.SheetDurationMs
            } else {
                LiquidMotionTokens.PanelEnterMs
            }
            return (
                slideInVertically(tween(enterMs, easing = LiquidMotionTokens.SheetEasing)) { it / 3 } +
                    fadeIn(tween(enterMs))
                ) togetherWith fadeOut(tween(180))
        }
        if (isWideLayout) {
            val wideOffsetPx = (40f * density).roundToInt()
            return (
                slideInHorizontally(tween(300, easing = LiquidMotionTokens.StandardEasing)) { wideOffsetPx } +
                    scaleIn(tween(300, easing = LiquidMotionTokens.StandardEasing), initialScale = 0.988f) +
                    fadeIn(tween(300))
                ) togetherWith fadeOut(tween(220))
        }
        val pushMs = LiquidMotionTokens.PushDurationMs
        return (
            slideInHorizontally(tween(pushMs, easing = LiquidMotionTokens.StandardEasing)) { it / 4 } +
                fadeIn(tween(pushMs))
            ) togetherWith (
            slideOutHorizontally(tween(pushMs, easing = LiquidMotionTokens.StandardEasing)) { -it / 6 } +
                fadeOut(tween(220))
            )
    }
    if (from.isOverlay) {
        return fadeIn(tween(200)) togetherWith (
            slideOutVertically(tween(LiquidMotionTokens.PanelExitMs)) { it / 3 } +
                fadeOut(tween(LiquidMotionTokens.PanelExitMs))
            )
    }
    if (isWideLayout) {
        val wideOffsetPx = (40f * density).roundToInt()
        return fadeIn(tween(300)) togetherWith (
            slideOutHorizontally(tween(300, easing = LiquidMotionTokens.StandardEasing)) { wideOffsetPx } +
                scaleOut(tween(300, easing = LiquidMotionTokens.StandardEasing), targetScale = 0.988f) +
                fadeOut(tween(220))
            )
    }
    val popMs = LiquidMotionTokens.PushDurationMs
    return (
        slideInHorizontally(tween(popMs, easing = LiquidMotionTokens.StandardEasing)) { -it / 6 } +
            fadeIn(tween(popMs))
        ) togetherWith (
        slideOutHorizontally(tween(popMs, easing = LiquidMotionTokens.StandardEasing)) { it / 4 } +
            fadeOut(tween(220))
        )
}

internal fun MobileRoute.supportsRootHeroHeader(): Boolean =
    this is MobileRoute.Movie || this is MobileRoute.Tv || this is MobileRoute.Anime || this is MobileRoute.Live

internal fun resolveRootHeroImmersive(
    showsRootChrome: Boolean,
    route: MobileRoute,
    hasHeroHeader: Boolean,
    viewportWidthDp: Float,
): Boolean {
    if (!showsRootChrome || !hasHeroHeader || !route.supportsRootHeroHeader()) return false
    if (route is MobileRoute.Live && viewportWidthDp < 760f) return false
    return true
}

internal fun MobileRoute.isPlaybackSurfaceRoute(): Boolean =
    this is MobileRoute.Player || this is MobileRoute.Local || this is MobileRoute.Room || this is MobileRoute.Channel
