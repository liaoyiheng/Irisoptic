package app.irisoptic.uimobile.search

import app.irisoptic.uimobile.home.CatalogImages
import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.uimobile.home.MobileCatalogImageResolver
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val YearBracketRegex = Regex("""[\(\[（【]\s*(?:19|20)\d{2}(?:\s*[-–~]\s*(?:19|20)?\d{2,4})?\s*[\)\]）】]""")
private val MultiSpaceRegex = Regex("""\s+""")
private val MovieKinds = setOf("movie", "film")
private val TvKinds = setOf("tv", "series", "show", "drama", "documentary", "variety")
private val AnimeKinds = setOf("anime", "subject", "animation")
private val CharacterKinds = setOf("character", "char")
private val PersonKinds = setOf("person", "people", "actor", "staff", "cast")

val DefaultPopularSearchTerms: List<String> = listOf("沙丘", "权力的游戏", "葬送的芙莉莲")

@Immutable
data class SearchCategoryShortcut(
    val id: String,
    val label: String,
    val subtitle: String,
    val kind: String,
    val mode: String,
    val fromColorHex: Long,
    val toColorHex: Long,
)

val DefaultSearchCategoryShortcuts: List<SearchCategoryShortcut> = listOf(
    SearchCategoryShortcut("movie", "电影热门", "", "movie", "filter", 0xFF8E4C28, 0xFF32203C),
    SearchCategoryShortcut("tv", "高分剧集", "", "tv", "top", 0xFF38399C, 0xFF161D3F),
    SearchCategoryShortcut("anime", "热门动画", "", "anime", "filter", 0xFF894C9D, 0xFF373070),
    SearchCategoryShortcut("sci-fi", "科幻与奇幻", "", "movie", "sci-fi", 0xFF215A78, 0xFF29335D),
    SearchCategoryShortcut("crime", "悬疑犯罪", "", "movie", "crime", 0xFF602744, 0xFF28222D),
    SearchCategoryShortcut("action", "动作冒险", "", "movie", "action", 0xFFA54227, 0xFF5A2637),
    SearchCategoryShortcut("comedy", "喜剧动画", "", "anime", "comedy", 0xFF967236, 0xFF84395F),
    SearchCategoryShortcut("documentary", "纪录与经典", "", "movie", "documentary", 0xFF326964, 0xFF20384B),
)

internal fun personSections(people: List<SearchPersonHitUi>): Map<String, List<SearchPersonHitUi>> {
    val groups = people.groupBy {
        when {
            it.entityKind == "character" -> "动画角色"
            it.source == "bangumi" -> "声优与制作"
            else -> "影视人物"
        }
    }
    return listOf("影视人物", "动画角色", "声优与制作").filter { it in groups }.associateWith { groups.getValue(it) }
}

fun normalizeSourceQuery(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val stripped = YearBracketRegex.replace(trimmed, " ")
        .replace(MultiSpaceRegex, " ")
        .trim()
    return stripped.ifEmpty { trimmed.replace(MultiSpaceRegex, " ") }
}

@Immutable
data class SearchSuggestionUi(
    val id: String,
    val title: String,
    val subtitle: String?,
    val kind: String,
    val raw: JsonObject,
)

@Immutable
data class SearchMediaHitUi(
    val id: String,
    val kind: String,
    val provider: String,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val posterCard: PosterCardModel,
    val rawKey: JsonObject,
    val raw: JsonObject,
)

@Immutable
data class SearchPersonHitUi(
    val id: String,
    val source: String,
    val name: String,
    val subtitle: String?,
    val avatarUrl: String?,
    val sharedKey: String,
    val raw: JsonObject,
    val entityKind: String = "person",
)

@Immutable
data class CatalogSearchGroups(
    val movieHits: List<SearchMediaHitUi> = emptyList(),
    val tvHits: List<SearchMediaHitUi> = emptyList(),
    val animeHits: List<SearchMediaHitUi> = emptyList(),
    val personHits: List<SearchPersonHitUi> = emptyList(),
) {
    val totalCount: Int
        get() = movieHits.size + tvHits.size + animeHits.size + personHits.size

    val isEmpty: Boolean
        get() = totalCount == 0
}

fun parseSearchSuggestions(suggestions: List<JsonObject>): List<SearchSuggestionUi> {
    val seen = LinkedHashSet<String>()
    return suggestions.mapNotNull { item ->
        val title = extractSearchTitle(item).takeIf { it.isNotBlank() && it != "未命名" } ?: return@mapNotNull null
        val normalized = title.lowercase(Locale.US)
        if (!seen.add(normalized)) return@mapNotNull null
        val kind = resolveMediaKind(item)
        val kindLabel = when (kind) {
            "movie" -> "电影"
            "tv" -> "剧集"
            "anime" -> "动画"
            "character" -> "角色"
            "person" -> "演职员"
            else -> ""
        }
        val subtitle = listOf(kindLabel, extractSearchYear(item))
            .filter(String::isNotBlank)
            .joinToString(" · ")
            .ifBlank { null }
        SearchSuggestionUi(
            id = "${extractStableId(item)}-$normalized",
            title = title,
            subtitle = subtitle,
            kind = kind,
            raw = item,
        )
    }
}

