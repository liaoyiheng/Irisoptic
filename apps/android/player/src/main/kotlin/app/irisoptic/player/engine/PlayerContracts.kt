package app.irisoptic.player.engine

import kotlinx.coroutines.flow.StateFlow

enum class PlayerEngineKind {
    EXO,
    MPV,
}

enum class VideoAspectMode {
    FIT,
    FILL,
    RATIO_16_9,
    RATIO_4_3,
}

enum class PlaybackLifecycleState {
    IDLE,
    BUFFERING,
    READY,
    ENDED,
    ERROR,
}

data class SubtitleSpec(
    val url: String,
    val label: String = "",
    val language: String? = null,
    val mimeType: String? = null,
)

data class PlaybackMediaSpec(
    val url: String,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0L,
    val subtitles: List<SubtitleSpec> = emptyList(),
) {
    fun normalizedHeaders(): Map<String, String> {
        if (headers.isEmpty()) return emptyMap()
        val deduped = LinkedHashMap<String, Pair<String, String>>()
        for ((rawKey, rawValue) in headers) {
            val key = rawKey.trim()
            val value = rawValue.trim()
            if (key.isEmpty() || value.isEmpty()) continue
            val lower = key.lowercase()
            val canonicalKey = CANONICAL_HEADER_NAMES[lower] ?: key
            deduped[lower] = canonicalKey to value
        }
        val result = LinkedHashMap<String, String>(deduped.size)
        for ((canonicalKey, value) in deduped.values) {
            result[canonicalKey] = value
        }
        return result
    }

    fun userAgent(): String? = normalizedHeaders()["User-Agent"]

    fun nonUserAgentHeaders(): Map<String, String> =
        normalizedHeaders().filterKeys { !it.equals("User-Agent", ignoreCase = true) }

    companion object {
        private val CANONICAL_HEADER_NAMES = mapOf(
            "user-agent" to "User-Agent",
            "referer" to "Referer",
            "cookie" to "Cookie",
            "origin" to "Origin",
            "authorization" to "Authorization",
            "accept" to "Accept",
        )
    }
}

data class TrackOption(
    val id: String,
    val label: String,
    val language: String?,
    val selected: Boolean,
)

data class PlayerSnapshot(
    val engine: PlayerEngineKind = PlayerEngineKind.EXO,
    val state: PlaybackLifecycleState = PlaybackLifecycleState.IDLE,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPercent: Int = 0,
    val speed: Float = 1.0f,
    val aspectMode: VideoAspectMode = VideoAspectMode.FIT,
    val videoTracks: List<TrackOption> = emptyList(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val errorDetail: String? = null,
    val isHardwareDecodeActive: Boolean = true,
    val hasRenderedFirstFrame: Boolean = false,
) {
    fun withEngine(kind: PlayerEngineKind): PlayerSnapshot = copy(
        engine = kind,
        state = PlaybackLifecycleState.IDLE,
        isPlaying = false,
        videoTracks = emptyList(),
        audioTracks = emptyList(),
        subtitleTracks = emptyList(),
        errorDetail = null,
        hasRenderedFirstFrame = false,
    )

    fun withLifecycle(
        newState: PlaybackLifecycleState,
        playing: Boolean = isPlaying,
    ): PlayerSnapshot = copy(
        state = newState,
        isPlaying = playing,
        errorDetail = if (newState == PlaybackLifecycleState.ERROR) errorDetail else null,
    )

    fun withProgress(
        position: Long,
        duration: Long,
        buffered: Int = bufferedPercent,
    ): PlayerSnapshot {
        val safeDuration = duration.coerceAtLeast(0L)
        val safePosition = position.coerceAtLeast(0L).let { pos ->
            if (safeDuration > 0L) pos.coerceAtMost(safeDuration) else pos
        }
        return copy(
            positionMs = safePosition,
            durationMs = safeDuration,
            bufferedPercent = buffered.coerceIn(0, 100),
        )
    }

    fun withSpeed(newSpeed: Float): PlayerSnapshot = copy(
        speed = newSpeed.coerceIn(MIN_SPEED, MAX_SPEED),
    )

    fun withAspectMode(mode: VideoAspectMode): PlayerSnapshot = copy(
        aspectMode = mode,
    )

    fun withTracks(
        video: List<TrackOption> = videoTracks,
        audio: List<TrackOption> = audioTracks,
        subtitle: List<TrackOption> = subtitleTracks,
    ): PlayerSnapshot = copy(
        videoTracks = video,
        audioTracks = audio,
        subtitleTracks = subtitle,
    )

    fun withError(detail: String): PlayerSnapshot = copy(
        state = PlaybackLifecycleState.ERROR,
        isPlaying = false,
        errorDetail = detail,
    )

    fun withHardwareDecodeActive(active: Boolean): PlayerSnapshot = copy(
        isHardwareDecodeActive = active,
    )

    fun withFirstFrameRendered(rendered: Boolean): PlayerSnapshot = copy(
        hasRenderedFirstFrame = rendered,
    )

    companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4.0f
        const val SUBTITLE_OFF_ID = "subtitle_off"
    }
}

data class PlayerProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPercent: Int = 0,
) {
    fun updated(
        position: Long = positionMs,
        duration: Long = durationMs,
        buffered: Int = bufferedPercent,
    ): PlayerProgress {
        val safeDuration = duration.coerceAtLeast(0L)
        val safePosition = position.coerceAtLeast(0L).let { pos ->
            if (safeDuration > 0L) pos.coerceAtMost(safeDuration) else pos
        }
        return copy(
            positionMs = safePosition,
            durationMs = safeDuration,
            bufferedPercent = buffered.coerceIn(0, 100),
        )
    }
}

interface IrisPlayerController {
    val snapshot: StateFlow<PlayerSnapshot>
    val progress: StateFlow<PlayerProgress>

    fun load(spec: PlaybackMediaSpec)

    fun play()

    fun pause()

    fun togglePlayPause()

    fun seekTo(positionMs: Long)

    fun setSpeed(speed: Float)

    fun setAspectMode(mode: VideoAspectMode)

    fun selectVideoTrack(id: String) {}

    fun selectAudioTrack(id: String)

    fun selectSubtitleTrack(id: String)

    fun switchEngine(kind: PlayerEngineKind)

    fun release()
}
