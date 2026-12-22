package app.irisoptic.uimobile.collection

import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

private const val TmdbCollectionPosterBase = "https://image.tmdb.org/t/p/w500"
private const val TmdbCollectionBackdropBase = "https://image.tmdb.org/t/p/w780"

internal val FeaturedTmdbCollectionIds: List<Long> = listOf(
    119L,
    1241L,
    86311L,
    10L,
    263L,
    328L,
    726871L,
    10194L,
    87359L,
    9485L,
    645L,
    2344L,
)

@Immutable
data class CollectionSummaryUi(
    val id: String,
    val title: String,
    val originalTitle: String?,
    val backdropUrl: String?,
    val posterUrl: String?,
    val itemCount: Int,
    val overview: String?,
) {
    val sharedKey: String
        get() = "collection-$id"
}

@Immutable
data class CollectionMemberUi(
    val id: String,
    val kind: String,
    val title: String,
    val originalTitle: String?,
    val releaseDate: String?,
    val year: Int?,
    val rating: Double?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val overview: String?,
    val isNavigable: Boolean,
) {
    val ratingText: String?
        get() = rating?.takeIf { it > 0.0 }?.let { String.format("%.1f", it) }

    val releaseLabel: String?
        get() = releaseDate?.takeIf { it.isNotBlank() } ?: year?.takeIf { it > 0 }?.toString()

    val sharedKey: String
        get() = "detail-$kind-$id"

    fun toPosterCardModel(): PosterCardModel = PosterCardModel(
        id = if (id.isNotBlank()) "$kind-$id" else "$kind-unlinked-${title.hashCode()}",
        title = title,
        subtitle = releaseLabel,
        imageUrl = posterUrl ?: backdropUrl,
        aspect = PosterAspect.Portrait,
        rating = ratingText,
        badge = if (!isNavigable) "仅列入合集" else null,
        sharedKey = sharedKey,
    )
}

@Immutable
data class CollectionDetailUi(
    val id: String,
    val title: String,
    val originalTitle: String?,
    val heroImageUrl: String?,
    val posterUrl: String?,
    val overview: String?,
    val members: List<CollectionMemberUi>,
    val galleryImages: List<String> = emptyList(),
    val heroBackdropUrl: String? = null,
    val heroPosterUrl: String? = null,
)

fun extractCollectionIndex(
    catalogState: CatalogState,
    fetchedCollections: Map<String, JsonObject> = emptyMap(),
): List<CollectionSummaryUi> {
    val collected = LinkedHashMap<String, CollectionSummaryUi>()
    val candidates = mutableListOf<JsonObject>()

    candidates.addAll(fetchedCollections.values)
    catalogState.tmdbCollection?.let { candidates.add(it) }
    val detailSources = buildList {
        catalogState.detail?.let(::add)
        addAll(catalogState.detailCache.values)
    }
    detailSources.forEach { detail ->
        candidates.addAll(detail.items("collections"))
        val inner = detail.child("detail")
        candidates.addAll(inner.items("collections"))
        val belongs = detail.child("belongsToCollection").takeIf(JsonObject::isNotEmpty)
            ?: inner.child("belongsToCollection").takeIf(JsonObject::isNotEmpty)
        if (belongs != null) candidates.add(belongs)
    }

    val shelfItems = catalogState.movieShelves.flatMap { it.items("items") }
    (shelfItems + catalogState.drama + catalogState.discover + catalogState.results).forEach { item ->
        val belongs = item.child("belongsToCollection").takeIf(JsonObject::isNotEmpty)
            ?: item.child("belongs_to_collection").takeIf(JsonObject::isNotEmpty)
        if (belongs != null) candidates.add(belongs)
        candidates.addAll(item.items("collections"))
        val keyKind = item.child("key").text("kind")
        if (keyKind.equals("collection", ignoreCase = true)) {
            candidates.add(item)
        }
    }

    for (raw in candidates) {
        val summary = parseCollectionSummary(raw) ?: continue
        val existing = collected[summary.id]
        if (existing == null || summary.itemCount > existing.itemCount) {
            collected[summary.id] = summary
        }
    }
    return collected.values.sortedWith(
        compareByDescending<CollectionSummaryUi> { it.itemCount }.thenBy { it.title },
    )
}

