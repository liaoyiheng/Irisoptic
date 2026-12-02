package app.irisoptic.player

import androidx.media3.common.PlaybackException
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuMode
import app.irisoptic.player.danmaku.mapIrisDanmakuEntryToAkItem
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.exo.ExoErrorMapper
import app.irisoptic.player.exo.PlaybackErrorCategory
import app.irisoptic.player.mpv.IrisMpvView
import app.irisoptic.player.mpv.MpvEndFileOutcome
import app.irisoptic.player.mpv.resolveMpvEndFileEvent
import app.irisoptic.player.mpv.resolveMpvHardwareDecodeActive
import com.kuaishou.akdanmaku.data.DanmakuItemData
import `is`.xyz.mpv.MPVNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test
    fun `mapIrisDanmakuEntryToAkItem converts modes clamps negative timestamps and forces opaque ARGB color`() {
        val scroll = mapIrisDanmakuEntryToAkItem(
            entry = IrisDanmakuEntry(
                timeMs = -250L,
                mode = IrisDanmakuMode.SCROLL,
                colorRgb = 0x00FFAA33,
                text = "  高能预警  ",
            ),
            danmakuId = 101L,
        )
        assertEquals(101L, scroll.danmakuId)
        assertEquals(0L, scroll.position)
        assertEquals("高能预警", scroll.content)
        assertEquals(DanmakuItemData.DANMAKU_MODE_ROLLING, scroll.mode)
        assertEquals(0xFFFFAA33.toInt(), scroll.textColor)

        val top = mapIrisDanmakuEntryToAkItem(
            entry = IrisDanmakuEntry(
                timeMs = 12_500L,
                mode = IrisDanmakuMode.TOP,
                colorRgb = 0xFFFFFF,
                text = "顶部弹幕",
            ),
            danmakuId = 102L,
        )
        assertEquals(12_500L, top.position)
        assertEquals(DanmakuItemData.DANMAKU_MODE_CENTER_TOP, top.mode)
        assertEquals(0xFFFFFFFF.toInt(), top.textColor)

        val bottom = mapIrisDanmakuEntryToAkItem(
            entry = IrisDanmakuEntry(
                timeMs = 24_000L,
                mode = IrisDanmakuMode.BOTTOM,
                colorRgb = 0x00C8FF,
                text = "底部弹幕",
            ),
            danmakuId = 103L,
        )
        assertEquals(DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM, bottom.mode)
        assertEquals(0xFF00C8FF.toInt(), bottom.textColor)
    }

    @Test
    fun `playerProgress updated clamps negative duration position and buffered percent`() {
        val initial = PlayerProgress()
        assertEquals(0L, initial.positionMs)
        assertEquals(0L, initial.durationMs)
        assertEquals(0, initial.bufferedPercent)

        val clamped = initial.updated(position = 120_000L, duration = 90_000L, buffered = 180)
        assertEquals(90_000L, clamped.positionMs)
        assertEquals(90_000L, clamped.durationMs)
        assertEquals(100, clamped.bufferedPercent)

        val liveOrUnknownDuration = initial.updated(position = 15_000L, duration = -1L, buffered = -10)
        assertEquals(15_000L, liveOrUnknownDuration.positionMs)
        assertEquals(0L, liveOrUnknownDuration.durationMs)
        assertEquals(0, liveOrUnknownDuration.bufferedPercent)

        val negativePosition = clamped.updated(position = -500L, duration = 60_000L, buffered = 45)
        assertEquals(0L, negativePosition.positionMs)
        assertEquals(60_000L, negativePosition.durationMs)
        assertEquals(45, negativePosition.bufferedPercent)
    }

    @Test
    fun `playerSnapshot exposes hardware decode and first frame defaults and resets first frame on engine switch`() {
        val initial = PlayerSnapshot()
        assertTrue(initial.isHardwareDecodeActive)
        assertFalse(initial.hasRenderedFirstFrame)

        val active = initial
            .withFirstFrameRendered(true)
            .withHardwareDecodeActive(false)
        assertTrue(active.hasRenderedFirstFrame)
        assertFalse(active.isHardwareDecodeActive)

        val switched = active.withEngine(PlayerEngineKind.MPV)
        assertFalse(switched.hasRenderedFirstFrame)
        assertFalse(switched.isHardwareDecodeActive)
    }

    @Test
    fun `irisMpvView hwdecValue maps enabled and disabled modes`() {
        assertEquals("auto-safe", IrisMpvView.hwdecValue(enabled = true))
        assertEquals("no", IrisMpvView.hwdecValue(enabled = false))
    }

    @Test
    fun `resolveMpvEndFileEvent distinguishes normal eof from load errors and external stops`() {
        val normalEof = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(mapOf("reason" to MPVNode.StringNode("eof"))),
            hasLoadedFile = true,
            hasRenderedFirstFrame = true,
            eofReached = true,
        )
        assertEquals(MpvEndFileOutcome.ENDED, normalEof.outcome)
        assertNull(normalEof.errorMessage)

        val prematureEof = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(mapOf("reason" to MPVNode.StringNode("eof"))),
            hasLoadedFile = false,
            hasRenderedFirstFrame = false,
            eofReached = false,
        )
        assertEquals(MpvEndFileOutcome.ERROR, prematureEof.outcome)
        assertNotNull(prematureEof.errorMessage)

        val streamError = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(
                mapOf(
                    "reason" to MPVNode.StringNode("error"),
                    "file_error" to MPVNode.StringNode("loading failed"),
                ),
            ),
            hasLoadedFile = false,
            hasRenderedFirstFrame = false,
            eofReached = false,
        )
        assertEquals(MpvEndFileOutcome.ERROR, streamError.outcome)
        assertTrue(streamError.errorMessage!!.contains("loading failed"))

        val numericError = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(mapOf("reason" to MPVNode.IntNode(4L))),
            hasLoadedFile = true,
            hasRenderedFirstFrame = true,
            eofReached = false,
        )
        assertEquals(MpvEndFileOutcome.ERROR, numericError.outcome)
        assertNotNull(numericError.errorMessage)

        val stopEvent = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(mapOf("reason" to MPVNode.StringNode("stop"))),
            hasLoadedFile = true,
            hasRenderedFirstFrame = true,
            eofReached = false,
        )
        assertEquals(MpvEndFileOutcome.IGNORE, stopEvent.outcome)

        val redirectEvent = resolveMpvEndFileEvent(
            data = MPVNode.MapNode(mapOf("reason" to MPVNode.StringNode("redirect"))),
            hasLoadedFile = false,
            hasRenderedFirstFrame = false,
            eofReached = false,
        )
        assertEquals(MpvEndFileOutcome.IGNORE, redirectEvent.outcome)

        val noneBeforeLoad = resolveMpvEndFileEvent(
            data = MPVNode.None,
            hasLoadedFile = false,
            hasRenderedFirstFrame = false,
            eofReached = null,
        )
        assertEquals(MpvEndFileOutcome.ERROR, noneBeforeLoad.outcome)

        val noneAfterEof = resolveMpvEndFileEvent(
            data = MPVNode.None,
            hasLoadedFile = true,
            hasRenderedFirstFrame = true,
            eofReached = true,
        )
        assertEquals(MpvEndFileOutcome.ENDED, noneAfterEof.outcome)
    }

    @Test
    fun `resolveMpvHardwareDecodeActive respects software preference and runtime hwdec fallback`() {
        assertFalse(
            resolveMpvHardwareDecodeActive(
                preferSoftware = true,
                hwdecCurrent = "mediacodec-copy",
                hasLoadedVideo = true,
            ),
        )
        assertTrue(
            resolveMpvHardwareDecodeActive(
                preferSoftware = false,
                hwdecCurrent = "mediacodec-copy",
                hasLoadedVideo = true,
            ),
        )
        assertFalse(
            resolveMpvHardwareDecodeActive(
                preferSoftware = false,
                hwdecCurrent = "no",
                hasLoadedVideo = true,
            ),
        )
        assertTrue(
            resolveMpvHardwareDecodeActive(
                preferSoftware = false,
                hwdecCurrent = "no",
                hasLoadedVideo = false,
            ),
        )
        assertTrue(
            resolveMpvHardwareDecodeActive(
                preferSoftware = false,
                hwdecCurrent = null,
                hasLoadedVideo = true,
            ),
        )
    }
}
