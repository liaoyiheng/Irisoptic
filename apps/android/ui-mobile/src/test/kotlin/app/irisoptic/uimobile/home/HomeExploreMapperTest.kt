package app.irisoptic.uimobile.home

import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.corebridge.obj
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.irisImageMemoryCacheKey
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.uimobile.collection.extractCollectionDetail
import app.irisoptic.uimobile.collection.extractCollectionIndex
import app.irisoptic.uimobile.collection.resolveCollectionHeroHeight
import app.irisoptic.uimobile.collection.resolveCollectionIndexTileHeight
import app.irisoptic.uimobile.collection.resolveCollectionRailCardWidth
import app.irisoptic.uimobile.detail.detailPlaceholderKey
import app.irisoptic.uimobile.explore.ExploreCalendarPeriod
import app.irisoptic.uimobile.explore.ExploreCatalogOptions
import app.irisoptic.uimobile.explore.ExploreDate
import app.irisoptic.uimobile.explore.ExploreFilterState
import app.irisoptic.uimobile.explore.ExploreMapper
import app.irisoptic.uimobile.explore.ExploreMode
import app.irisoptic.uimobile.explore.exploreCalendarResetKey
import app.irisoptic.uimobile.explore.exploreFilterResetKey
import app.irisoptic.uimobile.explore.exploreScrollStateKey
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonArray
import androidx.compose.ui.unit.dp

/**
 * Standalone dependency-free JVM checks for Home, Explore, and Collection mappers:
 * - IrisTmdbImageSizing tiers (w500 portrait cards, w780 landscape cards, strict no portrait fallback)
 * - Multi-slide Bangumi Hero art & logoUrl consumption
 * - extractStableId strict empty-on-missing (never title fallback) & "film" -> "movie" normalization
 * - Explore per-mode scroll keys, filter/calendar reset keys, and paginated dedup
 */
object HomeExploreMapperTest {
    @JvmStatic
    fun main(args: Array<String>) {
        posterAndLandscapeCardSizingAndStrictBackdrop()
        heroSlideConsumesMultiSlideBangumiArtAndLogo()
        detailSeedsAndLandscapeCacheIdentity()
        idlePostersRespectShelfAndCardBounds()
        extractStableIdNeverFallsBackToTitleAndNormalizesFilm()
        exploreModeKeysResetKeysAndPaginationDedup()
        collectionIndexAggregationAndMemberIdSafety()
        favoriteKeysAndEmptyShelves()
        relativeImagesUseSettings()
        s2aCatalogExploreAndCollectionChecks()
        println("10 Home/Explore/Collection mapper checks passed")
    }

    private fun favoriteKeysAndEmptyShelves() {
        fun item(provider: String, kind: String) =
            obj("key" to obj("provider" to provider, "kind" to kind, "id" to "123"))
        val movie = item("tmdb", "movie")
        val favorites = MobileCatalogMapper.extractFavoriteIds(listOf(movie, obj("id" to "123")))
        check(favorites == setOf(CatalogKey("tmdb", "movie", "123")))
        check(MobileCatalogMapper.favoriteKey(item("bangumi", "movie")) !in favorites)
        check(MobileCatalogMapper.favoriteKey(item("tmdb", "tv")) !in favorites)
        val trending = obj("id" to "movie.trending", "items" to listOf(movie))
        val other = obj("id" to "other", "items" to listOf(item("bangumi", "movie")))
        val feed = MobileCatalogMapper.mapTmdbShelvesFeed("movie", listOf(other, trending), favorites)
        check(feed.heroSlides.single().isFavorite)
        check(feed.rawLookup[feed.heroSlides.single().id] == movie)
        check(!MobileCatalogMapper.mapTmdbShelvesFeed("movie", listOf(other), favorites).heroSlides.single().isFavorite)
        check(resolveDiscoverStatus(false, false, false, false, true, false) == StatusKind.Empty)
        check(resolveDiscoverStatus(false, true, false, false, true, false) == StatusKind.Loading)
    }

    private fun relativeImagesUseSettings() {
        val images = CatalogImages("https://cdn.example/t/p/", "https://bgm.example/")
        val usage = app.irisoptic.designsystem.IrisImageUsage.PosterCard
        check(images.resolvePosterUrl("/pic/test.jpg", usage) == "https://bgm.example/pic/test.jpg")
        check(images.resolvePosterUrl("/a.jpg", usage) == "https://cdn.example/t/p/w500/a.jpg")
        val hit = obj("id" to "1", "kind" to "movie", "posterPath" to "/a.jpg")
        val groups = app.irisoptic.uimobile.search.parseCatalogSearchGroups(listOf(hit), emptyList(), images)
        check(groups.movieHits.single().posterUrl == "https://cdn.example/t/p/w500/a.jpg")
        check(images.resolvePosterUrl("//other.example/a.jpg", usage) == "https://other.example/a.jpg")
    }

