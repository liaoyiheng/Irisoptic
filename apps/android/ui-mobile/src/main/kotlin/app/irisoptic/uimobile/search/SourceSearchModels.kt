package app.irisoptic.uimobile.search

import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.SourceSearchState
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

private const val DefaultFallbackTitleTier = 2
private const val WeakTitleTier = 4

@Immutable
data class SourceLineChipUi(
    val name: String,
    val episodeCount: Int,
) {
    val label: String
        get() = if (episodeCount > 0) "$name · ${episodeCount}项" else name
}

@Immutable
data class SourceHitItemUi(
    val id: String,
    val mediaKey: MediaKey,
    val siteKey: String,
    val siteName: String,
    val title: String,
    val remarks: String,
    val year: String,
    val typeName: String,
    val posterUrl: String?,
    val lines: List<SourceLineChipUi>,
    val raw: JsonObject,
    val titleTier: Int = DefaultFallbackTitleTier,
    val canOpenDetail: Boolean = true,
) {
    val detailKey: String
        get() = "${mediaKey.configId}:${mediaKey.siteKey}:${mediaKey.itemId}"
}

enum class SiteSearchStatus {
    Hits,
    Pending,
    Failed,
    Empty,
}

@Immutable
data class SourceSiteGroupUi(
    val siteKey: String,
    val siteName: String,
    val status: SiteSearchStatus,
    val items: List<SourceHitItemUi> = emptyList(),
    val weakItems: List<SourceHitItemUi> = emptyList(),
    val siteGroup: String = "other",
    val bestTier: Int = WeakTitleTier,
    val errorSummary: String = "",
    val isDemo: Boolean = false,
    val tier: Int? = null,
) {
    val totalItemCount: Int
        get() = items.size + weakItems.size

    val relevantItemCount: Int
        get() = items.count { it.titleTier <= 3 } + weakItems.count { it.titleTier <= 3 }
}

typealias SourceSiteResultUi = SourceSiteGroupUi

@Immutable
data class SourceSearchBuckets(
    val hits: List<SourceSiteGroupUi> = emptyList(),
    val pending: List<SourceSiteGroupUi> = emptyList(),
    val failed: List<SourceSiteGroupUi> = emptyList(),
    val empty: List<SourceSiteGroupUi> = emptyList(),
    val packInstalled: Boolean = false,
) {
    val allSites: List<SourceSiteGroupUi>
        get() = (hits + pending + failed + empty).sortedBy { it.tierOrder }

    val totalSites: Int
        get() = hits.size + pending.size + failed.size + empty.size

    val completedSites: Int
        get() = hits.size + failed.size + empty.size

    val totalHitItems: Int
        get() = hits.sumOf { it.totalItemCount }

    val allEmpty: Boolean
        get() = hits.isEmpty() && pending.isEmpty() && failed.isEmpty() && empty.isNotEmpty()
}

fun siteGroupPriority(siteGroup: String): Int = when (siteGroup.trim().lowercase(Locale.US)) {
    "4k-pan" -> 0
    "pansearch" -> 1
    "vod", "drama", "movie", "tv", "anime" -> 2
    "other", "" -> 3
    "short" -> 4
    "music", "book", "live", "education" -> 5
    else -> 3
}

private val supplementalGroups = setOf("music", "book", "live", "education")

// Misclassified providers in the 2026.12.14 pack. Leave ordinary anime and short providers alone.
private val supplementalKeys = setOf(
    "bili", "bili-2", "bili-3", "bili-4", "bilixiqu", "biliych", "music24bit", "music-ai163",
    "ting-tingyou", "ting-jinxia", "ting-bokan", "short-qimao", "short-haokan", "short-xingya",
    "hon-hon", "app-ly", "first-aid",
)

internal fun SourceSiteGroupUi.isSupplemental(): Boolean {
    if (siteGroup.trim().lowercase() in supplementalGroups || siteKey.trim().lowercase() in supplementalKeys) return true
    val name = siteName.filterNot { it.isWhitespace() }
    return "听书" in name || "戏曲" in name || ("无损" in name && "音乐" in name) ||
        ("哔哩" in name && "歌曲" in name) || ("少儿" in name && "教育" in name) ||
        ("急救" in name && "教学" in name) ||
        ("课堂" in name && ("小学" in name || "初中" in name || "高中" in name))
}

