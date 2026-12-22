package app.irisoptic.designsystem

import coil.request.CachePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrisImagePrefetcherTest {
    private val hero = IrisImageUsage.HeroPortrait
    private val slides = List(5) { HeroSlidePrefetchSpec("p$it", "f$it", "logo$it") }

    @Test fun neighboursIncludeFallbackAndLogoAndTakePriorityOverDiskOnlySlides() {
        val plan = planHeroSlidePrefetch(slides, 0, hero, 1080, 1600)
        assertEquals(15, plan.size)
        assertEquals(listOf("p0", "f0", "logo0"), plan.take(3).map { it.url })
        assertTrue(plan.take(9).all { it.policy == CachePolicy.ENABLED })
        assertTrue(plan.drop(9).all { it.policy == CachePolicy.DISABLED })
        assertEquals(setOf("p2", "f2", "logo2", "p3", "f3", "logo3"), plan.drop(9).map { it.url }.toSet())
        assertEquals(irisImageMemoryCacheKey("f4", hero, 1080, 1600), plan.single { it.url == "f4" }.key)
        assertEquals(irisImageMemoryCacheKey("logo1", IrisImageUsage.Logo, 640), plan.single { it.url == "logo1" }.key)
    }

    @Test fun indicesWrapAndSmallOrEmptyCarouselsHaveNoDuplicates() {
        assertTrue(planHeroSlidePrefetch(emptyList(), 9, hero, 720).isEmpty())
        assertEquals(3, planHeroSlidePrefetch(slides.take(1), Int.MIN_VALUE, hero, 720).size)
        assertEquals(6, planHeroSlidePrefetch(slides.take(2), 20, hero, 720).size)
        assertEquals("p4", planHeroSlidePrefetch(slides, -1, hero, 720).first().url)
        assertEquals("p1", planHeroSlidePrefetch(slides, 11, hero, 720).first().url)
    }

    @Test fun equivalentUrlsShareTheHigherPriorityPolicy() {
        val mixed = slides.toMutableList()
        mixed[0] = HeroSlidePrefetchSpec("https://cdn.test/w500/a.jpg", " ", null)
        mixed[2] = HeroSlidePrefetchSpec(" https://cdn.test/original/a.jpg ")
        val plan = planHeroSlidePrefetch(mixed, 0, hero, 1080)
        val shared = plan.single { it.url.endsWith("a.jpg") }
        assertEquals(CachePolicy.ENABLED, shared.policy)
        assertEquals("https://cdn.test/w780/a.jpg", shared.url)
        assertTrue(plan.none { it.url.isBlank() })
    }

    @Test fun imagesAreTrimmedAndDeduplicatedBeforeLimiting() {
        val urls = listOf("", " a ", "a", "b", "c")
        val plan = planImages(urls, hero, 720, 0, CachePolicy.ENABLED, 2)
        assertEquals(listOf("a", "b"), plan.map { it.url })
        assertTrue(planImages(urls, hero, 720, 0, CachePolicy.ENABLED, -1).isEmpty())
    }

    @Test fun windowSkipsVisibleItemsAndClipsToRemainingItems() {
        assertEquals(6..13, planPrefetchWindow(5, 40, 8))
        assertEquals(6..7, planPrefetchWindow(5, 8, Int.MAX_VALUE))
        assertTrue(planPrefetchWindow(7, 8, 10).isEmpty())
        assertTrue(planPrefetchWindow(-1, 20, 10).isEmpty())
        assertTrue(planPrefetchWindow(4, 10, 0).isEmpty())
    }

    @Test fun fastJumpsPauseAndSlowOrStoppedScrollingResumes() {
        val gate = FlingGate()
        assertFalse(gate.shouldPause(2, false, 0))
        assertTrue(gate.shouldPause(6, true, 20))
        assertFalse(gate.shouldPause(7, true, 110))
        assertTrue(gate.shouldPause(5, true, 125))
        assertFalse(gate.shouldPause(5, false, 126))
    }

    @Test fun thresholdIsInclusiveAndTriggersOncePerCount() {
        assertFalse(shouldTriggerThresholdLoadMore(12, 20, 6, true, null))
        assertTrue(shouldTriggerThresholdLoadMore(13, 20, 6, true, null))
        assertFalse(shouldTriggerThresholdLoadMore(19, 20, 6, true, 20))
        assertTrue(shouldTriggerThresholdLoadMore(23, 30, 6, true, 20))
        assertFalse(shouldTriggerThresholdLoadMore(19, 20, 6, false, null))
        assertFalse(shouldTriggerThresholdLoadMore(-1, 0, 6, true, null))
    }
}
