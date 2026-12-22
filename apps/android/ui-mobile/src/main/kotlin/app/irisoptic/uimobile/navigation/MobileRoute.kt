package app.irisoptic.uimobile.navigation

import androidx.compose.runtime.Immutable
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab

/**
 * Presentation style governing how a [MobileRoute] enters the navigation hierarchy
 * and whether root navigation chrome remains visible.
 */
enum class RoutePresentation {
    RootTab,
    Push,
    Sheet,
    Panel,
    FullScreen,
}

/**
 * Exhaustive route definitions covering all 13 view families from the mobile prototype.
 */
@Immutable
sealed interface MobileRoute {
    val rootTab: LiquidRootTab?
        get() = null

    val presentation: RoutePresentation
        get() = RoutePresentation.Push

    val showsRootChrome: Boolean
        get() = presentation == RoutePresentation.RootTab

    val supportsSharedFlight: Boolean
        get() = false

    val isOverlay: Boolean
        get() = presentation == RoutePresentation.Sheet ||
            presentation == RoutePresentation.Panel ||
            presentation == RoutePresentation.FullScreen

    // 1. Discovery roots & full shelf grid
    data object Movie : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Movie
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data object Tv : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Tv
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data object Anime : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Anime
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data class Shelf(
        val kind: String,
        val shelfId: String,
        val title: String,
    ) : MobileRoute

    // 2. Explore (filter / calendar / collection)
    data class Explore(
        val kind: String,
        val mode: String = "filter",
    ) : MobileRoute

    // 3. Media detail
    data class Detail(
        val kind: String,
        val id: String,
        val title: String = "",
        val posterUrl: String? = null,
        val backdropUrl: String? = null,
        val sharedKey: String = "detail-$kind-$id",
    ) : MobileRoute {
        override val supportsSharedFlight: Boolean = true
    }

    // 4. Source version & episode sheet
    data class Version(
        val kind: String,
        val id: String,
        val title: String = "",
        val seasonNumber: Int? = null,
        val detailKey: String? = null,
        val configId: String = "",
        val siteKey: String = "",
        val itemId: String = "",
    ) : MobileRoute {
        override val presentation: RoutePresentation = RoutePresentation.Sheet
    }

    // 5. Movie collection / franchise
    data class Collection(
        val id: String,
        val title: String = "",
        val backdropUrl: String? = null,
        val sharedKey: String = "collection-$id",
    ) : MobileRoute {
        override val supportsSharedFlight: Boolean = true
    }

    // 6. Cast / staff / character profile
    data class Person(
        val source: String,
        val id: String,
        val name: String = "",
        val avatarUrl: String? = null,
        val sharedKey: String = "person-$source-$id",
        val entityKind: String = "person",
    ) : MobileRoute {
        override val supportsSharedFlight: Boolean = true
    }

    // 7. Live streaming & live room
    data object Live : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Live
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data class Room(
        val platform: String,
        val roomId: String,
        val title: String = "",
        val coverUrl: String? = null,
        val sharedKey: String = "room-$platform-$roomId",
    ) : MobileRoute {
        override val supportsSharedFlight: Boolean = true
    }

    // 8. IPTV & channel EPG
    data object Iptv : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Iptv
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data class Channel(
        val channelId: String,
        val title: String = "",
        val sourceId: String? = null,
    ) : MobileRoute

    // 9. Library
    data class Library(
        val section: String? = null,
    ) : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Library
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    // 10. Local playback sheet
    data class Local(
        val uriString: String? = null,
    ) : MobileRoute {
        override val presentation: RoutePresentation = RoutePresentation.Sheet
    }

    // 11. Search & site sources
    data class Search(
        val query: String = "",
        val focusSources: Boolean = false,
    ) : MobileRoute {
        override val rootTab: LiquidRootTab = LiquidRootTab.Search
        override val presentation: RoutePresentation = RoutePresentation.RootTab
    }

    data class Sources(
        val query: String = "",
        val siteId: String? = null,
    ) : MobileRoute

    // 12. Settings panel
    data class Settings(
        val section: String? = null,
    ) : MobileRoute {
        override val presentation: RoutePresentation = RoutePresentation.Panel
    }

    // 13. Full-screen player
    data class Player(
        val title: String = "",
        val streamId: String? = null,
        val isLocal: Boolean = false,
    ) : MobileRoute {
        override val presentation: RoutePresentation = RoutePresentation.FullScreen
    }

    companion object {
        fun defaultRootFor(tab: LiquidRootTab): MobileRoute = when (tab) {
            LiquidRootTab.Movie -> Movie
            LiquidRootTab.Tv -> Tv
            LiquidRootTab.Anime -> Anime
            LiquidRootTab.Live -> Live
            LiquidRootTab.Iptv -> Iptv
            LiquidRootTab.Library -> Library()
            LiquidRootTab.Search -> Search()
        }
    }
}
