package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.obj
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TorrentPlaybackTest {
    @Test fun containerRoutesCurrentTelemetryWithoutEmittingStablePlayback() = runTest {
        val core = PlaybackGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        val playback = app.playback
        app.initialize()
        runCurrent()
        core.emit(stats(1))
        runCurrent()
        assertNull(playback.torrentStats.value)

        playback.select(obj("episodeKey" to "one"))
        runCurrent()
        val stable = mutableListOf<PlaybackState>()
        val telemetry = mutableListOf<JsonObject?>()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(dispatcher) { playback.stableState.drop(1).collect { stable += it } }
        backgroundScope.launch(dispatcher) { playback.torrentStats.drop(1).collect { telemetry += it } }
        val updates = (1..3).map { stats(1, speed = it) }
        for (event in updates) {
            advanceTimeBy(500)
            core.emit(event)
            runCurrent()
            assertEquals(event, playback.state.value.torrentStats)
            assertEquals(event, playback.torrentStats.value)
        }
        assertEquals(updates, telemetry)
        assertTrue(stable.isEmpty())
        assertNull(playback.stableState.value.torrentStats)

        val unkeyed = stats(null, speed = 4)
        core.emit(unkeyed)
        core.emit(stats(null, speed = 5, taskId = "torrent:old"))
        runCurrent()
        assertEquals(unkeyed, playback.state.value.torrentStats)

        playback.select(obj("episodeKey" to "two"))
        assertNull(playback.state.value.torrentStats)
        assertNull(playback.torrentStats.value)
        runCurrent()
        core.emit(stats(1))
        runCurrent()
        assertNull(playback.torrentStats.value)

        val current = stats(2)
        core.emit(current)
        core.emit(stats(1))
        runCurrent()
        assertEquals(current, playback.torrentStats.value)
        playback.stop()
        assertNull(playback.state.value.torrentStats)
        assertNull(playback.torrentStats.value)
        core.emit(current)
        runCurrent()
        assertNull(playback.torrentStats.value)
    }

    @Test fun replacingTorrentWithLocalLiveAndIptvClearsTelemetry() = runTest {
        val core = PlaybackGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        val playback = app.playback
        app.initialize()
        runCurrent()

        val switches = listOf<() -> Unit>(
            { playback.openLocalFile("file:///movie.mp4", "Movie") },
            { playback.playExternal(PlaybackScene.LIVE, obj(), obj("uri" to "preview:live", "requestId" to 2)) },
            { playback.playExternal(PlaybackScene.IPTV, obj(), obj("uri" to "preview:iptv", "requestId" to 3)) },
        )
        for ((index, switch) in switches.withIndex()) {
            playback.select(obj("episodeKey" to index))
            runCurrent()
            val stats = stats(index + 1)
            core.emit(stats)
            runCurrent()
            assertEquals(stats, playback.torrentStats.value)
            switch()
            assertNull(playback.state.value.torrentStats)
            core.emit(stats)
            runCurrent()
            assertNull(playback.torrentStats.value)
        }
    }

    @Test fun switchingToADirectLineDropsPreviousTorrentTelemetry() = runTest {
        val core = PlaybackGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(core, backgroundScope, simulatePreview = false)
        val playback = app.playback
        app.initialize()
        runCurrent()
        playback.select(obj("episodeKey" to "one"))
        runCurrent()
        core.emit(stats(1))
        runCurrent()
        assertEquals(stats(1), playback.torrentStats.value)

        playback.switchLine(obj("lineKey" to "direct")) { episode, _ -> episode }
        runCurrent()
        assertNull(playback.state.value.torrentStats)
        assertNull(playback.torrentStats.value)
        core.emit(stats(1))
        core.emit(stats(null))
        runCurrent()
        assertNull(playback.torrentStats.value)
    }

    private fun stats(requestId: Int?, speed: Int = 1, taskId: String = "torrent:sample"): JsonObject {
        val event = obj("kind" to "torrent_stats", "taskId" to taskId, "downloadSpeedBps" to speed)
        return if (requestId == null) event else JsonObject(event + obj("requestId" to requestId))
    }

    private class PlaybackGateway(private val delegate: IrisCoreGateway) : IrisCoreGateway by delegate {
        private lateinit var listener: (String) -> Unit
        private var requestId = 0

        override fun subscribeEvents(onEvent: (String) -> Unit): Long {
            listener = onEvent
            return 1
        }

        fun emit(event: JsonObject) = listener(event.toString())

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = when (method) {
            "playback.select" -> {
                requestId++
                CoreCallResult.Success(obj(
                    "state" to obj("requestId" to requestId),
                    "outcome" to "media",
                    "playRequest" to obj("uri" to "preview:movie", "proxyTaskId" to "torrent:sample"),
                ))
            }
            "playback.engine_event" -> CoreCallResult.Success(obj("state" to obj("requestId" to requestId)))
            "playback.line_switch" -> {
                requestId++
                CoreCallResult.Success(obj(
                    "state" to obj("requestId" to requestId),
                    "matchedEpisode" to obj("episodeKey" to "one"),
                    "playRequest" to obj("requestId" to requestId, "uri" to "preview:direct"),
                ))
            }
            else -> delegate.callJson(method, paramsJson)
        }
    }
}