fun parseCatalogSearchGroups(
    unifiedHits: List<JsonObject>,
    results: List<JsonObject>,
): CatalogSearchGroups = parseCatalogSearchGroups(unifiedHits, results, MobileCatalogImageResolver)

internal fun parseCatalogSearchGroups(
    unifiedHits: List<JsonObject>,
    results: List<JsonObject>,
    images: CatalogImages,
): CatalogSearchGroups {
    val seenKeys = LinkedHashSet<String>()
    val movies = mutableListOf<SearchMediaHitUi>()
    val tvs = mutableListOf<SearchMediaHitUi>()
    val animes = mutableListOf<SearchMediaHitUi>()
    val people = mutableListOf<SearchPersonHitUi>()

    for (item in unifiedHits + results) {
        val kind = resolveMediaKind(item)
        val stableId = extractStableId(item)
        val provider = resolveProvider(item, kind)
        if (!seenKeys.add("$provider:$kind:$stableId")) continue

        if (kind == "person" || kind == "character") {
            val entityKind = if (kind == "character") "character" else "person"
            people.add(toPersonHit(images, item, stableId, provider, entityKind))
            continue
        }
        if (kind == "unknown") continue
        val mediaHit = toMediaHit(images, item, stableId, kind, provider)
        when (kind) {
            "movie" -> movies.add(mediaHit)
            "anime" -> animes.add(mediaHit)
            "tv" -> tvs.add(mediaHit)
        }
    }
    return CatalogSearchGroups(
        movieHits = movies,
        tvHits = tvs,
        animeHits = animes,
        personHits = people,
    )
}

private fun toMediaHit(
    images: CatalogImages,
    item: JsonObject,
    stableId: String,
    kind: String,
    provider: String,
): SearchMediaHitUi {
    val title = extractSearchTitle(item)
    val posterUrl = extractSearchPosterUrl(item, images)
    val backdropUrl = extractSearchBackdropUrl(item, images)
    val rating = formatRating(extractRating(item))
    val subtitle = listOfNotNull(
        extractSearchYear(item), extractFirstGenre(item), rating?.let { "★ $it" },
    ).filter(String::isNotBlank).joinToString(" · ").ifBlank { null }

    return SearchMediaHitUi(
        id = stableId,
        kind = kind,
        provider = provider,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        posterCard = PosterCardModel(
            id = "$provider-$kind-$stableId",
            title = title,
            subtitle = subtitle,
            imageUrl = posterUrl ?: sizeTmdbUrl(backdropUrl, IrisImageUsage.PosterCard) ?: backdropUrl,
            aspect = PosterAspect.Portrait,
            rating = rating,
            sharedKey = "search-$provider-$kind-$stableId",
        ),
        rawKey = item.child("key"),
        raw = item,
    )
}

private fun toPersonHit(
    images: CatalogImages,
    item: JsonObject,
    stableId: String,
    provider: String,
    entityKind: String,
): SearchPersonHitUi = SearchPersonHitUi(
    id = stableId,
    source = provider,
    name = extractSearchTitle(item),
    subtitle = item.text("knownForDepartment", item.text("role", item.text("category")))
        .ifBlank { if (entityKind == "character") "角色" else "" }
        .ifBlank { null },
    avatarUrl = extractAvatarUrl(item, images),
    sharedKey = "$entityKind-$provider-$stableId",
    raw = item,
    entityKind = entityKind,
)

private fun resolveProvider(item: JsonObject, kind: String): String {
    val raw = item.child("key").text("provider", item.text("provider")).lowercase(Locale.US)
    return when {
        raw == "bgm" -> "bangumi"
        raw.isNotBlank() -> raw
        kind == "anime" || kind == "character" -> "bangumi"
        else -> "tmdb"
    }
}

internal fun resolveMediaKind(item: JsonObject): String {
    val keyObj = item.child("key")
    val provider = keyObj.text("provider", item.text("provider")).lowercase(Locale.US)
    val rawKind = listOf(
        keyObj.text("kind"),
        item.text("mediaType"),
        item.text("media_type"),
        item.text("kind"),
        item.text("type"),
    ).firstOrNull(String::isNotBlank)?.lowercase(Locale.US).orEmpty()

    return when {
        rawKind in CharacterKinds -> "character"
        rawKind in PersonKinds -> "person"
        rawKind in AnimeKinds || (rawKind.isBlank() && provider in setOf("bangumi", "bgm")) -> "anime"
        rawKind in MovieKinds -> "movie"
        rawKind in TvKinds -> "tv"
        else -> "unknown"
    }
}

