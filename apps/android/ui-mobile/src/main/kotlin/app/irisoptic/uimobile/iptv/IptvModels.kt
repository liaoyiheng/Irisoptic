package app.irisoptic.uimobile.iptv

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IptvState
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.json.JsonObject

private val GROUP_PRIORITY = listOf("央视", "卫视", "影视", "体育", "新闻", "少儿", "纪录", "综合", "地方与综合")

private val POPULAR_CHANNEL_KEYS = listOf("CCTV6", "CCTV4K", "CCTV5", "CCTV13", "CCTV8", "湖南卫视", "浙江卫视", "CCTV3", "CCTV16", "CCTV9")

private val GROUP_ACCENTS: Map<String, Pair<Color, Color>> = mapOf(
    "央视" to (Color(0xFFC81E2B) to Color(0xFF7A1019)),
    "卫视" to (Color(0xFF5948C9) to Color(0xFF26205E)),
    "影视" to (Color(0xFF1D4ED8) to Color(0xFF1E1B4B)),
    "体育" to (Color(0xFF0F766E) to Color(0xFF064E3B)),
    "少儿" to (Color(0xFFBB5010) to Color(0xFF79264B)),
    "新闻" to (Color(0xFF235677) to Color(0xFF12304B)),
    "纪录" to (Color(0xFF346451) to Color(0xFF173C3A)),
    "娱乐" to (Color(0xFFA13770) to Color(0xFF512754)),
    "音乐" to (Color(0xFF9A446D) to Color(0xFF512A4F)),
)

private val REGIONAL_ACCENTS: List<Pair<Color, Color>> = listOf(
    Color(0xFF285989) to Color(0xFF202954),
    Color(0xFF6A4876) to Color(0xFF372447),
    Color(0xFF276775) to Color(0xFF1E374A),
)

private val CCTV_PATTERN = Regex("^CCTV\\s*-?\\s*([48]K|1[0-7]|[1-9]\\+?)(?![A-Z\\d])", RegexOption.IGNORE_CASE)
private val BRANDED_QUALITY_PATTERN = Regex("^CCTV\\s*-?\\s*(4K|8K)\\b", RegexOption.IGNORE_CASE)
private val QUALITY_TOKEN_PATTERN = Regex(
    "\\s*\\(\\s*(2160p|4320p|\\d{3,4}[pi]|[48]K)\\s*\\)|\\s+(2160p|4320p|1080p|720p|[48]K)\\b",
    RegexOption.IGNORE_CASE,
)
private val TRAILING_TAG_PATTERN = Regex("\\s*\\[(?:Not 24/7|Geo-blocked)]", RegexOption.IGNORE_CASE)
private val TRAILING_RES_PATTERN = Regex("\\s+(?:HD|SD|UHD)$", RegexOption.IGNORE_CASE)

private val QUALITY_BADGES: Map<String, String> = mapOf(
    "2160P" to "4K", "4320P" to "8K", "4K" to "4K", "8K" to "8K", "1080P" to "1080P", "720P" to "720P",
)

enum class EpgStatus { Past, Live, Upcoming }

@Immutable
data class IptvSourceUi(
    val id: String,
    val name: String,
    val url: String = "",
    val epgUrl: String = "",
)

@Immutable
data class IptvLineUi(
    val index: Int,
    val id: String,
    val name: String,
)

@Immutable
data class IptvProgrammeUi(
    val title: String,
    val startAtMs: Long,
    val endAtMs: Long,
    val startLabel: String,
    val endLabel: String,
    val dateKey: String,
    val dateLabel: String,
    val endDateKey: String = "",
    val status: EpgStatus,
    val progress: Float?,
    val catchupUrl: String? = null,
    val description: String? = null,
) {
    val timeRangeLabel: String
        get() = when {
            endLabel.isBlank() -> startLabel
            endDateKey.isNotBlank() && dateKey.isNotBlank() && endDateKey != dateKey -> "$startLabel–次日 $endLabel"
            else -> "$startLabel–$endLabel"
        }
}

