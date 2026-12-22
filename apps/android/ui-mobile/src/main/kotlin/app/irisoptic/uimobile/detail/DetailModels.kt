package app.irisoptic.uimobile.detail

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

internal const val TmdbImageBase = "https://image.tmdb.org/t/p"
internal val AnimeGroupLabels = listOf("本篇", "SP", "OP", "ED", "预告", "MAD", "其他")
private val AvatarPalette = listOf(
    Color(0xFF3E7BFA),
    Color(0xFF5E5CE6),
    Color(0xFFBF5AF2),
    Color(0xFFFF375F),
    Color(0xFFFF9F0A),
    Color(0xFF30D158),
    Color(0xFF64D2FF),
    Color(0xFF32ADE6),
)

@Immutable
data class DetailEpisodeItem(
    val id: String,
    val number: Double,
    val label: String,
    val name: String,
    val overview: String,
    val airDate: String,
    val stillUrl: String?,
    val durationLabel: String?,
    val facts: String,
    val progress: Float?,
    val searchQuery: String,
    val seasonNumber: Int? = null,
)

@Immutable
data class DetailEpisodeGroup(
    val id: String,
    val label: String,
    val seasonNumber: Int?,
    val entries: List<DetailEpisodeItem>,
    val airDate: String? = null,
    val episodeCount: Int? = null,
    val posterUrl: String? = null,
)

@Immutable
data class DetailTmdbEpisodeDetail(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String,
    val stillUrl: String?,
    val runtimeLabel: String?,
    val airDate: String,
    val facts: String,
    val crew: List<DetailPersonItem>,
    val guestStars: List<DetailPersonItem>,
)

@Immutable
data class DetailPersonItem(
    val source: String,
    val id: String,
    val name: String,
    val role: String,
    val avatarUrl: String?,
    val sharedKey: String,
    val entityKind: String = "person",
)

@Immutable
data class DetailStillItem(
    val id: String,
    val imageUrl: String,
    val caption: String,
    val isTrailer: Boolean,
    val externalUrl: String? = null,
    val isPoster: Boolean = false,
    val videoType: String = "预告片",
)

@Immutable
data class DetailCollectionBanner(
    val id: String,
    val title: String,
    val backdropUrl: String?,
    val countLabel: String?,
)

@Immutable
data class DetailReviewItem(
    val id: String,
    val author: String,
    val username: String?,
    val avatarUrl: String?,
    val rating: Double?,
    val content: String,
    val dateLabel: String,
    val url: String?,
)

@Immutable
data class DetailRatingBar(
    val score: Int,
    val count: Long,
    val fraction: Float,
)

@Immutable
data class DetailStatEntry(
    val label: String,
    val value: Long,
    val color: Color,
)

@Immutable
data class DetailInfoFact(
    val label: String,
    val value: String,
)

@Immutable
data class DetailRelatedItem(
    val kind: String,
    val id: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val card: PosterCardModel,
)

@Immutable
data class DetailRelatedGroup(
    val id: String,
    val title: String,
    val items: List<DetailRelatedItem>,
) {
    val cards = items.map { it.card }
}

@Immutable
data class DetailContinueRecord(
    val raw: JsonObject,
    val episodeLabel: String,
    val progress: Float?,
)

