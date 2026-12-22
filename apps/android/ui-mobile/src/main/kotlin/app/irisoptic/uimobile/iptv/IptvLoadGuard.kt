package app.irisoptic.uimobile.iptv

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IptvState
import kotlinx.serialization.json.JsonObject

/**
 * Pure re-entry guard for initial IPTV source loading.
 * Returns `true` only once per session when sources are empty and no load is already in flight,
 * preventing infinite loading/empty-state ping-pong when the user has zero configured sources.
 */
fun shouldTriggerInitialIptvLoad(
    hasAttempted: Boolean,
    sourcesEmpty: Boolean,
    loading: Boolean,
): Boolean = !hasAttempted && sourcesEmpty && !loading

/**
 * Parses a positive channel number from either numeric `number` or string-encoded
 * M3U/JSON aliases (`number`, `tvgChno`, `tvg-chno`, `channelNumber`, `channel-number`).
 */
fun parseIptvChannelNumber(json: JsonObject): Int? {
    val direct = json.number("number", -1L).takeIf { it > 0L }?.toInt()
    if (direct != null) return direct
    val candidates = listOf("number", "tvgChno", "tvg-chno", "channelNumber", "channel-number")
    for (key in candidates) {
        val parsed = json.text(key).trim().toIntOrNull()?.takeIf { it > 0 }
        if (parsed != null) return parsed
    }
    return null
}

/**
 * Formats a positive channel number for display in guide lists and quick switchers (e.g. `01`, `12`).
 */
fun formatIptvChannelNumber(number: Int?): String? {
    val value = number?.takeIf { it > 0 } ?: return null
    return if (value < 10) "0$value" else value.toString()
}

/**
 * Resolves the `sourceId` containing [channelId] across loaded snapshots, preferring the active source.
 */
fun resolveChannelSourceById(channelId: String, state: IptvState): String? {
    if (channelId.isBlank()) return null
    val activeSourceId = state.sourceId
    if (!activeSourceId.isNullOrBlank() && snapshotContainsChannel(state.snapshots[activeSourceId], channelId)) {
        return activeSourceId
    }
    return state.snapshots.entries
        .firstOrNull { (sourceId, snapshot) -> sourceId != activeSourceId && snapshotContainsChannel(snapshot, channelId) }
        ?.key
}

/**
 * Resolves the target `sourceId` for a favorited channel, supporting cross-source favorites.
 */
fun resolveFavoriteChannelSourceId(
    favorite: IptvFavoriteChannelUi,
    state: IptvState,
): String? {
    val validSources = state.sources.mapTo(HashSet()) { it.text("sourceId", it.text("id")) }
    val explicit = favorite.sourceId?.takeIf { sid ->
        sid.isNotBlank() && (validSources.isEmpty() || sid in validSources)
    }
    if (explicit != null) {
        val explicitSnapshot = state.snapshots[explicit]
        if (explicitSnapshot == null || snapshotContainsChannel(explicitSnapshot, favorite.channelId)) {
            return explicit
        }
    }
    return resolveChannelSourceById(favorite.channelId, state) ?: explicit ?: state.sourceId
}

/**
 * Resolves the group name for a favorited channel from the target source snapshot if loaded.
 */
fun resolveFavoriteChannelGroup(
    favorite: IptvFavoriteChannelUi,
    sourceId: String?,
    state: IptvState,
): String {
    val snapshot = sourceId?.let { state.snapshots[it] }
    if (snapshot != null) {
        for (group in snapshot.items("groups")) {
            val found = group.items("channels").any { channelJsonId(it) == favorite.channelId }
            if (found) {
                val groupName = group.text("name")
                if (groupName.isNotBlank()) return groupName
            }
        }
    }
    return favorite.group.orEmpty()
}

internal fun snapshotContainsChannel(snapshot: JsonObject?, channelId: String): Boolean {
    if (snapshot == null || channelId.isBlank()) return false
    return snapshot.items("groups").any { group ->
        group.items("channels").any { channelJsonId(it) == channelId }
    }
}

private fun channelJsonId(json: JsonObject): String =
    json.text("channelId", json.text("id", json.child("key").text("channelId")))

internal enum class ChannelRowPosition { Single, First, Middle, Last }

internal fun channelRowPosition(index: Int, count: Int): ChannelRowPosition {
    require(index in 0 until count)
    return when {
        count == 1 -> ChannelRowPosition.Single
        index == 0 -> ChannelRowPosition.First
        index == count - 1 -> ChannelRowPosition.Last
        else -> ChannelRowPosition.Middle
    }
}