@Immutable
data class IptvFavoriteChannelUi(
    val channelId: String,
    val name: String,
    val group: String? = null,
    val logoUrl: String? = null,
    val url: String? = null,
    val sourceId: String? = null,
)

@Immutable
data class IptvChannelUi(
    val sourceId: String,
    val groupName: String,
    val channelId: String,
    val name: String,
    val rawName: String,
    val number: Int?,
    val logoUrl: String?,
    val qualityBadge: String?,
    val lineCount: Int,
    val lines: List<IptvLineUi>,
    val primaryUrl: String? = null,
    val currentProgramme: IptvProgrammeUi?,
    val nextProgramme: IptvProgrammeUi?,
    val progress: Float?,
)

@Immutable
data class IptvGroupUi(
    val name: String,
    val channels: List<IptvChannelUi>,
)

@Immutable
data class IptvGuideSnapshotUi(
    val sources: List<IptvSourceUi>,
    val activeSourceId: String?,
    val activeSourceName: String,
    val groups: List<IptvGroupUi>,
    val allChannels: List<IptvChannelUi>,
    val featuredChannels: List<IptvChannelUi>,
    val totalChannelCount: Int,
)

@Immutable
data class IptvEpgTimelineUi(
    val current: IptvProgrammeUi?,
    val next: IptvProgrammeUi?,
    val programmes: List<IptvProgrammeUi>,
    val dateKeys: List<String>,
    val dateLabels: Map<String, String>,
    val canCatchup: Boolean,
)

@Immutable
data class ChannelMarkStyle(
    val startColor: Color,
    val endColor: Color,
    val monogram: String,
)

fun mapIptvGuideSnapshot(state: IptvState, nowMs: Long = System.currentTimeMillis()): IptvGuideSnapshotUi {
    val sources = state.sources.mapNotNull { json ->
        val id = json.iptvSourceId()
        if (id.isBlank()) return@mapNotNull null
        IptvSourceUi(
            id = id,
            name = json.text("name", id).ifBlank { id },
            url = json.text("url"),
            epgUrl = json.text("epgUrl"),
        )
    }
    val activeSourceId = state.sourceId ?: sources.firstOrNull()?.id
    val activeSourceName = sources.firstOrNull { it.id == activeSourceId }?.name.orEmpty()
    val selectedSourceId = state.selection?.text("sourceId")
    val selectedChannelId = state.selection?.text("channelId")
    val activeEpg = if (selectedSourceId == activeSourceId && !selectedChannelId.isNullOrBlank()) {
        mapIptvEpgTimeline(state.epg, state.epgProgrammes, nowMs)
    } else {
        null
    }

    val formats = currentFormats()
    val seenByGroup = mutableMapOf<String, HashSet<String>>()
    val rawGroups = state.groups.mapNotNull { groupJson ->
        val groupName = groupJson.text("name", "综合").ifBlank { "综合" }
        val seenIds = seenByGroup.getOrPut(groupName) { HashSet() }
        val channels = groupJson.items("channels").mapNotNull channel@{ channelJson ->
            val channelId = channelJson.iptvChannelId()
            if (channelId.isBlank() || !seenIds.add(channelId)) return@channel null
            val overlay = if (channelId == selectedChannelId) activeEpg else null
            mapIptvChannel(
                sourceId = activeSourceId.orEmpty(),
                groupName = groupName,
                json = channelJson,
                epgOverlay = overlay,
                formats = formats,
                nowMs = nowMs,
            )
        }
        if (channels.isEmpty()) null else IptvGroupUi(name = groupName, channels = channels)
    }

    val sortedGroups = sortIptvGroups(rawGroups)
    val allChannels = sortedGroups.flatMap { it.channels }
    val featured = selectFeaturedChannels(allChannels)
    return IptvGuideSnapshotUi(
        sources = sources,
        activeSourceId = activeSourceId,
        activeSourceName = activeSourceName,
        groups = sortedGroups,
        allChannels = allChannels,
        featuredChannels = featured,
        totalChannelCount = allChannels.size,
    )
}

