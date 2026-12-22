package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.serialization.json.JsonObject

/** Result of resolving a history entry and handing off to playback or the source-selection UI. */
sealed interface LibraryResumeOutcome {
    data class Started(val target: JsonObject) : LibraryResumeOutcome
    data class NeedsAuth(val requirement: JsonObject) : LibraryResumeOutcome
    data class FileChoices(val choices: JsonObject) : LibraryResumeOutcome
    class EpisodeChoices internal constructor(
        val candidates: List<JsonObject>,
        internal val base: JsonObject,
        internal val detail: JsonObject,
        internal val generation: Long,
    ) : LibraryResumeOutcome
    data class Failed(val message: String, val code: String = "") : LibraryResumeOutcome {
        val canSearchAgain get() = code in historyFailureReasons
    }
}

private val historyFailureReasons = mapOf(
    "SITE_UNAVAILABLE" to "原站点已停用或暂不可用",
    "SHARE_INVALID" to "原分享已失效或被删除",
    "EPISODE_UNAVAILABLE" to "原线路和剧集已不可用",
    "DETAIL_UNAVAILABLE" to "无法获取原片源详情",
)

fun historyFailure(code: String, message: String): LibraryResumeOutcome.Failed {
    val fallback = historyFailureReasons[code] ?: "继续播放失败，请稍后重试"
    val safe = message.trim().takeIf { it.isNotEmpty() && it.length <= 200 &&
        !Regex("(?i)://|cookie|token|magnet:|bearer|authorization|[a-f0-9]{32}").containsMatchIn(it) }
    return LibraryResumeOutcome.Failed(safe ?: fallback, code)
}

internal fun JsonObject.historyTarget(key: JsonObject): JsonObject {
    val fields = setOf("title", "posterUrl", "siteName", "packName", "fileId", "fileName",
        "seasonNumber", "episodeNumber", "catalogKey")
    return JsonObject(filterKeys { it in fields }).with(
        "mediaKey" to key, "historyScope" to text("historyScope", "drama"),
        "startPositionMs" to number("positionMs").coerceAtLeast(0),
    )
}

internal fun JsonObject.validHistoryEpisode() =
    text("lineKey").isNotBlank() && text("episodeKey").isNotBlank() && text("episodeToken").isNotBlank()

internal fun LibraryResumeOutcome.EpisodeChoices.targetFor(candidate: JsonObject): JsonObject {
    val episodes = detail.items("lines").find { it.text("lineKey") == candidate.text("lineKey") }?.items("episodes").orEmpty()
    val index = episodes.indexOfFirst { it.text("episodeKey") == candidate.text("episodeKey") }
    val next = if (index >= 0) episodes.getOrNull(index + 1) else null
    return base.with("lineKey" to candidate["lineKey"], "lineName" to candidate["lineName"],
        "episodeKey" to candidate["episodeKey"], "episodeName" to candidate["episodeName"],
        "episodeToken" to candidate["episodeToken"], "nextEpisode" to next)
}
