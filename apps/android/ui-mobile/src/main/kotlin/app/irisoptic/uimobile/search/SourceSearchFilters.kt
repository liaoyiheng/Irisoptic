package app.irisoptic.uimobile.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

internal data class SourceSearchFilterScope(val query: String, val packRevision: Long)

internal class SourceSearchFilters(
    val scope: SourceSearchFilterScope,
    initialSite: String? = null,
) {
    var tier by mutableStateOf<Int?>(null)
        private set
    var siteKey by mutableStateOf(initialSite)
    var onlyHits by mutableStateOf(false)
    var showOther by mutableStateOf(false)
    var emptyExpanded by mutableStateOf(false)
    var expanded by mutableStateOf(setOf<String>())
        private set
    var weak by mutableStateOf(setOf<String>())
        private set

    fun selectTier(value: Int?) {
        tier = value
        siteKey = null
    }

    fun toggleExpanded(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
    }

    fun toggleWeak(key: String) {
        weak = if (key in weak) weak - key else weak + key
    }

    fun save(): List<Any?> = listOf(
        scope.query, scope.packRevision, tier, siteKey, onlyHits, showOther, emptyExpanded,
        ArrayList(expanded), ArrayList(weak),
    )

    companion object {
        fun restore(saved: List<Any?>, scope: SourceSearchFilterScope): SourceSearchFilters? {
            if (saved[0] != scope.query || saved[1] != scope.packRevision) return null
            return SourceSearchFilters(scope, saved[3] as String?).apply {
                tier = saved[2] as Int?
                onlyHits = saved[4] as Boolean
                showOther = saved[5] as Boolean
                emptyExpanded = saved[6] as Boolean
                expanded = (saved[7] as List<*>).filterIsInstance<String>().toSet()
                weak = (saved[8] as List<*>).filterIsInstance<String>().toSet()
            }
        }
    }
}

@Composable
internal fun rememberSourceSearchFilters(
    query: String,
    packRevision: Long,
    initialSite: String? = null,
): SourceSearchFilters {
    val scope = SourceSearchFilterScope(query, packRevision)
    // rememberSaveable inputs alone cannot validate a snapshot restored after navigation.
    val saver = listSaver<SourceSearchFilters, Any?>(
        save = { it.save() },
        restore = { SourceSearchFilters.restore(it, scope) },
    )
    return rememberSaveable(scope, saver = saver) { SourceSearchFilters(scope, initialSite) }
}
