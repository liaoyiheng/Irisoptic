package app.irisoptic.featurestate

import app.irisoptic.corebridge.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceSearchStateTest {
    @Test
    fun siteTierFallsBackToKeyWhenSiteKeyIsMissingOrBlank() {
        val state = SourceSearchState(
            pack = obj("sites" to listOf(
                obj("key" to "manifest", "tier" to 1),
                obj("siteKey" to "", "key" to "blank", "tier" to 2),
                obj("siteKey" to "primary", "key" to "ignored", "tier" to 3),
            )),
            siteResults = listOf(obj("key" to "result", "tier" to 4), obj("siteKey" to "manifest")),
        )

        assertEquals(1, state.siteTier("manifest"))
        assertEquals(2, state.siteTier("blank"))
        assertEquals(3, state.siteTier("primary"))
        assertEquals(4, state.siteTier("result"))
        assertNull(state.siteTier("ignored"))
    }
}
