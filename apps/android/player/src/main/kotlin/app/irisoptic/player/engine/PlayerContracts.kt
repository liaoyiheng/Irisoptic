package app.irisoptic.player.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class PlayerEngineKind { EXO, MPV }
enum class DeliveryMode { DIRECT, LOOPBACK_PROXY, LAN_RELAY, LOCAL_FILE }
enum class MediaFormatHint { AUTO, HLS, DASH, MP4, FLV, MPEG_TS, MKV, Y4M, AUDIO }
enum class PlaybackPhase { IDLE, CONNECTING, BUFFERING, WAITING_FIRST_FRAME, PLAYING, PAUSED, ENDED, FAILED }
enum class VideoSurfaceMode { TEXTURE_VIEW, SURFACE_VIEW }
enum class VideoAspectMode {
    FIT, FILL, RATIO_16_9, RATIO_4_3, RATIO_239;

    companion object {
        val RATIO_2_39_1 = RATIO_239
    }
}

internal fun Float.playbackRate() = coerceIn(0.5f, 3f)

internal fun StateFlow<PlayerSnapshot>.withAspectMode(
    mode: StateFlow<VideoAspectMode>,
    scope: CoroutineScope,
): StateFlow<PlayerSnapshot> = combine(this, mode) { playback, aspect ->
    playback.copy(aspectMode = aspect)
}.stateIn(scope, SharingStarted.Eagerly, value.copy(aspectMode = mode.value))

data class SeekWindow(val startMs: Long, val endMs: Long) {
    val isValid: Boolean get() = startMs >= 0 && endMs > startMs
    fun clamp(positionMs: Long): Long = if (isValid) positionMs.coerceIn(startMs, endMs) else positionMs
}

data class SubtitleSpec(
    val id: String,
    val label: String,
    val uri: String,
    val mimeType: String? = null,
    val language: String? = null,
)

data class PlaybackMediaSpec(
    val requestId: Long,
    val uri: String,
    val delivery: DeliveryMode,
    val formatHint: MediaFormatHint = MediaFormatHint.AUTO,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0L,
    val isLive: Boolean = false,
    val subtitles: List<SubtitleSpec> = emptyList(),
    val audioOnly: Boolean = false,
    val requireProtectedSurface: Boolean = false,
    val requestAlias: String = playbackRequestAlias(requestId, null),
)

// The proxy task id is also a bearer path component. Log only its correlation digest.
fun playbackRequestAlias(requestId: Long, proxyTaskId: String?): String {
    val req = "req=$requestId"
    if (proxyTaskId.isNullOrBlank()) return req
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(proxyTaskId.toByteArray())
    return "$req task=" + digest.take(6).joinToString("") { "%02x".format(it) }
}

data class TrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val selected: Boolean = false,
)

data class PlayerStats(
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val fps: Float? = null,
    val hwDecode: Boolean? = null,
    val bufferedDurationMs: Long? = null,
    val downloadBytesPerSec: Long? = null,
    val speedFromUpstreamProxy: Boolean = false,
    val mediaBitrateBps: Long? = null,
    val isLocalFile: Boolean = false,
)

data class PlayerSnapshot(
    val requestId: Long = 0L,
    val engineKind: PlayerEngineKind = PlayerEngineKind.EXO,
    val phase: PlaybackPhase = PlaybackPhase.IDLE,
    val hasConfirmedFirstFrame: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val seekWindow: SeekWindow? = null,
    val playbackSpeed: Float = 1f,
    val aspectMode: VideoAspectMode = VideoAspectMode.FIT,
    val videoTracks: List<TrackOption> = emptyList(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val stats: PlayerStats = PlayerStats(),
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val surfaceMode: VideoSurfaceMode = VideoSurfaceMode.SURFACE_VIEW,
    val isHardwareProtectedSurface: Boolean = false,
    val surfaceProtectionReason: String? = null,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val externalSubtitle: SubtitleSpec? = null,
    val externalSubtitleVisible: Boolean = false,
    val externalSubtitleError: String? = null,
    val autoFallbackToMpv: Boolean = false,
    val diagnosticDetail: String? = null,
) {
    val aspectRatioMode: VideoAspectMode get() = aspectMode
}

sealed interface PlayerEngineEvent {
    val requestId: Long

    data class FirstFrameRendered(override val requestId: Long) : PlayerEngineEvent
    data class StateChanged(override val requestId: Long, val phase: PlaybackPhase) : PlayerEngineEvent
    data class ProgressUpdated(
        override val requestId: Long,
        val positionMs: Long,
        val durationMs: Long,
        val seekWindow: SeekWindow?,
    ) : PlayerEngineEvent
    data class StatsUpdated(override val requestId: Long, val stats: PlayerStats) : PlayerEngineEvent
    data class TracksUpdated(
        override val requestId: Long,
        val video: List<TrackOption>,
        val audio: List<TrackOption>,
        val subtitle: List<TrackOption>,
    ) : PlayerEngineEvent
    data class SurfaceChanged(override val requestId: Long, val reason: String?) : PlayerEngineEvent
    data class Ended(override val requestId: Long) : PlayerEngineEvent
    data class Failed(override val requestId: Long, val errorCode: String, val message: String) : PlayerEngineEvent
}

/** Commands and collection of playback events run on the playback owner thread. */
interface IrisPlayerEngine {
    val events: Flow<PlayerEngineEvent>
    val snapshot: StateFlow<PlayerSnapshot>

    /** Native adapters prepare the request paused so a controller can complete a handoff. */
    fun load(spec: PlaybackMediaSpec)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float)
    fun setAspectMode(mode: VideoAspectMode) = Unit
    fun selectVideoTrack(id: String?)
    fun selectAudioTrack(id: String?)
    fun selectSubtitleTrack(id: String?)
    fun stop()
    fun release()
}