fun mapIptvFavoriteChannels(items: List<JsonObject>): List<IptvFavoriteChannelUi> = items.mapNotNull { item ->
    val channelId = item.iptvChannelId()
    val name = item.text("name", channelId).trim()
    if (channelId.isBlank() || name.isBlank()) null else IptvFavoriteChannelUi(
        channelId = channelId,
        name = name,
        group = item.text("group").ifBlank { null },
        logoUrl = item.text("logo", item.text("logoUrl")).ifBlank { null },
        url = item.text("url").ifBlank { null },
        sourceId = item.text("sourceId", item.child("key").text("sourceId")).ifBlank { null },
    )
}.distinctBy { it.channelId }

fun mapIptvEpgTimeline(
    epg: JsonObject,
    epgProgrammes: List<JsonObject> = emptyList(),
    nowMs: Long = System.currentTimeMillis(),
): IptvEpgTimelineUi {
    val formats = currentFormats()
    val canCatchup = epg.bool("canCatchup")
    val currentObj = epg.child("current").takeIf { it.isNotEmpty() } ?: epg.child("now")
    val current = parseProgramme(currentObj, nowMs, formats, forceLive = true)
    val next = parseProgramme(epg.child("next"), nowMs, formats, forceLive = false)
    val rawProgrammes = epgProgrammes.ifEmpty { epg.items("programmes") }.ifEmpty { epg.items("programs") }
    val listItems = rawProgrammes.mapNotNull { parseProgramme(it, nowMs, formats, forceLive = false) }

    val merged = buildList {
        if (listItems.isNotEmpty()) {
            addAll(listItems)
        } else {
            if (current != null) add(current)
            if (next != null) add(next)
        }
    }.distinctBy { "${it.startAtMs}:${it.endAtMs}:${it.title}" }
        .sortedBy { it.startAtMs }

    val dateLabels = LinkedHashMap<String, String>()
    merged.forEach { programme ->
        if (programme.dateKey.isNotBlank() && programme.dateKey !in dateLabels) {
            dateLabels[programme.dateKey] = programme.dateLabel
        }
    }
    val resolvedCurrent = current ?: merged.firstOrNull { it.status == EpgStatus.Live }
    val resolvedNext = next ?: merged.firstOrNull { it.status == EpgStatus.Upcoming }
    return IptvEpgTimelineUi(
        current = resolvedCurrent,
        next = resolvedNext,
        programmes = merged,
        dateKeys = dateLabels.keys.toList(),
        dateLabels = dateLabels,
        canCatchup = canCatchup,
    )
}

fun sortIptvGroups(groups: List<IptvGroupUi>): List<IptvGroupUi> =
    groups.sortedWith(
        compareBy<IptvGroupUi> { group ->
            val idx = GROUP_PRIORITY.indexOf(group.name)
            if (idx >= 0) idx else GROUP_PRIORITY.size
        }.thenBy { it.name },
    )

fun filterIptvChannels(
    channels: List<IptvChannelUi>,
    query: String,
    groupName: String?,
): List<IptvChannelUi> {
    val normalized = normalizeSearchTerm(query)
    return channels.filter { channel ->
        val matchesGroup = groupName.isNullOrBlank() || channel.groupName == groupName
        if (!matchesGroup) return@filter false
        if (normalized.isEmpty()) return@filter true
        normalizeSearchTerm(channel.name).contains(normalized) ||
            normalizeSearchTerm(channel.rawName).contains(normalized) ||
            normalizeSearchTerm(channel.groupName).contains(normalized) ||
            channel.number?.toString()?.contains(normalized) == true ||
            formatIptvChannelNumber(channel.number)?.contains(normalized) == true ||
            normalizeSearchTerm(channel.currentProgramme?.title.orEmpty()).contains(normalized) ||
            normalizeSearchTerm(channel.nextProgramme?.title.orEmpty()).contains(normalized)
    }
}