    fun posterAndLandscapeCardSizingAndStrictBackdrop() {
        val movieWithBoth = obj(
            "id" to "101",
            "title" to "沙丘 2",
            "posterUrl" to "https://image.tmdb.org/t/p/original/dune_poster.jpg",
            "backdropUrl" to "https://image.tmdb.org/t/p/original/dune_backdrop.jpg",
            "rating" to "8.4",
        )
        val moviePosterOnly = obj(
            "id" to "102",
            "title" to "仅竖图电影",
            "posterUrl" to "https://image.tmdb.org/t/p/w780/portrait_only.jpg",
            "rating" to "7.9",
        )
        val trendingShelf = obj(
            "id" to "movie.trending",
            "title" to "本周趋势电影",
            "items" to JsonArray(listOf(movieWithBoth, moviePosterOnly)),
        )
        val popularShelf = obj(
            "id" to "movie.popular",
            "title" to "热门电影",
            "items" to JsonArray(listOf(movieWithBoth, moviePosterOnly)),
        )

        val feed = MobileCatalogMapper.mapFeed(
            kind = "movie",
            catalog = CatalogState(movieShelves = listOf(trendingShelf, popularShelf)),
        )
        val trending = feed.shelves.first { it.id == "movie.trending" }
        val popular = feed.shelves.first { it.id == "movie.popular" }

        check(trending.aspect == PosterAspect.LandscapeStill)
        check(trending.items[0].imageUrl == "https://image.tmdb.org/t/p/w780/dune_backdrop.jpg")
        // Must NEVER pass vertical posterUrl into a LandscapeStill shelf card
        check(trending.items[1].imageUrl == null)

        check(popular.aspect == PosterAspect.Portrait)
        check(popular.items[0].imageUrl == "https://image.tmdb.org/t/p/w500/dune_poster.jpg")
        check(popular.items[1].imageUrl == "https://image.tmdb.org/t/p/w500/portrait_only.jpg")
    }

    fun heroSlideConsumesMultiSlideBangumiArtAndLogo() {
        val anime1 = obj(
            "id" to "4001",
            "title" to "葬送的芙莉莲",
            "posterUrl" to "https://lain.bgm.tv/pic/cover/l/frieren.jpg",
            "backdropUrl" to "https://lain.bgm.tv/pic/cover/l/frieren.jpg",
            "rating" to "9.1",
        )
        val anime2 = obj(
            "id" to "4002",
            "title" to "迷宫饭",
            "posterUrl" to "https://lain.bgm.tv/pic/cover/l/dungeon.jpg",
            "backdropUrl" to "https://lain.bgm.tv/pic/cover/l/dungeon.jpg",
            "rating" to "8.6",
        )
        val anime3 = obj(
            "id" to "4003",
            "title" to "无跨库图番剧",
            "posterUrl" to "https://lain.bgm.tv/pic/cover/l/no_art.jpg",
            "backdropUrl" to "https://lain.bgm.tv/pic/cover/l/no_art.jpg",
        )
        val artMap = mapOf(
            4001L to obj(
                "subjectId" to 4001,
                "status" to "matched",
                "backdropUrl" to "https://image.tmdb.org/t/p/w780/frieren_bg.jpg",
                "posterUrl" to "https://image.tmdb.org/t/p/w500/frieren_poster.jpg",
                "logoUrl" to "https://image.tmdb.org/t/p/w500/frieren_logo.png",
            ),
            4002L to obj(
                "subjectId" to 4002,
                "status" to "matched",
                "backdropUrl" to "https://image.tmdb.org/t/p/w780/dungeon_bg.jpg",
                "posterUrl" to "https://image.tmdb.org/t/p/w500/dungeon_poster.jpg",
                "logoUrl" to "https://image.tmdb.org/t/p/w300/dungeon_logo.svg",
            ),
        )

        val feed = MobileCatalogMapper.mapFeed(
            kind = "anime",
            catalog = CatalogState(anime = listOf(anime1, anime2, anime3), bangumiArtMap = artMap),
        )
        check(feed.heroSlides.size == 3)
        check(feed.heroSlides[0].logoUrl == "https://image.tmdb.org/t/p/original/frieren_logo.png")
        check(feed.heroSlides[0].backdropUrl == "https://image.tmdb.org/t/p/w1280/frieren_bg.jpg")
        check(feed.heroSlides[0].posterUrl == "https://image.tmdb.org/t/p/w780/frieren_poster.jpg")

        // Slide 2 also receives matched TMDB art & logoUrl (not just slide 0)
        check(feed.heroSlides[1].logoUrl == "https://image.tmdb.org/t/p/original/dungeon_logo.svg")
        check(feed.heroSlides[1].backdropUrl == "https://image.tmdb.org/t/p/w1280/dungeon_bg.jpg")
        check(feed.heroSlides[1].posterUrl == "https://image.tmdb.org/t/p/w780/dungeon_poster.jpg")

        // Slide 3 has no TMDB art and raw backdrop == raw poster -> ambient contain, backdrop cleared
        check(feed.heroSlides[2].backdropUrl == null)
        check(!feed.heroSlides[2].useAmbientContain)
    }

