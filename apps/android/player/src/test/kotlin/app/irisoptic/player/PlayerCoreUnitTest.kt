package app.irisoptic.player

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoTimeoutException
import app.irisoptic.player.danmaku.DanmakuComment
import app.irisoptic.player.danmaku.DanmakuMode
import app.irisoptic.player.danmaku.DanmakuState
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.engine.DeliveryMode
import app.irisoptic.player.engine.IrisPlayerEngine
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerEngineEvent
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.PlayerStats
import app.irisoptic.player.engine.SeekWindow
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.engine.VideoSurfaceMode
import app.irisoptic.player.engine.surfaceReason
import app.irisoptic.player.exo.ExoMediaTransferTracker
import app.irisoptic.player.exo.exoPlaybackFailure
import app.irisoptic.player.exo.httpPlaybackFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoreUnitTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val exo = FakeEngine("exo", calls)
    private val mpv = FakeEngine("mpv", calls)
    private val player = UnifiedIrisPlayerController(exo, mpv, scope)

    @After
    fun tearDown() {
        player.release()
        scope.cancel()
    }

    @Test
    fun switchStopsOldOutputAndRestoresPausedPlaybackWithOneClampedSeek() {
        player.load(spec(11))
        assertEquals(PlayerEngineKind.EXO, player.snapshot.value.engineKind)
        assertTrue(exo.outputActive)
        exo.send(PlayerEngineEvent.FirstFrameRendered(11))
        exo.send(progress(11, positionMs = 34_000))
        player.pause()
        exo.send(progress(11, positionMs = 36_000))
        player.switchEngine(PlayerEngineKind.MPV)

        assertFalse(exo.outputActive)
        assertTrue(calls.lastIndexOf("exo:stop") < calls.indexOf("mpv:load:11"))
        assertEquals(0L, mpv.lastSpec?.startPositionMs)
        exo.send(PlayerEngineEvent.FirstFrameRendered(11))
        exo.send(PlayerEngineEvent.Ended(11))
        exo.send(PlayerEngineEvent.Failed(11, "OLD", "failure from the retired engine"))
        assertFalse(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(PlaybackPhase.CONNECTING, player.snapshot.value.phase)
        mpv.send(progress(11, window = SeekWindow(5_000, 5_000)))
        mpv.send(progress(10, window = SeekWindow(5_000, 50_000)))
        assertTrue(mpv.seeks.isEmpty())
        mpv.send(progress(11, window = SeekWindow(5_000, 30_000)))
        mpv.send(progress(11, window = SeekWindow(4_000, 40_000)))

        assertEquals(listOf(30_000L), mpv.seeks)
        assertFalse(mpv.outputActive)
        mpv.send(PlayerEngineEvent.FirstFrameRendered(11))
        mpv.send(PlayerEngineEvent.StateChanged(11, PlaybackPhase.PAUSED))
        assertTrue(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(PlaybackPhase.PAUSED, player.snapshot.value.phase)
    }

    @Test
    fun seekWindowCanAppearAfterReadinessAndResumeRunningOutput() {
        player.load(spec(15))
        exo.send(PlayerEngineEvent.FirstFrameRendered(15))
        exo.send(progress(15, positionMs = 10_000))
        player.switchEngine(PlayerEngineKind.MPV)
        mpv.send(PlayerEngineEvent.StateChanged(15, PlaybackPhase.WAITING_FIRST_FRAME))
        assertTrue(mpv.outputActive)
        mpv.send(PlayerEngineEvent.FirstFrameRendered(15))
        assertTrue(player.snapshot.value.hasConfirmedFirstFrame)
        mpv.send(progress(15, window = SeekWindow(0, 60_000)))
        assertEquals(listOf(10_000L), mpv.seeks)
        assertFalse(player.snapshot.value.hasConfirmedFirstFrame)
        assertTrue(mpv.outputActive)
    }

    @Test
    fun replacementRejectsOldFirstFrameEofFailureAndStats() {
        player.load(spec(20))
        exo.send(PlayerEngineEvent.FirstFrameRendered(20))
        exo.send(PlayerEngineEvent.StatsUpdated(20, PlayerStats(videoWidth = 1920)))
        assertEquals(1920, player.snapshot.value.stats.videoWidth)
        player.load(spec(21))
        exo.send(PlayerEngineEvent.FirstFrameRendered(20))
        exo.send(PlayerEngineEvent.Ended(20))
        exo.send(PlayerEngineEvent.Failed(20, "OLD", "old failure"))
        exo.send(PlayerEngineEvent.StatsUpdated(20, PlayerStats(videoWidth = 720)))

        assertEquals(21L, player.snapshot.value.requestId)
        assertEquals(PlaybackPhase.CONNECTING, player.snapshot.value.phase)
        assertFalse(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(PlayerStats(), player.snapshot.value.stats)
        assertNull(player.snapshot.value.errorCode)
        exo.send(PlayerEngineEvent.FirstFrameRendered(21))
        exo.send(PlayerEngineEvent.Ended(21))
        assertTrue(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(PlaybackPhase.ENDED, player.snapshot.value.phase)
    }

    @Test
    fun seekClearsStatsAndConfirmationAndClampsToCurrentWindow() {
        player.load(spec(30))
        exo.send(progress(30, window = SeekWindow(5_000, 20_000)))
        exo.send(PlayerEngineEvent.FirstFrameRendered(30))
        exo.send(PlayerEngineEvent.StatsUpdated(30, PlayerStats(downloadBytesPerSec = 500)))
        player.seekTo(0)
        player.seekTo(25_000)
        assertEquals(listOf(5_000L, 20_000L), exo.seeks)
        assertEquals(PlayerStats(), player.snapshot.value.stats)
        assertFalse(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(PlaybackPhase.BUFFERING, player.snapshot.value.phase)
    }

    @Test
    fun stopAndReleaseAreIdempotentAndStopOldAudio() {
        player.load(spec(41))
        assertTrue(exo.outputActive)
        player.stop()
        val stops = calls.count { it == "exo:stop" }
        player.stop()
        exo.send(PlayerEngineEvent.Ended(41))
        assertEquals(stops, calls.count { it == "exo:stop" })
        assertEquals(PlaybackPhase.IDLE, player.snapshot.value.phase)
        assertFalse(exo.outputActive)
        player.release()
        player.release()
        player.load(spec(42))
        assertEquals(1, calls.count { it == "exo:release" })
        assertEquals(1, calls.count { it == "mpv:release" })
        assertFalse(exo.outputActive)
    }

    @Test
    fun trackerReportsThreeSecondRateAndRejectsBytesFromPriorEpoch() {
        var now = 0L
        val tracker = ExoMediaTransferTracker { now }
        val transfer = tracker.beginTransfer()
        repeat(3) {
            now += 1_000
            tracker.addBytes(transfer, 1_000_000)
        }
        assertEquals(1_000_000L, tracker.bytesPerSecond())
        now = 4_000L
        tracker.addBytes(transfer, 1_000_000)
        assertEquals(1_000_000L, tracker.bytesPerSecond())
        now = 7_001L
        assertEquals(0L, tracker.bytesPerSecond())
        tracker.reset()
        tracker.addBytes(transfer, 1_000_000)
        assertNull(tracker.bytesPerSecond())
        val next = tracker.beginTransfer()
        now += 1_000
        tracker.addBytes(next, 16_000)
        assertEquals(16_000L, tracker.bytesPerSecond())
    }

    @Test
    fun seekWindowClampsBothBoundsIncludingExactEndpoints() {
        val window = SeekWindow(40, 100)
        assertTrue(window.isValid)
        assertEquals(40L, window.clamp(Long.MIN_VALUE))
        assertEquals(40L, window.clamp(40))
        assertEquals(72L, window.clamp(72))
        assertEquals(100L, window.clamp(100))
        assertEquals(100L, window.clamp(Long.MAX_VALUE))
        assertFalse(SeekWindow(100, 40).isValid)
    }

    @Test
    fun aspectModeAppliesImmediatelyAndSurvivesSwitchAndReload() {
        player.load(spec(50))
        player.setAspectMode(VideoAspectMode.RATIO_4_3)
        assertEquals(VideoAspectMode.RATIO_4_3, player.snapshot.value.aspectMode)
        assertEquals("exo:aspect:RATIO_4_3", calls.last())

        player.switchEngine(PlayerEngineKind.MPV)
        assertTrue(calls.indexOf("mpv:aspect:RATIO_4_3") in 0 until calls.indexOf("mpv:load:50"))
        player.stop()
        player.load(spec(51))
        assertEquals(VideoAspectMode.RATIO_4_3, player.snapshot.value.aspectMode)
        assertTrue(calls.lastIndexOf("mpv:aspect:RATIO_4_3") < calls.indexOf("mpv:load:51"))
    }

    @Test
    fun danmakuSpeedChangesCommentLifetime() {
        val comment = DanmakuComment(1_000, DanmakuMode.SCROLL, "sample")
        val state = DanmakuState.empty(10).replace(10, listOf(comment))
        assertTrue(state.visible(10, 5_500, DanmakuStyleConfig().speedFactor).any())
        assertFalse(state.visible(10, 5_500, 2f).any())
        assertTrue(state.visible(10, 12_000, 0.5f).any())
    }

    @Test
    fun speedIsSessionOnlyAndLineSwitchMustOptIn() {
        player.load(spec(70))
        for (speed in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)) {
            player.setSpeed(speed)
            assertEquals(speed, exo.speedApplied)
        }
        player.setSpeed(4f)
        assertEquals(3f, exo.speedApplied)
        player.setSpeed(0.1f)
        assertEquals(0.5f, exo.speedApplied)
        player.setSpeed(1.5f)
        player.load(spec(71), resetSpeed = false)
        assertEquals(1.5f, exo.speedApplied)
        player.switchEngine(PlayerEngineKind.MPV)
        assertEquals(1.5f, mpv.speedApplied)
        player.load(spec(72))
        assertEquals(1f, player.snapshot.value.playbackSpeed)
        assertEquals(1f, mpv.speedApplied)
        player.setSpeed(3f)
        player.stop()
        player.load(spec(72), resetSpeed = false)
        assertEquals(1f, mpv.speedApplied)
    }

    @Test
    fun hdrAndDrmFeedbackKeepOutputTypeAndBindingStableDuringPlayback() {
        assertEquals(VideoSurfaceMode.SURFACE_VIEW, PlayerSnapshot().surfaceMode)
        assertFalse(PlayerSnapshot().isHardwareProtectedSurface)
        player.load(spec(80))
        val binding = player.outputGeneration
        for (reason in listOf("HDR10", "HLG", "DOLBY_VISION", null)) {
            exo.send(PlayerEngineEvent.SurfaceChanged(80, reason))
            val snapshot = player.snapshot.value
            assertNull(snapshot.surfaceProtectionReason)
            assertFalse(snapshot.isHardwareProtectedSurface)
            assertFalse(player.requiresSecureSurface)
            assertEquals(VideoSurfaceMode.SURFACE_VIEW, snapshot.surfaceMode)
            assertEquals(binding, player.outputGeneration)
        }
        exo.send(PlayerEngineEvent.SurfaceChanged(80, surfaceReason(drm = true)))
        assertEquals("DRM", player.snapshot.value.surfaceProtectionReason)
        assertTrue(player.snapshot.value.isHardwareProtectedSurface)
        assertFalse(player.requiresSecureSurface)
        assertEquals(VideoSurfaceMode.SURFACE_VIEW, player.snapshot.value.surfaceMode)
        assertEquals(binding, player.outputGeneration)

        player.load(spec(81).copy(requireProtectedSurface = true))
        assertTrue(player.requiresSecureSurface)
        exo.send(PlayerEngineEvent.SurfaceChanged(81, null))
        assertTrue(player.snapshot.value.isHardwareProtectedSurface)
        player.load(spec(82))
        assertFalse(player.requiresSecureSurface)
        assertFalse(player.snapshot.value.isHardwareProtectedSurface)
    }

    @Test
    fun decodeFailureFallsBackOncePreservingResumeAndSpeedAndManualExoRetry() {
        val request = spec(94).copy(startPositionMs = 23_000, headers = mapOf("X-Test" to "value"))
        val seen = mutableListOf<PlayerEngineEvent>()
        scope.launch { player.events.collect { seen += it } }
        player.load(request)
        player.setSpeed(1.5f)
        exo.send(progress(94, 0))
        exo.send(PlayerEngineEvent.Failed(94, "PLAYBACK_UNSUPPORTED", "设备硬解超限"))

        assertEquals(request, mpv.lastSpec)
        assertEquals(1.5f, mpv.speedApplied)
        assertFalse(exo.outputActive)
        assertTrue(mpv.outputActive)
        assertEquals(PlayerEngineKind.MPV, player.snapshot.value.engineKind)
        assertTrue(player.snapshot.value.autoFallbackToMpv)
        assertEquals("设备硬解超限", player.snapshot.value.diagnosticDetail)
        assertTrue(seen.none { it is PlayerEngineEvent.Failed })
        mpv.send(PlayerEngineEvent.Failed(94, "DECODE_FAILED", "MPV 解码失败"))
        assertEquals(PlaybackPhase.FAILED, player.snapshot.value.phase)
        assertEquals("MPV 解码失败", player.snapshot.value.diagnosticDetail)
        assertEquals("MPV 解码失败", (seen.last() as PlayerEngineEvent.Failed).message)

        player.switchEngine(PlayerEngineKind.EXO)
        assertEquals(PlayerEngineKind.EXO, player.snapshot.value.engineKind)
        assertFalse(player.snapshot.value.autoFallbackToMpv)
        assertNull(player.snapshot.value.diagnosticDetail)
        exo.send(progress(94, window = SeekWindow(0, 60_000)))
        assertEquals(listOf(23_000L), exo.seeks)
        exo.send(PlayerEngineEvent.Failed(94, "DECODE_FAILED", "EXO 重试失败"))
        assertEquals(PlaybackPhase.FAILED, player.snapshot.value.phase)
        assertEquals(1, calls.count { it == "mpv:load:94" })
        player.load(request)
        exo.send(PlayerEngineEvent.Failed(94, "DECODE_FAILED", "EXO 新请求失败"))
        assertEquals(2, calls.count { it == "mpv:load:94" })
    }

    @Test
    fun timeoutBeforeFirstFrameFallsBackButTimeoutAfterSeekIsReported() {
        player.load(spec(95).copy(startPositionMs = 4_000))
        player.setSpeed(2f)
        player.pause()
        exo.send(PlayerEngineEvent.Failed(95, "TIMEOUT", "等待播放器操作超时"))
        assertEquals(4_000L, mpv.lastSpec?.startPositionMs)
        assertEquals(2f, mpv.speedApplied)
        assertTrue(player.snapshot.value.autoFallbackToMpv)
        assertFalse(mpv.outputActive)

        player.switchEngine(PlayerEngineKind.EXO)
        player.load(spec(96))
        exo.send(progress(96, window = SeekWindow(0, 60_000)))
        exo.send(PlayerEngineEvent.FirstFrameRendered(96))
        player.seekTo(500)
        exo.send(PlayerEngineEvent.Failed(96, "TIMEOUT", "定位超时"))
        assertEquals(PlayerEngineKind.EXO, player.snapshot.value.engineKind)
        assertEquals("TIMEOUT", player.snapshot.value.errorCode)
        assertFalse(player.snapshot.value.autoFallbackToMpv)
    }

    @Test
    fun exoClassifiesPlayerTimeoutDecodeLimitAndNestedCodecCause() {
        val detach = ExoTimeoutException(ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE)
        val nestedCodec = IllegalStateException(RuntimeException("MediaCodec NoSupport dvhe https://secret"))
        assertEquals("TIMEOUT", exoPlaybackFailure(PlaybackException.ERROR_CODE_TIMEOUT, null, DeliveryMode.DIRECT).code)
        assertTrue(exoPlaybackFailure(1000, detach, DeliveryMode.DIRECT).detail.contains("表面"))
        val capability = exoPlaybackFailure(PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, null, DeliveryMode.DIRECT)
        assertEquals("PLAYBACK_UNSUPPORTED", capability.code)
        val diagnostic = exoPlaybackFailure(1000, nestedCodec, DeliveryMode.DIRECT)
        assertEquals("PLAYBACK_UNSUPPORTED", diagnostic.code)
        assertFalse(diagnostic.detail.contains("secret"))
    }

    @Test
    fun exoClassifiesHttpFailuresAndOnlyShowsKnownProxyDiagnostics() {
        val header = "x-iris-proxy-diagnostic"
        val gateway = httpPlaybackFailure(502, mapOf(header to listOf("upstream_timeout")), DeliveryMode.LOOPBACK_PROXY)
        val forbidden = httpPlaybackFailure(403, mapOf(header to listOf("Cookie: private; https://user:pass@example.invalid/token")), DeliveryMode.LOOPBACK_PROXY)
        assertEquals("SITE_UNAVAILABLE", gateway.code)
        assertTrue(gateway.detail.contains("502") && gateway.detail.contains("代理读取上游超时"))
        assertEquals("AUTH_REQUIRED", forbidden.code)
        assertTrue(forbidden.detail.contains("403"))
        assertFalse(listOf("Cookie", "private", "https://", "user:pass", "token").any { it in forbidden.detail })
        assertEquals("INVALID_INPUT", httpPlaybackFailure(404, emptyMap(), DeliveryMode.DIRECT).code)
        assertTrue(httpPlaybackFailure(416, emptyMap(), DeliveryMode.DIRECT).detail.contains("字节范围"))
    }

    @Test
    fun containerParsingFailureBeforeFirstFrameFallsBackOnceAndRespectsPostFrameGuard() {
        assertEquals("PARSING_CONTAINER_MALFORMED", exoPlaybackFailure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, null, DeliveryMode.LOOPBACK_PROXY).code)
        assertEquals("PARSING_CONTAINER_UNSUPPORTED", exoPlaybackFailure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, null, DeliveryMode.LOOPBACK_PROXY).code)
        assertEquals("INVALID_INPUT", exoPlaybackFailure(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, null, DeliveryMode.LOOPBACK_PROXY).code)
        val request = spec(97).copy(startPositionMs = 12_000, delivery = DeliveryMode.LOOPBACK_PROXY)
        val seen = mutableListOf<PlayerEngineEvent>()
        scope.launch { player.events.collect { seen += it } }
        player.load(request); player.setSpeed(1.25f)
        exo.send(PlayerEngineEvent.Failed(97, "PARSING_CONTAINER_MALFORMED", "EXO 无法解析当前媒体封装格式"))
        assertEquals(PlayerEngineKind.MPV, player.snapshot.value.engineKind); assertEquals(request, mpv.lastSpec); assertEquals(1.25f, mpv.speedApplied)
        assertTrue(player.snapshot.value.autoFallbackToMpv && seen.none { it is PlayerEngineEvent.Failed })
        player.switchEngine(PlayerEngineKind.EXO)
        exo.send(PlayerEngineEvent.Failed(97, "PARSING_CONTAINER_MALFORMED", "EXO 二次解析失败"))
        assertEquals(PlayerEngineKind.EXO, player.snapshot.value.engineKind); assertEquals(PlaybackPhase.FAILED, player.snapshot.value.phase); assertEquals(1, calls.count { it == "mpv:load:97" })
        player.load(spec(98).copy(delivery = DeliveryMode.LOOPBACK_PROXY))
        exo.send(PlayerEngineEvent.Failed(98, "PARSING_CONTAINER_UNSUPPORTED", "EXO 不支持当前媒体封装格式"))
        assertEquals(PlayerEngineKind.MPV, player.snapshot.value.engineKind); assertTrue(player.snapshot.value.autoFallbackToMpv)
        player.switchEngine(PlayerEngineKind.EXO); player.load(spec(99).copy(delivery = DeliveryMode.LOOPBACK_PROXY))
        exo.send(PlayerEngineEvent.FirstFrameRendered(99))
        exo.send(PlayerEngineEvent.Failed(99, "PARSING_CONTAINER_MALFORMED", "首帧后封装错误"))
        assertEquals(PlayerEngineKind.EXO, player.snapshot.value.engineKind); assertEquals("PARSING_CONTAINER_MALFORMED", player.snapshot.value.errorCode); assertFalse(player.snapshot.value.autoFallbackToMpv)
    }

    @Test
    fun localVideoBypassesProxyAndSwitchesExternalWebVttInPlace() {
        val video = "content://media/external/video/1"
        player.load(spec(90).copy(uri = video, delivery = DeliveryMode.LOOPBACK_PROXY, headers = mapOf("X-Test" to "value")))
        assertEquals(DeliveryMode.LOCAL_FILE, exo.lastSpec?.delivery)
        assertEquals(video, exo.lastSpec?.uri)
        assertTrue(exo.lastSpec!!.headers.isEmpty())
        exo.send(progress(90, 15_000, SeekWindow(0, 60_000)))
        exo.send(PlayerEngineEvent.FirstFrameRendered(90))
        val subtitle = SubtitleSpec("s1", "WebVTT", "content://documents/document/42")
        assertTrue(player.attachExternalSubtitle(subtitle))
        val attached = player.snapshot.value.externalSubtitle!!
        assertEquals(MimeTypes.TEXT_VTT, attached.mimeType)
        assertTrue(player.snapshot.value.externalSubtitleVisible)
        player.setExternalSubtitleVisible(false)
        assertFalse(player.snapshot.value.externalSubtitleVisible)
        player.setExternalSubtitleVisible(true)
        assertFalse(player.attachExternalSubtitle(subtitle.copy(uri = "https://example.invalid/demo.vtt")))
        assertTrue(player.attachExternalSubtitle(subtitle.copy(uri = "file:///video/demo.vtt")))
        player.subtitleReadFailed(attached)
        assertEquals("file:///video/demo.vtt", player.snapshot.value.externalSubtitle?.uri)
        player.clearExternalSubtitles()
        assertNull(player.snapshot.value.externalSubtitle)
        assertFalse(player.snapshot.value.externalSubtitleVisible)
        assertEquals(15_000L, player.snapshot.value.positionMs)
        assertTrue(player.snapshot.value.hasConfirmedFirstFrame)
        assertEquals(1, calls.count { it.contains(":load:") })
        player.seekBy(-10_000)
        player.seekBy(10_000)
        assertEquals(listOf(5_000L, 15_000L), exo.seeks)
        player.load(spec(91).copy(uri = "file:///video/demo.mp4"))
        assertEquals(DeliveryMode.LOCAL_FILE, exo.lastSpec?.delivery)
    }

    @Test
    fun mutePreservesLevelAndAspectWhileSwitchingOutput() {
        player.load(spec(92))
        player.setVolume(1.2f)
        assertEquals(1f, player.snapshot.value.volume)
        player.setMuted(true)
        player.setVolume(0.4f)
        assertEquals(0f, exo.volumeApplied)
        assertTrue(player.snapshot.value.muted)
        player.setAspectRatioMode(VideoAspectMode.RATIO_2_39_1)
        player.switchEngine(PlayerEngineKind.MPV)
        assertEquals(0f, mpv.volumeApplied)
        assertEquals(VideoAspectMode.RATIO_239, player.snapshot.value.aspectRatioMode)
        player.setMuted(false)
        assertEquals(0.4f, mpv.volumeApplied)
        assertFalse(player.snapshot.value.muted)
    }

    @Test
    fun bufferedFeedbackCannotEscapeSameIdReloadOrEngineHandoff() {
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<PlayerEngineEvent>()
        scope.launch { player.events.collect { seen += it; gate.await() } }
        val request = spec(93)
        player.load(request)
        exo.send(progress(93, 100))
        exo.send(PlayerEngineEvent.Failed(93, "OLD", "retired"))
        player.load(request)
        exo.send(PlayerEngineEvent.SurfaceChanged(93, "HDR10"))
        player.switchEngine(PlayerEngineKind.MPV)
        mpv.send(progress(93, 300))
        gate.complete(Unit)
        assertEquals(listOf(progress(93, 100), progress(93, 300)), seen)
        assertEquals(300L, player.snapshot.value.positionMs)
        assertNull(player.snapshot.value.errorCode)
        assertFalse(player.snapshot.value.isHardwareProtectedSurface)
    }

    private fun spec(id: Long) = PlaybackMediaSpec(id, "https://example.invalid/video", DeliveryMode.DIRECT)

    private fun progress(id: Long, positionMs: Long = 0, window: SeekWindow? = null) =
        PlayerEngineEvent.ProgressUpdated(id, positionMs, 60_000L, window)

    private class FakeEngine(private val name: String, private val calls: MutableList<String>) : IrisPlayerEngine {
        override val snapshot = MutableStateFlow(PlayerSnapshot())
        override val events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 16)
        var lastSpec: PlaybackMediaSpec? = null
        var outputActive = false
        val seeks = mutableListOf<Long>()

        fun send(event: PlayerEngineEvent) { check(events.tryEmit(event)) }

        override fun load(spec: PlaybackMediaSpec) {
            lastSpec = spec
            calls.add("$name:load:${spec.requestId}")
        }

        override fun play() { outputActive = true }
        override fun pause() { outputActive = false }
        override fun seekTo(positionMs: Long) { seeks.add(positionMs) }
        var speedApplied = 1f
        var volumeApplied = 1f
        override fun setSpeed(speed: Float) { speedApplied = speed }
        override fun setVolume(volume: Float) { volumeApplied = volume }
        override fun setAspectMode(mode: VideoAspectMode) { calls.add("$name:aspect:$mode") }
        override fun selectVideoTrack(id: String?) = Unit
        override fun selectAudioTrack(id: String?) = Unit
        override fun selectSubtitleTrack(id: String?) = Unit

        override fun stop() {
            outputActive = false
            calls.add("$name:stop")
        }

        override fun release() { calls.add("$name:release") }
    }
}
