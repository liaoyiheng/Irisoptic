package app.irisoptic.uimobile.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import java.util.Locale

/**
 * Single parsed WebVTT cue entry rendered over the local video stage.
 */
@Immutable
data class LocalVttCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

private val HtmlTagRegex = Regex("<[^>]+>")
private val NonBlockHeaderRegex = Regex("^(NOTE|STYLE|REGION)(\\s|$)", RegexOption.IGNORE_CASE)

/**
 * Pure Kotlin WebVTT parser supporting `HH:MM:SS.mmm`, `MM:SS.mmm`, comma-separated decimals,
 * multi-line cues, cue settings after timestamps, and basic HTML/VTT tag cleanup.
 */
fun parseWebVtt(raw: String): List<LocalVttCue> {
    if (raw.isBlank()) return emptyList()
    val normalized = raw
        .removePrefix("\uFEFF")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
    val blocks = normalized.split(Regex("\n\\s*\n"))
    val cues = ArrayList<LocalVttCue>()

    for (block in blocks) {
        val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) continue
        val firstLine = lines.first().trim()
        if (firstLine.startsWith("WEBVTT", ignoreCase = true) || NonBlockHeaderRegex.containsMatchIn(firstLine)) {
            continue
        }
        val timingIndex = lines.indexOfFirst { it.contains("-->") }
        if (timingIndex < 0) continue

        val range = parseCueTimingLine(lines[timingIndex]) ?: continue
        val textLines = lines.drop(timingIndex + 1)
            .map(::cleanCueLine)
            .filter { it.isNotBlank() }
        if (textLines.isEmpty()) continue

        cues.add(
            LocalVttCue(
                startMs = range.first,
                endMs = range.second,
                text = textLines.joinToString("\n"),
            ),
        )
    }
    return cues.sortedBy { it.startMs }
}

/**
 * Finds all active WebVTT cues at [positionMs].
 */
fun findActiveVttCues(cues: List<LocalVttCue>, positionMs: Long): List<LocalVttCue> {
    if (cues.isEmpty() || positionMs < 0L) return emptyList()
    return cues.filter { positionMs in it.startMs..it.endMs }
}

/**
 * Validates that a selected subtitle file name ends with `.vtt` (case-insensitive).
 */
fun isValidVttFileName(fileName: String): Boolean =
    fileName.trim().lowercase(Locale.US).endsWith(".vtt")

/**
 * Resolves a human-readable display name for a SAF [Uri] via [ContentResolver].
 */
fun queryDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
    }.getOrNull()
    if (!queried.isNullOrBlank()) return queried
    val lastSegment = uri.lastPathSegment
        ?.substringAfterLast('/')
        ?.substringAfterLast(':')
        ?.trim()
    return if (!lastSegment.isNullOrBlank()) lastSegment else "本地视频"
}

/**
 * Formats milliseconds as `MM:SS` or `HH:MM:SS` for the local player timeline.
 */
fun formatLocalTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun parseCueTimingLine(line: String): Pair<Long, Long>? {
    val parts = line.split("-->", limit = 2)
    if (parts.size != 2) return null
    val startToken = parts[0].trim().substringBefore(' ')
    val endToken = parts[1].trim().substringBefore(' ')
    val startMs = parseVttTimestamp(startToken) ?: return null
    val endMs = parseVttTimestamp(endToken) ?: return null
    if (endMs <= startMs) return null
    return startMs to endMs
}

private fun parseVttTimestamp(token: String): Long? {
    val normalized = token.trim().replace(',', '.')
    val dotIndex = normalized.lastIndexOf('.')
    val mainPart = if (dotIndex >= 0) normalized.substring(0, dotIndex) else normalized
    val fracPart = if (dotIndex >= 0) normalized.substring(dotIndex + 1) else "0"
    val segments = mainPart.split(':')
    if (segments.size != 2 && segments.size != 3) return null

    val hours: Long
    val minutes: Long
    val seconds: Long
    if (segments.size == 3) {
        hours = segments[0].toLongOrNull() ?: return null
        minutes = segments[1].toLongOrNull() ?: return null
        seconds = segments[2].toLongOrNull() ?: return null
    } else {
        hours = 0L
        minutes = segments[0].toLongOrNull() ?: return null
        seconds = segments[1].toLongOrNull() ?: return null
    }
    if (hours < 0L || minutes !in 0L..59L || seconds !in 0L..59L) return null
    val millis = fracPart.take(3).padEnd(3, '0').toLongOrNull() ?: return null
    return ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
}

private fun cleanCueLine(line: String): String = line
    .replace(HtmlTagRegex, "")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&nbsp;", " ")
    .trim()
