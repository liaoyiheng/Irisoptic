package app.irisoptic.uitv

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFocusScopeTest {
    @Test fun registeringAndUnregisteringTargetsInvalidatesSnapshotReads() {
        val scope = TvFocusScope("discover", TvFocusState(), preferred = null)
        val requester = FocusRequester()
        val key = "discover-result"
        Snapshot.withMutableSnapshot { scope.register("dock-home", FocusRequester()) }

        val changed = mutableSetOf<Any>()
        val observer = Snapshot.registerApplyObserver { writes, _ -> changed.addAll(writes) }
        try {
            val firstTargetReads = mutableSetOf<Any>()
            val hasTargetReads = mutableSetOf<Any>()
            Snapshot.observe(readObserver = { firstTargetReads.add(it) }, writeObserver = null) {
                assertNull(scope.firstTarget())
            }
            Snapshot.observe(readObserver = { hasTargetReads.add(it) }, writeObserver = null) {
                assertFalse(scope.hasTarget(key))
            }

            Snapshot.withMutableSnapshot { scope.register(key, requester) }
            assertTrue(firstTargetReads.any { it in changed })
            assertTrue(hasTargetReads.any { it in changed })
            assertEquals(key, scope.firstTarget())
            assertTrue(scope.hasTarget(key))

            changed.clear()
            Snapshot.withMutableSnapshot { scope.unregister(key, requester) }
            assertTrue(firstTargetReads.any { it in changed })
            assertTrue(hasTargetReads.any { it in changed })
            assertNull(scope.firstTarget())
            assertFalse(scope.hasTarget(key))
        } finally {
            observer.dispose()
        }
    }

    @Test fun onlyTheRegisteredRequesterCanUnregisterTheCurrentTarget() {
        val memory = TvFocusState<Any>()
        val scope = TvFocusScope("library", memory, preferred = null)
        val previous = FocusRequester()
        val current = FocusRequester()
        val key = "library-item"
        scope.register(key, previous)
        scope.register(key, current)
        scope.focused(key, railId = "works")

        scope.unregister(key, previous)
        assertTrue(scope.hasTarget(key))
        assertEquals(key, scope.current)
        assertEquals("works", scope.currentRailId)

        scope.unregister(key, current)
        assertFalse(scope.hasTarget(key))
        assertNull(scope.current)
        assertNull(scope.currentRailId)
        assertEquals(key, memory.rememberKey("library"))
    }
}
