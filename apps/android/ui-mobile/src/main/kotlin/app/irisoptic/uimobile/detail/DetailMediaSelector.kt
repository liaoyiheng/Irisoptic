package app.irisoptic.uimobile.detail

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.TmdbPosterCandidate
import app.irisoptic.designsystem.selectBestTmdbHeroPoster
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.SourceSearchState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale

internal fun normalizeMediaKind(rawKind: String, provider: String = ""): String {
    val p = provider.trim().lowercase(Locale.ROOT)
    val k = rawKind.trim().lowercase(Locale.ROOT)
    return when {
        p == "bangumi" || k == "anime" || k == "subject" || k == "bangumi" -> "anime"
        k == "movie" || k == "film" -> "movie"
        k == "tv" || k == "series" || k == "drama" -> "tv"
        else -> k.ifBlank { "movie" }
    }
}

/**
 * Extracts a stable catalog ID from a JSON payload without ever falling back to a title/name.
 */
internal fun extractStableId(entry: JsonObject): String {
    val key = entry.child("key")
    val fromKeyText = key.text("id").trim()
    if (isValidStableId(fromKeyText)) return fromKeyText
    val fromKeyNum = key.number("id", -1L)
    if (fromKeyNum > 0L) return fromKeyNum.toString()

    val fromText = entry.text("id").trim()
    if (isValidStableId(fromText)) return fromText
    val fromNum = entry.number("id", -1L)
    if (fromNum > 0L) return fromNum.toString()
    return ""
}

internal fun isValidStableId(raw: String): Boolean {
    if (raw.isBlank()) return false
    if (raw.all { it.isDigit() }) return raw.toLongOrNull()?.let { it > 0L } == true
    return raw.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$")) && !raw.any { it.isWhitespace() }
}

internal fun buildAuthorityShareUrl(routeKey: JsonObject): String {
    val provider = routeKey.text("provider").lowercase(Locale.ROOT)
    val kind = routeKey.text("kind").lowercase(Locale.ROOT)
    val id = routeKey.text("id").trim()
    if (id.isBlank()) return ""
    return when (provider) {
        "bangumi" -> "https://bgm.tv/subject/$id"
        "tmdb" -> {
            val segment = if (kind == "movie" || kind == "film") "movie" else "tv"
            "https://www.themoviedb.org/$segment/$id"
        }
        else -> "$provider:$kind:$id"
    }
}

internal fun extractTmdbPosterCandidates(
    result: JsonObject,
    detail: JsonObject,
    matchedArt: JsonObject?,
): List<TmdbPosterCandidate> {
    val rawRows = buildList {
        addAll(result.child("images").items("posters"))
        addAll(detail.child("images").items("posters"))
        if (matchedArt != null) {
            addAll(matchedArt.child("images").items("posters"))
            addAll(matchedArt.items("posters"))
        }
    }
    if (rawRows.isEmpty()) return emptyList()
    val seen = LinkedHashSet<String>()
    return rawRows.mapNotNull { row ->
        val rawUrl = firstNonBlank(row.text("url"), row.text("filePath"), row.text("file_path"))
        val resolved = resolveTmdbImage(rawUrl, "original") ?: return@mapNotNull null
        if (!seen.add(resolved)) return@mapNotNull null
        val width = row.intOrDefault("width", 0)
        val height = row.intOrDefault("height", 0)
        val lang = firstNonBlank(
            row.text("iso6391"),
            row.text("iso_639_1"),
            row.text("lang"),
            row.text("language"),
        ).ifBlank { null }
        val voteAverage = row.doubleOrNull("voteAverage") ?: row.doubleOrNull("vote_average") ?: 0.0
        val voteCount = row.intOrDefault("voteCount", row.intOrDefault("vote_count", 0))
        TmdbPosterCandidate(
            url = resolved,
            width = width,
            height = height,
            iso6391 = lang,
            voteAverage = voteAverage,
            voteCount = voteCount,
        )
    }
}

internal fun resolveHeroPosterUrl(
    result: JsonObject,
    detail: JsonObject,
    loadedItem: JsonObject,
    matchedArt: JsonObject?,
    seedPosterUrl: String?,
): String? {
    val candidates = extractTmdbPosterCandidates(result, detail, matchedArt)
    val best = selectBestTmdbHeroPoster(candidates)
    if (best != null) {
        return sizeTmdbUrl(best.url, IrisImageUsage.HeroPortrait) ?: best.url
    }
    val raw = firstNonBlank(
        matchedArt?.text("posterUrl").orEmpty(),
        loadedItem.text("posterUrl"),
        detail.text("posterUrl"),
        seedPosterUrl.orEmpty(),
    ).ifBlank { null } ?: return null
    return sizeTmdbUrl(raw, IrisImageUsage.HeroPortrait) ?: raw
}