fun extractCollectionDetail(
    route: MobileRoute.Collection,
    catalogState: CatalogState,
): CollectionDetailUi {
    val raw = catalogState.tmdbCollection?.takeIf { matchesCollectionId(it, route.id) }
    val parts = raw?.items("parts").orEmpty()
    val members = parts
        .mapNotNull(::parseCollectionMember)
        .distinctBy { "${it.kind}:${it.id}:${it.title}" }
        .sortedWith(compareBy<CollectionMemberUi> { releaseSortKey(it) }.thenBy { it.title })

    val imagesObj = raw?.child("images")
    val backdropGallery = buildList {
        val seen = LinkedHashSet<String>()
        imagesObj?.items("backdrops")?.forEach { img ->
            val url = resolveCollectionImageUrl(img.text("url"), TmdbCollectionBackdropBase, IrisImageUsage.HeroLandscape)
            if (url != null && seen.add(url)) add(url)
        }
    }
    val galleryImages = buildList {
        val seen = LinkedHashSet<String>()
        backdropGallery.forEach { url ->
            val sized = sizeTmdbUrl(url, IrisImageUsage.LandscapeCard) ?: url
            if (seen.add(sized)) add(sized)
        }
        imagesObj?.items("posters")?.forEach { img ->
            val url = resolveCollectionImageUrl(img.text("url"), TmdbCollectionPosterBase, IrisImageUsage.PosterCard)
            if (url != null && seen.add(url)) add(url)
        }
    }.take(16)

    val title = raw?.text("name", raw.text("title"))?.ifBlank { null }
        ?: route.title.ifBlank { "电影系列" }
    val originalTitle = raw?.text("originalName", raw.text("originalTitle"))
        ?.takeIf { it.isNotBlank() && it != title }
    val posterUrl = resolveCollectionImageUrl(raw?.text("posterUrl"), TmdbCollectionPosterBase, IrisImageUsage.PosterCard)
    val heroPosterUrl = resolveCollectionImageUrl(raw?.text("posterUrl"), TmdbCollectionPosterBase, IrisImageUsage.HeroPortrait)
        ?: members.firstNotNullOfOrNull { sizeTmdbUrl(it.posterUrl, IrisImageUsage.HeroPortrait) }
    val heroBackdropUrl = resolveCollectionImageUrl(raw?.text("backdropUrl"), TmdbCollectionBackdropBase, IrisImageUsage.HeroLandscape)
        ?: backdropGallery.firstOrNull()
        ?: resolveCollectionImageUrl(route.backdropUrl, TmdbCollectionBackdropBase, IrisImageUsage.HeroLandscape)
        ?: members.firstNotNullOfOrNull { sizeTmdbUrl(it.backdropUrl, IrisImageUsage.HeroLandscape) }
    val heroImageUrl = heroBackdropUrl ?: heroPosterUrl
    val overview = raw?.text("overview")?.ifBlank { null }

    return CollectionDetailUi(
        id = route.id,
        title = title,
        originalTitle = originalTitle,
        heroImageUrl = heroImageUrl,
        posterUrl = posterUrl,
        overview = overview,
        members = members,
        galleryImages = galleryImages,
        heroBackdropUrl = heroBackdropUrl,
        heroPosterUrl = heroPosterUrl,
    )
}

internal fun matchesCollectionId(raw: JsonObject, routeId: String): Boolean {
    val idText = extractStableId(raw)
    if (idText.isNotBlank()) return idText == routeId
    val idNum = raw.number("id", -1L)
    return idNum > 0L && idNum.toString() == routeId
}

