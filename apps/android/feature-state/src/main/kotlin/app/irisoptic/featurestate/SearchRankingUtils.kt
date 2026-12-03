package app.irisoptic.featurestate

import java.util.Locale
import uniffi.iris_ffi.FfiMediaCard

/**
 * Shared search ranking rules for Mobile & TV (Plan A):
 * - Left site rail: sites with relevant hits sorted by real-time arrival order (`arrivalOrder`),
 *   then sites with only unrelated hits, then loading/pending, empty, and error.
 * - Right aggregated grid: 5-tier title relevance (`0` exact .. `4` unrelated) first,
 *   then real-time site arrival order (`arrivalOrder`), then original per-site item order.
 */
object SearchRankingUtils {
    const val TIER_EXACT = 0
    const val TIER_PREFIX = 1
    const val TIER_CONTAINS = 2
    const val TIER_PARTIAL = 3
    const val TIER_UNRELATED = 4

    private val BRACKET_TAG_REGEX = Regex("""[\(\（\[【][^)\）\]】]{1,24}[\)\）\]】]""")
    private val PUNCT_OR_SPACE_REGEX = Regex("""[\s·•:：\-_/!！?？,，.。'"《》“”‘’\(\)（）\[\]【】]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun isPendingState(status: SiteSearchState): Boolean =
        status == SiteSearchState.Idle || status == SiteSearchState.Loading

    fun compactText(raw: String): String =
        PUNCT_OR_SPACE_REGEX.replace(raw.trim().lowercase(Locale.ROOT), "")

    fun stripBracketTags(raw: String): String {
        val stripped = BRACKET_TAG_REGEX.replace(raw, " ").trim()
        return stripped.ifEmpty { raw.trim() }
    }

    /**
     * Classifies how closely [title] matches [query]:
     * - `0`: exact normalized match (ignoring whitespace, punctuation, and bracketed tags like `(2024)`)
     * - `1`: normalized prefix match
     * - `2`: normalized substring match or all multi-word query tokens matched
     * - `3`: partial token match or >= 60% unique query character coverage (length >= 2)
     * - `4`: unrelated filler result
     */
    fun titleRelevanceTier(title: String, query: String): Int {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return TIER_EXACT

        val rawQuery = compactText(trimmedQuery)
        if (rawQuery.isEmpty()) return TIER_EXACT

        val strippedQuery = compactText(stripBracketTags(trimmedQuery)).ifEmpty { rawQuery }
        val rawTitle = compactText(title)
        if (rawTitle.isEmpty()) return TIER_UNRELATED

        val strippedTitle = compactText(stripBracketTags(title)).ifEmpty { rawTitle }

        if (strippedTitle == strippedQuery || rawTitle == rawQuery) return TIER_EXACT
        if (strippedTitle.startsWith(strippedQuery) || rawTitle.startsWith(rawQuery)) return TIER_PREFIX
        if (strippedTitle.contains(strippedQuery) || rawTitle.contains(rawQuery)) return TIER_CONTAINS

        val tokens = trimmedQuery.lowercase(Locale.ROOT)
            .split(WHITESPACE_REGEX)
            .map { compactText(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        if (tokens.size >= 2) {
            val matchedTokens = tokens.count { tok -> rawTitle.contains(tok) }
            if (matchedTokens == tokens.size) return TIER_CONTAINS
            if (matchedTokens > 0) return TIER_PARTIAL
        }

        val uniqueQueryChars = strippedQuery.toCharArray().distinct()
        if (uniqueQueryChars.size >= 2) {
            val matchedChars = uniqueQueryChars.count { ch -> rawTitle.indexOf(ch) >= 0 }
            if (matchedChars >= 2 && matchedChars * 5 >= uniqueQueryChars.size * 3) {
                return TIER_PARTIAL
            }
        }
        return TIER_UNRELATED
    }

    fun hasRelevantHit(group: SiteSearchGroup, query: String): Boolean {
        if (group.items.isEmpty()) return false
        if (query.trim().isEmpty()) return true
        return group.items.any { card -> titleRelevanceTier(card.title, query) < TIER_UNRELATED }
    }

    /**
     * Sorts the site queue in real time without letting faster late-arriving sites jump ahead
     * of earlier-arriving sites. Sites returning only unrelated filler items are ranked after
     * sites with at least one relevant hit.
     */
    fun sortQueueGroups(groups: List<SiteSearchGroup>, query: String): List<SiteSearchGroup> =
        groups.withIndex()
            .sortedWith(
                compareBy<IndexedValue<SiteSearchGroup>>(
                    { (_, group) -> queueBucket(group, query) },
                    { (idx, group) ->
                        if (isPendingState(group.status)) idx else group.arrivalOrder
                    },
                    { (idx, _) -> idx },
                ),
            )
            .map { it.value }

    private fun queueBucket(group: SiteSearchGroup, query: String): Int = when {
        hasRelevantHit(group, query) -> 0
        group.items.isNotEmpty() -> 1
        isPendingState(group.status) -> 2
        group.status != SiteSearchState.Error -> 3
        else -> 4
    }

    data class RankedSearchEntry(
        val group: SiteSearchGroup,
        val card: FfiMediaCard,
        val relevanceTier: Int,
        val itemIndex: Int,
    ) {
        val key: String = "${group.siteKey.length}:${group.siteKey}${card.mediaKey.itemId}"
    }

    /**
     * Flattens and ranks aggregated search results across sites:
     * 1. Title relevance tier (`0..4`, pushing unrelated filler items to the bottom)
     * 2. Real-time site arrival order (`arrivalOrder`, first-arrived stays on top)
     * 3. Original per-site item order (`itemIndex`)
     */
    fun rankAggregatedResults(
        groups: List<SiteSearchGroup>,
        query: String,
    ): List<RankedSearchEntry> {
        val seenKeys = HashSet<String>()
        val entries = ArrayList<RankedSearchEntry>()
        for (group in groups) {
            for ((itemIndex, card) in group.items.withIndex()) {
                val entry = RankedSearchEntry(
                    group = group,
                    card = card,
                    relevanceTier = titleRelevanceTier(card.title, query),
                    itemIndex = itemIndex,
                )
                if (seenKeys.add(entry.key)) {
                    entries.add(entry)
                }
            }
        }
        return entries.sortedWith(
            compareBy<RankedSearchEntry>(
                { it.relevanceTier },
                { it.group.arrivalOrder },
                { it.itemIndex },
            ),
        )
    }
}
