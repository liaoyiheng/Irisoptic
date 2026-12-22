package app.irisoptic.uimobile.home

import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.HeroSlideModel
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.uimobile.detail.DetailMapper
import app.irisoptic.uimobile.navigation.MobileRoute
import java.util.Locale
import kotlinx.serialization.json.JsonObject

private val MovieKinds = setOf("movie", "film")
private val TvKinds = setOf("tv", "series", "show", "drama", "documentary", "variety")

@Immutable
data class DiscoveryShelfModel(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val aspect: PosterAspect,
    val items: List<PosterCardModel>,
    val showRank: Boolean = false,
    val totalPages: Int = 1,
    val page: Int = 1,
)

@Immutable
data class DiscoveryFeedModel(
    val heroSlides: List<HeroSlideModel> = emptyList(),
    val shelves: List<DiscoveryShelfModel> = emptyList(),
    val rawLookup: Map<String, JsonObject> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = heroSlides.isEmpty() && shelves.all { it.items.isEmpty() }
}

/**
 * Pure mapper converting [CatalogState] JSON payloads into UI models for
 * `movie`, `tv`, and `anime` discovery feeds.
 */
object MobileCatalogMapper : CatalogFeedMapper(MobileCatalogImageResolver)

data class CatalogKey(val provider: String, val kind: String, val id: String)

open class CatalogFeedMapper internal constructor(private val images: CatalogImages) {
    internal fun favoriteKey(item: JsonObject): CatalogKey? {
        val key = item.child("key")
        val identity = CatalogKey(key.text("provider"), key.text("kind"), key.text("id"))
        return identity.takeIf { it.provider.isNotBlank() && it.kind.isNotBlank() && it.id.isNotBlank() }
    }

    internal fun withCollectionShelf(
        feed: DiscoveryFeedModel,
        collections: List<app.irisoptic.uimobile.collection.CollectionSummaryUi>,
    ): DiscoveryFeedModel {
        if (collections.isEmpty()) return feed
        val shelves = feed.shelves.filterNot { it.id == "collections" }.toMutableList()
        val cards = collections.map { entry ->
            PosterCardModel(
                id = entry.id, title = entry.title, aspect = PosterAspect.LandscapeStill,
                imageUrl = entry.backdropUrl ?: entry.posterUrl, sharedKey = entry.sharedKey,
                subtitle = if (entry.itemCount > 0) "${entry.itemCount} 部电影" else "电影系列",
            )
        }
        val index = shelves.indexOfFirst { it.showRank }.takeIf { it >= 0 }?.plus(1) ?: minOf(1, shelves.size)
        shelves.add(index, DiscoveryShelfModel("collections", "电影系列合集", aspect = PosterAspect.LandscapeStill, items = cards))
        return feed.copy(shelves = shelves)
    }

    fun mapFeed(
        kind: String,
        catalog: CatalogState,
        favoriteIds: Set<CatalogKey> = emptySet(),
        bangumiArtById: Map<String, JsonObject> = emptyMap(),
    ): DiscoveryFeedModel = when (normalizeCatalogKind(kind)) {
        "movie" -> mapMovieFeed(catalog, favoriteIds)
        "tv" -> mapTvFeed(catalog, favoriteIds)
        "anime" -> mapAnimeFeed(catalog, favoriteIds, bangumiArtById)
        else -> mapMovieFeed(catalog, favoriteIds)
    }

    fun normalizeCatalogKind(raw: String): String = when (raw.lowercase(Locale.US)) {
        "movie", "film" -> "movie"
        "tv", "series", "show", "drama" -> "tv"
        "anime", "bangumi", "subject" -> "anime"
        else -> "movie"
    }

    fun findShelf(
        kind: String,
        shelfId: String,
        catalog: CatalogState,
        favoriteIds: Set<CatalogKey> = emptySet(),
    ): DiscoveryShelfModel? = mapFeed(kind, catalog, favoriteIds)
        .shelves
        .firstOrNull { it.id == shelfId }

    fun extractFavoriteIds(favorites: List<JsonObject>): Set<CatalogKey> =
        favorites.mapNotNullTo(LinkedHashSet(), ::favoriteKey)