/**
 * Sort by site tier, then within each domain, keeping supplemental hits last:
 * 1) [SourceSiteResultUi.bestTier] ascending (`0..4`)
 * 2) [siteGroupPriority] ascending (`4k-pan` < `pansearch` < `vod`/`anime` < `other` < `short` < `music`/`book`/`live`)
 * 3) relevant item count (`titleTier <= 3`) descending
 * 4) total item count descending
 */
fun sortHitSiteBuckets(hits: List<SourceSiteResultUi>): List<SourceSiteResultUi> =
    hits.sortedWith(
        compareBy<SourceSiteResultUi> { it.tierOrder }
            .thenBy { it.isSupplemental() }
            .thenBy { it.bestTier.coerceIn(0, WeakTitleTier) }
            .thenBy { siteGroupPriority(it.siteGroup) }
            .thenByDescending { it.relevantItemCount }
            .thenByDescending { it.totalItemCount },
    )

fun isSiteSearchable(site: JsonObject): Boolean =
    site.child("capabilities").boolOrNull("search") ?: site.boolOrNull("searchable") ?: true

internal fun JsonObject.supportsDetail() = child("capabilities").boolOrNull("detail") ?: true

internal fun JsonObject.supportsPlay() = child("capabilities").boolOrNull("play") ?: true

private fun JsonObject.boolOrNull(key: String): Boolean? =
    (field(key) as? JsonPrimitive)?.booleanOrNull

fun parseSourceSearchBuckets(state: SourceSearchState): SourceSearchBuckets = parseSourceSearchBuckets(
    packInstalled = state.pack.bool("installed"),
    packConfigId = state.pack.text("configId", state.pack.text("packId")),
    sites = state.pack.items("sites"),
    results = state.siteResults,
    searching = state.searching,
    tierFor = state::siteTier,
)

internal fun parseSourceSearchBuckets(
    packInstalled: Boolean,
    packConfigId: String,
    sites: List<JsonObject>,
    results: List<JsonObject>,
    searching: Boolean,
    tierFor: (String) -> Int? = { null },
): SourceSearchBuckets {
    if (!searching && results.isEmpty()) return SourceSearchBuckets(packInstalled = packInstalled)

    val siteMetaByKey = sites.associateBy { it.text("siteKey", it.text("key")) }
    val completedByKey = results.associateBy { it.text("siteKey") }
    val enabledSiteKeys = if (searching) {
        siteMetaByKey.filterValues { site ->
            val enabled = site.bool("enabled", site.child("irisMeta").bool("enabled", true))
            enabled && isSiteSearchable(site)
        }.keys
    } else {
        emptySet()
    }

    val orderedKeys = (completedByKey.keys + enabledSiteKeys).filter(String::isNotBlank).distinct()
    val hits = mutableListOf<SourceSiteGroupUi>()
    val pending = mutableListOf<SourceSiteGroupUi>()
    val failed = mutableListOf<SourceSiteGroupUi>()
    val empty = mutableListOf<SourceSiteGroupUi>()

    for (siteKey in orderedKeys) {
        val site = siteMetaByKey[siteKey] ?: completedByKey[siteKey] ?: continue
        if (!isSiteSearchable(site)) continue
        val group = buildSiteGroup(
            siteKey = siteKey,
            packConfigId = packConfigId,
            siteMeta = site,
            tier = (tierFor(siteKey) ?: completedByKey[siteKey]?.text("tier")?.toIntOrNull()
                ?: site.text("tier").toIntOrNull())?.takeIf { it in 1..4 },
            result = completedByKey[siteKey],
        )
        when (group.status) {
            SiteSearchStatus.Hits -> hits.add(group)
            SiteSearchStatus.Pending -> pending.add(group)
            SiteSearchStatus.Failed -> failed.add(group)
            SiteSearchStatus.Empty -> empty.add(group)
        }
    }

    return SourceSearchBuckets(
        hits = sortHitSiteBuckets(hits),
        pending = pending.sortedBy { it.tierOrder },
        failed = failed.sortedBy { it.tierOrder },
        empty = empty.sortedBy { it.tierOrder },
        packInstalled = packInstalled,
    )
}

