package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidNavLogicTest {
    @Test
    fun rootChromeSharesOneAppearanceAcrossTabsAndAllThreeCircles() {
        assertEquals(TopBarAppearance(true, true, false), resolveTopBarAppearance(true, false, false))
        assertEquals(TopBarAppearance(false, false, true), resolveTopBarAppearance(true, true, false))
        assertEquals(TopBarAppearance(false, false, true), resolveTopBarAppearance(false, false, false))
        assertEquals(TopBarAppearance(true, false, false), resolveTopBarAppearance(true, false, true))
        assertEquals(TopBarAppearance(false, false, false), resolveTopBarAppearance(true, true, true))
        assertTrue(topEdgeStops.zipWithNext().all { (a, b) -> b.first > a.first && b.second < a.second })
        assertEquals(1f to 0f, topEdgeStops.last())
    }


    @Test
    fun resolveCompactTabSlotsReturnsFiveSlotsOnRegularPhone() {
        val slots = resolveCompactTabSlots(widthDp = 390.dp, activeTab = LiquidRootTab.Movie)
        assertEquals(5, slots.size)
        assertEquals(
            listOf("movie", "tv", "anime", "channel", "library"),
            slots.map { it.id },
        )
        val channel = slots[3] as CompactTabSlot.Group
        assertEquals(listOf(LiquidRootTab.Live, LiquidRootTab.Iptv), channel.tabs)
        assertTrue(channel.contains(LiquidRootTab.Live))
        assertTrue(channel.contains(LiquidRootTab.Iptv))
        assertFalse(channel.contains(LiquidRootTab.Movie))

        val boundarySlots = resolveCompactTabSlots(widthDp = 360.dp, activeTab = LiquidRootTab.Anime)
        assertEquals(5, boundarySlots.size)
    }

    @Test
    fun resolveCompactTabSlotsMergesFilmOnNarrowPhone() {
        val slots = resolveCompactTabSlots(widthDp = 340.dp, activeTab = LiquidRootTab.Tv)
        assertEquals(4, slots.size)
        assertEquals(
            listOf("film", "anime", "channel", "library"),
            slots.map { it.id },
        )
        val film = slots[0] as CompactTabSlot.Group
        assertEquals(listOf(LiquidRootTab.Movie, LiquidRootTab.Tv), film.tabs)
        assertTrue(film.contains(LiquidRootTab.Movie))
        assertTrue(film.contains(LiquidRootTab.Tv))

        val channel = slots[2] as CompactTabSlot.Group
        assertEquals(listOf(LiquidRootTab.Live, LiquidRootTab.Iptv), channel.tabs)

        val boundaryNarrow = resolveCompactTabSlots(widthDp = 359.dp, activeTab = LiquidRootTab.Movie)
        assertEquals(4, boundaryNarrow.size)
    }

    @Test
    fun scrollStateMinimizesOnlyPastOffsetAndDeltaThresholds() {
        val state = LiquidTabBarScrollState()
        assertFalse(state.isMinimized)

        // Offset <= 64dp must not minimize even when downward delta exceeds 24dp.
        state.onScroll(scrollOffsetDp = 64f, deltaYDp = 30f)
        assertFalse(state.isMinimized)

        // Offset > 64dp with small incremental scroll accumulates until > 24dp.
        state.onScroll(scrollOffsetDp = 70f, deltaYDp = 12f)
        assertFalse(state.isMinimized)
        state.onScroll(scrollOffsetDp = 82f, deltaYDp = 12f)
        assertFalse(state.isMinimized)
        state.onScroll(scrollOffsetDp = 83f, deltaYDp = 1f)
        assertTrue(state.isMinimized)
    }

    @Test
    fun scrollStateRestoresOnUpwardScrollTopReturnAndExpand() {
        val state = LiquidTabBarScrollState()
        state.onScroll(scrollOffsetDp = 120f, deltaYDp = 30f)
        assertTrue(state.isMinimized)

        // Upward scroll <= 20dp keeps minimized.
        state.onScroll(scrollOffsetDp = 105f, deltaYDp = -15f)
        assertTrue(state.isMinimized)

        // Cumulative upward scroll > 20dp restores.
        state.onScroll(scrollOffsetDp = 99f, deltaYDp = -6f)
        assertFalse(state.isMinimized)

        // Minimize again, then return near top (<= 16dp) restores immediately.
        state.onScroll(scrollOffsetDp = 120f, deltaYDp = 28f)
        assertTrue(state.isMinimized)
        state.onScroll(scrollOffsetDp = 16f, deltaYDp = -2f)
        assertFalse(state.isMinimized)

        // Explicit expand() restores immediately.
        state.onScroll(scrollOffsetDp = 140f, deltaYDp = 30f)
        assertTrue(state.isMinimized)
        state.expand()
        assertFalse(state.isMinimized)
    }

    @Test
    fun resolveTopBarScrolledRespectsPhoneWideAndSubpageThresholds() {
        // Phone root Hero: threshold = max(64, 500 - 124) = 376
        assertFalse(resolveTopBarScrolled(scrollOffsetDp = 375.9f, heroHeightDp = 500f, isWideScreen = false))
        assertTrue(resolveTopBarScrolled(scrollOffsetDp = 376f, heroHeightDp = 500f, isWideScreen = false))

        // Wide screen root Hero: threshold = max(64, 500 - 104) = 396
        assertFalse(resolveTopBarScrolled(scrollOffsetDp = 395.9f, heroHeightDp = 500f, isWideScreen = true))
        assertTrue(resolveTopBarScrolled(scrollOffsetDp = 396f, heroHeightDp = 500f, isWideScreen = true))

        // Minimum floor 64dp when heroHeightDp is small.
        assertFalse(resolveTopBarScrolled(scrollOffsetDp = 63.9f, heroHeightDp = 100f, isWideScreen = false))
        assertTrue(resolveTopBarScrolled(scrollOffsetDp = 64f, heroHeightDp = 100f, isWideScreen = false))
        assertFalse(resolveTopBarScrolled(scrollOffsetDp = 63.9f, heroHeightDp = 100f, isWideScreen = true))
        assertTrue(resolveTopBarScrolled(scrollOffsetDp = 64f, heroHeightDp = 100f, isWideScreen = true))

        // Detail Hero: threshold = max(120, hero - 84), empty -> 16
        assertFalse(resolveDetailTopBarScrolled(scrollOffsetDp = 275.9f, heroHeightDp = 360f))
        assertTrue(resolveDetailTopBarScrolled(scrollOffsetDp = 276f, heroHeightDp = 360f))
        assertFalse(resolveDetailTopBarScrolled(scrollOffsetDp = 119.9f, heroHeightDp = 150f))
        assertTrue(resolveDetailTopBarScrolled(scrollOffsetDp = 120f, heroHeightDp = 150f))
        assertFalse(resolveDetailTopBarScrolled(scrollOffsetDp = 15.9f, heroHeightDp = 360f, isEmpty = true))
        assertTrue(resolveDetailTopBarScrolled(scrollOffsetDp = 16f, heroHeightDp = 360f, isEmpty = true))

        // Collection Hero: threshold = max(100, hero - 84), no hero -> 16
        assertFalse(resolveCollectionTopBarScrolled(scrollOffsetDp = 215.9f, heroHeightDp = 300f))
        assertTrue(resolveCollectionTopBarScrolled(scrollOffsetDp = 216f, heroHeightDp = 300f))
        assertFalse(resolveCollectionTopBarScrolled(scrollOffsetDp = 99.9f, heroHeightDp = 140f))
        assertTrue(resolveCollectionTopBarScrolled(scrollOffsetDp = 100f, heroHeightDp = 140f))
        assertFalse(resolveCollectionTopBarScrolled(scrollOffsetDp = 15.9f, heroHeightDp = 300f, hasHero = false))
        assertTrue(resolveCollectionTopBarScrolled(scrollOffsetDp = 16f, heroHeightDp = 300f, hasHero = false))
    }

    @Test
    fun adaptiveNavContentPaddingClearsTopAndBottomChromeConsistently() {
        val short = resolveAdaptiveNavContentPadding(LiquidWindowSizeClass.Compact, true, true, false, true)
        assertEquals(52.dp, short.calculateTopPadding())
        assertEquals(60.dp, short.calculateBottomPadding())
        assertEquals(7, LiquidRootTab.entries.map { sidebarIconColor(it, true) }.distinct().size)
        assertEquals(7, LiquidRootTab.entries.map { sidebarIconColor(it, false) }.distinct().size)
        val compactSecondary = resolveAdaptiveNavContentPadding(
            sizeClass = LiquidWindowSizeClass.Compact,
            showChrome = true,
            showTopBar = true,
            hasHeroHeader = false,
        )
        assertEquals(64.dp, compactSecondary.calculateTopPadding())
        assertEquals(84.dp, compactSecondary.calculateBottomPadding())

        val compactHero = resolveAdaptiveNavContentPadding(
            sizeClass = LiquidWindowSizeClass.Compact,
            showChrome = true,
            showTopBar = true,
            hasHeroHeader = true,
        )
        assertEquals(0.dp, compactHero.calculateTopPadding())
        assertEquals(84.dp, compactHero.calculateBottomPadding())

        val mediumSecondary = resolveAdaptiveNavContentPadding(
            sizeClass = LiquidWindowSizeClass.Medium,
            showChrome = true,
            showTopBar = true,
            hasHeroHeader = false,
        )
        assertEquals(76.dp, mediumSecondary.calculateTopPadding())
        assertEquals(0.dp, mediumSecondary.calculateBottomPadding())

        val expandedSecondary = resolveAdaptiveNavContentPadding(
            sizeClass = LiquidWindowSizeClass.Expanded,
            showChrome = true,
            showTopBar = true,
            hasHeroHeader = false,
        )
        assertEquals(76.dp, expandedSecondary.calculateTopPadding())
        assertEquals(0.dp, expandedSecondary.calculateBottomPadding())

        val hiddenChrome = resolveAdaptiveNavContentPadding(
            sizeClass = LiquidWindowSizeClass.Expanded,
            showChrome = false,
            showTopBar = true,
            hasHeroHeader = false,
        )
        assertEquals(0.dp, hiddenChrome.calculateTopPadding())
        assertEquals(0.dp, hiddenChrome.calculateBottomPadding())
    }

    @Test
    fun floatingSidebarInsetTopChromeVisibilityHeightBudgetAndThemeIconMatchPrototype() {
        // Full-bleed sidebar content inset: 276.dp only on Expanded + open, 0.dp otherwise.
        assertEquals(0.dp, resolveSidebarContentInsetDp(LiquidWindowSizeClass.Compact, sidebarOpen = true))
        assertEquals(0.dp, resolveSidebarContentInsetDp(LiquidWindowSizeClass.Medium, sidebarOpen = true))
        assertEquals(0.dp, resolveSidebarContentInsetDp(LiquidWindowSizeClass.Medium, sidebarOpen = false))
        assertEquals(0.dp, resolveSidebarContentInsetDp(LiquidWindowSizeClass.Expanded, sidebarOpen = false))
        assertEquals(276.dp, resolveSidebarContentInsetDp(LiquidWindowSizeClass.Expanded, sidebarOpen = true))

        // Top nav pill & toggle button hide whenever wide sidebar is open.
        assertFalse(shouldShowWideTopNavChrome(LiquidWindowSizeClass.Compact, sidebarOpen = false))
        assertFalse(shouldShowWideTopNavChrome(LiquidWindowSizeClass.Medium, sidebarOpen = true))
        assertFalse(shouldShowWideTopNavChrome(LiquidWindowSizeClass.Expanded, sidebarOpen = true))
        assertTrue(shouldShowWideTopNavChrome(LiquidWindowSizeClass.Medium, sidebarOpen = false))
        assertTrue(shouldShowWideTopNavChrome(LiquidWindowSizeClass.Expanded, sidebarOpen = false))

        // Primary group has 6 items excluding Library, including Search.
        val primary = computeSidebarPrimaryTabs()
        assertEquals(6, primary.size)
        assertFalse(LiquidRootTab.Library in primary)
        assertTrue(LiquidRootTab.Search in primary)

        // Intrinsic sidebar height fits 617dp landscape without clipping (even after margins & system bars).
        val regularHeightDp = computeSidebarIntrinsicHeightDp(primaryCount = primary.size, shortcutCount = 5, compact = false)
        assertTrue("Expected regular sidebar height <= 617dp, was $regularHeightDp", regularHeightDp <= 617f)
        val compactHeightDp = computeSidebarIntrinsicHeightDp(primaryCount = primary.size, shortcutCount = 5, compact = true)
        assertTrue("Expected compact sidebar height <= 520dp for 617dp net landscape, was $compactHeightDp", compactHeightDp <= 520f)
        assertTrue(resolveSidebarSizing(560f).compact)
        assertFalse(resolveSidebarSizing(800f).compact)

        // Theme toggle icon shows target theme (Sun in dark mode, Moon in light mode).
        assertEquals(LiquidIcons.Sun, resolveSidebarThemeToggleIcon(darkTheme = true))
        assertEquals(LiquidIcons.Moon, resolveSidebarThemeToggleIcon(darkTheme = false))

        // Bottom tab bar keeps 56.dp / 50.dp (never squashed to 44.dp on short screens).
        assertEquals(56.dp, resolveTabBarOrbSize(isMinimized = false))
        assertEquals(50.dp, resolveTabBarOrbSize(isMinimized = true))
    }
}
