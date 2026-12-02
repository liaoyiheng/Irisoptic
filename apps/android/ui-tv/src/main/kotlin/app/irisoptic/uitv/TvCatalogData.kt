package app.irisoptic.uitv

import androidx.compose.ui.graphics.Color
import uniffi.iris_ffi.FfiFilterOption
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal fun tvCatalogCardMetadata(card: FfiMediaCard): String? =
    listOfNotNull(card.year, card.remarks).filter(String::isNotBlank).joinToString(" · ").ifBlank { null }

internal fun tvCatalogCardBadge(card: FfiMediaCard): String? =
    card.remarks?.takeIf(String::isNotBlank) ?: card.year?.takeIf(String::isNotBlank)

internal fun tvCatalogFilterOptions(options: List<FfiFilterOption>): List<FfiFilterOption> =
    if (options.any { it.value.isBlank() }) options else listOf(FfiFilterOption("全部", "")) + options

internal fun tvRemainingDurationLabel(record: FfiWatchHistoryRecord): String? {
    val durationMs = record.durationMs?.takeIf { it > 0UL }
    if (durationMs != null) {
        val remainingMs = if (durationMs > record.positionMs) durationMs - record.positionMs else 0UL
        val remainingMinutes = ((remainingMs + 30_000UL) / 60_000UL).toLong()
        return when {
            remainingMs == 0UL -> "已看完"
            remainingMinutes <= 1L -> "即将看完"
            else -> "剩余 $remainingMinutes 分钟"
        }
    }
    if (record.positionMs >= 60_000UL) {
        val watchedMinutes = (record.positionMs / 60_000UL).toLong()
        return "已看 $watchedMinutes 分钟"
    }
    return null
}

fun tvArchivalToneColor(seed: Int): Color = when (Math.floorMod(seed, 6)) {
    0 -> Color(0xFF142636)
    1 -> Color(0xFF2A1E15)
    2 -> Color(0xFF2B181C)
    3 -> Color(0xFF132922)
    4 -> Color(0xFF1A223A)
    else -> Color(0xFF231B36)
}

fun tvArchivalAccentColor(seed: Int): Color = when (Math.floorMod(seed, 6)) {
    0 -> Color(0xFF1D7AA8)
    1 -> Color(0xFFC27829)
    2 -> Color(0xFFB84A39)
    3 -> Color(0xFF2D7A5E)
    4 -> Color(0xFF2B55A8)
    else -> Color(0xFF6D4CD6)
}
