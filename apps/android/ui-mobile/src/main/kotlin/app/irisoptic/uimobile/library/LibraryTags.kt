package app.irisoptic.uimobile.library

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.designsystem.liquid.components.controls.LiquidTextField
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val LiveTagsPrefsName = "iris_library_live_tags"
private const val LiveTagsPrefsKey = "anchor_tags_json"

internal class LibraryTags(
    filter: MutableState<String> = mutableStateOf(""),
    private val onPersist: ((Map<String, List<String>>) -> Unit)? = null,
) {
    val labels = mutableStateMapOf<String, List<String>>()
    var editing by mutableStateOf<LibraryLiveFollowItem?>(null)
    var activeFilter by filter

    val selectedTag: String?
        get() = activeFilter.takeIf { it.startsWith("tag:") }?.removePrefix("tag:")

    fun tagsFor(id: String): List<String> = labels[id].orEmpty()

    fun toggleTagFilter(tag: String) {
        val key = "tag:$tag"
        activeFilter = if (activeFilter == key) "" else key
    }

    fun matches(follow: LibraryLiveFollowItem): Boolean = when {
        activeFilter.isBlank() -> true
        activeFilter == "online" -> follow.live == true
        activeFilter == "offline" -> follow.live == false
        activeFilter == "unknown" -> follow.live == null
        activeFilter.startsWith("tag:") -> activeFilter.removePrefix("tag:") in tagsFor(follow.id)
        else -> true
    }

    fun save(id: String, rawValue: String) {
        val parsed = parseAnchorTags(rawValue)
        if (parsed.isEmpty()) labels.remove(id) else labels[id] = parsed
        val activeTag = selectedTag
        if (activeTag != null && labels.values.none { activeTag in it }) {
            activeFilter = ""
        }
        onPersist?.invoke(labels.toMap())
        editing = null
    }
}

private fun loadPersistedAnchorTags(prefs: SharedPreferences): Map<String, List<String>> {
    val raw = prefs.getString(LiveTagsPrefsKey, null)?.takeIf { it.isNotBlank() } ?: return emptyMap()
    val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyMap()
    val out = linkedMapOf<String, List<String>>()
    for ((key, value) in obj) {
        val tags = (value as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
            ?.distinct()
            .orEmpty()
        if (tags.isNotEmpty()) out[key] = tags
    }
    return out
}

private fun persistAnchorTags(prefs: SharedPreferences, data: Map<String, List<String>>) {
    val obj = JsonObject(
        data.mapValues { (_, list) -> JsonArray(list.map(::JsonPrimitive)) },
    )
    prefs.edit().putString(LiveTagsPrefsKey, obj.toString()).apply()
}

@Composable
internal fun rememberLibraryTags(items: List<LibraryLiveFollowItem>): LibraryTags {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(LiveTagsPrefsName, Context.MODE_PRIVATE) }
    val filter = rememberSaveable { mutableStateOf("") }
    val tags = remember(prefs, filter) {
        LibraryTags(filter = filter, onPersist = { persistAnchorTags(prefs, it) }).apply {
            labels.putAll(loadPersistedAnchorTags(prefs))
        }
    }
    LaunchedEffect(items) {
        val ids = items.mapTo(mutableSetOf()) { it.id }
        if (tags.editing?.id?.let { it !in ids } == true) tags.editing = null
        val activeTag = tags.selectedTag
        if (activeTag != null && ids.none { activeTag in tags.tagsFor(it) }) {
            tags.activeFilter = ""
        }
    }
    return tags
}

@Composable
internal fun LibraryTagBar(
    tags: LibraryTags,
    items: List<LibraryLiveFollowItem>,
) {
    val hasUnknown = items.any { it.live == null }
    val visibleIds = remember(items) { items.mapTo(HashSet()) { it.id } }
    val distinctTags = remember(tags.labels.toMap(), visibleIds) {
        visibleIds.flatMap { tags.tagsFor(it) }.distinct().sorted()
    }
    val chips = buildList {
        add(FilterChipItem("", "全部", selected = tags.activeFilter.isEmpty()))
        add(FilterChipItem("online", "直播中", selected = tags.activeFilter == "online"))
        add(FilterChipItem("offline", "未开播", selected = tags.activeFilter == "offline"))
        if (hasUnknown) {
            add(FilterChipItem("unknown", "状态未知", selected = tags.activeFilter == "unknown"))
        }
        distinctTags.forEach { label ->
            val key = "tag:$label"
            add(FilterChipItem(key, label, selected = tags.activeFilter == key))
        }
    }
    FilterChipBar(
        items = chips,
        onSelect = { tags.activeFilter = it.id },
    )

    val follow = tags.editing ?: return
    var draft by remember(follow.id) { mutableStateOf(tags.tagsFor(follow.id).joinToString("，")) }
    LiquidConfirmDialog(
        visible = true,
        title = "编辑主播标签",
        message = "${follow.anchorName} · 本机标签（以逗号分隔，留空可清除）",
        confirmLabel = "保存",
        showCloseButton = true,
        maxWidth = 390.dp,
        onConfirm = { tags.save(follow.id, draft) },
        onDismiss = { tags.editing = null },
        extraContent = {
            LiquidTextField(
                value = draft,
                onValueChange = { draft = it.take(AnchorTagsMaxLength) },
                placeholder = "例如：常看，深夜档",
            )
        },
    )
}
