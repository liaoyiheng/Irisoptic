package app.irisoptic.uimobile.version

import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

internal fun parseLines(
    detail: JsonObject?,
    historyMatches: List<JsonObject>,
): List<VersionLineUi> {
    if (detail == null) return emptyList()
    return detail.items("lines").mapIndexed { lineIdx, lineObj ->
        val lineKey = lineObj.text("lineKey", lineObj.text("key")).ifBlank { "line-$lineIdx" }
        val lineName = lineObj.text("lineName", lineObj.text("name")).ifBlank { "线路 ${lineIdx + 1}" }
        val episodes = lineObj.items("episodes").mapIndexed { epIdx, epObj ->
            val epKey = epObj.text("episodeKey", epObj.text("key")).ifBlank { "ep-$epIdx" }
            val epName = epObj.text("episodeName", epObj.text("name")).ifBlank { "第 ${epIdx + 1} 集" }
            val matchedHistory = historyMatches.firstOrNull { row ->
                row.text("episodeKey") == epKey &&
                    (row.text("lineKey").isBlank() || row.text("lineKey") == lineKey)
            } ?: historyMatches.firstOrNull { row -> row.text("episodeName") == epName }
            VersionEpisodeUi(
                key = epKey,
                name = epName,
                index = epIdx + 1,
                sizeLabel = parseSizeLabel(epObj),
                qualityLabel = inferQualityBadge(epName, epObj.text("quality"), epObj.text("remarks")),
                durationLabel = parseDurationLabel(epObj),
                progress = matchedHistory?.let(::buildProgressUi),
                raw = epObj,
            )
        }
        VersionLineUi(
            key = lineKey,
            name = lineName,
            panBadge = inferPanBadge(lineName),
            episodes = episodes,
            raw = lineObj,
        )
    }
}

internal fun parseFiles(
    rawFiles: List<JsonObject>,
    historyMatches: List<JsonObject>,
): List<VersionFileUi> = rawFiles.mapIndexed { idx, fileObj ->
    val id = fileObj.text("fileId", fileObj.text("id")).ifBlank { "file-$idx" }
    val name = fileObj.text("name", fileObj.text("fileName", fileObj.text("title"))).ifBlank { "视频文件 ${idx + 1}" }
    val matchedHistory = historyMatches.firstOrNull { row ->
        row.text("episodeKey") == id || row.text("episodeName") == name
    }
    VersionFileUi(
        id = id,
        name = name,
        index = idx + 1,
        sizeLabel = parseSizeLabel(fileObj),
        qualityLabel = inferQualityBadge(name, fileObj.text("quality"), fileObj.text("remarks")),
        progress = matchedHistory?.let(::buildProgressUi),
        raw = fileObj,
    )
}

private fun buildProgressUi(record: JsonObject): VersionProgressUi? {
    val positionMs = record.number("positionMs")
    val durationMs = record.number("durationMs")
    if (positionMs <= 0L) return null
    val ratio = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val isFinished = durationMs > 0L && (ratio >= 0.94f || (durationMs - positionMs) <= 20_000L)
    val label = when {
        isFinished -> "已看完"
        ratio > 0f -> "可续播 · 已看 ${(ratio * 100f).roundToInt().coerceIn(1, 99)}%"
        else -> "可续播 · ${formatMillisShort(positionMs)}"
    }
    val resumeMs = if (isFinished) 0L else positionMs
    return VersionProgressUi(ratio = if (isFinished) 1f else ratio, label = label, isFinished = isFinished, resumePositionMs = resumeMs)
}

private fun parseSizeLabel(item: JsonObject): String? {
    val sizeText = item.text("sizeText").ifBlank { item.text("sizeLabel") }
    if (sizeText.isNotBlank()) return sizeText
    val bytes = item.number("sizeBytes", item.number("size", -1L))
    if (bytes <= 0L) return null
    return formatByteSize(bytes)
}

private fun parseDurationLabel(item: JsonObject): String? {
    val text = item.text("durationText").ifBlank { item.text("duration") }
    if (text.isNotBlank() && text.any { !it.isDigit() }) return text
    val ms = item.number("durationMs", -1L)
    if (ms > 0L) return formatMillisShort(ms)
    return null
}

private fun formatByteSize(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.0f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

private fun formatMillisShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

internal fun inferPanBadge(vararg sources: String): String? {
    val joined = sources.joinToString(" ").lowercase()
    return when {
        joined.contains("quark") || joined.contains("夸克") -> "夸克网盘"
        joined.contains("ali") || joined.contains("阿里") -> "阿里云盘"
        joined.contains("115") -> "115 网盘"
        joined.contains("uc") -> "UC 网盘"
        joined.contains("189") || joined.contains("天翼") -> "天翼云盘"
        joined.contains("123") -> "123 云盘"
        joined.contains("xunlei") || joined.contains("迅雷") -> "迅雷云盘"
        joined.contains("pikpak") -> "PikPak"
        joined.contains("baidu") || joined.contains("百度") -> "百度网盘"
        joined.contains("m3u8") || joined.contains("直链") || joined.contains("hls") -> "直链"
        else -> null
    }
}

private fun inferQualityBadge(vararg sources: String): String? {
    val joined = sources.joinToString(" ").uppercase()
    return when {
        joined.contains("2160P") || joined.contains("4K") || joined.contains("UHD") -> "4K"
        joined.contains("1080P") -> "1080P"
        joined.contains("720P") -> "720P"
        joined.contains("HDR") -> "HDR"
        joined.contains("DV") || joined.contains("DOLBY") -> "杜比视界"
        else -> null
    }
}