@Immutable
data class DetailUiModel(
    val catalogKey: JsonObject,
    val isAnime: Boolean,
    val kind: String,
    val id: String,
    val title: String,
    val originalTitle: String?,
    val cleanSearchTitle: String,
    val shareIdentity: String,
    val shareUrl: String = "",
    val logoUrl: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val seedPosterUrl: String? = null,
    val seedBackdropUrl: String? = null,
    val certification: String? = null,
    val badges: List<String>,
    val metaItems: List<String>,
    val ratingText: String?,
    val ratingVotesText: String? = null,
    val rank: Int?,
    val tagline: String?,
    val overview: String,
    val isFavorite: Boolean,
    val favoritePayload: JsonObject,
    val continueRecord: DetailContinueRecord?,
    val episodeGroups: List<DetailEpisodeGroup>,
    val people: List<DetailPersonItem>,
    val stills: List<DetailStillItem>,
    val collection: DetailCollectionBanner?,
    val ratingBars: List<DetailRatingBar>,
    val totalRatingVotes: Long,
    val communityStats: List<DetailStatEntry>,
    val communityTags: List<String>,
    val infoFacts: List<DetailInfoFact>,
    val reviews: List<DetailReviewItem>,
    val relatedGroups: List<DetailRelatedGroup>,
    val loadingCore: Boolean,
    val loadingSections: Set<String> = emptySet(),
    val loadingEpisodes: Boolean,
    val loadingCast: Boolean,
    val loadingGallery: Boolean = false,
    val loadingReviews: Boolean = false,
    val loadingRelated: Boolean,
    val errorMessage: String?,
    val partialWarning: String?,
    val activeTmdbEpisode: DetailTmdbEpisodeDetail? = null,
)

internal fun isAnimeKind(kind: String): Boolean = kind == "anime" || kind == "subject"

internal fun cleanSearchTitle(title: String): String =
    title.replace(Regex("""\s*[（(]\s*\d{4}\s*[)）]\s*$"""), "").trim().ifBlank { title.trim() }

internal fun avatarAccentColor(seed: String): Color {
    var hash = 0
    for (ch in seed) hash = 31 * hash + ch.code
    return AvatarPalette[abs(hash) % AvatarPalette.size]
}

internal fun JsonObject.doubleOrNull(key: String): Double? =
    (field(key) as? JsonPrimitive)?.doubleOrNull

internal fun parseStringArray(obj: JsonObject, key: String): List<String> =
    (obj.field(key) as? JsonArray).orEmpty().mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)
            is JsonObject -> el.text("name").ifBlank { null }
            else -> null
        }
    }

internal fun firstNonBlank(vararg values: String): String = values.firstOrNull { it.isNotBlank() }.orEmpty()

internal fun normalizeTitle(value: String): String =
    value.lowercase(Locale.ROOT).replace(Regex("""[\s·:：\-—_（）()\[\]【】]"""), "")

internal fun formatEpisodeNumber(number: Double): String {
    val rounded = number.roundToInt()
    return if (abs(number - rounded.toDouble()) < 0.001) rounded.toString() else number.toString()
}

internal fun formatDurationText(rawDuration: String, durationSeconds: Long): String? {
    if (durationSeconds > 0L) {
        val mins = durationSeconds / 60L
        val secs = durationSeconds % 60L
        return if (mins < 60L) String.format(Locale.US, "%d:%02d", mins, secs)
        else String.format(Locale.US, "%d:%02d:%02d", mins / 60L, mins % 60L, secs)
    }
    return rawDuration.trim().ifBlank { null }
}

internal fun formatCompactCount(count: Long): String =
    if (count >= 10_000L) String.format(Locale.US, "%.1f万", count / 10_000.0) else count.toString()

internal fun resolveTmdbImage(raw: String, size: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    return "$TmdbImageBase/$size/${trimmed.trimStart('/')}"
}

internal fun resolveAvatarUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val cleaned = trimmed.trimStart('/')
    if (cleaned.startsWith("https://") || cleaned.startsWith("http://")) return cleaned
    return "$TmdbImageBase/w185/$cleaned"
}

private const val BangumiImageHost = "https://lain.bgm.tv"

internal fun normalizePersonAvatarUrl(raw: String, isAnime: Boolean): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("//")) return "https:$trimmed"
    if (trimmed.startsWith("https://")) return trimmed
    if (trimmed.startsWith("http://")) {
        return if (trimmed.contains("lain.bgm.tv", ignoreCase = true)) {
            "https://${trimmed.removePrefix("http://")}"
        } else {
            trimmed
        }
    }
    if (trimmed.startsWith("/pic/") || trimmed.startsWith("pic/")) {
        return "$BangumiImageHost/${trimmed.trimStart('/')}"
    }
    if (trimmed.startsWith("/")) {
        return if (isAnime) "$BangumiImageHost$trimmed" else "$TmdbImageBase/w185/${trimmed.trimStart('/')}"
    }
    return trimmed
}

