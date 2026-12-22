package app.irisoptic.uimobile.explore

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

private const val TmdbPosterBase = "https://image.tmdb.org/t/p/w500"
private const val TmdbBackdropBase = "https://image.tmdb.org/t/p/w780"

data class TmdbDiscoverRequest(
    val region: String? = null,
    val language: String? = null,
    val year: Int? = null,
    val withGenres: String? = null,
    val withoutGenres: String? = null,
    val sortBy: String? = null,
    val extra: JsonObject = obj(),
)

fun buildTmdbDiscoverRequest(
    kind: String,
    filter: ExploreFilterState,
): TmdbDiscoverRequest {
    val isMovie = kind != "tv"
    val extra = linkedMapOf<String, JsonPrimitive>()
    val startYear = filter.decade.toIntOrNull()
    if (startYear != null) {
        val gteKey = if (isMovie) "primary_release_date.gte" else "first_air_date.gte"
        val lteKey = if (isMovie) "primary_release_date.lte" else "first_air_date.lte"
        extra[gteKey] = JsonPrimitive("$startYear-01-01")
        extra[lteKey] = JsonPrimitive("${startYear + 9}-12-31")
    }
    if (filter.region.isNotBlank()) {
        extra["with_origin_country"] = JsonPrimitive(filter.region)
    }
    if (filter.minScore.isNotBlank()) {
        extra["vote_average.gte"] = JsonPrimitive(filter.minScore)
    }
    if (filter.minVotes.isNotBlank()) {
        extra["vote_count.gte"] = JsonPrimitive(filter.minVotes)
    }
    if (!isMovie && filter.tvStatus.isNotBlank()) {
        extra["with_status"] = JsonPrimitive(filter.tvStatus)
    }
    if (!isMovie && filter.tvType.isNotBlank()) {
        extra["with_type"] = JsonPrimitive(filter.tvType)
    }
    val sortBy = when (filter.sort) {
        "score" -> "vote_average.desc"
        "date" -> if (isMovie) "primary_release_date.desc" else "first_air_date.desc"
        else -> "vote_count.desc"
    }
    return TmdbDiscoverRequest(
        region = filter.region.ifBlank { null },
        language = filter.language.ifBlank { null },
        withGenres = filter.genre.ifBlank { null },
        sortBy = sortBy,
        extra = JsonObject(extra),
    )
}

fun buildTmdbCalendarRequest(
    kind: String,
    anchorDate: ExploreDate,
    market: String,
): TmdbDiscoverRequest {
    val isMovie = kind != "tv"
    val first = anchorDate.firstDayOfMonth().isoString()
    val last = anchorDate.lastDayOfMonth().isoString()
    val extra = linkedMapOf<String, JsonPrimitive>()
    if (isMovie) {
        if (market != "main" && market.isNotBlank()) {
            extra["region"] = JsonPrimitive(market)
            extra["release_date.gte"] = JsonPrimitive(first)
            extra["release_date.lte"] = JsonPrimitive(last)
        } else {
            extra["primary_release_date.gte"] = JsonPrimitive(first)
            extra["primary_release_date.lte"] = JsonPrimitive(last)
        }
    } else {
        extra["air_date.gte"] = JsonPrimitive(first)
        extra["air_date.lte"] = JsonPrimitive(last)
    }
    val sortBy = if (isMovie) "primary_release_date.asc" else "first_air_date.asc"
    return TmdbDiscoverRequest(
        region = if (isMovie && market != "main") market.ifBlank { null } else null,
        sortBy = sortBy,
        extra = JsonObject(extra),
    )
}

/**
 * Serializes [ExploreFilterState] into the camelCase `TmdbDiscoverFilter` JSON
 * contract expected by `iris-core` (`catalog.tmdb_discover`). Always includes `extra`.
 */
fun buildTmdbDiscoverFilterJson(
    kind: String,
    filter: ExploreFilterState,
): JsonObject {
    val req = buildTmdbDiscoverRequest(kind, filter)
    return obj(
        "region" to req.region,
        "language" to req.language,
        "year" to req.year,
        "withGenres" to req.withGenres,
        "withoutGenres" to req.withoutGenres,
        "sortBy" to req.sortBy,
        "extra" to req.extra,
    )
}

