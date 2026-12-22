package app.irisoptic.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrisTmdbImageSizingTest {
    @Test fun allElevenTmdbSizeSegmentsAreRewrittenAcrossExtensionsAndProxyDomains() {
        val segments = listOf(
            "w45",
            "w92",
            "w154",
            "w185",
            "w300",
            "w342",
            "w500",
            "w780",
            "w1280",
            "h632",
            "original",
        )
        segments.forEach { segment ->
            val url = "https://image.tmdb.org/t/p/$segment/poster_01.jpg"
            assertEquals(
                "https://image.tmdb.org/t/p/w500/poster_01.jpg",
                sizeTmdbUrl(url, IrisImageUsage.PosterCard),
            )
            assertEquals(
                "https://image.tmdb.org/t/p/original/poster_01.jpg",
                upgradeTmdbUrlToOriginal(url),
            )
        }

        val extensions = listOf("jpg", "jpeg", "PNG", "webp", "svg")
        extensions.forEach { ext ->
            val proxyUrl = "https://tmdb-proxy.example.com/t/p/w185/asset_9.$ext?token=abc"
            assertEquals(
                "https://tmdb-proxy.example.com/t/p/original/asset_9.$ext?token=abc",
                sizeTmdbUrl(proxyUrl, IrisImageUsage.Logo),
            )
        }
    }

    @Test fun nonTmdbAndBlankUrlsAreHandledSafely() {
        assertNull(sizeTmdbUrl(null, IrisImageUsage.PosterCard))
        assertNull(sizeTmdbUrl("", IrisImageUsage.PosterCard))
        assertNull(sizeTmdbUrl("   ", IrisImageUsage.PosterCard))
        assertNull(upgradeTmdbUrlToOriginal(""))

        val bangumi = "https://lain.bgm.tv/pic/cover/l/12/34/56.jpg"
        val bilibili = "https://i0.hdslb.com/bfs/live/new_room_cover/abc.jpg"
        val sourceSite = "https://cdn.example.net/upload/vod/2026/cover.webp"

        assertEquals(bangumi, sizeTmdbUrl(bangumi, IrisImageUsage.HeroPortrait, 1080))
        assertEquals(bilibili, sizeTmdbUrl(bilibili, IrisImageUsage.LiveCover, 1080))
        assertEquals(sourceSite, sizeTmdbUrl(sourceSite, IrisImageUsage.PosterCard, 400))
    }

    @Test fun allImageUsagesResolveExpectedTmdbSegments() {
        val base = "https://image.tmdb.org/t/p/original/sample.jpg"

        assertEquals("w185", resolveTmdbSizeSegment(IrisImageUsage.Avatar))
        assertEquals("h632", resolveTmdbSizeSegment(IrisImageUsage.LargeAvatar))
        assertEquals("w342", resolveTmdbSizeSegment(IrisImageUsage.SmallThumb))
        assertEquals("w500", resolveTmdbSizeSegment(IrisImageUsage.PosterCard))
        assertEquals("w780", resolveTmdbSizeSegment(IrisImageUsage.StillCard))
        assertEquals("w780", resolveTmdbSizeSegment(IrisImageUsage.LandscapeCard))
        assertEquals("w780", resolveTmdbSizeSegment(IrisImageUsage.HeroPortrait, 1080))
        assertEquals("w780", resolveTmdbSizeSegment(IrisImageUsage.HeroPortrait, 780))
        assertEquals("w780", resolveTmdbSizeSegment(IrisImageUsage.HeroPortrait, 720))
        assertEquals("original", resolveTmdbSizeSegment(IrisImageUsage.HeroLandscape, 1920))
        assertEquals("w1280", resolveTmdbSizeSegment(IrisImageUsage.HeroLandscape, 1280))
        assertEquals("original", resolveTmdbSizeSegment(IrisImageUsage.Lightbox))
        assertEquals("original", resolveTmdbSizeSegment(IrisImageUsage.Logo))
        assertNull(resolveTmdbSizeSegment(IrisImageUsage.LiveCover))

        assertEquals(
            "https://image.tmdb.org/t/p/w500/sample.jpg",
            sizeTmdbUrl(base, IrisImageUsage.PosterCard),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/sample.jpg",
            sizeTmdbUrl(base, IrisImageUsage.StillCard),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/sample.jpg",
            sizeTmdbUrl("https://image.tmdb.org/t/p/w500/sample.jpg", IrisImageUsage.HeroPortrait, 1080),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/sample.jpg",
            sizeTmdbUrl("https://image.tmdb.org/t/p/w500/sample.jpg", IrisImageUsage.HeroPortrait, 720),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/sample.jpg",
            sizeTmdbUrl("https://image.tmdb.org/t/p/h632/sample.jpg", IrisImageUsage.Lightbox),
        )

        val liveTmdbLike = "https://image.tmdb.org/t/p/w500/live_still.jpg"
        assertEquals(liveTmdbLike, sizeTmdbUrl(liveTmdbLike, IrisImageUsage.LiveCover))
    }

    @Test fun heroAndLightboxDecodeSizesStayBounded() {
        val hero = IrisImageUsage.HeroPortrait
        assertEquals("w780", resolveTmdbSizeSegment(hero, 1120))
        assertEquals("original", resolveTmdbSizeSegment(hero, 1121))
        assertEquals(DecodeSize(780, 1170), irisDecodeSize(hero, 1120, 0))
        assertTrue(irisDecodeSize(hero, 1121, 0).width > 780)
        assertEquals(DecodeSize(2048, 2048), irisDecodeSize(IrisImageUsage.Lightbox, Int.MAX_VALUE, 4096))
        assertEquals(DecodeSize(720, 720), irisDecodeSize(IrisImageUsage.LandscapeCard, 720, 720))
    }

    @Test fun cacheKeysUseTheSameBucketsAsDecoding() {
        val url = "https://cdn.test/poster.jpg"
        val poster = IrisImageUsage.PosterCard
        assertEquals(irisImageMemoryCacheKey(url, poster), irisImageMemoryCacheKey(url, poster, 500))
        assertEquals(irisDecodeSize(poster, 319, 479), irisDecodeSize(poster, 321, 481))
        val key = irisImageMemoryCacheKey(url, poster, 319, 479)
        assertEquals(key, irisImageMemoryCacheKey(url, poster, 321, 481))
        assertNotEquals(key, irisImageMemoryCacheKey(url, poster, 321, 640))
        assertNotEquals(key, irisImageMemoryCacheKey(url, IrisImageUsage.Logo, 321, 481))
    }

    @Test fun rgb565IsOptedInForOpaqueCardsOnly() {
        assertTrue(irisAllowRgb565(IrisImageUsage.PosterCard))
        assertTrue(irisAllowRgb565(IrisImageUsage.StillCard))
        assertTrue(irisAllowRgb565(IrisImageUsage.LandscapeCard))
        assertTrue(irisAllowRgb565(IrisImageUsage.Avatar))
        assertFalse(irisAllowRgb565(IrisImageUsage.Logo))
        assertFalse(irisAllowRgb565(IrisImageUsage.Lightbox))
        assertFalse(irisAllowRgb565(IrisImageUsage.HeroPortrait))
    }

    @Test fun liveCoverMemoryCacheKeyRotatesByTimeBucket() {
        val url = "https://i0.hdslb.com/bfs/live/room_100.jpg"
        assertEquals(
            "$url#live_10",
            resolveLiveCoverMemoryCacheKey(url, liveCacheBucketSeconds = 120L, nowEpochSeconds = 1200L),
        )
        assertEquals(
            "$url#live_10",
            resolveLiveCoverMemoryCacheKey(url, liveCacheBucketSeconds = 120L, nowEpochSeconds = 1319L),
        )
        assertEquals(
            "$url#live_11",
            resolveLiveCoverMemoryCacheKey(url, liveCacheBucketSeconds = 120L, nowEpochSeconds = 1320L),
        )
        assertNull(resolveLiveCoverMemoryCacheKey("  ", liveCacheBucketSeconds = 120L, nowEpochSeconds = 1200L))
    }

    @Test fun selectBestTmdbHeroPosterFiltersInvalidDimensionsAndRatios() {
        val candidates = listOf(
            TmdbPosterCandidate("https://img/too_small.jpg", width = 500, height = 750, voteAverage = 9.0, voteCount = 100),
            TmdbPosterCandidate("https://img/landscape.jpg", width = 1920, height = 1080, voteAverage = 9.5, voteCount = 100),
            TmdbPosterCandidate("https://img/too_tall.jpg", width = 600, height = 1200, voteAverage = 9.5, voteCount = 100),
            TmdbPosterCandidate("https://img/zero_height.jpg", width = 800, height = 0, voteAverage = 9.5, voteCount = 100),
            TmdbPosterCandidate("   ", width = 1000, height = 1500, voteAverage = 9.5, voteCount = 100),
        )
        assertNull(selectBestTmdbHeroPoster(candidates))
        assertNull(selectBestTmdbHeroPoster(emptyList()))
    }

    @Test fun selectBestTmdbHeroPosterPrefersTextlessThenFallsBackToTitled() {
        val titledHigh = TmdbPosterCandidate(
            url = "https://img/titled.jpg",
            width = 1000,
            height = 1500,
            iso6391 = "zh",
            voteAverage = 9.8,
            voteCount = 200,
        )
        val textlessGood = TmdbPosterCandidate(
            url = "https://img/textless.jpg",
            width = 1000,
            height = 1500,
            iso6391 = null,
            voteAverage = 7.0,
            voteCount = 20,
        )
        assertEquals(textlessGood, selectBestTmdbHeroPoster(listOf(titledHigh, textlessGood)))

        val titledLow = TmdbPosterCandidate(
            url = "https://img/titled_low.jpg",
            width = 1000,
            height = 1500,
            iso6391 = "en",
            voteAverage = 6.0,
            voteCount = 10,
        )
        assertEquals(titledHigh, selectBestTmdbHeroPoster(listOf(titledLow, titledHigh)))
    }

    @Test fun selectBestTmdbHeroPosterRanksByWeightedVoteAndRatioPenalty() {
        val closeRatio = TmdbPosterCandidate(
            url = "https://img/close_ratio.jpg",
            width = 1000,
            height = 1580,
            iso6391 = null,
            voteAverage = 6.0,
            voteCount = 20,
        )
        val farRatio = TmdbPosterCandidate(
            url = "https://img/far_ratio.jpg",
            width = 1000,
            height = 1280,
            iso6391 = null,
            voteAverage = 6.2,
            voteCount = 20,
        )
        assertEquals(closeRatio, selectBestTmdbHeroPoster(listOf(farRatio, closeRatio)))

        val strongVote = TmdbPosterCandidate(
            url = "https://img/strong_vote.jpg",
            width = 1000,
            height = 1500,
            iso6391 = "",
            voteAverage = 8.5,
            voteCount = 50,
        )
        assertEquals(strongVote, selectBestTmdbHeroPoster(listOf(closeRatio, farRatio, strongVote)))
    }
}
