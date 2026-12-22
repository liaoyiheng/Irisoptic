package app.irisoptic.player

import androidx.media3.common.PlaybackException
import app.irisoptic.player.engine.*
import app.irisoptic.player.exo.*
import org.junit.Assert.*
import org.junit.Test

class HistoryProxyTest {
    @Test fun retryRequiresPositiveProxyEvidenceAndHappensOnce() {
        val spec = PlaybackMediaSpec(1, "preview:fixture.m3u8", DeliveryMode.LOOPBACK_PROXY)
        val factory = LoopbackHttpDataSource.Factory()
        fun retry(media: PlaybackMediaSpec = spec, retried: Boolean = false) =
            shouldRetryAsHls(media, factory.detectedHls, retried,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, null)
        assertFalse(retry())
        factory.recordResponse(mapOf("Content-Type" to listOf("video/mp4")))
        assertFalse(retry())
        factory.recordResponse(mapOf("x-iris-detected-format" to listOf(" HLS ")))
        assertTrue(retry())
        assertFalse(retry(retried = true))
        assertFalse(retry(spec.copy(formatHint = MediaFormatHint.HLS)))
        assertFalse(retry(spec.copy(delivery = DeliveryMode.DIRECT)))
        factory.recordResponse(mapOf("content-TYPE" to listOf("application/x-MPEGURL")))
        assertTrue(retry())
        factory.recordResponse(emptyMap())
        assertFalse(retry())
    }

    private fun failure(id: String, status: Int = 424) = httpPlaybackFailure(status,
        mapOf("x-iris-proxy-diagnostic" to listOf(" ${id.uppercase()} ;private")), DeliveryMode.LOOPBACK_PROXY)

    @Test fun diagnosticsAreFixedAndTrimmed() {
        assertTrue(failure("upstream_non_media", 502).detail.endsWith("上游返回了网页或非视频数据（可能防盗链拦截或链接已失效）"))
        assertTrue(failure("hls_non_m3u8").detail.endsWith("上游未返回有效的播放列表（M3U8）"))
        assertFalse(failure("other").detail.contains("private"))
    }

    @Test fun classifyDependencyFailures() {
        assertEquals("AUTH_REQUIRED", failure("upstream_unauthorized").code)
        assertEquals("AUTH_REQUIRED", failure("upstream_forbidden").code)
        assertEquals("INVALID_INPUT", failure("upstream_not_found").code)
        assertEquals("SITE_UNAVAILABLE", failure("unknown").code)
    }

    @Test fun correlationNeverIncludesRawTask() {
        assertEquals("req=42", playbackRequestAlias(42, null))
        assertEquals("req=42 task=ba7816bf8f01", playbackRequestAlias(42, "abc"))
    }
}