    fun detailSeedsAndLandscapeCacheIdentity() {
        val raw = obj(
            "id" to 82,
            "title" to "横卡",
            "posterUrl" to "/portrait.jpg",
            "backdropUrl" to "/scene.jpg",
            "rating" to 8.4,
        )
        val feed = MobileCatalogMapper.mapTmdbShelvesFeed(
            "tv", listOf(obj("id" to "tv.trending", "items" to JsonArray(listOf(raw)))),
        )
        val card = feed.shelves.single().items.single()
        val route = MobileCatalogMapper.detailRoute("tv", card, raw)
        check(feed.rawLookup[route.id] == raw)
        check(MobileCatalogMapper.detailSeedKey(route) == obj("provider" to "tmdb", "kind" to "tv", "id" to "82"))
        check(MobileCatalogMapper.detailSeedKey(route.copy(kind = "film")) ==
            obj("provider" to "tmdb", "kind" to "movie", "id" to "82"))
        check(MobileCatalogMapper.detailSeedKey(route.copy(kind = "anime")) ==
            obj("provider" to "bangumi", "kind" to "subject", "id" to "82"))
        val url = checkNotNull(card.imageUrl)
        check(url.endsWith("/w780/scene.jpg"))
        check(!card.subtitle.orEmpty().contains("★") && card.rating == "8.4")
        check(route.posterUrl == null && route.backdropUrl == url && route.sharedKey == card.sharedKey)
        val key = irisImageMemoryCacheKey(url, IrisImageUsage.LandscapeCard, 464, 261)
        check(detailPlaceholderKey(route.backdropUrl, IrisImageUsage.LandscapeCard, 464, 261) == key)
        check(MobileCatalogMapper.detailRoute("tv", card.copy(imageUrl = null), raw).posterUrl == null)
    }

