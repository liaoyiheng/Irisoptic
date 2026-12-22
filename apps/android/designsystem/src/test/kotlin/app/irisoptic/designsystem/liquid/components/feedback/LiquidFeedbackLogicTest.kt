package app.irisoptic.designsystem.liquid.components.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidFeedbackLogicTest {

    @Test
    fun emptyAndErrorStateDefaultToRoundedCardContainerAndSupportOptOut() {
        val cardStyle = resolveStatusCardStyle(useCardContainer = true)
        assertTrue(cardStyle.useCardContainer)
        assertEquals(24f, cardStyle.cornerRadiusDp, 1e-4f)
        assertEquals(20f, cardStyle.horizontalPaddingDp, 1e-4f)
        assertEquals(28f, cardStyle.verticalPaddingDp, 1e-4f)
        assertTrue(cardStyle.hasBorder)

        val flatStyle = resolveStatusCardStyle(useCardContainer = false)
        assertFalse(flatStyle.useCardContainer)
        assertEquals(0f, flatStyle.cornerRadiusDp, 1e-4f)
        assertFalse(flatStyle.hasBorder)
    }

    @Test
    fun toastShowsToneIndicatorOnlyForErrorByDefault() {
        assertFalse(shouldShowToastToneIndicator(IrisToastTone.Info))
        assertFalse(shouldShowToastToneIndicator(IrisToastTone.Success))
        assertFalse(shouldShowToastToneIndicator(IrisToastTone.Warning))
        assertTrue(shouldShowToastToneIndicator(IrisToastTone.Error))
    }
}