internal fun extractPersonAvatarUrl(
    entity: JsonObject,
    entry: JsonObject,
    isAnime: Boolean,
): String? {
    val character = entry.child("character")
    val person = entry.child("person")
    val firstActor = entry.items("actors").firstOrNull() ?: entity.items("actors").firstOrNull()
    val candidates = listOf(
        extractDirectAvatarField(entity),
        extractImagesObjectUrl(entity.child("images")),
        extractDirectAvatarField(entry),
        extractImagesObjectUrl(entry.child("images")),
        extractImagesObjectUrl(character.child("images")),
        extractDirectAvatarField(character),
        extractImagesObjectUrl(person.child("images")),
        extractDirectAvatarField(person),
        firstActor?.let(::extractDirectAvatarField).orEmpty(),
        firstActor?.let { extractImagesObjectUrl(it.child("images")) }.orEmpty(),
    )
    val raw = candidates.firstOrNull { it.isNotBlank() } ?: return null
    return normalizePersonAvatarUrl(raw, isAnime)
}

private fun extractDirectAvatarField(obj: JsonObject): String = firstNonBlank(
    obj.text("avatarUrl"),
    obj.text("imageUrl"),
    obj.text("profileUrl"),
    obj.text("profilePath"),
    obj.text("posterUrl"),
    obj.text("image"),
)

private fun extractImagesObjectUrl(images: JsonObject): String {
    if (images.isEmpty()) return ""
    return firstNonBlank(
        images.text("medium"),
        images.text("grid"),
        images.text("small"),
        images.text("large"),
        images.text("common"),
    )
}

internal fun resolveMatchedBangumiArt(
    routeId: String,
    detail: JsonObject,
    result: JsonObject,
    catalogArt: JsonObject?,
): JsonObject? {
    val embedded = listOf(detail.child("tmdbArt"), result.child("tmdbArt"))
        .firstOrNull { it.isNotEmpty() && it.text("status") == "matched" }
    if (embedded != null) return embedded
    if (catalogArt == null || catalogArt.text("status") != "matched") return null
    val artSubjectId = catalogArt.text("subjectId").ifBlank { catalogArt.number("subjectId", -1L).toString() }
    return catalogArt.takeIf { artSubjectId == routeId }
}

internal fun resolveBangumiEpisodeStill(
    art: JsonObject?,
    epInSeason: Double?,
    sortNum: Double,
): String? {
    val stills = art?.child("episodeStills")?.takeIf { it.isNotEmpty() } ?: return null
    val candidates = listOfNotNull(
        epInSeason?.takeIf { it > 0.0 }?.roundToInt()?.toString(),
        sortNum.takeIf { it > 0.0 }?.roundToInt()?.toString(),
    )
    return candidates.firstNotNullOfOrNull { key -> stills.text(key).ifBlank { null } }
}

internal fun parseTmdbEpisodeDetail(raw: JsonObject?): DetailTmdbEpisodeDetail? {
    if (raw == null || raw.isEmpty()) return null
    val seasonNumber = raw.number("seasonNumber", -1L).toInt()
    val episodeNumber = raw.number("episodeNumber", -1L).toInt()
    if (seasonNumber < 0 || episodeNumber <= 0) return null
    val runtimeMin = raw.number("runtime")
    val voteAvg = raw.doubleOrNull("voteAverage")
    val voteCount = raw.number("voteCount")
    val fact = if (voteAvg != null && voteAvg > 0.0 && voteCount > 0L) {
        "TMDB ${String.format(Locale.US, "%.1f", voteAvg)}/10（${formatCompactCount(voteCount)} 人）"
    } else ""
    return DetailTmdbEpisodeDetail(
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        name = raw.text("name"),
        overview = raw.text("overview"),
        stillUrl = resolveTmdbImage(raw.text("stillUrl").ifBlank { raw.text("stillPath") }, "w780")
            ?.let { sizeTmdbUrl(it, IrisImageUsage.StillCard) ?: it },
        runtimeLabel = if (runtimeMin > 0L) "$runtimeMin 分钟" else null,
        airDate = raw.text("airDate"),
        facts = fact,
        crew = parseEpisodeCredits(raw.items("crew")),
        guestStars = parseEpisodeCredits(raw.items("guestStars")),
    )
}

