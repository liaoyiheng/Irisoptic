package app.irisoptic.uimobile.navigation

import app.irisoptic.corebridge.obj
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab
import app.irisoptic.featurestate.CastState
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.uimobile.cast.controls
import app.irisoptic.uimobile.cast.remotePositionMs
import app.irisoptic.uimobile.home.MobileCatalogMapper
import app.irisoptic.uimobile.shell.rootGlassConfig
import app.irisoptic.uimobile.shell.sidebarCounts

/**
 * Standalone dependency-free JVM checks for 7-tab single-linear-stack navigation,
 * non-destructive Settings overlay, BackStackEntry lifecycle IDs, all 13 route family
 * contracts, and [MobileCatalogMapper].
 */
object MobileNavigationStateTest {
    @JvmStatic
    fun main(args: Array<String>) {
        sevenTabsMaintainIndependentBackStacks()
        reselectingActiveTabPopsBackToRoot()
        versionAndPlayerPushSourcesLinearlyAndPopAccurately()
        settingsOverlayIsNonDestructiveOverPlayerAndTabStack()
        openLibraryShortcutSwitchesToLibraryAndPreservesOtherTabs()
        backStackEntriesHaveUniqueIdsAndRemovedEntriesAreTrackedForCleanup()
        openSearchSwitchesToSearchTabWithQuery()
        allThirteenRouteFamiliesHonorPresentationAndSharedFlightContracts()
        replaceTopReplacesCurrentRouteWithoutGrowingBackStack()
        catalogMapperMapsMovieTvAnimeAndEmptyStatesSafely()
        rootSlicesIgnoreUnrelatedUpdates()
        castControlsIgnoreOnlyTimelineChanges()
        println("12 mobile navigation, catalog mapper & state slice checks passed")
    }

    fun rootSlicesIgnoreUnrelatedUpdates() {
        val settings = SettingsState(glassTransparency = 1.2f, renderTierOverride = "blur")
        val config = settings.rootGlassConfig()
        check(config.glassTransparency == 1f)
        check(config == settings.copy(message = "saved", renderTierOverride = "api31_blur").rootGlassConfig())
        check(config != settings.copy(darkTheme = !settings.darkTheme).rootGlassConfig())
        check(config != settings.copy(reducedMotion = true).rootGlassConfig())
        check(config != settings.copy(renderTierOverride = "legacy").rootGlassConfig())

        val library = LibraryState(history = listOf(obj("positionMs" to 1000L)))
        val counts = library.sidebarCounts()
        val tick = library.copy(history = listOf(obj("positionMs" to 1250L)), refreshing = true)
        check(counts == tick.sidebarCounts())
        check(counts != library.copy(history = emptyList()).sidebarCounts())
        check(counts != library.copy(followedAnchors = listOf(obj())).sidebarCounts())
        check(counts != library.copy(favoriteChannels = listOf(obj())).sidebarCounts())
    }

    fun castControlsIgnoreOnlyTimelineChanges() {
        val cast = CastState(remoteActive = true, remote = obj("title" to "A", "positionMs" to 250L))
        val tick = cast.copy(remote = obj("title" to "A", "positionMs" to 500L), lastConfirmedPositionMs = 400L)
        check(cast.controls() == tick.controls())
        check(cast.remotePositionMs() == 250L && tick.remotePositionMs() == 400L)
        check(cast.controls() != tick.copy(remoteActive = false).controls())
        check(cast.controls() != tick.copy(reportsProgress = false).controls())
    }

    fun sevenTabsMaintainIndependentBackStacks() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        val movieDetail = MobileRoute.Detail(kind = "movie", id = "101", title = "Dune")
        val animeExplore = MobileRoute.Explore(kind = "anime", mode = "calendar")

        nav.push(movieDetail)
        check(nav.currentRoute == movieDetail)
        check(nav.previousRoute == MobileRoute.Movie)
        check(!nav.showsRootChrome)

        nav.selectTab(LiquidRootTab.Anime)
        check(nav.activeTab == LiquidRootTab.Anime)
        check(nav.currentRoute == MobileRoute.Anime)
        check(nav.showsRootChrome)

        nav.push(animeExplore)
        check(nav.currentRoute == animeExplore)

        nav.selectTab(LiquidRootTab.Movie)
        check(nav.currentRoute == movieDetail)
        check(nav.canPop)

        nav.selectTab(LiquidRootTab.Anime)
        check(nav.currentRoute == animeExplore)