private fun buildSiteGroup(
    siteKey: String,
    packConfigId: String,
    siteMeta: JsonObject,
    tier: Int?,
    result: JsonObject?,
): SourceSiteGroupUi {
    val siteName = result?.text("siteName")?.ifBlank { null }
        ?: siteMeta.let(::extractSearchTitle).takeIf { it.isNotBlank() && it != "未命名" }
        ?: siteKey
    val siteGroup = resolveSiteGroup(result, siteMeta)
    val isDemo = siteMeta.bool("demo", false) ||
        siteMeta.child("irisMeta").bool("demo", false)

    if (result == null) {
        return SourceSiteGroupUi(
            siteKey = siteKey,
            siteName = siteName,
            status = SiteSearchStatus.Pending,
            siteGroup = siteGroup,
            bestTier = WeakTitleTier,
            isDemo = isDemo,
            tier = tier,
        )
    }

    val statusObj = result.child("status")
    val rawStatus = statusObj.text("status").ifBlank { result.text("status") }
    val allItems = parseSiteHitItems(result, siteKey, siteName, packConfigId, siteMeta.supportsDetail())
    val relevantItems = allItems.filter { it.titleTier <= 3 }
    val weakItems = allItems.filter { it.titleTier >= WeakTitleTier }
    val bestTier = resolveBestTier(result, allItems)
    val status = when {
        rawStatus == "pending" -> SiteSearchStatus.Pending
        rawStatus == "failed" || rawStatus == "timedOut" || rawStatus == "error" -> SiteSearchStatus.Failed
        allItems.isNotEmpty() -> SiteSearchStatus.Hits
        else -> SiteSearchStatus.Empty
    }
    val errorSummary = extractSiteErrorSummary(statusObj, result, rawStatus)
    return SourceSiteGroupUi(
        siteKey = siteKey,
        siteName = siteName,
        status = status,
        items = relevantItems,
        weakItems = weakItems,
        siteGroup = siteGroup,
        bestTier = bestTier,
        errorSummary = errorSummary,
        isDemo = isDemo,
        tier = tier,
    )
}

private fun resolveSiteGroup(result: JsonObject?, siteMeta: JsonObject?): String =
    listOf(
        result?.text("siteGroup").orEmpty(),
        siteMeta?.text("siteGroup").orEmpty(),
        siteMeta?.text("group").orEmpty(),
        siteMeta?.child("irisMeta")?.text("group").orEmpty(),
    ).firstOrNull(String::isNotBlank)?.trim()?.lowercase(Locale.US) ?: "other"

private fun resolveBestTier(result: JsonObject, items: List<SourceHitItemUi>): Int {
    val explicit = (result.field("bestTier") as? JsonPrimitive)?.intOrNull
    if (explicit != null) return explicit.coerceIn(0, WeakTitleTier)
    return items.minOfOrNull { it.titleTier }?.coerceIn(0, WeakTitleTier) ?: WeakTitleTier
}

private fun extractSiteErrorSummary(
    statusObj: JsonObject,
    result: JsonObject,
    rawStatus: String,
): String = statusObj.child("error").text("message")
    .ifBlank { result.child("error").text("message") }
    .ifBlank {
        when (rawStatus) {
            "timedOut" -> "连接超时，请重试"
            "failed", "error" -> "连接超时或搜索失败"
            else -> ""
        }
    }

