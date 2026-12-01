package app.irisoptic.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSnifferTest {

    @Test
    fun matchesSupportedMediaExtensionsAndPreservesHeaders() {
        val headers = mapOf(
            "user-agent" to "Irisoptic/1.0",
            "Referer" to "https://player.example.com/watch/1",
            "cookie" to "sid=abc123",
            "X-Ignored" to "drop-me",
        )

        val hls = extractSniffCandidate("https://cdn.example.com/live/index.m3u8?token=xyz", headers)
        assertNotNull(hls)
        assertEquals("https://cdn.example.com/live/index.m3u8?token=xyz", hls!!.url)
        assertEquals("Irisoptic/1.0", hls.headers["User-Agent"])
        assertEquals("https://player.example.com/watch/1", hls.headers["Referer"])
        assertEquals("sid=abc123", hls.headers["Cookie"])
        assertEquals(3, hls.headers.size)

        assertNotNull(extractSniffCandidate("https://cdn.example.com/video/movie.mp4"))
        assertNotNull(extractSniffCandidate("https://cdn.example.com/live/stream.flv"))
        assertNotNull(extractSniffCandidate("https://cdn.example.com/dash/manifest.mpd"))
        assertNotNull(extractSniffCandidate("https://cdn.example.com/vod/episode.mkv"))
    }

    @Test
    fun matchesMediaByContentTypeHint() {
        val candidate = extractSniffCandidate(
            url = "https://cdn.example.com/stream/playlist?id=42",
            requestHeaders = mapOf(
                "Content-Type" to "application/vnd.apple.mpegurl; charset=utf-8",
                "Referer" to "https://player.example.com/",
            ),
        )
        assertNotNull(candidate)
        assertEquals("https://cdn.example.com/stream/playlist?id=42", candidate!!.url)
        assertEquals("https://player.example.com/", candidate.headers["Referer"])
    }

    @Test
    fun filtersOutStaticAssetsAndNonHttpUrls() {
        assertNull(extractSniffCandidate("https://cdn.example.com/assets/poster.jpg"))
        assertNull(extractSniffCandidate("https://cdn.example.com/assets/logo.png"))
        assertNull(extractSniffCandidate("https://cdn.example.com/static/player.js"))
        assertNull(extractSniffCandidate("https://cdn.example.com/static/theme.css"))
        assertNull(extractSniffCandidate("https://cdn.example.com/static/font.woff2"))
        assertNull(extractSniffCandidate("https://cdn.example.com/page.html?ref=movie.mp4"))
        assertNull(extractSniffCandidate("blob:https://player.example.com/12345.m3u8"))
        assertNull(extractSniffCandidate(""))
    }

    @Test
    fun shouldBlockAssetUrlBlocksImagesFontsCssAndAdTrackers() {
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/img/banner.png?v=2"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/img/poster.jpg"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/img/thumb.webp"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/img/icon.svg"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/static/style.css?hash=abc"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/fonts/app.woff2"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/fonts/app.ttf"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://www.google-analytics.com/analytics.js"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://stats.g.doubleclick.net/r/collect"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://s96.cnzz.com/z_stat.php?id=12345"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://hm.baidu.com/hm.js?token=abc"))
        assertTrue(WebViewSniffer.shouldBlockAssetUrl("https://sdk.51.la/js-sdk-pro.min.js"))
    }

    @Test
    fun shouldBlockAssetUrlNeverBlocksMediaStreamsOrParserScripts() {
        assertTrue(WebViewSniffer.isMediaUrl("https://cdn.example.com/live/index.m3u8?token=xyz"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/live/index.m3u8?token=xyz"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/vod/movie.mp4"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/live/stream.flv"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/dash/manifest.mpd"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/vod/episode.mkv"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/play?src=video.m3u8"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://cdn.example.com/track/google-analytics/master.m3u8"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://parser.example.com/player.js"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("https://parser.example.com/embed/index.html"))
        assertFalse(WebViewSniffer.shouldBlockAssetUrl("about:blank"))
    }
}
