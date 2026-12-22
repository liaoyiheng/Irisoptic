package app.irisoptic.designsystem.liquid.components.media

import app.irisoptic.designsystem.liquid.motion.heroFeatherStops
import app.irisoptic.designsystem.liquid.motion.easeInOutSine
import app.irisoptic.designsystem.liquid.motion.lightScrimStops
import app.irisoptic.designsystem.liquid.theme.detailTitleSize
import app.irisoptic.designsystem.liquid.theme.discoverTitleSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.HeroSlidePrefetchSpec
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaComponentsLogicTest {
    @Test
    fun featherUsesFourteenSineSegmentsAndFlatEndpoints() {
        val stops = heroFeatherStops()
        assertEquals(15, stops.size)
        assertEquals(.54f to 0f, stops.first())
        assertEquals(.93f to 1f, stops.last())
        assertTrue(stops.zipWithNext().all { (a, b) -> a.first < b.first && a.second < b.second })
        stops.forEachIndexed { i, stop ->
            assertEquals(easeInOutSine(i / 14.0).toFloat(), stop.second, .00001f)
        }
        val h = .000001
        assertEquals(0.0, easeInOutSine(h) / h, .00001)
        assertEquals(0.0, (1 - easeInOutSine(1 - h)) / h, .00001)
    }

    @Test
    fun lightScrimFadesBeforeSolidBand() {
        val stops = lightScrimStops()
        assertEquals(listOf(.30f, .52f, .66f, .76f, .84f), stops.map { it.first })
        assertEquals(listOf(0, 82, 140, 64, 0), stops.map { (it.second.alpha * 255).toInt() })
    }

    @Test
    fun viewportSizingUsesPhoneAndTabletRanges() {
        assertEquals(110.dp, PosterAspect.Portrait.defaultWidth(320.dp))
        assertEquals(124.8f, PosterAspect.Portrait.defaultWidth(390.dp).value, .001f)
        assertEquals(136.dp, PosterAspect.Portrait.defaultWidth(500.dp))
        assertEquals(162.dp, PosterAspect.Portrait.defaultWidth(759.dp))
        assertEquals(138.dp, PosterAspect.Portrait.defaultWidth(760.dp))
        assertEquals(174.dp, PosterAspect.Portrait.defaultWidth(1300.dp))
        assertEquals(234.dp, PosterAspect.LandscapeStill.defaultWidth(760.dp))
        assertEquals(320.dp, PosterAspect.LandscapeStill.defaultWidth(1300.dp))
        assertEquals(148.08f, PosterAspect.Portrait.defaultWidth(617.dp).value, .001f)
        assertEquals(49.36f, detailTitleSize(617.dp).value, .001f)
        assertEquals(44.424f, discoverTitleSize(617.dp).value, .001f)
        assertEquals(38f, detailTitleSize(760.dp).value, .001f)
        assertEquals(68f, detailTitleSize(1800.dp).value, .001f)
        assertEquals(72.dp, resolveHeroOverlayBottomPadding(false, false, 430.dp))
    }


    @Test
    fun heroImageUsageFollowsOrientationUnlessOverridden() {
        assertEquals(IrisImageUsage.HeroPortrait, resolveHeroImageUsage(null, landscape = false))
        assertEquals(IrisImageUsage.HeroLandscape, resolveHeroImageUsage(null, landscape = true))
        assertEquals(IrisImageUsage.LiveCover, resolveHeroImageUsage(IrisImageUsage.LiveCover, landscape = false))
        assertEquals(IrisImageUsage.LiveCover, resolveHeroImageUsage(IrisImageUsage.LiveCover, landscape = true))
    }

    @Test
    fun heroSlidePrefetchUsesTheSamePrimaryFallbackAndLogoAsRendering() {
        val slide = HeroSlideModel("1", "Hero", backdropUrl = "backdrop", posterUrl = "poster", logoUrl = "logo")
        assertEquals(HeroSlidePrefetchSpec("backdrop", "poster", "logo"), slide.toPrefetchSpec(true))
        assertEquals(HeroSlidePrefetchSpec("poster", "backdrop", "logo"), slide.toPrefetchSpec(false))
        assertEquals(HeroSlidePrefetchSpec(null, "backdrop"), slide.copy(posterUrl = null, logoUrl = null).toPrefetchSpec(false))
    }

    @Test
    fun ambientBackdropDecodesAt180By320Pixels() {
        assertEquals(180, AmbientBackdropWidthPx)
        assertEquals(320, AmbientBackdropHeightPx)
    }

    @Test
    fun resolveHeroSwipeTargetAdvancesWhenDistanceExceedsTwentyPercentThreshold() {
        // Width 400px -> 20% = 80px (< 110px at density 1f)
        val next = resolveHeroSwipeTarget(
            currentIndex = 1,
            slideCount = 4,
            dragDeltaPx = -85f,
            velocityPxPerSec = -50f,
            containerWidthPx = 400f,
            density = 1f,
        )
        assertEquals(2, next)

        val prev = resolveHeroSwipeTarget(
            currentIndex = 1,
            slideCount = 4,
            dragDeltaPx = 85f,
            velocityPxPerSec = 50f,
            containerWidthPx = 400f,
            density = 1f,
        )
        assertEquals(0, prev)
    }

    @Test
    fun resolveHeroSwipeTargetCapsDistanceThresholdAt110DpOnWideScreens() {
        // Width 1200dp (density 1f) -> 20% = 240dp, capped at 110dp
        val next = resolveHeroSwipeTarget(
            currentIndex = 0,
            slideCount = 3,
            dragDeltaPx = -115f,
            velocityPxPerSec = 0f,
            containerWidthPx = 1200f,
            density = 1f,
        )
        assertEquals(1, next)
    }

    @Test
    fun resolveHeroSwipeTargetUsesVelocityThresholdWhenDragClearsMinimumFlick() {
        // Density 2f -> velocityThreshold = 640px/s, minFlickDrag = 44px, distanceThreshold = 200px
        val flickNext = resolveHeroSwipeTarget(
            currentIndex = 0,
            slideCount = 3,
            dragDeltaPx = -60f,
            velocityPxPerSec = -700f,
            containerWidthPx = 1000f,
            density = 2f,
        )
        assertEquals(1, flickNext)

        // Too small a drag (accidental tap jitter) should not flip even with high velocity
        val jitterStays = resolveHeroSwipeTarget(
            currentIndex = 0,
            slideCount = 3,
            dragDeltaPx = -20f,
            velocityPxPerSec = -900f,
            containerWidthPx = 1000f,
            density = 2f,
        )
        assertEquals(0, jitterStays)

        // Opposing velocity direction should not flip
        val opposingStays = resolveHeroSwipeTarget(
            currentIndex = 1,
            slideCount = 3,
            dragDeltaPx = -60f,
            velocityPxPerSec = 800f,
            containerWidthPx = 1000f,
            density = 2f,
        )
        assertEquals(1, opposingStays)
    }

    @Test
    fun resolveHeroSwipeTargetWrapsAroundCyclicBoundariesAndHandlesSingleSlide() {
        val wrapBack = resolveHeroSwipeTarget(
            currentIndex = 0,
            slideCount = 4,
            dragDeltaPx = 120f,
            velocityPxPerSec = 0f,
            containerWidthPx = 400f,
            density = 1f,
        )
        assertEquals(3, wrapBack)

        val wrapForward = resolveHeroSwipeTarget(
            currentIndex = 3,
            slideCount = 4,
            dragDeltaPx = -120f,
            velocityPxPerSec = 0f,
            containerWidthPx = 400f,
            density = 1f,
        )
        assertEquals(0, wrapForward)

        assertEquals(
            0,
            resolveHeroSwipeTarget(
                currentIndex = 0,
                slideCount = 1,
                dragDeltaPx = -200f,
                velocityPxPerSec = -900f,
                containerWidthPx = 400f,
                density = 1f,
            ),
        )
    }

    @Test
    fun horizontalDragIntentFiltersVerticalScrolls() {
        assertTrue(isHorizontalHeroDragIntent(dxPx = 20f, dyPx = 10f, touchSlopPx = 8f))
        assertFalse(isHorizontalHeroDragIntent(dxPx = 6f, dyPx = 1f, touchSlopPx = 8f))
        assertFalse(isHorizontalHeroDragIntent(dxPx = 15f, dyPx = 14f, touchSlopPx = 8f))
        assertFalse(isHorizontalHeroDragIntent(dxPx = 10f, dyPx = 30f, touchSlopPx = 8f))
    }

    @Test
    fun heroCarouselHeightClampsViewportPercentage() {
        assertEquals(430.dp, heroCarouselHeight(500.dp))
        assertEquals(592.dp, heroCarouselHeight(800.dp))
        assertEquals(720.dp, heroCarouselHeight(1200.dp))
    }

    @Test
    fun posterFallbackGradientColorsAreDeterministicAndValidOpaqueColors() {
        val first = posterFallbackGradientColors("movie:438631:沙丘")
        val second = posterFallbackGradientColors("movie:438631:沙丘")
        assertEquals(first, second)
        assertEquals(3, first.size)

        val emptySeed = posterFallbackGradientColors("")
        assertEquals(3, emptySeed.size)

        (first + emptySeed).forEach { color ->
            assertEquals(1f, color.alpha, 1e-4f)
            assertTrue(color.red in 0f..1f)
            assertTrue(color.green in 0f..1f)
            assertTrue(color.blue in 0f..1f)
        }
    }

    @Test
    fun posterAspectDefaultWidthsMatchCompactMediumAndExpandedBreakpoints() {
        assertEquals(126.dp, PosterAspect.Portrait.defaultWidth(LiquidWindowSizeClass.Compact))
        assertEquals(164.dp, PosterAspect.Portrait.defaultWidth(LiquidWindowSizeClass.Medium))
        assertEquals(164.dp, PosterAspect.Portrait.defaultWidth(LiquidWindowSizeClass.Expanded))

        assertEquals(232.dp, PosterAspect.LandscapeStill.defaultWidth(LiquidWindowSizeClass.Compact))
        assertEquals(288.dp, PosterAspect.LandscapeStill.defaultWidth(LiquidWindowSizeClass.Medium))
        assertEquals(288.dp, PosterAspect.LandscapeStill.defaultWidth(LiquidWindowSizeClass.Expanded))

        assertEquals(232.dp, PosterAspect.LiveLandscape.defaultWidth(LiquidWindowSizeClass.Compact))
        assertEquals(288.dp, PosterAspect.LiveLandscape.defaultWidth(LiquidWindowSizeClass.Medium))
        assertEquals(288.dp, PosterAspect.LiveLandscape.defaultWidth(LiquidWindowSizeClass.Expanded))

        assertEquals(2f / 3f, PosterAspect.Portrait.aspectRatio, 1e-4f)
        assertEquals(16f / 9f, PosterAspect.LandscapeStill.aspectRatio, 1e-4f)
        assertEquals(16f / 9f, PosterAspect.LiveLandscape.aspectRatio, 1e-4f)
    }

    @Test
    fun deduplicateHeroMetaRemovesDuplicateScoreWhenBadgeShowsRating() {
        assertEquals("2026", deduplicateHeroMeta(badge = "★ 5.2", meta = "2026 · ★ 5.2"))
        assertEquals("科幻 · 2026", deduplicateHeroMeta(badge = "★ 7.7", meta = "科幻 · 2026 · ★ 7.7"))
        assertEquals("2026", deduplicateHeroMeta(badge = "★ 8.5", meta = "2026 · ★8.5"))
        assertEquals("", deduplicateHeroMeta(badge = "★ 8.5", meta = "★ 8.5"))
        assertEquals("2026 · ★ 5.2", deduplicateHeroMeta(badge = "电影", meta = "2026 · ★ 5.2"))
        assertEquals("2026 · ★ 5.2", deduplicateHeroMeta(badge = null, meta = "2026 · ★ 5.2"))
    }

    @Test
    fun ratingAppearsOnceInCaption() {
        assertEquals("2026 · ★ 7.8", deduplicatePosterSubtitle("7.8", "2026 · ★ 7.8"))
        assertEquals("2012 · 科幻 · ★ 8.1", deduplicatePosterSubtitle("8.1", "2012 · ★ 8.1 · 科幻"))
        assertEquals("★ 8.5", deduplicatePosterSubtitle("★8.5", null))
        assertEquals("★ 8.5", deduplicatePosterSubtitle("8.5", "★ 8.5"))
        assertEquals("2026 · ★ 7.8", deduplicatePosterSubtitle(null, "2026 · ★ 7.8"))
    }

    @Test
    fun responsiveShelfAndHeroSizes() {
        assertEquals(110.dp, PosterAspect.Portrait.defaultWidth(300.dp))
        assertEquals(128.dp, PosterAspect.Portrait.defaultWidth(400.dp))
        assertEquals(162.dp, PosterAspect.Portrait.defaultWidth(759.dp))
        assertEquals(138.dp, PosterAspect.Portrait.defaultWidth(760.dp))
        assertEquals(144.dp, PosterAspect.Portrait.defaultWidth(960.dp))
        assertEquals(214.dp, PosterAspect.LandscapeStill.defaultWidth(320.dp))
        assertEquals(270.dp, PosterAspect.LandscapeStill.defaultWidth(600.dp))
        assertEquals(234.dp, PosterAspect.LandscapeStill.defaultWidth(800.dp))
        assertEquals(286.dp, PosterAspect.LandscapeStill.defaultWidth(1100.dp))
        assertEquals(710.dp, heroCarouselHeight(800.dp, 1000.dp))
        assertEquals(345.dp, heroCarouselHeight(740.dp, 360.dp))
        assertEquals(486.dp, heroCarouselHeight(960.dp, 540.dp))
        assertEquals(465.dp, heroCarouselHeight(960.dp, 541.dp))
        assertEquals(790.dp, heroCarouselHeight(960.dp, 1500.dp))
        val poster = HeroSlideModel("1", "Anime", posterUrl = "p")
        assertFalse(poster.needsPosterCover(false))
        assertTrue(poster.needsPosterCover(true))
        assertTrue(poster.copy(backdropUrl = "p").needsPosterCover(true))
        assertFalse(poster.copy(backdropUrl = "b").needsPosterCover(true))
    }

    @Test
    fun shouldUseAmbientFrameDetectsMismatchedAspectRatiosUnder65Percent() {
        // 16:9 image inside 9:16 portrait frame -> ~31.6% visible -> must use ambient contain
        assertTrue(shouldUseAmbientFrame(imageAspectRatio = 16f / 9f, containerAspectRatio = 9f / 16f))
        // 2:3 poster inside 9:16 portrait frame -> ~84.4% visible -> normal Crop
        assertFalse(shouldUseAmbientFrame(imageAspectRatio = 2f / 3f, containerAspectRatio = 9f / 16f))
        // Exact 0.65 boundary -> false; slightly below 0.65 -> true
        assertFalse(shouldUseAmbientFrame(imageAspectRatio = 0.65f, containerAspectRatio = 1.0f))
        assertTrue(shouldUseAmbientFrame(imageAspectRatio = 0.649f, containerAspectRatio = 1.0f))
        assertTrue(shouldUseAmbientFrame(imageAspectRatio = 1.0f, containerAspectRatio = 0.649f))
        // Invalid/non-positive dimensions safely return false
        assertFalse(shouldUseAmbientFrame(imageAspectRatio = 0f, containerAspectRatio = 1.0f))
        assertFalse(shouldUseAmbientFrame(imageAspectRatio = 1.5f, containerAspectRatio = -1f))
        assertFalse(shouldUseAmbientFrame(imageAspectRatio = Float.NaN, containerAspectRatio = 1.0f))
    }

    @Test
    fun heroBackdropPreferenceAndOverlayPaddingMatchSpec() {
        // Portrait phone uses poster; landscape phone (height <= 520dp) switches to backdrop
        assertFalse(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Compact, maxWidth = 390.dp, maxHeight = 620.dp))
        assertTrue(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Compact, maxWidth = 580.dp, maxHeight = 430.dp))
        assertFalse(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Medium, 800.dp, 1200.dp))
        assertFalse(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Expanded, 1024.dp, 1366.dp))
        assertFalse(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Compact, 720.dp, 680.dp))
        assertTrue(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Compact, 690.dp, 600.dp))
        assertTrue(shouldPreferHeroBackdrop(LiquidWindowSizeClass.Expanded, maxWidth = 1024.dp, maxHeight = 720.dp))

        // Overlay bottom padding clears the HeroFeatherMask 93..100% solid band
        assertEquals(58.dp, resolveHeroOverlayBottomPadding(true, false, 650.dp))
        assertEquals(64.dp, resolveHeroOverlayBottomPadding(true, true, 650.dp))
        assertEquals(90.dp, resolveHeroOverlayBottomPadding(false, false, 650.dp))
        assertEquals(90.dp, resolveHeroOverlayBottomPadding(false, true, 650.dp))
    }

    @Test
    fun mediaShelfScrollStepUses78PercentViewportAndArrowAlphaMatchesPrototype() {
        assertEquals(780f, computeMediaShelfScrollStepPx(1000, 1), 1e-4f)
        assertEquals(-780f, computeMediaShelfScrollStepPx(1000, -1), 1e-4f)
        assertEquals(0f, computeMediaShelfScrollStepPx(0, 1), 1e-4f)
        assertEquals(1f, resolveMediaShelfArrowAlpha(enabled = true), 1e-4f)
        assertEquals(0.34f, resolveMediaShelfArrowAlpha(enabled = false), 1e-4f)
    }

    @Test
    fun heroCategoryBadgeAndSidebarCoverShrinkMatchPrototype() {
        val slide = HeroSlideModel(
            id = "438631",
            title = "沙丘",
            badge = "★ 8.2",
            categoryBadge = "电影",
            meta = "科幻 · 2021 · ★ 8.2 · 电影",
        )
        assertEquals("电影", slide.categoryBadge)
        assertEquals("科幻 · 2021", deduplicateHeroMeta(slide.badge, slide.meta, slide.categoryBadge))

        // Sidebar closed: max(44%, 372dp), end = 8%
        assertEquals(372.dp, resolveHeroCoverMaxWidth(1200.dp, sidebarOpen = false))
        assertEquals(96.dp, resolveHeroCoverEndPadding(1200.dp, sidebarOpen = false))

        // Sidebar open: max(36%, 290dp), end = clamp(24dp, 4%, 68dp)
        assertEquals(290.dp, resolveHeroCoverMaxWidth(1200.dp, sidebarOpen = true))
        assertEquals(48.dp, resolveHeroCoverEndPadding(1200.dp, sidebarOpen = true))
        assertEquals(24.dp, resolveHeroCoverEndPadding(500.dp, sidebarOpen = true))
        assertEquals(68.dp, resolveHeroCoverEndPadding(2000.dp, sidebarOpen = true))
    }

    @Test
    fun posterCardLandscapeSupportsLogoAndNeverAppendsRatingToSubtitle() {
        val landscape = PosterCardModel(
            id = "1",
            title = "Dune",
            subtitle = "科幻 · 2021",
            aspect = PosterAspect.LandscapeStill,
            rating = "8.2",
            logoUrl = "https://example.com/logo.png",
        )
        assertEquals("https://example.com/logo.png", landscape.logoUrl)
        assertEquals("科幻 · 2021", deduplicatePosterSubtitle(landscape.rating, landscape.subtitle, stripRating = true))
        assertEquals("2021", deduplicatePosterSubtitle("8.2", "2021 · ★ 8.2", stripRating = true))
        assertEquals(null, deduplicatePosterSubtitle("8.2", "★ 8.2", stripRating = true))
    }
}
