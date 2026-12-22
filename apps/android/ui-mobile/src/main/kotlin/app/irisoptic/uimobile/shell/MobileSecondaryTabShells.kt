package app.irisoptic.uimobile.shell

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.designsystem.liquid.components.nav.LiquidTabBarScrollState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.iptv.IptvChannelScreen
import app.irisoptic.uimobile.iptv.IptvGuideScreen
import app.irisoptic.uimobile.library.LibraryScreen
import app.irisoptic.uimobile.live.LivePlazaScreen
import app.irisoptic.uimobile.live.LiveRoomScreen
import app.irisoptic.uimobile.local.LocalPlayerScreen
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.search.SearchScreen
import app.irisoptic.uimobile.search.SourcesSearchScreen

/**
 * Route hosts connecting the 7-tab Liquid Glass navigation shell to the Batch A
 * real screens: Live/Room, IPTV/Channel, Library/Local, and Search/Sources.
 */
@Composable
fun LiveRouteScreen(
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onHasHeroHeaderChanged: (Boolean) -> Unit,
    onNavigate: (MobileRoute) -> Unit,
) {
    LivePlazaScreen(
        model = model,
        scrollState = scrollState,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
        onOpenRoom = onNavigate,
        onHasHeroHeaderChanged = onHasHeroHeaderChanged,
    )
}

@Composable
fun RoomRouteScreen(
    route: MobileRoute.Room,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onReplaceTop: (MobileRoute) -> Unit,
) {
    LiveRoomScreen(
        route = route,
        model = model,
        onBack = onBack,
        onSwitchRoom = onReplaceTop,
    )
}

@Composable
fun IptvRouteScreen(
    model: IrisAppViewModel,
    contentPadding: PaddingValues,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSettings: (String?) -> Unit,
) {
    IptvGuideScreen(
        model = model,
        scrollState = scrollState,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
        onOpenChannel = onNavigate,
        onOpenSettings = onOpenSettings,
        contentPadding = contentPadding,
    )
}

@Composable
fun ChannelRouteScreen(
    route: MobileRoute.Channel,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onReplaceTop: (MobileRoute) -> Unit,
    onOpenCast: () -> Unit,
) {
    IptvChannelScreen(
        route = route,
        model = model,
        onBack = onBack,
        onSelectChannel = onReplaceTop,
        onOpenCast = onOpenCast,
    )
}

@Composable
fun LibraryRouteScreen(
    route: MobileRoute.Library,
    model: IrisAppViewModel,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSettings: (String?) -> Unit,
    onSwitchTab: (LiquidRootTab) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LibraryScreen(
        initialSection = route.section,
        model = model,
        scrollState = scrollState,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
        onOpenDetail = onNavigate,
        onOpenLocal = { uri -> onNavigate(MobileRoute.Local(uriString = uri)) },
        onOpenSources = { query -> onNavigate(MobileRoute.Sources(query = query)) },
        onOpenSettings = onOpenSettings,
        onSwitchTab = onSwitchTab,
        onOpenRoom = onNavigate,
        onOpenChannel = onNavigate,
        onOpenPlayer = onNavigate,
        contentPadding = contentPadding,
    )
}

@Composable
fun LocalRouteScreen(
    route: MobileRoute.Local,
    model: IrisAppViewModel,
    onBack: () -> Unit,
) {
    LocalPlayerScreen(
        uriString = route.uriString,
        model = model,
        onBack = onBack,
        onPickedUri = { /* LocalPlayerScreen retains picked URI via rememberSaveable */ },
    )
}

@Composable
fun SearchRouteScreen(
    route: MobileRoute.Search,
    model: IrisAppViewModel,
    contentPadding: PaddingValues,
    scrollState: LiquidTabBarScrollState,
    onTopBarScrolledChanged: (Boolean) -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSettings: ((String?) -> Unit)? = null,
) {
    SearchScreen(
        initialQuery = route.query,
        focusSources = route.focusSources,
        model = model,
        scrollState = scrollState,
        onTopBarScrolledChanged = onTopBarScrolledChanged,
        onOpenDetail = onNavigate,
        onOpenPerson = onNavigate,
        onOpenSources = { query, siteId -> onNavigate(MobileRoute.Sources(query = query, siteId = siteId)) },
        onOpenExplore = { kind, mode -> onNavigate(MobileRoute.Explore(kind = kind, mode = mode)) },
        contentPadding = contentPadding,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun SourcesRouteScreen(
    route: MobileRoute.Sources,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSettings: (String?) -> Unit,
) {
    SourcesSearchScreen(
        query = route.query,
        siteId = route.siteId,
        model = model,
        onBack = onBack,
        onOpenVersion = onNavigate,
        onOpenSettings = onOpenSettings,
    )
}
