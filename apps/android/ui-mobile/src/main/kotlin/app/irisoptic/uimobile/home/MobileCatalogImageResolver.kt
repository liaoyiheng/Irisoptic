package app.irisoptic.uimobile.home

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.TmdbPosterCandidate
import app.irisoptic.designsystem.selectBestTmdbHeroPoster
import app.irisoptic.designsystem.sizeTmdbUrl
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale

internal val MobileCatalogImageResolver = CatalogImages()

internal class CatalogImages(tmdbImageBase: String = "", bangumiImageBase: String = "") {
    private val tmdb = imageBase(tmdbImageBase, "https://image.tmdb.org/t/p")
    private val bangumi = imageBase(bangumiImageBase, "https://lain.bgm.tv")
    private val posterBase = "$tmdb/w500"
    private val backdropBase = "$tmdb/w780"

    private fun imageBase(value: String, fallback: String): String =
        value.trim().trimEnd('/').takeIf { base ->
            runCatching { java.net.URI(base) }.getOrNull()?.let {
                it.scheme in listOf("http", "https") && it.host != null && it.userInfo == null &&
                    it.query == null && it.fragment == null
            } == true
        } ?: fallback

    fun extractTitle(item: JsonObject): String =
        item.text("title", item.text("name", item.text("nameCn", item.text("label", "未命名"))))

    fun extractRating(item: JsonObject): Double =
        item.text("rating", item.text("score", item.text("voteAverage"))).toDoubleOrNull() ?: 0.0

    fun formatRating(rating: Double): String? =
        rating.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }

    fun buildMetaLine(item: JsonObject, includeRating: Boolean = true): String = listOfNotNull(
        extractFirstGenre(item).takeIf(String::isNotBlank),
        extractYear(item).takeIf(String::isNotBlank),
        if (includeRating) formatRating(extractRating(item))?.let { "★ $it" } else null,
    ).joinToString(" · ")

    fun selectBestHeroPoster(item: JsonObject): String? {
        val posters = item.child("images").items("posters")
        if (posters.isEmpty()) return null
        val candidates = posters.mapNotNull { entry ->
            val rawUrl = entry.text("url", entry.text("filePath", entry.text("file_path")))
                .takeIf(String::isNotBlank) ?: return@mapNotNull null
            val resolved = resolveImageUrl(rawUrl, posterBase, IrisImageUsage.HeroPortrait)
                ?: return@mapNotNull null
            TmdbPosterCandidate(
                url = resolved,
                width = entry.number("width", 0L).toInt(),
                height = entry.number("height", 0L).toInt(),
                iso6391 = entry.text("lang", entry.text("iso_639_1")).ifBlank { null },
                voteAverage = (entry["voteAverage"] as? JsonPrimitive)?.doubleOrNull
                    ?: (entry["vote_average"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                voteCount = entry.number("voteCount", entry.number("vote_count", 0L)).toInt(),
            )
        }
        return selectBestTmdbHeroPoster(candidates)?.url
    }

    fun extractHeroLogoUrl(item: JsonObject, art: JsonObject?): String? {
        val rawLogo = art?.text("logoUrl")?.takeIf(String::isNotBlank)
            ?: item.text("logoUrl").takeIf(String::isNotBlank)
            ?: item.child("images").items("logos").firstNotNullOfOrNull { logo ->
                logo.text("url", logo.text("filePath", logo.text("file_path"))).takeIf(String::isNotBlank)
            }
            ?: return null
        return resolveImageUrl(rawLogo, posterBase, IrisImageUsage.Logo)
    }

    fun extractPosterUrl(item: JsonObject, usage: IrisImageUsage): String? {
        val raw = listOf("posterUrl", "imageUrl", "coverUrl", "image", "posterPath", "poster_path")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: extractNestedBangumiImage(item, preferLarge = usage == IrisImageUsage.HeroPortrait)
            ?: return null
        return resolveImageUrl(raw, posterBase, usage)
    }

    fun extractBackdropUrl(item: JsonObject, usage: IrisImageUsage): String? {
        val raw = listOf("backdropUrl", "bannerUrl", "backdropPath", "backdrop_path", "stillUrl")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: return null
        return resolveImageUrl(raw, backdropBase, usage)
    }

    fun resolvePosterUrl(raw: String, usage: IrisImageUsage): String? =
        resolveImageUrl(raw, posterBase, usage)

    fun resolveBackdropUrl(raw: String, usage: IrisImageUsage): String? =
        resolveImageUrl(raw, backdropBase, usage)

    internal fun extractYear(item: JsonObject): String =
        item.text("year").ifBlank { extractDate(item).take(4) }

    internal fun extractDate(item: JsonObject): String =
        item.text("date", item.text("airDate", item.text("releaseDate")))

    internal fun extractOriginalTitle(item: JsonObject): String =
        item.text(
            "originalTitle",
            item.text("original_title", item.text("originalName", item.text("original_name", item.text("nameOriginal")))),
        )

    internal fun extractForm(item: JsonObject): String =
        item.text("form", item.text("mediaForm", item.text("platform")))

    internal fun extractFirstGenre(item: JsonObject): String {
        val form = extractForm(item)
        val array = (item["genres"] ?: item["tags"]) as? JsonArray
        val firstNonForm = array?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            ?.firstOrNull { it != form }
        return firstNonForm ?: array?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            ?.firstOrNull()
            ?: form
    }

    private fun extractNestedBangumiImage(item: JsonObject, preferLarge: Boolean): String? {
        val images = item.child("images")
        if (images.isEmpty()) return null
        val keys = if (preferLarge) {
            listOf("large", "common", "medium", "small", "grid")
        } else {
            listOf("common", "large", "medium", "small", "grid")
        }
        return keys.firstNotNullOfOrNull { key -> images.text(key).takeIf(String::isNotBlank) }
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
            trimmed.startsWith("/pic/") -> "$bangumi$trimmed"
            trimmed.startsWith("/") -> "$tmdbBase$trimmed"
            else -> trimmed
        }
        return sizeTmdbUrl(full, usage) ?: full
    }
}
