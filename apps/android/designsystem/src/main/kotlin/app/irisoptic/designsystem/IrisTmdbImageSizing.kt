package app.irisoptic.designsystem

import android.content.Context
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.transition.Transition
import kotlin.math.abs

private val TMDB_SIZE_SEGMENT = Regex(
    "/(?:w45|w92|w154|w185|w300|w342|w500|w780|w1280|h632|original)(/[^/?#]+\\.(?:jpe?g|png|webp|svg)(?:\\?[^#]*)?)$",
    RegexOption.IGNORE_CASE,
)

enum class IrisImageUsage {
    Avatar,
    LargeAvatar,
    SmallThumb,
    PosterCard,
    StillCard,
    LandscapeCard,
    HeroPortrait,
    HeroLandscape,
    Lightbox,
    Logo,
    LiveCover,
}

data class TmdbPosterCandidate(
    val url: String,
    val width: Int,
    val height: Int,
    val iso6391: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
)

fun resolveTmdbSizeSegment(
    usage: IrisImageUsage,
    targetWidthPx: Int = 1080,
): String? = when (usage) {
    IrisImageUsage.Avatar -> "w185"
    IrisImageUsage.LargeAvatar -> "h632"
    IrisImageUsage.SmallThumb -> "w342"
    IrisImageUsage.PosterCard -> "w500"
    IrisImageUsage.StillCard -> "w780"
    IrisImageUsage.LandscapeCard -> "w780"
    IrisImageUsage.HeroPortrait -> if (targetWidthPx > 1120) "original" else "w780"
    IrisImageUsage.HeroLandscape -> if (targetWidthPx > 1280) "original" else "w1280"
    IrisImageUsage.Lightbox -> "original"
    IrisImageUsage.Logo -> "original"
    IrisImageUsage.LiveCover -> null
}

fun sizeTmdbUrl(
    url: String?,
    usage: IrisImageUsage,
    targetWidthPx: Int = 1080,
): String? {
    val normalized = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val segment = resolveTmdbSizeSegment(usage, targetWidthPx) ?: return normalized
    return TMDB_SIZE_SEGMENT.replace(normalized, "/$segment\$1")
}

fun upgradeTmdbUrlToOriginal(url: String?): String? =
    sizeTmdbUrl(url, IrisImageUsage.Lightbox)

fun selectBestTmdbHeroPoster(
    candidates: List<TmdbPosterCandidate>,
    targetRatio: Float = 393f / 622f,
): TmdbPosterCandidate? {
    val eligible = candidates.filter { candidate ->
        if (candidate.url.isBlank() || candidate.width < 600 || candidate.height <= 0) {
            return@filter false
        }
        val ratio = candidate.width.toFloat() / candidate.height.toFloat()
        ratio in 0.55f..0.80f
    }
    if (eligible.isEmpty()) return null

    val textless = eligible.filter { it.iso6391.isNullOrBlank() }
    val pool = textless.ifEmpty { eligible }
    return pool.maxByOrNull { candidate ->
        val ratio = candidate.width.toFloat() / candidate.height.toFloat()
        val votes = candidate.voteCount.coerceAtLeast(0)
        candidate.voteAverage * votes / (votes + 5.0) - 4.0 * abs(ratio - targetRatio).toDouble()
    }
}

internal fun resolveLiveCoverMemoryCacheKey(
    resolvedUrl: String?,
    liveCacheBucketSeconds: Long = 120L,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
): String? {
    val normalized = resolvedUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val bucket = nowEpochSeconds / liveCacheBucketSeconds.coerceAtLeast(1L)
    return "$normalized#live_$bucket"
}

internal data class DecodeSize(val width: Int, val height: Int)