fun channelMarkGradient(name: String, groupName: String = ""): ChannelMarkStyle {
    val (cleaned, quality) = extractChannelQuality(name)
    val cctvNum = CCTV_PATTERN.find(cleaned)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
    val inferredGroup = groupName.ifBlank { inferChannelGroup(cleaned) }
    val pair = when {
        cctvNum != null -> GROUP_ACCENTS["央视"]
        else -> GROUP_ACCENTS[inferredGroup]
    } ?: REGIONAL_ACCENTS[seedForName(cleaned) % REGIONAL_ACCENTS.size]

    val monogram = when {
        cctvNum != null -> if (cctvNum.endsWith("K")) cctvNum else "CCTV $cctvNum"
        cleaned.contains("卫视") -> "卫视"
        else -> cleaned.take(4).ifBlank { quality ?: "TV" }
    }
    return ChannelMarkStyle(
        startColor = pair.first,
        endColor = pair.second,
        monogram = monogram,
    )
}

fun extractChannelQuality(rawName: String): Pair<String, String?> {
    val normalized = Normalizer.normalize(rawName, Normalizer.Form.NFKC).trim()
    var quality = BRANDED_QUALITY_PATTERN.find(normalized)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
    var cleaned = QUALITY_TOKEN_PATTERN.replace(normalized) { match ->
        val token = (match.groupValues[1].ifBlank { match.groupValues[2] }).uppercase(Locale.ROOT)
        if (quality == null) {
            quality = QUALITY_BADGES[token]
        }
        ""
    }
    cleaned = TRAILING_TAG_PATTERN.replace(cleaned, "")
    cleaned = TRAILING_RES_PATTERN.replace(cleaned, "").trim()
    return (cleaned.ifBlank { normalized }) to quality
}

private fun mapIptvChannel(
    sourceId: String,
    groupName: String,
    json: JsonObject,
    epgOverlay: IptvEpgTimelineUi?,
    formats: ProgrammeFormats,
    nowMs: Long,
): IptvChannelUi {
    val rawName = json.text("name", json.text("title", json.iptvChannelId())).ifBlank { "未知频道" }
    val (cleanName, detectedQuality) = extractChannelQuality(rawName)
    val explicitQuality = json.text("quality").ifBlank { null }
    val logoUrl = json.text("logoUrl", json.text("logo")).ifBlank { null }
    val numberValue = parseIptvChannelNumber(json)
    val lines = json.items("lines").mapIndexed { index, lineJson ->
        val lineId = lineJson.text("lineId", lineJson.text("id", "line-$index"))
        val lineName = lineJson.text("name").ifBlank {
            if (index == 0) "主线路" else "备用线路 $index"
        }
        IptvLineUi(index = index, id = lineId, name = lineName)
    }
    val channelCurrent = parseProgramme(json.child("current"), nowMs, formats, forceLive = true)
        ?: json.text("currentProgram").takeIf { it.isNotBlank() }?.let { fallbackProgramme(it) }
    val channelNext = parseProgramme(json.child("next"), nowMs, formats, forceLive = false)
    val current = epgOverlay?.current ?: channelCurrent
    val next = epgOverlay?.next ?: channelNext

    val primaryUrl = json.items("lines").firstOrNull()?.text("url")?.ifBlank { null }
        ?: json.text("url").ifBlank { null }
    return IptvChannelUi(
        sourceId = sourceId,
        groupName = groupName,
        channelId = json.iptvChannelId(),
        name = cleanName,
        rawName = rawName,
        number = numberValue,
        logoUrl = logoUrl,
        qualityBadge = explicitQuality ?: detectedQuality,
        lineCount = lines.size.coerceAtLeast(1),
        lines = lines,
        primaryUrl = primaryUrl,
        currentProgramme = current,
        nextProgramme = next,
        progress = current?.progress,
    )
}