internal fun resolveHeroBackdropUrl(
    result: JsonObject,
    detail: JsonObject,
    loadedItem: JsonObject,
    matchedArt: JsonObject?,
    seedBackdropUrl: String?,
): String? {
    val backdrops = result.child("images").items("backdrops")
        .ifEmpty { detail.child("images").items("backdrops") }
        .ifEmpty { matchedArt?.child("images")?.items("backdrops").orEmpty() }
    val bestBackdrop = backdrops
        .sortedByDescending { row ->
            val lang = firstNonBlank(row.text("iso6391"), row.text("iso_639_1"), row.text("lang"))
            val textlessBonus = if (lang.isBlank()) 1000.0 else 0.0
            textlessBonus + (row.doubleOrNull("voteAverage") ?: row.doubleOrNull("vote_average") ?: 0.0) * 10.0 +
                row.intOrDefault("width", 0) / 1000.0
        }
        .firstOrNull()
        ?.let { firstNonBlank(it.text("url"), it.text("filePath"), it.text("file_path")) }
        ?.takeIf(String::isNotBlank)
        ?.let { resolveTmdbImage(it, "original") }

    val raw = firstNonBlank(
        bestBackdrop.orEmpty(),
        matchedArt?.text("backdropUrl").orEmpty(),
        detail.text("backdropUrl"),
        loadedItem.text("backdropUrl"),
        seedBackdropUrl.orEmpty(),
    ).ifBlank { null } ?: return null
    return sizeTmdbUrl(raw, IrisImageUsage.HeroLandscape, targetWidthPx = 1440) ?: raw
}

internal fun resolveHeroLogoUrl(
    result: JsonObject,
    detail: JsonObject,
    matchedArt: JsonObject?,
): String? {
    val logos = result.child("images").items("logos")
        .ifEmpty { detail.child("images").items("logos") }
        .ifEmpty { matchedArt?.child("images")?.items("logos").orEmpty() }
    val preferred = logos.firstOrNull { row ->
        val lang = firstNonBlank(row.text("iso6391"), row.text("iso_639_1"), row.text("lang")).lowercase(Locale.ROOT)
        lang == "zh" || lang == "zh-cn"
    } ?: logos.firstOrNull()
    val raw = firstNonBlank(
        matchedArt?.text("logoUrl").orEmpty(),
        preferred?.text("url").orEmpty(),
    ).ifBlank { null } ?: return null
    return sizeTmdbUrl(raw, IrisImageUsage.Logo) ?: raw
}

internal fun parseCommunityTags(
    detail: JsonObject,
    item: JsonObject,
    result: JsonObject,
    isAnime: Boolean,
): List<String> {
    val primary = if (isAnime) {
        parseStringArray(detail, "tags")
            .ifEmpty { parseStringArray(item, "tags") }
            .ifEmpty { parseStringArray(result, "tags") }
    } else {
        parseStringArray(detail, "keywords")
            .ifEmpty { parseStringArray(result, "keywords") }
            .ifEmpty { parseStringArray(result.child("keywords"), "keywords") }
            .ifEmpty { parseStringArray(result.child("keywords"), "results") }
            .ifEmpty { parseStringArray(detail, "tags") }
            .ifEmpty { parseStringArray(detail, "genres") }
            .ifEmpty { parseStringArray(item, "genreLabels") }
    }
    return primary.map(String::trim).filter(String::isNotBlank).distinct().take(14)
}

internal fun resolveMatchedSourceDetailKey(
    ui: DetailUiModel,
    sourceSearchState: SourceSearchState,
): String? {
    val continueKey = ui.continueRecord?.raw?.child("mediaKey")?.let { mk ->
        val configId = mk.text("configId")
        val siteKey = mk.text("siteKey")
        val itemId = mk.text("itemId")
        if (configId.isNotBlank() && siteKey.isNotBlank() && itemId.isNotBlank()) {
            "$configId:$siteKey:$itemId"
        } else null
    }
    if (continueKey != null && sourceSearchState.sourceDetailFor(continueKey) != null) {
        return continueKey
    }

    val targets = listOfNotNull(ui.title, ui.originalTitle, ui.cleanSearchTitle)
        .map(::normalizeTitle)
        .filter(String::isNotBlank)
    if (targets.isEmpty()) return null

    val activeKey = sourceSearchState.detailKey?.let { "${it.configId}:${it.siteKey}:${it.itemId}" }
    if (activeKey != null) {
        val activeDetail = sourceSearchState.sourceDetailFor(activeKey)
        if (activeDetail != null && detailMatchesTitles(activeDetail, targets)) {
            return activeKey
        }
    }
    return sourceSearchState.detailCache.entries.firstOrNull { (_, cached) ->
        detailMatchesTitles(cached, targets)
    }?.key
}

private fun detailMatchesTitles(detail: JsonObject, normalizedTargets: List<String>): Boolean {
    val candidateTitles = listOf(
        detail.text("title"),
        detail.text("name"),
        detail.child("card").text("title"),
    ).map(::normalizeTitle).filter(String::isNotBlank)
    return candidateTitles.any { candidate ->
        normalizedTargets.any { target ->
            candidate == target || candidate.contains(target) || target.contains(candidate)
        }
    }
}

