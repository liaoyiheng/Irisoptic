package app.irisoptic.player

import app.irisoptic.player.engine.DeliveryMode
import app.irisoptic.player.engine.MediaFormatHint
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.exo.ExoBufferDurations
import app.irisoptic.player.mpv.mpvStreamingOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingBufferOptionsTest {
    @Test
    fun exoBufferWindowAndStartThresholds() {
        assertEquals(20_000, ExoBufferDurations.MIN_MS)
        assertEquals(60_000, ExoBufferDurations.MAX_MS)
        assertEquals(2_500, ExoBufferDurations.PLAYBACK_MS)
        assertEquals(5_000, ExoBufferDurations.REBUFFER_MS)
    }

    @Test
    fun mpvUsesStreamingOptionsForProgressiveLoopbackVod() {
        assertEquals(
            mapOf(
                "cache" to "yes",
                "demuxer-readahead-secs" to "30",
                "demuxer-max-bytes" to "150MiB",
                "demuxer-max-back-bytes" to "50MiB",
                "network-timeout" to "90",
                "stream-buffer-size" to "1MiB",
            ),
            mpvStreamingOptions(loopback),
        )
    }

    @Test
    fun mpvKeepsDefaultsForOtherDeliveryModesLiveAndAdaptiveStreams() {
        assertTrue(mpvStreamingOptions(loopback.copy(isLive = true)).isEmpty())
        for (mode in DeliveryMode.entries - DeliveryMode.LOOPBACK_PROXY) {
            assertTrue(mpvStreamingOptions(loopback.copy(delivery = mode)).isEmpty())
        }
        for (format in listOf(MediaFormatHint.HLS, MediaFormatHint.DASH)) {
            assertTrue(mpvStreamingOptions(loopback.copy(formatHint = format)).isEmpty())
        }
    }

    private val loopback = PlaybackMediaSpec(1L, "http://127.0.0.1/proxy/stream/example", DeliveryMode.LOOPBACK_PROXY)
}
