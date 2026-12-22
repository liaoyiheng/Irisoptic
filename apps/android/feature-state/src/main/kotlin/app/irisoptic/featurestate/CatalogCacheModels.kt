package app.irisoptic.featurestate

import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.corebridge.with
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun catalogKeyId(provider: String, kind: String, id: String) =
    "${provider.lowercase()}:${kind.lowercase()}:$id"

internal fun catalogKeyId(key: JsonObject): String {
    val provider = key.text("provider", "tmdb").lowercase()
    return catalogKeyId(provider, key.text("kind", if (provider == "bangumi") "subject" else "tv"), key.text("id"))
}

internal fun episodeKeyId(tvId: Long, seasonNumber: Int, episodeNumber: Int) = "$tvId:$seasonNumber:$episodeNumber"

// StateFlow snapshots keep immutable contents. Reads only affect eviction order on the next write.
private class DetailSnapshot(private val data: Map<String, JsonObject>) : Map<String, JsonObject> by data {
    private val recent = LinkedHashSet(data.keys)

    @Synchronized
    override fun get(key: String): JsonObject? = data[key]?.also {
        recent.remove(key)
        recent.add(key)
    }

    @Synchronized
    fun orderedCopy(): LinkedHashMap<String, JsonObject> = recent.associateWithTo(linkedMapOf()) { data.getValue(it) }

    override fun equals(other: Any?) = data == if (other is DetailSnapshot) other.data else other
    override fun hashCode() = data.hashCode()
    override fun toString() = data.toString()
}

internal fun Map<String, JsonObject>.withCachedDetail(key: String, value: JsonObject, limit: Int): Map<String, JsonObject> {
    val updated = (this as? DetailSnapshot)?.orderedCopy() ?: LinkedHashMap(this)
    updated.remove(key)
    updated[key] = value
    if (updated.size > limit) updated.remove(updated.keys.first())
    return DetailSnapshot(updated)
}

internal fun List<JsonObject>.mergePage(items: List<JsonObject>, append: Boolean): List<JsonObject> {
    if (!append) return items
    return (this + items).distinctBy { item ->
        when (val key = item["key"]) {
            is JsonObject -> if ("id" in key) catalogKeyId(key) else key
            null, JsonNull -> item.text("id").ifBlank { null } ?: item
            is JsonPrimitive -> key.content
            else -> key
        }
    }
}

internal fun List<JsonObject>.withShelf(shelf: JsonObject, page: Int): List<JsonObject> {
    val index = indexOfFirst { it.text("id") == shelf.text("id") }
    if (index < 0) return this + shelf
    val updated = if (page <= 1) shelf else {
        val previous = this[index]
        val items = previous.items("items").mergePage(shelf.items("items"), append = true)
        JsonObject(previous + shelf).with("items" to items)
    }
    return toMutableList().apply { this[index] = updated }
}
