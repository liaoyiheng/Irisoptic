package app.irisoptic.featurestate

import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal object IrisViewModelHelpers {
    val WATCH_HISTORY_LIMIT: UInt = 50u
    const val PROGRESS_SAVE_MIN_INTERVAL_MS = 10_000L
    const val PROGRESS_SAVE_MIN_DELTA_MS = 2_000L
    const val SITE_BENCHMARK_CONCURRENCY = 6
    const val SITE_BENCHMARK_TIMEOUT_MS = 3_500L
    const val LIVE_HTTP_TIMEOUT_MS = 8_000
    const val MAX_LINE_PROBE_CACHE_SIZE = 32
    val DEFAULT_LINE_PROBE_MAX_LINES: UInt = 6u

    private val EPISODE_WRAPPER_REGEX = Regex("[第集话期回\\s\\-_.#\\[\\]()（）]")
    private val EPISODE_PREFIX_REGEX = Regex("^(?:ep|e)(?=\\d)", RegexOption.IGNORE_CASE)
    private val DIGITS_REGEX = Regex("\\d+")

    fun loadPersistedPlaybackPrefs(activeCore: FfiIrisCoreInterface): IrisPlaybackPrefs {
        val decoded = decodePlaybackPrefsJson(
            runCatching { activeCore.getSetting(SETTING_PLAYBACK_PREFS) }.getOrNull(),
        )
        if (decoded != null) return decoded
        val legacyDanmaku = runCatching {
            activeCore.getSetting(IrisUiState.SETTING_DANMAKU_ENABLED)
        }.getOrNull()?.let { parseBooleanSetting(it, default = true) }
        return if (legacyDanmaku != null) {
            IrisPlaybackPrefs(danmakuEnabled = legacyDanmaku)
        } else {
            IrisPlaybackPrefs()
        }
    }

    fun loadPersistedDarkTheme(activeCore: FfiIrisCoreInterface): Boolean {
        val raw = runCatching { activeCore.getSetting(IrisUiState.SETTING_UI_THEME_MODE) }.getOrNull()
        return raw?.trim()?.equals(IrisUiState.THEME_MODE_LIGHT, ignoreCase = true) != true
    }

    fun mergeSearchHistory(persisted: List<String>?, fromCore: List<String>): List<String> {
        val combined = ArrayList<String>(12)
        for (item in persisted.orEmpty()) {
            val t = item.trim()
            if (t.isNotEmpty() && t !in combined) combined.add(t)
        }
        for (item in fromCore) {
            val t = item.trim()
            if (t.isNotEmpty() && t !in combined) combined.add(t)
        }
        return combined.take(12)
    }

    fun mergeSavedWatchHistory(
        fromCore: List<FfiWatchHistoryRecord>?,
        inMemory: List<FfiWatchHistoryRecord>,
        saved: FfiWatchHistoryRecord,
    ): List<FfiWatchHistoryRecord> {
        if (fromCore != null && fromCore.any { it.mediaKey == saved.mediaKey }) {
            return fromCore
        }
        val base = fromCore?.takeIf { it.isNotEmpty() } ?: inMemory
        return (listOf(saved) + base.filterNot { it.mediaKey == saved.mediaKey })
            .take(WATCH_HISTORY_LIMIT.toInt())
    }

    fun buildLineProbeCacheKey(detail: FfiMediaDetail): String {
        val lineSig = detail.lines.joinToString("|") { it.key.ifBlank { it.name } }
        return "${detail.mediaKey.configId}::${detail.mediaKey.siteKey}::${detail.mediaKey.itemId}::$lineSig"
    }

    fun selectPreferredLineIndex(
        lines: List<FfiPlayLine>,
        probeMap: Map<String, FfiLineProbeStatus>,
        currentIndex: Int = 0,
    ): Int {
        if (lines.isEmpty()) return 0
        val safeCurrent = currentIndex.coerceIn(0, lines.lastIndex)
        if (probeMap.isEmpty()) return safeCurrent

        val currentLine = lines[safeCurrent]
        val currentProbe = probeMap[currentLine.key] ?: probeMap[currentLine.name]
        val currentFailed = currentProbe?.status == IrisUiState.LINE_PROBE_STATUS_FAILED
        val currentHasEpisodes = currentLine.episodes.isNotEmpty()
        if (!currentFailed && currentHasEpisodes) {
            return safeCurrent
        }

        var bestIdx = -1
        var bestRank = Int.MAX_VALUE
        var bestLatency = ULong.MAX_VALUE
        for ((idx, line) in lines.withIndex()) {
            if (line.episodes.isEmpty()) continue
            val st = probeMap[line.key] ?: probeMap[line.name] ?: continue
            val rank = when (st.status) {
                IrisUiState.LINE_PROBE_STATUS_OK -> 0
                IrisUiState.LINE_PROBE_STATUS_SLOW -> 1
                else -> continue
            }
            val latency = st.latencyMs ?: ULong.MAX_VALUE
            if (rank < bestRank || (rank == bestRank && latency < bestLatency)) {
                bestRank = rank
                bestLatency = latency
                bestIdx = idx
            }
        }
        return if (bestIdx >= 0) bestIdx else safeCurrent
    }

    fun parseBooleanSetting(raw: String, default: Boolean): Boolean =
        when (raw.trim().lowercase()) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            else -> default
        }

    fun matchEpisodeIndexForLine(
        line: FfiPlayLine,
        targetEpisodeName: String,
        fallbackIndex: Int = 0,
    ): Int {
        val episodes = line.episodes
        if (episodes.isEmpty()) return -1
        val trimmedTarget = targetEpisodeName.trim()
        if (trimmedTarget.isNotEmpty()) {
            val exactIdx = episodes.indexOfFirst { it.name.trim() == trimmedTarget }
            if (exactIdx >= 0) return exactIdx

            val normTarget = normalizeEpisodeName(trimmedTarget)
            if (normTarget.isNotEmpty()) {
                val normIdx = episodes.indexOfFirst { normalizeEpisodeName(it.name) == normTarget }
                if (normIdx >= 0) return normIdx
            }

            val targetNum = extractEpisodeNumber(trimmedTarget)
            if (targetNum != null) {
                val numIdx = episodes.indexOfFirst { extractEpisodeNumber(it.name) == targetNum }
                if (numIdx >= 0) return numIdx
            }
        }
        return if (fallbackIndex in episodes.indices) fallbackIndex else 0
    }

    private fun normalizeEpisodeName(raw: String): String {
        val stripped = EPISODE_WRAPPER_REGEX.replace(raw.trim().lowercase(), "")
        val withoutPrefix = EPISODE_PREFIX_REGEX.replace(stripped, "")
        return if (withoutPrefix.isNotEmpty() && withoutPrefix.all { it.isDigit() }) {
            withoutPrefix.trimStart('0').ifEmpty { "0" }
        } else {
            withoutPrefix
        }
    }

    private fun extractEpisodeNumber(raw: String): Int? =
        DIGITS_REGEX.find(raw)?.value?.toIntOrNull()

    fun buildAutoSwitchNotice(prevLineName: String, nextLineName: String): String =
        "线路「$prevLineName」不可用，正在自动切换至「$nextLineName」..."

    fun encodeFiltersJson(filters: Map<String, String>): String {
        if (filters.isEmpty()) return "{}"
        val entries = filters.entries.joinToString(",") { (k, v) ->
            "\"${escapeJson(k)}\":\"${escapeJson(v)}\""
        }
        return "{$entries}"
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