internal fun irisDecodeSize(usage: IrisImageUsage, targetWidthPx: Int, targetHeightPx: Int): DecodeSize {
    val width = targetWidthPx.takeIf { it > 0 } ?: 1080
    val limit = when (usage) {
        IrisImageUsage.Avatar -> DecodeSize(185, 185)
        IrisImageUsage.LargeAvatar -> DecodeSize(632, 632)
        IrisImageUsage.SmallThumb -> DecodeSize(342, 513)
        IrisImageUsage.PosterCard -> DecodeSize(500, 750)
        IrisImageUsage.StillCard, IrisImageUsage.LandscapeCard -> DecodeSize(780, 780)
        IrisImageUsage.HeroPortrait -> if (width <= 1120) DecodeSize(780, 1170) else DecodeSize(1440, 2160)
        IrisImageUsage.HeroLandscape -> DecodeSize(2048, 1152)
        IrisImageUsage.Lightbox -> DecodeSize(2048, 2048)
        IrisImageUsage.Logo -> DecodeSize(640, 480)
        IrisImageUsage.LiveCover -> DecodeSize(1280, 720)
    }
    val w = bucket(width, limit.width)
    val height = when {
        targetHeightPx > 0 -> targetHeightPx
        usage == IrisImageUsage.Lightbox -> limit.height
        usage == IrisImageUsage.StillCard || usage == IrisImageUsage.LandscapeCard -> w * 9 / 16
        else -> w * limit.height / limit.width
    }
    return DecodeSize(w, bucket(height, limit.height))
}

// Keep a narrow band around the nominal size in one bucket, including at a usage cap.
private fun bucket(px: Int, limit: Int): Int {
    if (px >= limit - 4) return limit
    return ((px + 4) / 8 * 8).coerceIn(8, limit)
}

internal fun irisAllowRgb565(usage: IrisImageUsage): Boolean = when (usage) {
    IrisImageUsage.HeroPortrait, IrisImageUsage.HeroLandscape,
    IrisImageUsage.Lightbox, IrisImageUsage.Logo -> false
    else -> true
}

fun irisImageMemoryCacheKey(
    resolvedUrl: String,
    usage: IrisImageUsage,
    targetWidthPx: Int = 0,
    targetHeightPx: Int = 0,
): String {
    val size = irisDecodeSize(usage, targetWidthPx, targetHeightPx)
    return "iris:${usage.name}:${size.width}x${size.height}:${resolvedUrl.trim()}"
}

fun buildIrisImageRequest(
    context: Context,
    url: String?,
    usage: IrisImageUsage,
    targetWidthPx: Int = 1080,
    placeholderMemoryCacheKey: MemoryCache.Key? = null,
    crossfade: Boolean = true,
    liveCacheBucketSeconds: Long = 120L,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    targetHeightPx: Int = 0,
): ImageRequest {
    val resolvedUrl = sizeTmdbUrl(url, usage, targetWidthPx)
    val size = irisDecodeSize(usage, targetWidthPx, targetHeightPx)
    val bounds = if (usage == IrisImageUsage.Lightbox) context.resources.displayMetrics else null
    val width = minOf(size.width, bounds?.widthPixels ?: size.width)
    val height = minOf(size.height, bounds?.heightPixels ?: size.height)
    val builder = ImageRequest.Builder(context)
        .data(resolvedUrl)
        .size(width, height)
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .allowRgb565(irisAllowRgb565(usage))
        .transitionFactory(if (crossfade) imageTransition else Transition.Factory.NONE)

    if (placeholderMemoryCacheKey != null) builder.placeholderMemoryCacheKey(placeholderMemoryCacheKey)
    val key = resolvedUrl?.let { irisImageMemoryCacheKey(it, usage, targetWidthPx, targetHeightPx) }
    if (usage == IrisImageUsage.LiveCover) {
        builder.diskCachePolicy(CachePolicy.DISABLED)
        builder.memoryCacheKey(resolveLiveCoverMemoryCacheKey(key, liveCacheBucketSeconds, nowEpochSeconds))
    } else {
        builder.memoryCacheKey(key)
    }
    return builder.build()
}