    fun idlePostersRespectShelfAndCardBounds() {
        fun shelf(id: String, vararg names: String) = DiscoveryShelfModel(
            id = id, title = id, aspect = PosterAspect.Portrait,
            items = names.mapIndexed { i, name -> PosterCardModel(id = "$id-$i", title = name, imageUrl = name) },
        )
        val shelves = listOf(
            shelf("first", "skip-first"),
            shelf("second", "a", "b", "c", "d", "e", "f", "skip-seventh"),
            shelf("third", "b", "  g  ", " ", "h", "i", "j", "skip-last"),
            shelf("fourth", "skip-fourth"),
        )
        check(MobileCatalogMapper.idlePosterUrls(shelves) == listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"))
        check(MobileCatalogMapper.idlePosterUrls(shelves.take(1)).isEmpty())
        val landscape = shelves[1].copy(aspect = PosterAspect.LandscapeStill)
        check(MobileCatalogMapper.idlePosterUrls(listOf(shelves.first(), landscape)).isEmpty())
    }

    fun extractStableIdNeverFallsBackToTitleAndNormalizesFilm() {
        val noIdItem = obj("title" to "无编号片名", "name" to "Fallback Name")
        check(MobileCatalogMapper.extractStableId(noIdItem) == "")
        check(ExploreMapper.extractStableId(noIdItem) == "")
        check(app.irisoptic.uimobile.collection.extractStableId(noIdItem) == "")

        check(MobileCatalogMapper.normalizeCatalogKind("film") == "movie")
        check(MobileCatalogMapper.normalizeCatalogKind("FILM") == "movie")
        check(ExploreCatalogOptions.normalizeKind("film") == "movie")

        val validFilm = obj(
            "id" to "550",
            "kind" to "film",
            "title" to "搏击俱乐部",
            "posterUrl" to "https://image.tmdb.org/t/p/original/fc.jpg",
        )
        val feed = MobileCatalogMapper.mapFeed(
            kind = "film",
            catalog = CatalogState(drama = listOf(noIdItem, validFilm)),
        )
        check(feed.heroSlides.size == 1)
        check(feed.heroSlides[0].id == "550")
    }

    fun exploreModeKeysResetKeysAndPaginationDedup() {
        val movieFilterKey = exploreScrollStateKey("film", ExploreMode.Filter)
        val tvFilterKey = exploreScrollStateKey("tv", ExploreMode.Filter)
        val animeFilterKey = exploreScrollStateKey("anime", ExploreMode.Filter)
        val animeCalKey = exploreScrollStateKey("anime", ExploreMode.Calendar)
        check(setOf(movieFilterKey, tvFilterKey, animeFilterKey, animeCalKey).size == 4)
        check(movieFilterKey == "movie:filter")

        val defaultFilter = ExploreFilterState()
        val genreFilter = defaultFilter.copy(genre = "878")
        val regionFilter = defaultFilter.copy(region = "JP")
        val decadeFilter = defaultFilter.copy(decade = "2020")
        check(exploreFilterResetKey("movie", defaultFilter) != exploreFilterResetKey("movie", genreFilter))
        check(exploreFilterResetKey("movie", genreFilter) != exploreFilterResetKey("movie", regionFilter))
        check(exploreFilterResetKey("movie", regionFilter) != exploreFilterResetKey("movie", decadeFilter))

        val date = ExploreDate(2026, 12, 14)
        check(
            exploreCalendarResetKey("anime", ExploreCalendarPeriod.Month, date, "main", 1) !=
                exploreCalendarResetKey("anime", ExploreCalendarPeriod.Month, date, "main", 2),
        )

        val page1Item = obj("id" to "701", "title" to "星际穿越", "posterUrl" to "https://image.tmdb.org/t/p/original/inter.jpg")
        val duplicatePage2Item = obj("id" to "701", "title" to "星际穿越", "posterUrl" to "https://image.tmdb.org/t/p/w780/inter.jpg")
        val missingIdItem = obj("title" to "缺ID条目")
        val mapped = ExploreMapper.mapCardItems(listOf(page1Item, duplicatePage2Item, missingIdItem), kind = "film")
        check(mapped.size == 1)
        check(mapped[0].id == "701")
        check(mapped[0].card.imageUrl == "https://image.tmdb.org/t/p/w500/inter.jpg")
    }

    fun collectionIndexAggregationAndMemberIdSafety() {
        val fetched = mapOf(
            "119" to obj(
                "id" to "119",
                "name" to "指环王系列",
                "backdropUrl" to "https://image.tmdb.org/t/p/original/lotr_bg.jpg",
                "posterUrl" to "https://image.tmdb.org/t/p/original/lotr_p.jpg",
                "parts" to JsonArray(
                    listOf(
                        obj("id" to "120", "title" to "护戒使者", "posterUrl" to "https://image.tmdb.org/t/p/original/p1.jpg"),
                        obj("title" to "未编号衍生作", "posterUrl" to "https://image.tmdb.org/t/p/original/p2.jpg"),
                    ),
                ),
            ),
        )
        val index = extractCollectionIndex(CatalogState(), fetched)
        val shelf = MobileCatalogMapper.withCollectionShelf(DiscoveryFeedModel(), index).shelves.single()
        check(shelf.id == "collections" && shelf.aspect == PosterAspect.LandscapeStill)
        check(shelf.items.first().sharedKey == index.first().sharedKey)
        check(shelf.items.first().imageUrl == (index.first().backdropUrl ?: index.first().posterUrl))
        check(app.irisoptic.uimobile.collection.collectionSpan(0) == 2)
        check(app.irisoptic.uimobile.collection.collectionSpan(1) == 1)
        check(index.size == 1)
        check(index[0].id == "119")
        check(index[0].backdropUrl == "https://image.tmdb.org/t/p/w780/lotr_bg.jpg")
        check(index[0].posterUrl == "https://image.tmdb.org/t/p/w500/lotr_p.jpg")

        val detail = extractCollectionDetail(
            route = MobileRoute.Collection(id = "119", title = "指环王系列"),
            catalogState = CatalogState(tmdbCollection = fetched["119"]),
        )
        check(detail.members.size == 2)
        val linked = detail.members.first { it.title == "护戒使者" }
        val unlinked = detail.members.first { it.title == "未编号衍生作" }
        check(linked.id == "120" && linked.isNavigable)
        check(linked.posterUrl == "https://image.tmdb.org/t/p/w500/p1.jpg")
        check(unlinked.id == "" && !unlinked.isNavigable)
    }

    private fun s2aCatalogExploreAndCollectionChecks() {
        val wideMovie = obj(
            "id" to "11",
            "title" to "沙丘",
            "originalTitle" to "Dune",
            "backdropUrl" to "https://image.tmdb.org/t/p/original/d_bg.jpg",
            "posterUrl" to "https://image.tmdb.org/t/p/original/d_p.jpg",
            "logoUrl" to "https://image.tmdb.org/t/p/original/d_logo.png",
            "releaseDate" to "2024-03-08",
            "rating" to 8.3,
        )
        val extraMovies = (1..12).map { i ->
            obj("id" to "${100 + i}", "title" to "片$i", "posterUrl" to "/p$i.jpg", "releaseDate" to "2025-10-01", "rating" to 8.0)
        }
        val movieFeed = MobileCatalogMapper.mapTmdbShelvesFeed(
            "movie",
            listOf(
                obj("id" to "movie.trending", "items" to JsonArray(listOf(wideMovie))),
                obj("id" to "movie.now_playing", "items" to JsonArray(listOf(wideMovie))),
                obj("id" to "movie.top_rated", "items" to JsonArray(extraMovies)),
            ),
        )
        check(movieFeed.heroSlides.first().categoryBadge == "电影")
        val trendingCard = movieFeed.shelves.first { it.id == "movie.trending" }.items.single()
        check(trendingCard.logoUrl == "https://image.tmdb.org/t/p/original/d_logo.png")
        check(!trendingCard.subtitle.orEmpty().contains("★"))
        val nowPlaying = movieFeed.shelves.first { it.id == "movie.now_playing" }
        check(nowPlaying.items.single().subtitle?.contains("2024-03-08") == true)
        check(nowPlaying.items.single().logoUrl == null)
        val topMovieShelf = movieFeed.shelves.first { it.id == "movie.top_rated" }
        check(topMovieShelf.title == "高分电影 Top 10" && topMovieShelf.items.size == 10)

        val tvFeed = MobileCatalogMapper.mapTmdbShelvesFeed(
            "tv",
            listOf(obj("id" to "tv.airing_today", "items" to JsonArray(listOf(wideMovie)))),
        )
        check(tvFeed.heroSlides.single().categoryBadge == "剧集")
        check(tvFeed.shelves.single().aspect == PosterAspect.LandscapeStill)
        check(tvFeed.shelves.single().title == "今日播出")

        val animeTv = obj("id" to "501", "title" to "秋番TV", "form" to "TV", "airDate" to "2026-10-02", "posterUrl" to "https://lain.bgm.tv/pic/cover/l/a.jpg")
        val animeOva = obj("id" to "502", "title" to "夏番OVA", "form" to "OVA", "airDate" to "2026-07-15", "posterUrl" to "https://lain.bgm.tv/pic/cover/l/b.jpg")
        val animeFeed = MobileCatalogMapper.mapFeed("anime", CatalogState(anime = listOf(animeTv, animeOva)))
        check(animeFeed.heroSlides.first().categoryBadge == "TV")
        check(animeFeed.shelves.any { it.id == "october" && it.title == "十月新作" })
        check(animeFeed.shelves.any { it.id == "july" && it.title == "七月新作" })
        check(animeFeed.shelves.any { it.id == "tv" && it.title == "TV 动画" })
        check(animeFeed.shelves.any { it.id == "ova" && it.title == "OVA" })

        check(ExploreCatalogOptions.DefaultCalendarPeriod == ExploreCalendarPeriod.Day)
        check(ExploreCatalogOptions.calendarTitle("movie") == "发行日历")
        check(ExploreCatalogOptions.calendarTitle("tv") == "播出日历")
        check(ExploreCatalogOptions.calendarTitle("anime") == "每周放送")

        check(resolveCollectionHeroHeight(1000.dp) == 460.dp)
        check(resolveCollectionHeroHeight(400.dp) == 220.dp)
        check(resolveCollectionIndexTileHeight(1000.dp, isWideLayout = true, isHeroTile = true) == 360.dp)
        check(resolveCollectionIndexTileHeight(1000.dp, isWideLayout = true, isHeroTile = false) == 200.dp)
        check(resolveCollectionRailCardWidth(390.dp, isWideLayout = false) == (390.dp * 0.31f))
        check(resolveCollectionRailCardWidth(1000.dp, isWideLayout = true) == 170.dp)
    }
}