private fun extractStableId(item: JsonObject): String {
    val keyObj = item.child("key")
    return listOf(
        keyObj.text("id"),
        keyObj.text("subjectId"),
        item.text("id"),
        item.text("subjectId"),
        item.text("tmdbId"),
    ).firstOrNull(String::isNotBlank) ?: extractSearchTitle(item)
}

internal fun extractSearchTitle(item: JsonObject): String =
    item.text("title", item.text("name", item.text("nameCn", item.text("label", "未命名"))))

private fun extractRating(item: JsonObject): Double =
    item.text("rating", item.text("score", item.text("voteAverage"))).toDoubleOrNull() ?: 0.0

private fun formatRating(rating: Double): String? =
    rating.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }

internal fun extractSearchYear(item: JsonObject): String =
    item.text("year").ifBlank { item.text("airDate", item.text("releaseDate")).take(4) }

private fun extractFirstGenre(item: JsonObject): String {
    val array = (item["genres"] ?: item["tags"]) as? JsonArray ?: return ""
    return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
        .firstOrNull()
        .orEmpty()
}

internal fun extractSearchPosterUrl(item: JsonObject, images: CatalogImages = MobileCatalogImageResolver): String? =
    images.extractPosterUrl(item, IrisImageUsage.PosterCard)
        ?: images.resolvePosterUrl(item.text("pic"), IrisImageUsage.PosterCard)

internal fun extractSearchBackdropUrl(item: JsonObject, images: CatalogImages = MobileCatalogImageResolver): String? =
    images.extractBackdropUrl(item, IrisImageUsage.LandscapeCard)

private fun extractAvatarUrl(item: JsonObject, images: CatalogImages): String? {
    val raw = listOf("avatarUrl", "profileUrl", "profilePath", "profile_path", "imageUrl", "posterUrl")
        .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
        ?: return images.extractPosterUrl(item, IrisImageUsage.Avatar)
    return images.resolvePosterUrl(raw, IrisImageUsage.Avatar)
}

internal object SearchTabSessionMemory {
    private var activeQuery: String = ""
    private var autoSubmittedQuery: String? = null
    private var consumedFocusQuery: String? = null

    fun restoreActiveQuery(initialQuery: String, hasResults: Boolean): String {
        val trimmed = initialQuery.trim()
        if (trimmed.isNotEmpty() && trimmed != autoSubmittedQuery) {
            return trimmed
        }
        return if (hasResults) activeQuery else ""
    }

    fun markSubmitted(query: String) {
        activeQuery = query.trim()
    }

    fun clearActiveOnly() {
        activeQuery = ""
    }

    fun resetInitGuardsIfIdle(focusSources: Boolean) {
        autoSubmittedQuery = null
        if (!focusSources) consumedFocusQuery = null
    }

    fun shouldAutoSubmit(trimmedQuery: String): Boolean {
        if (trimmedQuery.isEmpty() || trimmedQuery == autoSubmittedQuery) return false
        autoSubmittedQuery = trimmedQuery
        return true
    }

    fun shouldConsumeFocusSources(trimmedQuery: String, focusSources: Boolean): Boolean {
        if (!focusSources) {
            consumedFocusQuery = null
            return false
        }
        if (trimmedQuery.isEmpty() || trimmedQuery == consumedFocusQuery) return false
        consumedFocusQuery = trimmedQuery
        return true
    }
}

internal fun categoryArtwork(local: List<JsonObject>, images: CatalogImages = MobileCatalogImageResolver): List<String> {
    val pool = local.mapNotNull { entry ->
        val url = extractSearchBackdropUrl(entry, images) ?: extractSearchPosterUrl(entry, images) ?: return@mapNotNull null
        Triple(resolveMediaKind(entry), extractFirstGenre(entry), url)
    }.distinctBy { it.third }.toMutableList()
    val genres = listOf("", "", "", "科幻|奇幻|幻想", "悬疑|犯罪", "动作|冒险", "喜剧|搞笑", "纪录").map { Regex(it) }
    return DefaultSearchCategoryShortcuts.mapIndexedNotNull { index, category ->
        val match = pool.firstOrNull { (kind, genre) ->
            if (index < 3) kind == category.kind else genres[index].containsMatchIn(genre)
        } ?: pool.firstOrNull() ?: return@mapIndexedNotNull null
        pool.remove(match)
        match.third
    }
}
