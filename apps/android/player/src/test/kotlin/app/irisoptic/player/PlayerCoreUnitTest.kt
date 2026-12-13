package app.irisoptic.player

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
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.exo.ExoMediaTransferTracker
import kotlinx.coroutines.CoroutineScope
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
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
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
