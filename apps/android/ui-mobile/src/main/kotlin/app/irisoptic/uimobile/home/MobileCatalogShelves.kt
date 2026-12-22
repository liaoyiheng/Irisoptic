package app.irisoptic.uimobile.home

import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun resolveHeroCategoryBadge(item: JsonObject, normalizedKind: String): String {
    val form = item.text("form", item.text("mediaForm", item.text("platform"))).trim()
    if (form.isNotBlank()) return form
    return when (normalizedKind) {
        "movie" -> "电影"
        "tv" -> "剧集"
        "anime" -> "动画"
        else -> "推荐"
    }
}

internal fun isWideTmdbShelf(shelfId: String): Boolean =
    shelfId.endsWith(".trending") || shelfId == "tv.airing_today"

internal fun isReleaseTmdbShelf(shelfId: String): Boolean =
    shelfId == "movie.now_playing" || shelfId == "movie.upcoming" || shelfId == "now" || shelfId == "soon"

internal fun defaultTmdbShelfTitle(shelfId: String): String = when (shelfId) {
    "movie.popular" -> "口碑热片"
    "movie.now_playing" -> "正在上映"
    "movie.upcoming" -> "即将上映"
    "movie.top_rated" -> "高分电影 Top 10"
    "movie.trending" -> "本周热门"
    "tv.popular" -> "热门剧集"
    "tv.airing_today" -> "今日播出"
    "tv.on_the_air" -> "未来七天播出"
    "tv.top_rated" -> "高分剧集 Top 10"
    "tv.trending" -> "本周热门"
    else -> "精选片单"
}

internal fun CatalogImages.buildPosterSubtitle(
    item: JsonObject,
    title: String,
    aspect: PosterAspect,
    rank: Int?,
    releaseShelf: Boolean,
): String? {
    val genre = extractFirstGenre(item).takeIf(String::isNotBlank)
    val year = extractYear(item).takeIf(String::isNotBlank)
    val date = extractDate(item).takeIf(String::isNotBlank)
    val rating = formatRating(extractRating(item))?.let { "★ $it" }
    val parts = when {
        aspect == PosterAspect.LandscapeStill && rank == null -> {
            val original = extractOriginalTitle(item).takeIf { it.isNotBlank() && it != title }
            listOfNotNull(original, genre ?: year)
        }
        rank != null -> listOfNotNull(genre, year, rating)
        releaseShelf -> listOfNotNull(date ?: year, rating ?: genre)
        rating != null -> listOfNotNull(year ?: genre, rating)
        else -> listOfNotNull(genre, year)
    }
    return parts.joinToString(" · ").ifBlank { null }
}

internal fun buildAnimeSeasonalAndFormShelves(
    browse: List<JsonObject>,
    toCard: (JsonObject, String) -> PosterCardModel,
): List<DiscoveryShelfModel> {
    if (browse.isEmpty()) return emptyList()
    val defs = listOf(
        Triple("october", "十月新作") { item: JsonObject -> matchesAnimeSeason(item, listOf("10", "11", "12"), "十月") },
        Triple("july", "七月新作") { item: JsonObject -> matchesAnimeSeason(item, listOf("07", "08", "09"), "七月") },
        Triple("tv", "TV 动画") { item: JsonObject -> matchesAnimeForm(item, listOf("tv")) },
        Triple("film", "剧场版") { item: JsonObject -> matchesAnimeForm(item, listOf("剧场版", "movie", "film")) },
        Triple("web", "网络动画") { item: JsonObject -> matchesAnimeForm(item, listOf("web", "网络", "ona")) },
        Triple("ova", "OVA") { item: JsonObject -> matchesAnimeForm(item, listOf("ova")) },
    )
    return defs.mapNotNull { (id, title, predicate) ->
        val matched = browse.filter(predicate)
        if (matched.isEmpty()) null
        else DiscoveryShelfModel(
            id = id,
            title = title,
            aspect = PosterAspect.Portrait,
            items = matched.map { toCard(it, id) },
        )
    }
}

private fun matchesAnimeSeason(item: JsonObject, months: List<String>, seasonKeyword: String): Boolean {
    val date = item.text("date", item.text("airDate", item.text("releaseDate"))).trim()
    val month = Regex("""\d{4}-(\d{2})""").find(date)?.groupValues?.getOrNull(1)
    if (month != null && month in months) return true
    return collectAnimeTags(item).any { it.contains(seasonKeyword) }
}

private fun matchesAnimeForm(item: JsonObject, keywords: List<String>): Boolean {
    val form = item.text("form", item.text("mediaForm", item.text("platform")))
    val candidates = collectAnimeTags(item) + form
    return candidates.any { raw ->
        val lower = raw.trim().lowercase(Locale.US)
        lower.isNotBlank() && keywords.any { key ->
            if (key.length <= 3 && key.all(Char::isLetter)) lower == key || lower.contains("$key ") || lower.contains(" $key")
            else lower.contains(key)
        }
    }
}

private fun collectAnimeTags(item: JsonObject): List<String> = buildList {
    for (arrayKey in listOf("tags", "genres")) {
        val array = item[arrayKey] as? JsonArray ?: continue
        array.mapNotNullTo(this) { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
    }
    item.items("metaTags").mapNotNullTo(this) { it.text("name").takeIf(String::isNotBlank) }
}
