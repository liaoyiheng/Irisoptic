package app.irisoptic.uimobile.library

internal const val LibrarySearchThreshold: Int = 12
internal const val AnchorTagsMaxLength: Int = 150

internal fun shouldShowLibraryInlineSearch(totalCount: Int): Boolean = totalCount > LibrarySearchThreshold

internal fun libraryContentWidthDp(
    viewportWidthDp: Int,
    sidebarInsetDp: Int,
    pageMarginDp: Int,
): Int = (viewportWidthDp - sidebarInsetDp - pageMarginDp * 2).coerceAtLeast(0)

internal data class LibraryFilterChoice(
    val id: String,
    val label: String,
)

private val workKindLabels = listOf(
    "movie" to "电影",
    "tv" to "剧集",
    "anime" to "动画",
)

internal fun buildWorkFilterChoices(works: List<LibraryWorkItem>): List<LibraryFilterChoice> {
    val tally = linkedMapOf<String, Int>()
    for (work in works) {
        for (tag in work.genres.distinct()) {
            if (tag.isNotBlank() && tag != "日本") {
                tally[tag] = (tally[tag] ?: 0) + 1
            }
        }
    }
    val genres = tally.entries
        .sortedByDescending { it.value }
        .map { LibraryFilterChoice(id = "tag:${it.key}", label = it.key) }
    val kinds = workKindLabels.map { (id, label) -> LibraryFilterChoice(id = id, label = label) }
    return listOf(LibraryFilterChoice(id = "", label = "全部")) + kinds + genres
}

internal fun filterHistory(items: List<LibraryHistoryItem>, query: String): List<LibraryHistoryItem> =
    filterByQuery(items, query) { "${it.title} ${it.episodeName} ${it.siteName} ${it.lineName}" }

internal fun filterWorks(
    items: List<LibraryWorkItem>,
    query: String,
    activeFilter: String = "",
): List<LibraryWorkItem> {
    val byFilter = when {
        activeFilter.isBlank() -> items
        activeFilter.startsWith("tag:") -> {
            val tag = activeFilter.removePrefix("tag:")
            items.filter { tag in it.genres }
        }
        else -> items.filter { it.kind == activeFilter }
    }
    return filterByQuery(byFilter, query) {
        "${it.title} ${it.subtitle.orEmpty()} ${it.genres.joinToString(" ")}"
    }
}

internal fun filterSources(items: List<LibrarySourceItem>, query: String): List<LibrarySourceItem> =
    filterByQuery(items, query) { "${it.title} ${it.siteName} ${it.remarks} ${it.packName}" }

internal fun filterLiveFollows(
    items: List<LibraryLiveFollowItem>,
    query: String,
    tagsForAnchor: (String) -> List<String> = { emptyList() },
): List<LibraryLiveFollowItem> = filterByQuery(items, query) {
    "${it.anchorName} ${it.roomTitle} ${it.categoryName} ${it.platform} ${tagsForAnchor(it.id).joinToString(" ")}"
}

internal fun filterIptvFavorites(
    items: List<LibraryIptvFavoriteItem>,
    query: String,
): List<LibraryIptvFavoriteItem> = filterByQuery(items, query) {
    "${it.channelName} ${it.groupName} ${it.programme.orEmpty()} ${it.channelId}"
}

internal fun parseAnchorTags(raw: String): List<String> =
    raw.take(AnchorTagsMaxLength)
        .split(',', '，')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()

private inline fun <T> filterByQuery(
    items: List<T>,
    query: String,
    selector: (T) -> String,
): List<T> {
    val needle = query.trim()
    if (needle.isEmpty()) return items
    return items.filter { selector(it).contains(needle, ignoreCase = true) }
}