    fun isTmdbShelfKind(shelfId: String): Boolean =
        shelfId.startsWith("movie.") || shelfId.startsWith("tv.")

    internal fun detailRoute(kind: String, card: PosterCardModel, raw: JsonObject?): MobileRoute.Detail {
        val landscape = card.aspect == PosterAspect.LandscapeStill
        // The source image is the only cached placeholder, including in a portrait detail header.
        val sourceUrl = card.imageUrl
        return MobileRoute.Detail(
            kind = kind,
            id = card.id,
            title = card.title,
            posterUrl = sourceUrl.takeIf { card.aspect == PosterAspect.Portrait },
            backdropUrl = if (landscape) sourceUrl else raw?.let(::extractDetailBackdropUrl),
            sharedKey = card.sharedKey,
        )
    }

    internal fun detailSeedKey(route: MobileRoute.Detail): JsonObject = DetailMapper.buildCatalogKey(route)

    internal fun idlePosterUrls(shelves: List<DiscoveryShelfModel>): List<String> =
        shelves.asSequence().drop(1).take(2)
            .filter { it.aspect == PosterAspect.Portrait }
            .flatMap { it.items.take(6) }
            .mapNotNull { it.imageUrl?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()
            .toList()

    fun extractDetailPosterUrl(item: JsonObject): String? =
        images.extractPosterUrl(item, IrisImageUsage.HeroPortrait)

    fun extractDetailBackdropUrl(item: JsonObject): String? =
        images.extractBackdropUrl(item, IrisImageUsage.HeroLandscape)

    fun mapTmdbShelvesFeed(
        kind: String,
        rawShelves: List<JsonObject>,
        favoriteIds: Set<CatalogKey> = emptySet(),
    ): DiscoveryFeedModel {
        val normalizedKind = normalizeCatalogKind(kind)
        val nonEmpty = rawShelves.filter { it.items("items").isNotEmpty() }
        if (nonEmpty.isEmpty()) return DiscoveryFeedModel()

        val heroSource = nonEmpty.firstOrNull { it.text("id") == "$normalizedKind.trending" } ?: nonEmpty.first()
        val heroItems = heroSource.items("items")
            .filter { extractStableId(it).isNotBlank() }
            .distinctBy(::extractStableId)
            .take(5)
        val heroSlides = heroItems.map { toHeroSlide(it, normalizedKind, favoriteIds) }

        val rawLookup = heroItems.associateByTo(LinkedHashMap(), ::extractStableId)
        val shelves = nonEmpty.mapNotNull { shelfObj ->
            val shelfId = shelfObj.text("id")
            val shelfTitle = shelfObj.text("title").ifBlank { defaultTmdbShelfTitle(shelfId) }
            val shelfItems = shelfObj.items("items")
                .filter { extractStableId(it).isNotBlank() }
                .distinctBy(::extractStableId)
            if (shelfItems.isEmpty()) return@mapNotNull null
            shelfItems.forEach { item ->
                val itemId = extractStableId(item)
                if (itemId !in rawLookup) rawLookup[itemId] = item
            }
            val isWide = isWideTmdbShelf(shelfId)
            val isTopRated = shelfId.endsWith(".top_rated")
            val cardsSource = if (isTopRated) shelfItems.take(10) else shelfItems
            val aspect = if (isWide) PosterAspect.LandscapeStill else PosterAspect.Portrait
            DiscoveryShelfModel(
                id = shelfId,
                title = shelfTitle,
                aspect = aspect,
                showRank = isTopRated,
                page = shelfObj.number("page", 1L).toInt().coerceAtLeast(1),
                totalPages = shelfObj.number("totalPages", 1L).toInt().coerceAtLeast(1),
                items = cardsSource.mapIndexed { index, item ->
                    toPosterCard(item, normalizedKind, shelfId, aspect, rank = if (isTopRated) index + 1 else null)
                },
            )
        }
        return DiscoveryFeedModel(heroSlides = heroSlides, shelves = shelves, rawLookup = rawLookup)
    }

    private fun mapMovieFeed(
        catalog: CatalogState,
        favoriteIds: Set<CatalogKey>,
    ): DiscoveryFeedModel {
        if (catalog.movieShelves.isNotEmpty()) {
            return mapTmdbShelvesFeed("movie", catalog.movieShelves, favoriteIds)
        }
        val explicitMovies = catalog.drama.filter { extractMediaKind(it) in MovieKinds }
        val pool = (explicitMovies.ifEmpty { catalog.drama })
            .filter { extractStableId(it).isNotBlank() }
            .distinctBy(::extractStableId)
        if (pool.isEmpty()) return DiscoveryFeedModel()

        val heroSlides = pool.take(5).map { toHeroSlide(it, "movie", favoriteIds) }
        val ranked = pool.sortedByDescending(MobileCatalogImageResolver::extractRating).take(10)
        val shelves = buildList {
            add(
                DiscoveryShelfModel(
                    id = "week",
                    title = "本周热门",
                    aspect = PosterAspect.LandscapeStill,
                    items = pool.take(14).map { toPosterCard(it, "movie", "week", PosterAspect.LandscapeStill) },
                ),
            )
            if (ranked.isNotEmpty()) {
                add(
                    DiscoveryShelfModel(
                        id = "top",
                        title = "高分电影 Top 10",
                        aspect = PosterAspect.Portrait,
                        showRank = true,
                        items = ranked.mapIndexed { index, item ->
                            toPosterCard(item, "movie", "top", PosterAspect.Portrait, rank = index + 1)
                        },
                    ),
                )
            }
            add(
                DiscoveryShelfModel(
                    id = "popular",
                    title = "口碑热片",
                    aspect = PosterAspect.Portrait,
                    items = pool.map { toPosterCard(it, "movie", "popular", PosterAspect.Portrait) },
                ),
            )
        }
        return DiscoveryFeedModel(
            heroSlides = heroSlides,
            shelves = shelves,
            rawLookup = pool.associateBy(::extractStableId),
        )
    }

    private fun mapTvFeed(
        catalog: CatalogState,
        favoriteIds: Set<CatalogKey>,
    ): DiscoveryFeedModel {
        if (catalog.tvShelves.isNotEmpty()) {
            return mapTmdbShelvesFeed("tv", catalog.tvShelves, favoriteIds)
        }
        val explicitTv = catalog.drama.filter { extractMediaKind(it) in TvKinds }
        val nonMovies = catalog.drama.filterNot { extractMediaKind(it) in MovieKinds }
        val pool = when {
            explicitTv.isNotEmpty() -> explicitTv
            nonMovies.isNotEmpty() -> nonMovies
            else -> catalog.drama
        }.filter { extractStableId(it).isNotBlank() }.distinctBy(::extractStableId)
        if (pool.isEmpty()) return DiscoveryFeedModel()

        val heroSlides = pool.take(5).map { toHeroSlide(it, "tv", favoriteIds) }
        val ranked = pool.sortedByDescending(MobileCatalogImageResolver::extractRating).take(10)
        val shelves = buildList {
            add(
                DiscoveryShelfModel(
                    id = "week",
                    title = "本周热门",
                    aspect = PosterAspect.LandscapeStill,
                    items = pool.take(14).map { toPosterCard(it, "tv", "week", PosterAspect.LandscapeStill) },
                ),
            )
            if (ranked.isNotEmpty()) {
                add(
                    DiscoveryShelfModel(
                        id = "top",
                        title = "高分剧集 Top 10",
                        aspect = PosterAspect.Portrait,
                        showRank = true,
                        items = ranked.mapIndexed { index, item ->
                            toPosterCard(item, "tv", "top", PosterAspect.Portrait, rank = index + 1)
                        },
                    ),
                )
            }
            add(
                DiscoveryShelfModel(
                    id = "popular",
                    title = "热门剧集",
                    aspect = PosterAspect.Portrait,
                    items = pool.map { toPosterCard(it, "tv", "popular", PosterAspect.Portrait) },
                ),
            )
        }
        return DiscoveryFeedModel(
            heroSlides = heroSlides,
            shelves = shelves,
            rawLookup = pool.associateBy(::extractStableId),
        )
    }

    private fun mapAnimeFeed(
        catalog: CatalogState,
        favoriteIds: Set<CatalogKey>,
        bangumiArtById: Map<String, JsonObject> = emptyMap(),
    ): DiscoveryFeedModel {
        fun artFor(item: JsonObject): JsonObject? {
            val id = extractStableId(item)
            return id.toLongOrNull()?.let(catalog.bangumiArtMap::get) ?: bangumiArtById[id]
        }

        val scheduled = resolveCalendarItems(catalog)
        val browse = catalog.anime
            .filter { extractStableId(it).isNotBlank() }
            .distinctBy(::extractStableId)
        val combined = (scheduled + browse).distinctBy(::extractStableId)
        if (combined.isEmpty()) return DiscoveryFeedModel()

        val heroSlides = combined.take(6).map {
            toHeroSlide(it, "anime", favoriteIds, artFor(it))
        }
        val topRanked = browse.sortedWith(
            compareBy<JsonObject> {
                val rank = it.number("rank")
                if (rank <= 0L) Long.MAX_VALUE else rank
            }.thenByDescending(MobileCatalogImageResolver::extractRating),
        ).take(10)

        val extraShelves = buildAnimeSeasonalAndFormShelves(browse) { item, shelfId ->
            toPosterCard(item, "anime", shelfId, PosterAspect.Portrait, catalogArt = artFor(item))
        }
        val shelves = buildList {
            if (catalog.calendar.isNotEmpty()) {
                add(
                    DiscoveryShelfModel(
                        id = "calendar",
                        title = "每周放送",
                        aspect = PosterAspect.Portrait,
                        items = scheduled.map {
                            toPosterCard(it, "anime", "calendar", PosterAspect.Portrait, catalogArt = artFor(it))
                        },
                    ),
                )
            }
            extraShelves.filter { it.id in setOf("october", "july") }.forEach(::add)
            if (topRanked.isNotEmpty()) {
                add(
                    DiscoveryShelfModel(
                        id = "top",
                        title = "动画排行 Top 10",
                        aspect = PosterAspect.Portrait,
                        showRank = true,
                        items = topRanked.mapIndexed { index, item ->
                            toPosterCard(it = item, kind = "anime", shelfId = "top", aspect = PosterAspect.Portrait, rank = index + 1, catalogArt = artFor(item))
                        },
                    ),
                )
            }
            if (browse.isNotEmpty()) {
                add(
                    DiscoveryShelfModel(
                        id = "popular",
                        title = "热门动画",
                        aspect = PosterAspect.Portrait,
                        items = browse.map {
                            toPosterCard(it, "anime", "popular", PosterAspect.Portrait, catalogArt = artFor(it))
                        },
                    ),
                )
            }
            extraShelves.filterNot { it.id in setOf("october", "july") }.forEach(::add)
        }
        return DiscoveryFeedModel(
            heroSlides = heroSlides,
            shelves = shelves,
            rawLookup = combined.associateBy(::extractStableId),
        )
    }

    private fun resolveCalendarItems(catalog: CatalogState): List<JsonObject> {
        val dayEntry = catalog.calendar.firstOrNull { day ->
            day.number("weekday", day.number("id")).toInt() == catalog.weekday
        }
        return dayEntry?.items("items")
            .orEmpty()
            .filter { extractStableId(it).isNotBlank() }
            .distinctBy(::extractStableId)
    }

    private fun toHeroSlide(
        item: JsonObject,
        kind: String,
        favoriteIds: Set<CatalogKey>,
        catalogArt: JsonObject? = null,
    ): HeroSlideModel {
        val id = extractStableId(item)
        val title = images.extractTitle(item)
        val overview = item.text("overview", item.text("summary", item.text("tagline")))
        val badge = images.formatRating(images.extractRating(item))?.let { "★ $it" }
        val meta = images.buildMetaLine(item, includeRating = badge == null)
        val art = resolveItemTmdbArt(item, catalogArt)
        val artBackdrop = art?.text("backdropUrl")?.takeIf(String::isNotBlank)
            ?.let { images.resolveBackdropUrl(it, IrisImageUsage.HeroLandscape) }
        val artPoster = art?.text("posterUrl")?.takeIf(String::isNotBlank)
            ?.let { images.resolvePosterUrl(it, IrisImageUsage.HeroPortrait) }
        val rawBackdrop = images.extractBackdropUrl(item, IrisImageUsage.HeroLandscape)
        val bestGalleryPoster = images.selectBestHeroPoster(item)
        val rawPoster = bestGalleryPoster ?: images.extractPosterUrl(item, IrisImageUsage.HeroPortrait)
        val isFallbackAnimeCover = kind == "anime" && art == null && rawBackdrop == rawPoster
        val backdrop = artBackdrop ?: if (isFallbackAnimeCover) null else rawBackdrop
        val poster = artPoster ?: rawPoster
        val logoUrl = images.extractHeroLogoUrl(item, art)
        return HeroSlideModel(
            id = id,
            title = title,
            subtitle = overview,
            meta = meta,
            badge = badge,
            backdropUrl = backdrop,
            posterUrl = poster,
            isFavorite = favoriteKey(item) in favoriteIds,
            sharedKey = "hero-$kind-$id",
            logoUrl = logoUrl,
            categoryBadge = resolveHeroCategoryBadge(item, kind),
        )
    }

    private fun toPosterCard(
        it: JsonObject,
        kind: String,
        shelfId: String,
        aspect: PosterAspect,
        rank: Int? = null,
        catalogArt: JsonObject? = null,
    ): PosterCardModel {
        val id = extractStableId(it)
        val art = resolveItemTmdbArt(it, catalogArt)
        val artBackdrop = art?.text("backdropUrl")?.takeIf(String::isNotBlank)
            ?.let { url -> images.resolveBackdropUrl(url, IrisImageUsage.LandscapeCard) }
        val artPoster = art?.text("posterUrl")?.takeIf(String::isNotBlank)
            ?.let { url -> images.resolvePosterUrl(url, IrisImageUsage.PosterCard) }
        val imageUrl = if (aspect == PosterAspect.LandscapeStill) {
            artBackdrop ?: images.extractBackdropUrl(it, IrisImageUsage.LandscapeCard)
        } else {
            artPoster ?: images.extractPosterUrl(it, IrisImageUsage.PosterCard)
        }
        val title = images.extractTitle(it)
        val rating = images.formatRating(images.extractRating(it))
        val logoUrl = images.extractHeroLogoUrl(it, art).takeIf { aspect == PosterAspect.LandscapeStill }
        val subtitle = images.buildPosterSubtitle(it, title, aspect, rank, isReleaseTmdbShelf(shelfId))
        return PosterCardModel(
            id = id,
            title = title,
            subtitle = subtitle,
            imageUrl = imageUrl,
            aspect = aspect,
            rating = rating,
            rank = rank,
            sharedKey = "shelf-$shelfId-$kind-$id",
            logoUrl = logoUrl,
        )
    }

    private fun resolveItemTmdbArt(item: JsonObject, catalogArt: JsonObject?): JsonObject? =
        catalogArt?.takeIf(::hasUsableTmdbArt) ?: item.child("tmdbArt").takeIf(::hasUsableTmdbArt)

    private fun hasUsableTmdbArt(art: JsonObject): Boolean =
        art.isNotEmpty() && (
            art.text("status") == "matched" ||
                art.text("backdropUrl").isNotBlank() ||
                art.text("posterUrl").isNotBlank() ||
                art.text("logoUrl").isNotBlank()
            )

    internal fun extractStableId(item: JsonObject): String {
        val keyObj = item.child("key")
        val candidates = listOf(
            keyObj.text("id"),
            keyObj.text("subjectId"),
            item.text("id"),
            item.text("subjectId"),
            item.text("tmdbId"),
        )
        return candidates.firstOrNull { it.isNotBlank() }.orEmpty()
    }

    internal fun extractMediaKind(item: JsonObject): String {
        val candidates = listOf(
            item.child("key").text("kind"),
            item.text("mediaType"),
            item.text("media_type"),
            item.text("kind"),
            item.text("type"),
        )
        return candidates.firstOrNull { it.isNotBlank() }?.lowercase(Locale.US).orEmpty()
    }
}
