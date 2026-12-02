package app.irisoptic.player.mpv

import app.irisoptic.player.engine.PlaybackMediaSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MpvHeaderFormattingTest {

    @Test
    fun `applyMpvHttpHeaders clears first and appends comma-heavy Cookie Accept Referer and Authorization without splitting`() {
        val spec = PlaybackMediaSpec(
            url = "https://example.com/stream.m3u8",
            title = "Test Stream",
            headers = linkedMapOf(
                "User-Agent" to "Irisoptic/2.0",
                "Cookie" to "sid=\"abc,def=123\"; expires=Wed, 21 Oct 2026 07:28:00 GMT; path=/",
                "Accept" to "application/vnd.apple.mpegurl, application/x-mpegURL, */*;q=0.8",
                "Referer" to "https://example.com/watch?tags=a,b&q=\"1\"",
                "Authorization" to "Bearer tok==, realm=\"media\"",
            ),
        )

        val recorded = mutableListOf<Pair<String, String>>()
        applyMpvHttpHeaders(spec.nonUserAgentHeaders()) { name, value ->
            recorded += name to value
        }

        assertEquals(
            listOf(
                "http-header-fields-clr" to "",
                "http-header-fields-append" to "Cookie: sid=\"abc,def=123\"; expires=Wed, 21 Oct 2026 07:28:00 GMT; path=/",
                "http-header-fields-append" to "Accept: application/vnd.apple.mpegurl, application/x-mpegURL, */*;q=0.8",
                "http-header-fields-append" to "Referer: https://example.com/watch?tags=a,b&q=\"1\"",
                "http-header-fields-append" to "Authorization: Bearer tok==, realm=\"media\"",
            ),
            recorded,
        )
        assertFalse(recorded.any { it.first == "http-header-fields" })
    }

    @Test
    fun `applyMpvHttpHeaders clears previous headers when extraHeaders is empty or only User-Agent`() {
        val recordedEmpty = mutableListOf<Pair<String, String>>()
        applyMpvHttpHeaders(emptyMap()) { name, value ->
            recordedEmpty += name to value
        }
        assertEquals(listOf("http-header-fields-clr" to ""), recordedEmpty)

        val onlyUaSpec = PlaybackMediaSpec(
            url = "https://example.com/next.m3u8",
            title = "Next Stream",
            headers = mapOf("User-Agent" to "Irisoptic/2.0"),
        )
        val recordedOnlyUa = mutableListOf<Pair<String, String>>()
        applyMpvHttpHeaders(onlyUaSpec.nonUserAgentHeaders()) { name, value ->
            recordedOnlyUa += name to value
        }
        assertEquals(listOf("http-header-fields-clr" to ""), recordedOnlyUa)
    }

    @Test
    fun `formatMpvExtraHeaders strips CR and LF to prevent header injection and drops blank entries`() {
        val headers = linkedMapOf(
            "Cookie" to "a=1\r\nX-Injected: evil, b=2\n",
            "X-Custom\r\nName" to "  val\rue\n1  ",
            "X-Only-Newlines" to "\r\n\n\r",
            " \r\n " to "ignored",
        )

        val formatted = formatMpvExtraHeaders(headers)
        assertEquals(
            listOf(
                "Cookie: a=1X-Injected: evil, b=2",
                "X-CustomName: value1",
            ),
            formatted,
        )
        assertEquals("Agent/1.0X-Evil: 1", sanitizeMpvHeaderComponent(" Agent/1.0\r\nX-Evil: 1 "))
    }
}