private fun parseEpisodeCredits(rows: List<JsonObject>): List<DetailPersonItem> {
    val seen = LinkedHashSet<String>()
    return rows.mapNotNull { entry ->
        val person = entry.child("person").takeIf { it.isNotEmpty() } ?: entry
        val id = extractStableId(person)
        val name = firstNonBlank(person.text("name"), person.text("title"))
        if (id.isBlank() || name.isBlank() || !seen.add(id)) return@mapNotNull null
        val role = firstNonBlank(entry.text("character"), entry.text("role"), entry.text("job"))
        val avatar = extractPersonAvatarUrl(person, entry, isAnime = false)
        DetailPersonItem("tmdb", id, name, role, avatar, "person-tmdb-person-$id", entityKind = "person")
    }.take(10)
}

@Immutable
internal data class EpisodeRangeOption(
    val segmentLabel: String,
    val sheetLabel: String,
    val entries: List<DetailEpisodeItem>,
)

internal fun buildEpisodeRanges(
    entries: List<DetailEpisodeItem>,
    isAnime: Boolean,
    groupLabel: String,
    rangeSize: Int = 24,
): List<EpisodeRangeOption> {
    if (entries.size <= rangeSize) {
        return listOf(EpisodeRangeOption("全部", "全部", entries))
    }
    val unit = when {
        !isAnime -> "集"
        groupLabel == "本篇" -> "话"
        else -> ""
    }
    val totalGroups = (entries.size + rangeSize - 1) / rangeSize
    return (0 until totalGroups).map { groupIdx ->
        val start = groupIdx * rangeSize
        val end = min(start + rangeSize, entries.size)
        val slice = entries.subList(start, end)
        val firstNum = formatEpisodeNumber(slice.first().number)
        val lastNum = formatEpisodeNumber(slice.last().number)
        val span = if (firstNum == lastNum) firstNum else "$firstNum–$lastNum"
        val prefix = if (unit.isNotBlank()) "第 $span $unit" else span
        EpisodeRangeOption(span, "$prefix · 第 ${groupIdx + 1} / $totalGroups 组", slice)
    }
}

internal fun parseCommunityStats(detail: JsonObject, result: JsonObject): List<DetailStatEntry> {
    val raw = detail.child("collection").takeIf { it.isNotEmpty() }
        ?: result.child("collection").takeIf { it.isNotEmpty() }
        ?: return emptyList()
    return listOf(
        Triple("看过", raw.number("collect"), Color(0xFF30D158)),
        Triple("在看", raw.number("doing"), Color(0xFF0A84FF)),
        Triple("想看", raw.number("wish"), Color(0xFFFF9F0A)),
        Triple("搁置", raw.number("onHold"), Color(0xFFBF5AF2)),
        Triple("抛弃", raw.number("dropped"), Color(0xFFFF453A)),
    ).filter { it.second > 0L }.map { DetailStatEntry(it.first, it.second, it.third) }
}

internal fun DetailStillItem.mediaAspect() = if (isPoster) 2f / 3f else 16f / 9f

internal fun List<DetailStillItem>.mediaRails() = partition { it.isTrailer }

internal fun episodeColumns(width: Int) = if (width >= 700) 2 else 1

internal fun reviewColumns(width: Int) = if (width >= 760) 2 else 1

internal fun videoLabel(kind: String) = when (kind) {
    "Trailer", "" -> "预告片"
    "Teaser" -> "先导预告"
    "Featurette" -> "特辑"
    "Behind the Scenes" -> "幕后花絮"
    "Clip" -> "片段"
    else -> kind
}