private fun JsonObject.intOrDefault(key: String, default: Int): Int {
    val prim = field(key) as? JsonPrimitive ?: return default
    return prim.intOrNull ?: prim.contentOrNull?.toIntOrNull() ?: default
}

internal fun parseCollectionBanner(detail: JsonObject, result: JsonObject, isAnime: Boolean): DetailCollectionBanner? {
    if (isAnime) return null
    val col = result.items("collections").firstOrNull()
        ?: detail.child("belongsToCollection").takeIf { it.isNotEmpty() }
        ?: detail.child("collection").takeIf { it.isNotEmpty() }
        ?: return null
    val id = extractStableId(col)
    val title = firstNonBlank(col.text("title"), col.text("name"))
    if (id.isBlank() || title.isBlank()) return null
    val backdrop = firstNonBlank(col.text("backdropUrl"), col.text("posterUrl")).ifBlank { null }
    val count = result.items("collections").size.takeIf { it > 1 }?.let { "共 $it 部作品" }
    return DetailCollectionBanner(id, title, backdrop, count)
}

internal fun parseRatingBars(ratingCounts: JsonObject): List<DetailRatingBar> {
    if (ratingCounts.isEmpty()) return emptyList()
    val counts = (1..10).map { s -> s to ((ratingCounts[s.toString()] as? JsonPrimitive)?.longOrNull ?: 0L) }
    val peak = counts.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
    if (counts.all { it.second == 0L }) return emptyList()
    return counts.map { (score, count) -> DetailRatingBar(score, count, count.toFloat() / peak.toFloat()) }
}

internal fun parseInfoFacts(
    item: JsonObject,
    detail: JsonObject,
    result: JsonObject,
    isAnime: Boolean,
    originalTitle: String?,
    rank: Int?,
): List<DetailInfoFact> {
    val facts = mutableListOf<DetailInfoFact>()
    originalTitle?.let { facts += DetailInfoFact("原名", it) }
    firstNonBlank(detail.text("airDate"), item.text("airDate")).takeIf(String::isNotBlank)?.let {
        facts += DetailInfoFact(if (isAnime) "放送日期" else "首映 / 首播", it)
    }
    firstNonBlank(detail.text("statusLabel"), item.text("statusLabel"), detail.text("status")).takeIf(String::isNotBlank)?.let {
        facts += DetailInfoFact("状态", it)
    }
    parseStringArray(detail, "genres").takeIf { it.isNotEmpty() }?.let { facts += DetailInfoFact("类型", it.joinToString(" / ")) }
    detail.number("runtimeMs").takeIf { it > 0L }?.let { facts += DetailInfoFact("片长", "${(it / 60_000L).coerceAtLeast(1L)} 分钟") }
    result.items("seasons").count { it.number("number", -1) > 0 }.takeIf { it > 0 }?.let { facts += DetailInfoFact("季数", "共 $it 季") }
    firstNonBlank(detail.text("certification"), item.text("certification")).takeIf(String::isNotBlank)?.let {
        facts += DetailInfoFact("分级", it)
    }
    if (rank != null && isAnime) facts += DetailInfoFact("Bangumi 排名", "#$rank")
    parseStringArray(detail, "originCountry").ifEmpty { parseStringArray(item, "originCountry") }
        .takeIf { it.isNotEmpty() }?.let { facts += DetailInfoFact("地区", it.joinToString(" / ")) }
    return facts
}

internal fun parseReviews(result: JsonObject, detail: JsonObject): List<DetailReviewItem> {
    val raw = result.items("reviews")
        .ifEmpty { detail.items("reviews") }
        .ifEmpty { result.child("reviews").items("results") }
        .ifEmpty { detail.child("reviews").items("results") }
    return raw.mapIndexedNotNull { idx, row ->
        val content = row.text("content").trim()
        if (content.isBlank()) return@mapIndexedNotNull null
        val details = row.child("authorDetails")
        val author = firstNonBlank(row.text("author"), details.text("name"), details.text("username"), "TMDB 用户")
        val username = firstNonBlank(row.text("username"), details.text("username"))
            .takeIf { it.isNotBlank() && !it.equals(author, ignoreCase = true) }
        val rating = row.doubleOrNull("rating") ?: details.doubleOrNull("rating")
        val avatarRaw = firstNonBlank(row.text("avatarUrl"), details.text("avatarUrl"), details.text("avatarPath"))
        DetailReviewItem(
            id = row.text("id").ifBlank { "review-$idx" },
            author = author,
            username = username,
            avatarUrl = resolveAvatarUrl(avatarRaw),
            rating = rating?.takeIf { it > 0.0 },
            content = content,
            dateLabel = firstNonBlank(row.text("createdAt"), row.text("updatedAt")).take(10),
            url = row.text("url").ifBlank { null },
        )
    }
}