/**
 * Builds a month-scoped `TmdbDiscoverFilter` JSON query for movie/tv calendar mode
 * reusing `catalog.tmdb_discover` with date-range bounds and optional release market.
 */
fun buildTmdbCalendarFilterJson(
    kind: String,
    anchorDate: ExploreDate,
    market: String,
): JsonObject {
    val req = buildTmdbCalendarRequest(kind, anchorDate, market)
    return obj(
        "region" to req.region,
        "sortBy" to req.sortBy,
        "extra" to req.extra,
    )
}

object ExploreMapper {
    fun mapCardItems(
        items: List<JsonObject>,
        kind: String,
        calendarMode: Boolean = false,
        market: String = "main",
    ): List<ExploreCardItem> = items
        .filter { extractStableId(it).isNotBlank() }
        .distinctBy(::extractStableId)
        .map { item -> toCardItem(item, ExploreCatalogOptions.normalizeKind(kind), calendarMode, market) }

    fun mapAnimeCalendarDay(catalog: CatalogState): List<ExploreCardItem> {
        val dayEntry = catalog.calendar.firstOrNull { day ->
            day.number("weekday", day.number("id")).toInt() == catalog.weekday
        }
        return dayEntry?.items("items").orEmpty().let { mapCardItems(it, "anime") }
    }

    fun groupCalendarItems(
        items: List<ExploreCardItem>,
        period: ExploreCalendarPeriod,
        anchorDate: ExploreDate,
    ): List<ExploreDateGroup> {
        val prefix = when (period) {
            ExploreCalendarPeriod.Day -> anchorDate.isoString()
            ExploreCalendarPeriod.Month -> anchorDate.yearMonthString()
        }
        return items
            .filter { it.releaseDate.startsWith(prefix) }
            .groupBy { it.releaseDate }
            .toSortedMap()
            .map { (isoDate, groupItems) ->
                val parsed = ExploreDate.parseIso(isoDate)
                val title = if (parsed != null) {
                    "${parsed.formatFullDate()} · ${parsed.weekdayLabel()}"
                } else {
                    isoDate
                }
                ExploreDateGroup(date = isoDate, displayTitle = title, items = groupItems)
            }
    }

    fun extractMarkedDates(items: List<ExploreCardItem>, yearMonth: String): Set<String> =
        items.mapNotNullTo(LinkedHashSet()) { item ->
            item.releaseDate.takeIf { it.startsWith(yearMonth) && it.length >= 10 }?.take(10)
        }

    fun extractCollections(items: List<JsonObject>): List<ExploreCollectionShortcut> =
        items.mapNotNull { item ->
            val col = (item["belongsToCollection"] ?: item["belongs_to_collection"] ?: item["collection"]) as? JsonObject
                ?: return@mapNotNull null
            val id = col.text("id")
            val title = col.text("name", col.text("title"))
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val backdrop = col.text("backdropUrl", col.text("backdropPath", col.text("backdrop_path")))
                .takeIf(String::isNotBlank)
                ?.let { resolveImageUrl(it, TmdbBackdropBase, IrisImageUsage.LandscapeCard) }
            ExploreCollectionShortcut(id = id, title = title, backdropUrl = backdrop)
        }.distinctBy { it.id }

    fun toDetailRoute(item: ExploreCardItem, kind: String): MobileRoute.Detail = MobileRoute.Detail(
        kind = ExploreCatalogOptions.normalizeKind(kind),
        id = item.id,
        title = item.card.title,
        posterUrl = item.card.imageUrl,
        backdropUrl = extractBackdropUrl(item.raw, IrisImageUsage.HeroLandscape),
        sharedKey = item.card.sharedKey,
    )

