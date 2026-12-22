package app.irisoptic.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IrisImageUrlTest {
    @Test
    fun upgradesOfficialTmdbSizesToOriginal() {
        for (size in listOf("w342", "w500", "w780", "w1280")) {
            assertEquals(
                "https://image.tmdb.org/t/p/original/abc123.jpg",
                irisUpgradeTmdbImageUrl("https://image.tmdb.org/t/p/$size/abc123.jpg"),
            )
        }
        assertEquals(
            "https://image.tmdb.org/t/p/original/still.webp",
            irisUpgradeTmdbImageUrl("https://image.tmdb.org/t/p/W1280/still.webp"),
        )
    }

    @Test
    fun upgradesProxyTmdbUrlsAndPreservesQuery() {
        assertEquals(
            "https://iris-proxy.novelver.xyz/tmdb-img/original/xxx.jpg",
            irisUpgradeTmdbImageUrl("https://iris-proxy.novelver.xyz/tmdb-img/w500/xxx.jpg"),
        )
        assertEquals(
            "https://iris-proxy.novelver.xyz/tmdb-img/original/backdrop.png?token=abc&v=2",
            irisUpgradeTmdbImageUrl("https://iris-proxy.novelver.xyz/tmdb-img/w780/backdrop.png?token=abc&v=2"),
        )
    }

    @Test
    fun keepsOriginalUnchangedAndUpgradesW185ToOriginalWhileAvatarUsageKeepsW185() {
        val original = "https://image.tmdb.org/t/p/original/abc123.jpg"
        val avatar = "https://image.tmdb.org/t/p/w185/person.jpg"
        assertEquals(original, irisUpgradeTmdbImageUrl(original))
        assertEquals("https://image.tmdb.org/t/p/original/person.jpg", irisUpgradeTmdbImageUrl(avatar))
        assertEquals(avatar, sizeTmdbUrl(avatar, IrisImageUsage.Avatar))
    }

    @Test
    fun keepsBangumiAndLiveCoverUrlsUnchanged() {
        val bangumiLarge = "https://lain.bgm.tv/pic/cover/l/ab/cd/12345.jpg"
        val bangumiResized = "https://lain.bgm.tv/r/400/pic/cover/l/ab/cd/12345.jpg"
        val liveCover = "https://i0.hdslb.com/bfs/live/new_room_cover/sample.jpg"
        assertEquals(bangumiLarge, irisUpgradeTmdbImageUrl(bangumiLarge))
        assertEquals(bangumiResized, irisUpgradeTmdbImageUrl(bangumiResized))
        assertEquals(liveCover, irisUpgradeTmdbImageUrl(liveCover))
    }

    @Test
    fun returnsNullAndBlankStringsSafely() {
        assertNull(irisUpgradeTmdbImageUrl(null))
        assertEquals("", irisUpgradeTmdbImageUrl(""))
        assertEquals("   ", irisUpgradeTmdbImageUrl("   "))
    }
}
