package app.irisoptic.player

import androidx.media3.common.PlaybackException
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.exo.ExoErrorMapper
import app.irisoptic.player.exo.PlaybackErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoreUnitTest {

    @Test
    fun `normalizedHeaders trims drops blank entries and deduplicates case-insensitively`() {
        val spec = PlaybackMediaSpec(
            url = "https://example.com/live/index.m3u8",
            title = "Demo Stream",
            headers = linkedMapOf(
                " user-agent " to "OldAgent/1.0",
                "User-Agent" to "  Irisoptic/1.0  ",
                "referer" to "https://ref.example.com",
                "COOKIE" to "sid=abc123",
                "X-Custom-Token" to "  tok-42 ",
                "   " to "ignored",
                "X-Empty" to "   ",
            ),
        )

        val normalized = spec.normalizedHeaders()
        assertEquals(
            mapOf(
                "User-Agent" to "Irisoptic/1.0",
                "Referer" to "https://ref.example.com",
                "Cookie" to "sid=abc123",
                "X-Custom-Token" to "tok-42",
            ),
            normalized,
        )
        assertEquals("Irisoptic/1.0", spec.userAgent())
        assertEquals(
            mapOf(
                "Referer" to "https://ref.example.com",
                "Cookie" to "sid=abc123",
                "X-Custom-Token" to "tok-42",
            ),
            spec.nonUserAgentHeaders(),
        )
    }

    @Test
    fun `exoErrorMapper classifies network http format decode drm and unknown errors`() {
        assertEquals(
            PlaybackErrorCategory.NETWORK,
            ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT).category,
        )
        assertEquals(
            PlaybackErrorCategory.HTTP,
            ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, "403 Forbidden").category,
        )
        assertEquals(
            PlaybackErrorCategory.FORMAT,
            ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED).category,
        )
        assertEquals(
            PlaybackErrorCategory.DECODE,
            ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED).category,
        )
        assertEquals(
            PlaybackErrorCategory.DRM,
            ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED).category,
        )
        val unknown = ExoErrorMapper.mapErrorCode(PlaybackException.ERROR_CODE_UNSPECIFIED, "unexpected")
        assertEquals(PlaybackErrorCategory.UNKNOWN, unknown.category)
        assertTrue(unknown.formatDisplay().contains("UNKNOWN"))
        assertTrue(unknown.formatDisplay().contains("unexpected"))
    }

    @Test
    fun `playerSnapshot reducers clamp bounds clear errors on recovery and reset on engine switch`() {
        val initial = PlayerSnapshot()
        assertEquals(PlayerEngineKind.EXO, initial.engine)
        assertEquals(PlaybackLifecycleState.IDLE, initial.state)

        val playing = initial
            .withLifecycle(PlaybackLifecycleState.READY, playing = true)
            .withProgress(position = 90_000L, duration = 60_000L, buffered = 140)
            .withSpeed(9.5f)
            .withAspectMode(VideoAspectMode.RATIO_16_9)
            .withTracks(
                audio = listOf(TrackOption("0:0", "zh · AAC", "zh", selected = true)),
                subtitle = listOf(TrackOption("1:0", "中文字幕", "zh", selected = false)),
            )

        assertTrue(playing.isPlaying)
        assertEquals(60_000L, playing.positionMs)
        assertEquals(60_000L, playing.durationMs)
        assertEquals(100, playing.bufferedPercent)
        assertEquals(PlayerSnapshot.MAX_SPEED, playing.speed)
        assertEquals(VideoAspectMode.RATIO_16_9, playing.aspectMode)
        assertEquals(1, playing.audioTracks.size)

        val failed = playing.withError("HTTP 404")
        assertEquals(PlaybackLifecycleState.ERROR, failed.state)
        assertFalse(failed.isPlaying)
        assertEquals("HTTP 404", failed.errorDetail)

        val recovered = failed.withLifecycle(PlaybackLifecycleState.BUFFERING, playing = false)
        assertNull(recovered.errorDetail)

        val switched = playing.withEngine(PlayerEngineKind.MPV)
        assertEquals(PlayerEngineKind.MPV, switched.engine)
        assertEquals(PlaybackLifecycleState.IDLE, switched.state)
        assertFalse(switched.isPlaying)
        assertTrue(switched.audioTracks.isEmpty())
        assertTrue(switched.subtitleTracks.isEmpty())
    }
}