private fun parseSiteHitItems(
    result: JsonObject,
    siteKey: String,
    siteName: String,
    packConfigId: String,
    canOpenDetail: Boolean,
): List<SourceHitItemUi> {
    val rawHits = result.items("hits").ifEmpty { result.items("items") }
    val seen = LinkedHashSet<String>()
    return rawHits.mapNotNull { entry ->
        val card = entry.child("card").takeIf { it.isNotEmpty() }
            ?: entry.child("item").takeIf { it.isNotEmpty() }
            ?: entry
        val mediaKey = extractMediaKey(card, entry, siteKey, packConfigId)
        val itemId = "${mediaKey.configId}:${mediaKey.siteKey}:${mediaKey.itemId}"
        if (!seen.add(itemId)) return@mapNotNull null

        val tier = extractTitleTier(entry, card)
        SourceHitItemUi(
            id = itemId,
            mediaKey = mediaKey,
            siteKey = siteKey,
            siteName = card.text("siteName", siteName).ifBlank { siteName },
            title = extractSearchTitle(card),
            remarks = card.text("remarks", card.text("remark")),
            year = extractSearchYear(card),
            typeName = card.text("typeName", card.text("category")),
            posterUrl = extractSourcePosterUrl(card),
            lines = parseLineChips(card.items("lines").ifEmpty { entry.items("lines") }),
            raw = card,
            titleTier = tier,
            canOpenDetail = canOpenDetail,
        )
    }.sortedBy { it.titleTier }
}

private fun extractTitleTier(entry: JsonObject, card: JsonObject): Int {
    val raw = ((entry.field("titleTier") ?: card.field("titleTier")) as? JsonPrimitive)?.intOrNull
    return raw?.coerceIn(0, WeakTitleTier) ?: DefaultFallbackTitleTier
}

private fun extractSourcePosterUrl(card: JsonObject): String? {
    val raw = listOf("posterUrl", "imageUrl", "coverUrl", "vodPic", "vod_pic", "pic", "backdropUrl", "bannerUrl")
        .firstNotNullOfOrNull { key -> card.text(key).trim().takeIf(String::isNotBlank) }
        ?: return null
    return when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("http://") || raw.startsWith("https://") -> raw
        else -> null
    }
}

private fun extractMediaKey(
    card: JsonObject,
    entry: JsonObject,
    fallbackSiteKey: String,
    fallbackConfigId: String,
): MediaKey {
    val keyObj = card.child("mediaKey").takeIf { it.isNotEmpty() }
        ?: entry.child("mediaKey").takeIf { it.isNotEmpty() }
    if (keyObj != null) {
        val parsed = MediaKey.fromJson(keyObj)
        if (parsed.itemId.isNotBlank()) {
            return MediaKey(
                configId = parsed.configId.ifBlank { fallbackConfigId },
                siteKey = parsed.siteKey.ifBlank { fallbackSiteKey },
                itemId = parsed.itemId,
            )
        }
    }
    return MediaKey(
        configId = card.text("configId", fallbackConfigId),
        siteKey = card.text("siteKey", fallbackSiteKey),
        itemId = card.text("itemId", card.text("id", extractSearchTitle(card))),
    )
}

private fun parseLineChips(rawLines: List<JsonObject>): List<SourceLineChipUi> =
    rawLines.map { line ->
        val name = line.text("lineName", line.text("name", "默认线路")).ifBlank { "默认线路" }
        val episodeCount = line.items("episodes").size.takeIf { it > 0 }
            ?: line.items("files").size.takeIf { it > 0 }
            ?: line.number("episodeCount", 0L).toInt()
        SourceLineChipUi(name = name, episodeCount = episodeCount)
    }

internal object InlineSourceSelection {
    private var pending: Pair<String, MediaKey>? = null

    fun select(query: String, key: MediaKey) {
        pending = query to key
    }

    fun take(query: String, site: String?): MediaKey? {
        val selection = pending ?: return null
        pending = null
        return selection.second.takeIf { selection.first == query && it.siteKey == site }
    }
}

internal const val PendingSiteCardLimit: Int = 3

internal fun shouldCollapsePendingSites(pendingCount: Int): Boolean = pendingCount > PendingSiteCardLimit

internal fun formatJumpToSourcesLabel(searching: Boolean, totalSites: Int, hitCount: Int): String = when {
    searching && hitCount == 0 -> "正在搜源…"
    totalSites > 0 -> "片源 · 命中 $hitCount ↓"
    else -> "查看片源 ↓"
}

internal fun formatPendingSitesNote(pending: List<SourceSiteGroupUi>): String {
    if (pending.isEmpty()) return ""
    val preview = pending.take(4).joinToString("、") { it.siteName }
    return "$preview 等 ${pending.size} 个站点"
}