private fun parseProgramme(
    json: JsonObject,
    nowMs: Long,
    formats: ProgrammeFormats,
    forceLive: Boolean,
): IptvProgrammeUi? {
    if (json.isEmpty()) return null
    val title = json.text("title", json.text("name")).trim()
    if (title.isBlank()) return null
    val startAtMs = json.number("startAtMs", 0L)
    val endAtMs = json.number("endAtMs", json.number("stopAtMs", 0L))
    val status = when {
        startAtMs > 0L && endAtMs > startAtMs -> when {
            nowMs < startAtMs -> EpgStatus.Upcoming
            nowMs >= endAtMs -> EpgStatus.Past
            else -> EpgStatus.Live
        }
        forceLive -> EpgStatus.Live
        else -> EpgStatus.Upcoming
    }
    val progress = if (status == EpgStatus.Live && startAtMs > 0L && endAtMs > startAtMs) {
        ((nowMs - startAtMs).toFloat() / (endAtMs - startAtMs).toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    val catchupUrl = json.text("catchupUrl", json.text("replayUrl")).ifBlank { null }
    val description = json.text("description").ifBlank { null }
    return IptvProgrammeUi(
        title = title,
        startAtMs = startAtMs,
        endAtMs = endAtMs,
        startLabel = formats.format(formats.clock, startAtMs),
        endLabel = formats.format(formats.clock, endAtMs),
        dateKey = formats.format(formats.key, startAtMs),
        dateLabel = formats.format(formats.label, startAtMs),
        endDateKey = formats.format(formats.key, endAtMs),
        status = status,
        progress = progress,
        catchupUrl = catchupUrl,
        description = description,
    )
}

private fun fallbackProgramme(title: String): IptvProgrammeUi = IptvProgrammeUi(
    title = title,
    startAtMs = 0L,
    endAtMs = 0L,
    startLabel = "",
    endLabel = "",
    dateKey = "",
    dateLabel = "",
    status = EpgStatus.Live,
    progress = null,
)

private fun selectFeaturedChannels(channels: List<IptvChannelUi>): List<IptvChannelUi> {
    if (channels.isEmpty()) return emptyList()
    return channels
        .sortedByDescending { channel ->
            val key = channel.name.replace(" ", "").uppercase(Locale.ROOT)
            val popularIdx = POPULAR_CHANNEL_KEYS.indexOfFirst { key.startsWith(it.uppercase(Locale.ROOT)) }
            val popularScore = if (popularIdx >= 0) 20 - popularIdx else 0
            val epgScore = if (channel.currentProgramme != null) 8 else 0
            val cctvScore = if (channel.groupName == "央视") 2 else 0
            popularScore + epgScore + cctvScore
        }
        .take(10)
}

private fun inferChannelGroup(name: String): String = when {
    CCTV_PATTERN.containsMatchIn(name) || name.startsWith("CGTN", ignoreCase = true) -> "央视"
    name.contains("卫视") -> "卫视"
    Regex("电影|剧场|影视|电视剧|影院|movie", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "影视"
    Regex("体育|足球|篮球|竞赛|运动|sport", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "体育"
    Regex("少儿|卡通|动漫|宝贝|kids", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "少儿"
    Regex("新闻|资讯|news", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "新闻"
    Regex("纪[录实]|documentary", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "纪录"
    Regex("娱乐|综艺").containsMatchIn(name) -> "娱乐"
    else -> "地方与综合"
}

private fun seedForName(name: String): Int {
    var acc = 0
    for (ch in name) {
        acc += ch.code
    }
    return acc.coerceAtLeast(0)
}

private fun normalizeSearchTerm(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)

private class ProgrammeFormats(val locale: Locale, val zone: TimeZone) {
    val clock = SimpleDateFormat("HH:mm", locale).apply { timeZone = zone }
    val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
    val label = SimpleDateFormat("M月d日", Locale.CHINA).apply { timeZone = zone }
    private val instant = Date()

    fun format(formatter: SimpleDateFormat, ms: Long): String {
        if (ms <= 0L) return ""
        instant.time = ms
        return formatter.format(instant)
    }
}

private val programmeFormats = ThreadLocal<ProgrammeFormats>()

// Recheck locale and time zone once per mapping batch, including after system changes.
private fun currentFormats(): ProgrammeFormats {
    val locale = Locale.getDefault()
    val zone = TimeZone.getDefault()
    val cached = programmeFormats.get()
    if (cached != null && cached.locale == locale && cached.zone == zone) return cached
    return ProgrammeFormats(locale, zone).also { programmeFormats.set(it) }
}

private fun JsonObject.iptvSourceId(): String = text("sourceId", text("id"))

private fun JsonObject.iptvChannelId(): String =
    text("channelId", text("id", child("key").text("channelId")))
