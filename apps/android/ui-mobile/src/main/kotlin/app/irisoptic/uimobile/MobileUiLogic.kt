package app.irisoptic.uimobile

import kotlin.math.abs

internal fun isMobileTablet(widthDp: Float) = widthDp >= 840f

internal enum class MobileRouteTransition { PUSH, POP, TAB }

internal fun isMobileUtilityRoute(route: String?): Boolean =
    route?.substringBefore(':') in setOf("search", "library", "settings", "pan-manager")

internal enum class MobileBackAction { LEAVE_CAST, EXIT_FULLSCREEN, POP_ROUTE, NONE }

internal fun mobileBackAction(casting: Boolean, fullscreen: Boolean, hasRoute: Boolean) = when {
    casting -> MobileBackAction.LEAVE_CAST
    fullscreen -> MobileBackAction.EXIT_FULLSCREEN
    hasRoute -> MobileBackAction.POP_ROUTE
    else -> MobileBackAction.NONE
}

internal const val EpisodePageSize = 24

internal fun <T> episodePages(episodes: List<T>, descending: Boolean): List<List<T>> =
    if (descending) episodes.chunked(EpisodePageSize).asReversed().map { it.asReversed() }
    else episodes.chunked(EpisodePageSize)

internal fun episodeRange(page: Int, total: Int): String {
    val first = page * EpisodePageSize + 1
    val last = minOf((page + 1) * EpisodePageSize, total)
    return "$first–$last"
}

internal fun thumbnailCandidates(reference: String, poster: String): List<String> =
    listOfNotNull(reference.takeIf { ThumbnailReference.matches(it) }, poster.takeIf(String::isNotBlank))

private val ThumbnailReference = Regex("[0-9a-f]{64}\\.jpg")

internal enum class PlayerTouchRegion { LEFT, CENTER, RIGHT }

internal fun playerTouchRegion(fraction: Float) = when {
    fraction < 1f / 3 -> PlayerTouchRegion.LEFT
    fraction > 2f / 3 -> PlayerTouchRegion.RIGHT
    else -> PlayerTouchRegion.CENTER
}

internal enum class PlayerDragAxis { SEEK, BRIGHTNESS, VOLUME }

internal fun playerDragAxis(deltaX: Float, deltaY: Float, startXFraction: Float) = when {
    abs(deltaX) >= abs(deltaY) -> PlayerDragAxis.SEEK
    startXFraction < .5f -> PlayerDragAxis.BRIGHTNESS
    else -> PlayerDragAxis.VOLUME
}

internal fun playerTapSeek(start: Long, forward: Boolean, first: Long, last: Long): Long =
    (start + if (forward) 10_000L else -10_000L).coerceIn(first, last)

internal fun playerDragSeek(start: Long, fraction: Float, first: Long, last: Long): Long =
    (start + (fraction * minOf(180_000L, (last - first) / 4)).toLong()).coerceIn(first, last)