private fun parseCollectionSummary(raw: JsonObject): CollectionSummaryUi? {
    val id = extractStableId(raw)
    val title = raw.text("title", raw.text("name"))
    if (id.isBlank() || title.isBlank()) return null
    val partsCount = raw.items("parts").size
        .takeIf { it > 0 }
        ?: raw.items("items").size.takeIf { it > 0 }
        ?: raw.number("partCount", raw.number("count", 0L)).toInt()
    val original = raw.text("originalTitle", raw.text("originalName")).takeIf { it.isNotBlank() && it != title }
    val rawBackdrop = raw.text("backdropUrl", raw.text("backdropPath", raw.text("backdrop_path")))
    val rawPoster = raw.text("posterUrl", raw.text("posterPath", raw.text("poster_path")))
    return CollectionSummaryUi(
        id = id,
        title = title,
        originalTitle = original,
        backdropUrl = resolveCollectionImageUrl(rawBackdrop, TmdbCollectionBackdropBase, IrisImageUsage.LandscapeCard),
        posterUrl = resolveCollectionImageUrl(rawPoster, TmdbCollectionPosterBase, IrisImageUsage.PosterCard),
        itemCount = partsCount,
        overview = raw.text("overview").ifBlank { null },
    )
}

private fun parseCollectionMember(raw: JsonObject): CollectionMemberUi? {
    val item = raw.child("item").takeIf(JsonObject::isNotEmpty) ?: raw
    val keyObj = item.child("key")
    val id = extractStableId(item)
    val title = item.text("title", item.text("name"))
    if (title.isBlank()) return null

    val provider = keyObj.text("provider", item.text("provider", "tmdb")).lowercase()
    val rawKind = keyObj.text("kind", item.text("kind", "movie")).lowercase()
    val kind = when {
        provider == "bangumi" || rawKind == "subject" || rawKind == "anime" -> "anime"
        rawKind == "tv" || rawKind == "series" -> "tv"
        rawKind == "movie" || rawKind == "film" -> "movie"
        else -> "movie"
    }
    val releaseDate = item.text("airDate", item.text("releaseDate")).ifBlank { null }
    val year = item.number("year", 0L).toInt().takeIf { it > 0 }
        ?: releaseDate?.take(4)?.toIntOrNull()
    val rating = (item.field("rating") as? JsonPrimitive)?.doubleOrNull
        ?: (item.field("voteAverage") as? JsonPrimitive)?.doubleOrNull
    val originalTitle = item.text("originalTitle", item.text("originalName"))
        .takeIf { it.isNotBlank() && it != title }
    val isNavigable = id.isNotBlank() && !rawKind.equals("collection", ignoreCase = true)
    val rawPoster = item.text("posterUrl", item.text("posterPath", item.text("poster_path")))
    val rawBackdrop = item.text("backdropUrl", item.text("backdropPath", item.text("backdrop_path")))

    return CollectionMemberUi(
        id = id,
        kind = kind,
        title = title,
        originalTitle = originalTitle,
        releaseDate = releaseDate,
        year = year,
        rating = rating,
        posterUrl = resolveCollectionImageUrl(rawPoster, TmdbCollectionPosterBase, IrisImageUsage.PosterCard),
        backdropUrl = resolveCollectionImageUrl(rawBackdrop, TmdbCollectionBackdropBase, IrisImageUsage.LandscapeCard),
        overview = item.text("overview").ifBlank { null },
        isNavigable = isNavigable,
    )
}

internal fun extractStableId(raw: JsonObject): String {
    val keyObj = raw.child("key")
    val candidates = listOf(
        keyObj.text("id"),
        keyObj.text("subjectId"),
        raw.text("id"),
        raw.text("subjectId"),
        raw.text("tmdbId"),
    )
    return candidates.firstOrNull { it.isNotBlank() }.orEmpty()
}

private fun resolveCollectionImageUrl(
    raw: String?,
    tmdbBase: String,
    usage: IrisImageUsage,
): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val full = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("/") -> "$tmdbBase$trimmed"
        else -> trimmed
    }
    return sizeTmdbUrl(full, usage) ?: full
}

private fun releaseSortKey(member: CollectionMemberUi): String {
    val date = member.releaseDate?.trim().orEmpty()
    if (date.length >= 4 && date.take(4).all(Char::isDigit)) return date
    val year = member.year
    if (year != null && year > 0) return String.format("%04d-99-99", year)
    return "9999-99-99"
}