    fun extractStableId(item: JsonObject): String {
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

    private fun toCardItem(
        item: JsonObject,
        kind: String,
        calendarMode: Boolean,
        market: String,
    ): ExploreCardItem {
        val id = extractStableId(item)
        val releaseDate = extractReleaseDate(item)
        val badges = if (calendarMode) buildCalendarBadges(item, kind, market) else emptyList()
        val rating = formatRating(extractRating(item))
        val card = PosterCardModel(
            id = id,
            title = extractTitle(item),
            subtitle = buildMetaLine(item, includeRating = rating == null).ifBlank { null },
            imageUrl = extractPosterUrl(item, IrisImageUsage.PosterCard)
                ?: extractBackdropUrl(item, IrisImageUsage.LandscapeCard),
            aspect = PosterAspect.Portrait,
            rating = rating,
            sharedKey = "detail-$kind-$id",
        )
        return ExploreCardItem(id = id, card = card, raw = item, releaseDate = releaseDate, badges = badges)
    }

    private fun buildCalendarBadges(
        item: JsonObject,
        kind: String,
        market: String,
    ): List<String> {
        if (kind == "movie") {
            val releaseLabel = item.text("releaseLabel", item.text("releaseType")).ifBlank {
                if (market == "main") "主发行" else "院线"
            }
            return listOf(releaseLabel)
        }
        val nextEp = item.child("nextEpisodeToAir").takeIf { it.isNotEmpty() }
            ?: item.child("next_episode_to_air").takeIf { it.isNotEmpty() }
        val lastEp = item.child("lastEpisodeToAir").takeIf { it.isNotEmpty() }
            ?: item.child("last_episode_to_air").takeIf { it.isNotEmpty() }
        val epLabel = formatEpisodeBadge(nextEp, prefix = "下集 · ")
            ?: formatEpisodeBadge(lastEp, prefix = "")
        return listOf(epLabel ?: "首播")
    }

    private fun formatEpisodeBadge(ep: JsonObject?, prefix: String): String? {
        if (ep == null) return null
        val season = ep.number("seasonNumber", ep.number("season_number")).toInt()
        val episode = ep.number("episodeNumber", ep.number("episode_number")).toInt()
        if (season <= 0 || episode <= 0) return null
        return "${prefix}第 $season 季第 $episode 集"
    }

    private fun extractTitle(item: JsonObject): String =
        item.text("title", item.text("name", item.text("nameCn", item.text("label", "未命名"))))

    private fun extractRating(item: JsonObject): Double =
        item.text("rating", item.text("score", item.text("voteAverage"))).toDoubleOrNull() ?: 0.0

    private fun formatRating(rating: Double): String? =
        rating.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }

    private fun extractReleaseDate(item: JsonObject): String = listOf(
        item.text("releaseDate"),
        item.text("release_date"),
        item.text("firstAirDate"),
        item.text("first_air_date"),
        item.text("airDate"),
        item.text("air_date"),
        item.text("date"),
    ).firstOrNull { it.length >= 10 }?.take(10).orEmpty()

    private fun extractYear(item: JsonObject): String =
        item.text("year").ifBlank { extractReleaseDate(item).take(4) }

    private fun extractFirstGenre(item: JsonObject): String {
        val array = (item["genres"] ?: item["tags"]) as? JsonArray ?: return ""
        return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            .firstOrNull()
            .orEmpty()
    }

    private fun buildMetaLine(item: JsonObject, includeRating: Boolean = true): String = listOfNotNull(
        extractFirstGenre(item).takeIf(String::isNotBlank),
        extractYear(item).takeIf(String::isNotBlank),
        if (includeRating) formatRating(extractRating(item))?.let { "★ $it" } else null,
    ).joinToString(" · ")

    private fun extractPosterUrl(item: JsonObject, usage: IrisImageUsage): String? {
        val raw = listOf("posterUrl", "imageUrl", "coverUrl", "posterPath", "poster_path")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: return null
        return resolveImageUrl(raw, TmdbPosterBase, usage)
    }

    private fun extractBackdropUrl(item: JsonObject, usage: IrisImageUsage): String? {
        val raw = listOf("backdropUrl", "bannerUrl", "backdropPath", "backdrop_path")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: return null
        return resolveImageUrl(raw, TmdbBackdropBase, usage)
    }

    private fun resolveImageUrl(
        raw: String,
        tmdbBase: String,
        usage: IrisImageUsage,
    ): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val full = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/pic/") -> "https://lain.bgm.tv$trimmed"
            trimmed.startsWith("/") -> "$tmdbBase$trimmed"
            else -> trimmed
        }
        return sizeTmdbUrl(full, usage) ?: full
    }
}