        check(nav.pop())
        check(nav.currentRoute == MobileRoute.Anime)
        check(!nav.canPop)
    }

    fun reselectingActiveTabPopsBackToRoot() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Tv)
        val rootId = nav.currentEntry.id
        nav.selectTab(LiquidRootTab.Tv)
        check(nav.activeStack.size == 1)
        check(nav.currentEntry.id == rootId)

        nav.push(MobileRoute.Shelf(kind = "tv", shelfId = "week", title = "本周热门"))
        nav.push(MobileRoute.Detail(kind = "tv", id = "202", title = "Severance"))
        check(nav.activeStack.size == 3)

        nav.selectTab(LiquidRootTab.Tv)
        check(nav.activeStack.size == 1)
        check(nav.currentRoute == MobileRoute.Tv)
        check(nav.currentEntry.id == rootId)
        check(nav.showsRootChrome)
    }

    fun versionAndPlayerPushSourcesLinearlyAndPopAccurately() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        val detail = MobileRoute.Detail(kind = "movie", id = "1", title = "Dune")
        val version = MobileRoute.Version(kind = "movie", id = "1", title = "Dune", detailKey = "cfg:site:1")
        val sourcesFromVersion = MobileRoute.Sources(query = "Dune")
        val player = MobileRoute.Player(title = "Dune", streamId = "ep-1", isLocal = false)
        val sourcesFromPlayer = MobileRoute.Sources(query = "Dune Part Two")

        nav.push(detail)
        nav.push(version)
        check(nav.currentRoute == version)
        check(!nav.showsRootChrome)

        nav.push(sourcesFromVersion)
        check(nav.currentRoute == sourcesFromVersion)
        check(nav.previousRoute == version)
        check(nav.activeStack.size == 4)

        check(nav.pop())
        check(nav.currentRoute == version)

        nav.push(player)
        check(nav.currentRoute == player)
        nav.push(sourcesFromPlayer)
        check(nav.currentRoute == sourcesFromPlayer)
        check(nav.previousRoute == player)
        check(nav.activeStack.size == 5)

        check(nav.pop())
        check(nav.currentRoute == player)
        check(nav.pop())
        check(nav.currentRoute == version)
        check(nav.pop())
        check(nav.currentRoute == detail)
        check(nav.pop())
        check(nav.currentRoute == MobileRoute.Movie)
        check(nav.showsRootChrome)
        check(!nav.pop())
    }

    fun settingsOverlayIsNonDestructiveOverPlayerAndTabStack() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        val detail = MobileRoute.Detail(kind = "movie", id = "1", title = "Arrival")
        val local = MobileRoute.Local(uriString = "content://video/1")
        val player = MobileRoute.Player(title = "Arrival", streamId = "1", isLocal = false)

        nav.push(detail)
        nav.push(local)
        nav.push(player)
        val stackBeforeSettings = nav.activeStack

        nav.openSettings("appearance")
        check(nav.settingsOverlay == MobileRoute.Settings(section = "appearance"))
        check(nav.currentRoute == player)
        check(nav.activeStack == stackBeforeSettings)
        check(nav.canPop)
        check(!nav.canPopActiveStack.not())

        check(nav.pop())
        check(nav.settingsOverlay == null)
        check(nav.currentRoute == player)
        check(nav.activeStack == stackBeforeSettings)

        nav.push(MobileRoute.Settings(section = "pack"))
        check(nav.settingsOverlay == MobileRoute.Settings(section = "pack"))
        nav.selectTab(LiquidRootTab.Iptv)
        check(nav.settingsOverlay == null)
        check(nav.activeTab == LiquidRootTab.Iptv)
        nav.selectTab(LiquidRootTab.Movie)
        check(nav.currentRoute == player)
    }

    fun openLibraryShortcutSwitchesToLibraryAndPreservesOtherTabs() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        val detail = MobileRoute.Detail(kind = "movie", id = "55", title = "Oppenheimer")
        nav.push(detail)
        nav.openSettings("glass")

        nav.openLibraryShortcut("works")
        check(nav.settingsOverlay == null)
        check(nav.activeTab == LiquidRootTab.Library)
        check(nav.currentRoute == MobileRoute.Library(section = "works"))
        check(nav.activeStack.size == 1)

        nav.push(MobileRoute.Detail(kind = "movie", id = "99", title = "Heat"))
        check(nav.activeStack.size == 2)
        nav.consumeRemovedEntries()

        nav.openLibraryShortcut("history")
        check(nav.activeTab == LiquidRootTab.Library)
        check(nav.currentRoute == MobileRoute.Library(section = "history"))
        check(nav.activeStack.size == 1)
        check(nav.pendingRemovedEntryIds.size == 1)

        nav.selectTab(LiquidRootTab.Movie)
        check(nav.currentRoute == detail)
    }

    fun backStackEntriesHaveUniqueIdsAndRemovedEntriesAreTrackedForCleanup() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        val detailA = MobileRoute.Detail(kind = "movie", id = "10", title = "Matrix")
        val personP = MobileRoute.Person(source = "tmdb", id = "1", name = "Keanu")

        nav.push(detailA)
        val firstDetailId = nav.currentEntry.id
        nav.push(personP)
        val personId = nav.currentEntry.id
        nav.push(detailA)
        val secondDetailId = nav.currentEntry.id

        val allIds = nav.activeStack.map { it.id }
        check(allIds.size == allIds.toSet().size)
        check(firstDetailId != secondDetailId)

        nav.consumeRemovedEntries()
        check(nav.pop())
        check(nav.pendingRemovedEntryIds == listOf(secondDetailId))
        val drained = nav.consumeRemovedEntries()
        check(drained.map { it.id } == listOf(secondDetailId))
        check(nav.pendingRemovedEntryIds.isEmpty())

        nav.popToRoot()
        check(nav.pendingRemovedEntryIds == listOf(firstDetailId, personId))
        check(nav.activeStack.size == 1)
    }

    fun openSearchSwitchesToSearchTabWithQuery() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Movie)
        nav.openSettings()
        nav.openSearch(query = "银翼杀手", focusSources = true)

        check(nav.activeTab == LiquidRootTab.Search)
        check(nav.settingsOverlay == null)
        check(nav.currentRoute == MobileRoute.Search(query = "银翼杀手", focusSources = true))
        check(nav.showsRootChrome)
    }

    fun allThirteenRouteFamiliesHonorPresentationAndSharedFlightContracts() {
        val rootRoutes = listOf(
            MobileRoute.Movie to LiquidRootTab.Movie,
            MobileRoute.Tv to LiquidRootTab.Tv,
            MobileRoute.Anime to LiquidRootTab.Anime,
            MobileRoute.Live to LiquidRootTab.Live,
            MobileRoute.Iptv to LiquidRootTab.Iptv,
            MobileRoute.Library() to LiquidRootTab.Library,
            MobileRoute.Search() to LiquidRootTab.Search,
        )
        rootRoutes.forEach { (route, expectedTab) ->
            check(route.rootTab == expectedTab)
            check(route.presentation == RoutePresentation.RootTab)
            check(route.showsRootChrome)
            check(!route.supportsSharedFlight)
            check(!route.isOverlay)
        }

        val pushRoutes = listOf(
            MobileRoute.Shelf("movie", "week", "本周热门") to false,
            MobileRoute.Explore("movie", "filter") to false,
            MobileRoute.Detail("movie", "1", "Dune") to true,
            MobileRoute.Collection("c1", "Dune Series") to true,
            MobileRoute.Person("bangumi", "p1", "Satoru", entityKind = "character") to true,
            MobileRoute.Room("bilibili", "r1", "Live Room") to true,
            MobileRoute.Channel("ch1", "CCTV-1", sourceId = "src-1") to false,
            MobileRoute.Sources("Dune") to false,
        )
        pushRoutes.forEach { (route, expectedSharedFlight) ->
            check(route.rootTab == null)
            check(route.presentation == RoutePresentation.Push)
            check(!route.showsRootChrome)
            check(route.supportsSharedFlight == expectedSharedFlight)
            check(!route.isOverlay)
        }

        val version = MobileRoute.Version("tv", "10", "Season 1", seasonNumber = 1, detailKey = "cfg:s:10")
        check(version.presentation == RoutePresentation.Sheet)
        check(version.detailKey == "cfg:s:10")
        check(version.isOverlay)
        check(!version.showsRootChrome)

        val local = MobileRoute.Local("content://local/video.mp4")
        check(local.presentation == RoutePresentation.Sheet)
        check(local.isOverlay)
        check(!local.showsRootChrome)

        val settings = MobileRoute.Settings("glass")
        check(settings.presentation == RoutePresentation.Panel)
        check(settings.isOverlay)
        check(!settings.showsRootChrome)

        val player = MobileRoute.Player("Dune", "stream-1", isLocal = false)
        check(player.presentation == RoutePresentation.FullScreen)
        check(player.isOverlay)
        check(!player.showsRootChrome)
    }

    fun replaceTopReplacesCurrentRouteWithoutGrowingBackStack() {
        val nav = MobileNavigationState(initialTab = LiquidRootTab.Live)
        val roomA = MobileRoute.Room(platform = "bilibili", roomId = "1001", title = "Room A")
        val roomB = MobileRoute.Room(platform = "bilibili", roomId = "1002", title = "Room B")
        val roomC = MobileRoute.Room(platform = "douyu", roomId = "2003", title = "Room C")

        nav.push(roomA)
        check(nav.activeStack.size == 2)
        nav.replaceTop(roomB)
        check(nav.activeStack.size == 2)
        check(nav.currentRoute == roomB)
        check(nav.previousRoute == MobileRoute.Live)

        nav.replaceTop(roomC)
        check(nav.activeStack.size == 2)
        check(nav.currentRoute == roomC)
        check(nav.pop())
        check(nav.currentRoute == MobileRoute.Live)

        nav.selectTab(LiquidRootTab.Iptv)
        val ch1 = MobileRoute.Channel(channelId = "cctv1", title = "CCTV-1", sourceId = "src-1")
        val ch2 = MobileRoute.Channel(channelId = "cctv5", title = "CCTV-5", sourceId = "src-1")
        nav.push(ch1)
        nav.replaceTop(ch2)
        check(nav.activeStack.size == 2)
        check(nav.currentRoute == ch2)
        check(nav.pop())
        check(nav.currentRoute == MobileRoute.Iptv)

        val player1 = MobileRoute.Player(title = "Episode 1", streamId = "s1")
        val player2 = MobileRoute.Player(title = "Episode 2", streamId = "s2")
        nav.push(player1)
        nav.replaceTop(player2)
        check(nav.activeStack.size == 2)
        check(nav.currentRoute == player2)
        check(nav.pop())
        check(nav.currentRoute == MobileRoute.Iptv)
    }

    fun catalogMapperMapsMovieTvAnimeAndEmptyStatesSafely() {
        val emptyFeed = MobileCatalogMapper.mapFeed("movie", CatalogState())
        check(emptyFeed.isEmpty)
        check(emptyFeed.heroSlides.isEmpty())
        check(emptyFeed.shelves.isEmpty())

        val movieItem = obj(
            "key" to obj("provider" to "tmdb", "kind" to "movie", "id" to "m1"),
            "title" to "沙丘 2",
            "rating" to "8.6",
            "year" to "2024",
            "posterPath" to "/dune2.jpg",
            "backdropPath" to "/dune2_bg.jpg",
            "overview" to "保罗·厄崔迪与弗雷曼人同行。",
        )
        val tvItem = obj(
            "key" to obj("kind" to "tv", "id" to "t1"),
            "title" to "人生切割术",
            "rating" to "9.1",
            "airDate" to "2022-02-18",
            "posterUrl" to "https://image.tmdb.org/t/p/w500/sev.jpg",
        )
        val animeScheduled = obj(
            "key" to obj("kind" to "anime", "id" to "a1"),
            "title" to "葬送的芙莉莲",
            "score" to "9.2",
            "rank" to 1,
            "posterUrl" to "https://lain.bgm.tv/pic/cover/l/frieren.jpg",
        )
        val animeBrowse = obj(
            "key" to obj("kind" to "anime", "id" to "a2"),
            "title" to "迷宫饭",
            "score" to "8.8",
            "rank" to 2,
            "posterUrl" to "https://lain.bgm.tv/pic/cover/l/dungeon.jpg",
        )

        val state = CatalogState(
            drama = listOf(movieItem, tvItem),
            anime = listOf(animeBrowse, animeScheduled),
            calendar = listOf(
                obj("weekday" to 5, "items" to listOf(animeScheduled)),
            ),
            weekday = 5,
        )

        val movieFeed = MobileCatalogMapper.mapFeed("movie", state, favoriteIds = MobileCatalogMapper.extractFavoriteIds(listOf(movieItem)))
        check(movieFeed.heroSlides.size == 1)
        check(movieFeed.heroSlides.first().id == "m1")
        check(movieFeed.heroSlides.first().isFavorite)
        check(movieFeed.heroSlides.first().sharedKey == "hero-movie-m1")
        check(movieFeed.heroSlides.first().posterUrl.orEmpty().startsWith("https://image.tmdb.org/t/p/"))
        check(movieFeed.shelves.first().aspect == PosterAspect.LandscapeStill)
        val movieKeys = movieFeed.heroSlides.map { it.sharedKey } +
            movieFeed.shelves.flatMap { shelf -> shelf.items.map { it.sharedKey } }
        check(movieKeys.size == movieKeys.toSet().size) { "Duplicate sharedKey found in movieFeed: $movieKeys" }

        val tvFeed = MobileCatalogMapper.mapFeed("tv", state)
        check(tvFeed.heroSlides.size == 1)
        check(tvFeed.heroSlides.first().id == "t1")
        check(tvFeed.heroSlides.first().title == "人生切割术")

        val animeFeed = MobileCatalogMapper.mapFeed("anime", state)
        val calendarShelf = animeFeed.shelves.firstOrNull { it.id == "calendar" }
        check(calendarShelf != null)
        check(calendarShelf.items.first().id == "a1")
        val topShelf = animeFeed.shelves.firstOrNull { it.id == "top" }
        check(topShelf != null)
        check(topShelf.items.first().rank == 1)
        check(topShelf.items.first().id == "a1")
        val animeKeys = animeFeed.heroSlides.map { it.sharedKey } +
            animeFeed.shelves.flatMap { shelf -> shelf.items.map { it.sharedKey } }
        check(animeKeys.size == animeKeys.toSet().size) { "Duplicate sharedKey found in animeFeed: $animeKeys" }
    }
}
