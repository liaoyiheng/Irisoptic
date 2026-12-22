package app.irisoptic.player.danmaku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuLaneOccupancyTest {
    @Test
    fun reusesSpansAcrossFramesAndLaneCountChanges() {
        val occupancy = DanmakuLaneOccupancy()
        for (lanes in listOf(3, 1, 3)) {
            occupancy.reset(lanes)
            for (index in 0 until 70) {
                val left = index * 10f
                assertTrue(occupancy.tryOccupy(0, left, left + 10f))
            }
            assertFalse(occupancy.tryOccupy(0, 5f, 15f))
            assertFalse(occupancy.tryOccupy(0, 695f, 705f))
            if (lanes > 1) assertTrue(occupancy.tryOccupy(2, 5f, 15f))
        }
    }

    @Test
    fun visitsEqualTimestampsInOrderAndOmitsExpiredOrFutureComments() {
        val comments = listOf(
            DanmakuComment(1_000, DanmakuMode.SCROLL, "first"),
            DanmakuComment(1_000, DanmakuMode.TOP, "expired"),
            DanmakuComment(1_000, DanmakuMode.SCROLL, "second"),
            DanmakuComment(5_001, DanmakuMode.BOTTOM, "future"),
        )
        val state = DanmakuState.empty(10).replace(10, comments)
        val visible = mutableListOf<Int>()
        state.forEachVisible(10, 5_000, 1f) { visible.add(it.index) }
        assertEquals(listOf(0, 2), visible)
    }
}
