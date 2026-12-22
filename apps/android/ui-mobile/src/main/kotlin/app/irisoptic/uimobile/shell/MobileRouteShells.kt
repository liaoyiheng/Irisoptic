package app.irisoptic.uimobile.shell

import androidx.compose.runtime.Composable
import app.irisoptic.designsystem.liquid.components.feedback.IrisToastMessage
import app.irisoptic.designsystem.liquid.components.feedback.IrisToastTone
import app.irisoptic.designsystem.liquid.components.nav.SidebarLibraryShortcut
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisToast
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.uimobile.collection.CollectionScreen
import app.irisoptic.uimobile.detail.DetailScreen
import app.irisoptic.uimobile.explore.ExploreScreen
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.person.PersonScreen
import app.irisoptic.uimobile.player.FullScreenPlayerScreen
import app.irisoptic.uimobile.version.VersionScreen
import java.util.Locale

/**
 * Route hosts connecting the Liquid Glass navigation shell to the Batch B real screens:
 * Explore, Detail, Version, Collection, Person, and FullScreenPlayer.
 */
@Composable
fun ExploreRouteScreen(
    route: MobileRoute.Explore,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
) {
    ExploreScreen(
        kind = route.kind,
        initialMode = route.mode,
        model = model,
        onBack = onBack,
        onOpenDetail = onNavigate,
        onOpenCollection = onNavigate,
    )
}

@Composable
fun DetailRouteScreen(
    route: MobileRoute.Detail,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSources: (String) -> Unit,
    managesStatusBar: Boolean = true,
) {
    DetailScreen(
        route = route,
        model = model,
        onBack = onBack,
        onOpenSources = onOpenSources,
        managesStatusBar = managesStatusBar,
        onOpenVersion = onNavigate,
        onOpenDetail = onNavigate,
        onOpenCollection = onNavigate,
        onOpenPerson = onNavigate,
        onOpenPlayer = onNavigate,
    )
}

@Composable
fun VersionRouteScreen(
    route: MobileRoute.Version,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSources: (String) -> Unit,
    onOpenSettings: (String?) -> Unit,
) {
    VersionScreen(
        route = route,
        model = model,
        onBack = onBack,
        onOpenPlayer = onNavigate,
        onOpenSources = onOpenSources,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun CollectionRouteScreen(
    route: MobileRoute.Collection,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
) {
    CollectionScreen(
        route = route,
        model = model,
        onBack = onBack,
        onOpenDetail = onNavigate,
        onOpenCollection = onNavigate,
    )
}

@Composable
fun PersonRouteScreen(
    route: MobileRoute.Person,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onNavigate: (MobileRoute) -> Unit,
    onOpenSources: (String) -> Unit,
) {
    PersonScreen(
        route = route,
        model = model,
        onBack = onBack,
        onOpenDetail = onNavigate,
        onOpenSources = onOpenSources,
    )
}

@Composable
fun PlayerRouteScreen(
    route: MobileRoute.Player,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onOpenSources: (String) -> Unit,
) {
    FullScreenPlayerScreen(
        route = route,
        model = model,
        onBack = onBack,
        onOpenSources = onOpenSources,
    )
}

internal fun parseRenderTierOverride(raw: String): LiquidRenderTierOverride =
    when (raw.trim().lowercase(Locale.US)) {
        "api33_agsl", "api33agsl", "agsl" -> LiquidRenderTierOverride.Api33Agsl
        "api31_blur", "api31blur", "blur" -> LiquidRenderTierOverride.Api31Blur
        "legacy_fallback", "legacyfallback", "legacy", "fallback" -> LiquidRenderTierOverride.LegacyFallback
        else -> LiquidRenderTierOverride.Auto
    }

internal fun LiquidRenderTierOverride.toBackendValue(): String = when (this) {
    LiquidRenderTierOverride.Auto -> ""
    LiquidRenderTierOverride.Api33Agsl -> "api33_agsl"
    LiquidRenderTierOverride.Api31Blur -> "api31_blur"
    LiquidRenderTierOverride.LegacyFallback -> "legacy_fallback"
}

internal data class SidebarCounts(
    val catalogFavorites: Int,
    val sourceFavorites: Int,
    val history: Int,
    val followedAnchors: Int,
    val favoriteChannels: Int,
)

internal fun LibraryState.sidebarCounts() = SidebarCounts(
    catalogFavorites.size, sourceFavorites.size, history.size, followedAnchors.size, favoriteChannels.size,
)

internal fun buildSidebarShortcuts(library: SidebarCounts): List<SidebarLibraryShortcut> = listOf(
    SidebarLibraryShortcut(
        id = "works",
        label = "作品收藏",
        count = library.catalogFavorites,
        icon = LiquidIcons.Heart,
    ),
    SidebarLibraryShortcut(
        id = "versions",
        label = "片源收藏",
        count = library.sourceFavorites,
        icon = LiquidIcons.Layers,
    ),
    SidebarLibraryShortcut(
        id = "history",
        label = "观看历史",
        count = library.history,
        icon = LiquidIcons.History,
    ),
    SidebarLibraryShortcut(
        id = "live",
        label = "关注主播",
        count = library.followedAnchors,
        icon = LiquidIcons.TvLive,
    ),
    SidebarLibraryShortcut(
        id = "iptv",
        label = "收藏频道",
        count = library.favoriteChannels,
        icon = LiquidIcons.TvGuide,
    ),
)

internal fun IrisToast.toLiquidToastMessage(): IrisToastMessage {
    val mappedTone = when (tone.lowercase(Locale.US)) {
        "success" -> IrisToastTone.Success
        "warning", "warn" -> IrisToastTone.Warning
        "error", "danger" -> IrisToastTone.Error
        else -> IrisToastTone.Info
    }
    return IrisToastMessage(
        id = id,
        message = message,
        tone = mappedTone,
        actionLabel = actionLabel,
        onAction = onAction,
    )
}
