package app.irisoptic.designsystem.liquid

import app.irisoptic.designsystem.liquid.components.nav.slotIndexForX
import app.irisoptic.designsystem.liquid.components.nav.tabDragCenterPx
import app.irisoptic.designsystem.liquid.components.nav.tabDragStretch
import app.irisoptic.designsystem.liquid.components.nav.tabSlotCenterPx
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Test

class LiquidNavLogicTest {
    @Test
    fun tabDragCenterClampsToFirstAndLastSlotCenters() {
        assertEquals(34f, tabDragCenterPx(-10f, 308f, 4f, 60f), 0f)
        assertEquals(96.5f, tabDragCenterPx(96.5f, 308f, 4f, 60f), 0f)
        assertEquals(274f, tabDragCenterPx(500f, 308f, 4f, 60f), 0f)
        assertEquals(4.5f, tabDragCenterPx(10f, 7f, 4f, 1f), 0f)
    }

    @Test
    fun releasedSlotCenterUsesTheSameSlotBoundsAsDragging() {
        val firstSlot = slotIndexForX(-40f, 4f, 60f, 5)
        val boundarySlot = slotIndexForX(64f, 4f, 60f, 5)
        val lastSlot = slotIndexForX(500f, 4f, 60f, 5)
        assertEquals(34f, tabSlotCenterPx(firstSlot, 4f, 60f), 0f)
        assertEquals(94f, tabSlotCenterPx(boundarySlot, 4f, 60f), 0f)
        assertEquals(274f, tabSlotCenterPx(lastSlot, 4f, 60f), 0f)
    }

    @Test
    fun tabStretchUsesAbsoluteVelocityAndHonorsMotionAndVelocityLimits() {
        assertEquals(0f, tabDragStretch(100f, 1L, reducedMotion = true), 0f)
        assertEquals(0f, tabDragStretch(0f, 16L, reducedMotion = false), 0f)
        assertEquals(0.07f, tabDragStretch(8f, 16L, reducedMotion = false), 0.0001f)
        assertEquals(0.07f, tabDragStretch(-8f, 16L, reducedMotion = false), 0.0001f)
        assertEquals(0.07f, tabDragStretch(0.5f, 0L, reducedMotion = false), 0.0001f)
        assertEquals(LiquidMotionTokens.JellyStretch, tabDragStretch(100f, 1L, reducedMotion = false), 0f)
    }
}
