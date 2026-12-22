package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiquidControlsLogicTest {

    @Test
    fun normalizeSliderFractionHandlesStandardCustomClampedAndInvalidInputs() {
        assertEquals(0f, normalizeSliderFraction(0f, 0f..1f), 1e-5f)
        assertEquals(0.5f, normalizeSliderFraction(0.5f, 0f..1f), 1e-5f)
        assertEquals(1f, normalizeSliderFraction(1f, 0f..1f), 1e-5f)

        // Custom range & negative range
        assertEquals(0.5f, normalizeSliderFraction(0.6f, 0.2f..1.0f), 1e-5f)
        assertEquals(0.25f, normalizeSliderFraction(-5f, -10f..10f), 1e-5f)

        // Out-of-bounds clamping
        assertEquals(0f, normalizeSliderFraction(-2f, 0f..1f), 1e-5f)
        assertEquals(1f, normalizeSliderFraction(3.5f, 0f..1f), 1e-5f)

        // Degenerate or non-finite inputs
        assertEquals(0f, normalizeSliderFraction(5f, 5f..5f), 1e-5f)
        assertEquals(0f, normalizeSliderFraction(Float.NaN, 0f..1f), 1e-5f)
        assertEquals(0f, normalizeSliderFraction(Float.POSITIVE_INFINITY, 0f..1f), 1e-5f)
        assertEquals(0f, normalizeSliderFraction(Float.NEGATIVE_INFINITY, 0f..1f), 1e-5f)
    }

    @Test
    fun snapSliderValueHandlesContinuousAndDiscreteSteps() {
        // Continuous (steps = 0)
        assertEquals(0.35f, snapSliderValue(0.35f, 0f..1f, steps = 0), 1e-5f)
        assertEquals(60f, snapSliderValue(0.6f, 0f..100f, steps = 0), 1e-5f)

        // Discrete steps = 1 => 2 segments => {0.0, 0.5, 1.0}
        assertEquals(0f, snapSliderValue(0.2f, 0f..1f, steps = 1), 1e-5f)
        assertEquals(0.5f, snapSliderValue(0.49f, 0f..1f, steps = 1), 1e-5f)
        assertEquals(1f, snapSliderValue(0.8f, 0f..1f, steps = 1), 1e-5f)

        // Discrete steps = 3 => 4 segments => {0, 25, 50, 75, 100}
        assertEquals(25f, snapSliderValue(0.22f, 0f..100f, steps = 3), 1e-5f)
        assertEquals(75f, snapSliderValue(0.74f, 0f..100f, steps = 3), 1e-5f)

        // Out-of-bounds, negative steps, NaN & degenerate range
        assertEquals(0f, snapSliderValue(-0.5f, 0f..10f, steps = 4), 1e-5f)
        assertEquals(10f, snapSliderValue(1.5f, 0f..10f, steps = 4), 1e-5f)
        assertEquals(0f, snapSliderValue(Float.NaN, 0f..10f, steps = 2), 1e-5f)
        assertEquals(0f, snapSliderValue(Float.POSITIVE_INFINITY, 0f..10f, steps = 2), 1e-5f)
        assertEquals(4f, snapSliderValue(0.4f, 0f..10f, steps = -3), 1e-5f)
        assertEquals(2f, snapSliderValue(0.5f, 2f..2f, steps = 2), 1e-5f)
    }

    @Test
    fun coerceProgressFractionClampsAndSanitizesNonFiniteValues() {
        assertEquals(0f, coerceProgressFraction(0f), 1e-5f)
        assertEquals(0.42f, coerceProgressFraction(0.42f), 1e-5f)
        assertEquals(1f, coerceProgressFraction(1f), 1e-5f)
        assertEquals(0f, coerceProgressFraction(-0.1f), 1e-5f)
        assertEquals(1f, coerceProgressFraction(1.75f), 1e-5f)
        assertEquals(0f, coerceProgressFraction(Float.NaN), 1e-5f)
        assertEquals(0f, coerceProgressFraction(Float.POSITIVE_INFINITY), 1e-5f)
        assertEquals(0f, coerceProgressFraction(Float.NEGATIVE_INFINITY), 1e-5f)
    }

    @Test
    fun dropdownItemFilteringAndSelectionResolutionWorkAsExpected() {
        val items = listOf(
            LiquidDropdownItem(id = "all", label = "全部"),
            LiquidDropdownItem(id = "hd", label = "高清", enabled = false),
            LiquidDropdownItem(id = "delete", label = "删除", isDestructive = true),
        )

        val selectable = filterSelectableDropdownItems(items)
        assertEquals(listOf("all", "delete"), selectable.map { it.id })

        val selected = resolveSelectedDropdownItem(items, "delete")
        assertEquals("delete", selected?.id)
        assertEquals(true, selected?.isDestructive)

        assertNull(resolveSelectedDropdownItem(items, null))
        assertNull(resolveSelectedDropdownItem(items, "missing"))
    }

    @Test
    fun confirmDialogMaxWidthClampsBetween390And440Dp() {
        assertEquals(390.dp, resolveConfirmDialogMaxWidth(360.dp))
        assertEquals(390.dp, resolveConfirmDialogMaxWidth(390.dp))
        assertEquals(410.dp, resolveConfirmDialogMaxWidth(410.dp))
        assertEquals(440.dp, resolveConfirmDialogMaxWidth(440.dp))
        assertEquals(440.dp, resolveConfirmDialogMaxWidth(520.dp))
    }
}
