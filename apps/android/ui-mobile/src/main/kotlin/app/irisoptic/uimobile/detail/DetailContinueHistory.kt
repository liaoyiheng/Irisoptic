package app.irisoptic.uimobile.detail

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.uimobile.library.historyEpisodeLabel
import kotlinx.serialization.json.JsonObject

internal fun findContinueRecord(
    catalogKey: JsonObject,
    title: String,
    originalTitle: String?,
    library: LibraryState,
): DetailContinueRecord? {
    val records = library.dramaContinue + library.animeContinue + library.history
    val targets = listOfNotNull(title, originalTitle).map(::normalizeTitle).filter(String::isNotBlank)
    val identity = catalogKey.completeIdentity()
    val matched = records.firstOrNull { record ->
        identity != null && record.child("catalogKey").completeIdentity() == identity
    } ?: records.firstOrNull { normalizeTitle(it.text("title")) in targets } ?: return null
    val pos = matched.number("positionMs")
    val dur = matched.number("durationMs")
    val progress = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else null
    return DetailContinueRecord(matched, matched.historyEpisodeLabel().ifBlank { "上次观看" }, progress)
}

private fun JsonObject.completeIdentity() =
    listOf(text("provider"), text("kind"), text("id")).takeIf { it.all(String::isNotBlank) }
