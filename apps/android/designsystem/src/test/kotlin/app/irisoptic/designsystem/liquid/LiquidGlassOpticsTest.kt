package app.irisoptic.designsystem.liquid

import androidx.compose.ui.geometry.Size
import app.irisoptic.designsystem.liquid.optics.glassSampleScale
import app.irisoptic.designsystem.liquid.optics.glassShadows
import app.irisoptic.designsystem.liquid.optics.gradient135Endpoints
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.resolveStatusRenderPlan
import app.irisoptic.designsystem.liquid.optics.LIQUID_GLASS_AGSL_SOURCE
import app.irisoptic.designsystem.liquid.optics.LiquidBackdropController
import app.irisoptic.designsystem.liquid.optics.LiquidRenderCapability
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.designsystem.liquid.optics.LiquidSamplerRegistry
import app.irisoptic.designsystem.liquid.optics.backdropInvalidateIntervalNanos
import app.irisoptic.designsystem.liquid.optics.computeDownsampledBackdropSize
import app.irisoptic.designsystem.liquid.optics.resolveDarkClearGlassAlphas
import app.irisoptic.designsystem.liquid.optics.resolveLightClearGlassAlphas
import app.irisoptic.designsystem.liquid.optics.resolveLiquidRenderCapability
import app.irisoptic.designsystem.liquid.optics.scaleBlurRadiusForDownsample
import app.irisoptic.designsystem.liquid.optics.scaledBackdropOffset
import app.irisoptic.designsystem.liquid.optics.shouldRecordLiquidBackdrop
import app.irisoptic.designsystem.liquid.optics.shouldThrottleBackdropInvalidation
import app.irisoptic.designsystem.liquid.theme.LiquidGlassConfig
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.designsystem.liquid.theme.liquidMetricsFor
import app.irisoptic.designsystem.liquid.theme.liquidWindowSizeClassForWidth
import app.irisoptic.designsystem.liquid.theme.resolveLiquidGlassOptics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassOpticsTest {
    private val eps = 1e-4f

    @Test
    fun fullResolutionRimAndSampling() {
        val (start, end) = Size(1000f, 100f).gradient135Endpoints()
        assertEquals(550f, end.x - start.x, eps)
        assertEquals(end.x - start.x, end.y - start.y, eps)
        assertEquals(0.50f, glassSampleScale(false, 0.33f), eps)
        assertEquals(0.33f, glassSampleScale(true, 0.33f), eps)
        assertFalse(LIQUID_GLASS_AGSL_SOURCE.contains("specular"))
        assertTrue(LIQUID_GLASS_AGSL_SOURCE.contains("smoothstep(0.0, 1.0, d)"))
        assertTrue(LIQUID_GLASS_AGSL_SOURCE.contains("-n2d * slope * uChromaticAberration"))
    }

    @Test
    fun measuredSlotBoundsDriveTabletHitTesting() {
        val lens = app.irisoptic.designsystem.liquid.components.nav.DropletLensController()
        lens.bounds[0] = 0f to 56f
        lens.bounds[1] = 56f to 80f
        assertEquals(0, lens.slotAt(55f, 0f, 68f, 2))
        assertEquals(1, lens.slotAt(56f, 0f, 68f, 2))
        assertEquals(96f, lens.center(1, 0f, 68f), eps)
    }

    @Test
    fun dualPhysicalShadows() {
        val light = glassShadows(false)
        val dark = glassShadows(true)
        assertEquals(listOf(20f, 4f), light.map { it.blur })
        assertEquals(listOf(7f, 1.5f), light.map { it.dy })
        assertEquals(listOf(0.10f, 0.055f), light.map { it.alpha })
        assertEquals(listOf(24f, 6f), dark.map { it.blur })
        assertEquals(listOf(8f, 2f), dark.map { it.dy })
        assertEquals(listOf(0.46f, 0.28f), dark.map { it.alpha })
    }

    @Test
    fun transparencyThresholdSwitchesBetweenTintedAndClear() {
        val t0 = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = true, glassTransparency = 0.0f))
        assertEquals(LiquidGlassMode.Tinted, t0.mode)
        assertEquals(1.0f, t0.opacityScale, eps)
        assertEquals(28f, t0.blurDp, eps)
        assertEquals(1.65f, t0.saturation, eps)
        assertEquals(1f, t0.brightness, eps)
        assertFalse(t0.refractionEnabled)

        val t30 = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = true, glassTransparency = 0.30f))
        assertEquals(LiquidGlassMode.Tinted, t30.mode)
        assertEquals(28f, t30.blurDp, eps)
        assertEquals(38.0f, resolveLiquidGlassOptics(LiquidGlassConfig(glassTransparency = 0.30f), isSheet = true).blurDp, eps)

        val t31 = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = true, glassTransparency = 0.31f))
        assertEquals(LiquidGlassMode.Clear, t31.mode)
        assertEquals(1.55f - 0.92f * 0.31f, t31.opacityScale, eps)
        assertEquals(25f - 16f * 0.31f, t31.blurDp, eps)
        assertEquals(2.15f, t31.saturation, eps)
        assertEquals(1.10f, t31.brightness, eps)
        assertTrue(t31.refractionEnabled)

        val t50Light = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.50f))
        assertEquals(LiquidGlassMode.Clear, t50Light.mode)
        assertEquals(1.09f, t50Light.opacityScale, eps)
        assertEquals(17f, t50Light.blurDp, eps)
        assertEquals(2.05f, t50Light.saturation, eps)
        assertEquals(1.01f, t50Light.brightness, eps)

        val t100Sheet = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = true, glassTransparency = 1.0f), isSheet = true)
        assertEquals(LiquidGlassMode.Clear, t100Sheet.mode)
        assertEquals(0.63f, t100Sheet.opacityScale, eps)
        assertEquals(24f, t100Sheet.blurDp, eps)
        assertEquals(2.15f, t100Sheet.saturation, eps)
        val t50Sheet = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = true, glassTransparency = 0.50f), isSheet = true)
        assertEquals(34f, t50Sheet.blurDp, eps)
    }

    @Test
    fun windowSizeClassBreakpointsAndMetricsMatchSpec() {
        assertEquals(LiquidWindowSizeClass.Compact, liquidWindowSizeClassForWidth(390.dp))
        assertEquals(LiquidWindowSizeClass.Compact, liquidWindowSizeClassForWidth(759.dp))
        assertEquals(LiquidWindowSizeClass.Medium, liquidWindowSizeClassForWidth(760.dp))
        assertEquals(LiquidWindowSizeClass.Medium, liquidWindowSizeClassForWidth(820.dp))
        assertEquals(LiquidWindowSizeClass.Medium, liquidWindowSizeClassForWidth(959.dp))
        assertEquals(LiquidWindowSizeClass.Expanded, liquidWindowSizeClassForWidth(1024.dp))
        assertEquals(LiquidWindowSizeClass.Expanded, liquidWindowSizeClassForWidth(960.dp))

        val short = liquidMetricsFor(740.dp, 520.dp)
        assertEquals(true, short.isCompactHeightLandscape)
        assertEquals(28.dp, short.pageMargin)
        assertEquals(false, liquidMetricsFor(740.dp, 521.dp).isCompactHeightLandscape)
        assertEquals(true, liquidMetricsFor(760.dp, 1200.dp).isWideLayout)
        assertEquals(true, liquidMetricsFor(960.dp, 740.dp).isSideBySideExpanded)
        assertEquals(25.dp, liquidMetricsFor(760.dp, 520.dp).rowGap)
        val compact = liquidMetricsFor(LiquidWindowSizeClass.Compact)
        assertEquals(20.dp, compact.pageMargin)
        assertEquals(12.dp, compact.cardGap)
        assertEquals(22.dp, compact.rowGap)
        assertEquals(13.dp, compact.cardCornerRadius)
        assertEquals(46.dp, compact.primaryButtonHeight)
        assertEquals(44.dp, compact.minTouchTarget)

        val expanded = liquidMetricsFor(LiquidWindowSizeClass.Expanded)
        assertEquals(44.dp, expanded.pageMargin)
        assertEquals(15.dp, expanded.cardGap)
        assertEquals(15.dp, expanded.cardCornerRadius)
    }

    @Test
    fun renderCapabilityTiersDegradeByApiAndAccessibility() {
        assertEquals(
            LiquidRenderCapability.AgslRefraction,
            resolveLiquidRenderCapability(sdkInt = 35, reduceTransparency = false),
        )
        assertEquals(
            LiquidRenderCapability.AgslRefraction,
            resolveLiquidRenderCapability(sdkInt = 33, reduceTransparency = false),
        )
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(sdkInt = 32, reduceTransparency = false),
        )
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(sdkInt = 31, reduceTransparency = false),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(sdkInt = 29, reduceTransparency = false),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(sdkInt = 35, reduceTransparency = true),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(sdkInt = 35, reduceTransparency = false, systemHighContrast = true),
        )
    }

    @Test
    fun renderTierOverrideRespectsOverridesAndDeviceCeiling() {
        // API 35 supports all 4 override modes
        assertEquals(
            LiquidRenderCapability.AgslRefraction,
            resolveLiquidRenderCapability(35, false, renderTierOverride = LiquidRenderTierOverride.Auto),
        )
        assertEquals(
            LiquidRenderCapability.AgslRefraction,
            resolveLiquidRenderCapability(35, false, renderTierOverride = LiquidRenderTierOverride.Api33Agsl),
        )
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(35, false, renderTierOverride = LiquidRenderTierOverride.Api31Blur),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(35, false, renderTierOverride = LiquidRenderTierOverride.LegacyFallback),
        )

        // API 32 safely clamps Api33Agsl to NativeBlur
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(32, false, renderTierOverride = LiquidRenderTierOverride.Auto),
        )
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(32, false, renderTierOverride = LiquidRenderTierOverride.Api33Agsl),
        )
        assertEquals(
            LiquidRenderCapability.NativeBlur,
            resolveLiquidRenderCapability(32, false, renderTierOverride = LiquidRenderTierOverride.Api31Blur),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(32, false, renderTierOverride = LiquidRenderTierOverride.LegacyFallback),
        )

        // API 29 safely clamps all modes to SolidFallback
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(29, false, renderTierOverride = LiquidRenderTierOverride.Auto),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(29, false, renderTierOverride = LiquidRenderTierOverride.Api33Agsl),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(29, false, renderTierOverride = LiquidRenderTierOverride.Api31Blur),
        )
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(29, false, renderTierOverride = LiquidRenderTierOverride.LegacyFallback),
        )

        // Accessibility reduceTransparency always forces SolidFallback even when Api33Agsl is requested
        assertEquals(
            LiquidRenderCapability.SolidFallback,
            resolveLiquidRenderCapability(35, reduceTransparency = true, renderTierOverride = LiquidRenderTierOverride.Api33Agsl),
        )
    }

    @Test
    fun recordingRequiresEnabledSourceLiveSamplerAndHardwareEffects() {
        val agsl = LiquidRenderCapability.AgslRefraction
        assertFalse(shouldRecordLiquidBackdrop(true, 0, agsl))
        assertFalse(shouldRecordLiquidBackdrop(false, 1, agsl))
        assertFalse(shouldRecordLiquidBackdrop(true, 1, LiquidRenderCapability.SolidFallback))
        val legacy = resolveLiquidRenderCapability(35, false, renderTierOverride = LiquidRenderTierOverride.LegacyFallback)
        assertFalse(shouldRecordLiquidBackdrop(true, 1, legacy))
        assertFalse(shouldRecordLiquidBackdrop(true, 1, resolveLiquidRenderCapability(30, false)))
        assertTrue(shouldRecordLiquidBackdrop(true, 1, agsl))
        assertTrue(shouldRecordLiquidBackdrop(true, 2, LiquidRenderCapability.NativeBlur))
    }

    @Test
    fun samplerLifetimePairsAcrossMultipleSurfacesAndNeverUnderflows() {
        val registry = LiquidSamplerRegistry()
        assertEquals(0, registry.activeSamplerCount)
        registry.registerSampler()
        registry.registerSampler()
        assertEquals(2, registry.activeSamplerCount)
        registry.unregisterSampler()
        assertEquals(1, registry.activeSamplerCount)
        registry.unregisterSampler()
        registry.unregisterSampler()
        assertEquals(0, registry.activeSamplerCount)
    }

    @Test
    fun downsampleReducesAreaAndPreservesEffectiveClearBlur() {
        val scale = LiquidBackdropController().downsampleScale
        assertEquals(0.33f, scale, eps)
        val source = IntSize(1080, 2400)
        val target = computeDownsampledBackdropSize(source)
        assertEquals(IntSize(357, 792), target)
        val ratio = (source.width * source.height).toFloat() / (target.width * target.height)
        assertTrue(ratio in 9f..9.3f)
        assertEquals(IntSize(1, 1), computeDownsampledBackdropSize(IntSize.Zero))
        assertEquals(IntSize(1, 1), computeDownsampledBackdropSize(IntSize(1, 1)))
        assertEquals(source, computeDownsampledBackdropSize(source, 1f))
        assertEquals(23.76f, scaleBlurRadiusForDownsample(72f), eps)
        val clear = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.5f))
        assertEquals(17f, scaleBlurRadiusForDownsample(clear.blurDp) / scale, eps)
        val glaze = resolveLightClearGlassAlphas(clear.opacityScale, hasLiveBackdrop = true)
        assertEquals(0.48f, glaze.topAlpha, eps)
        assertEquals(0.40f, glaze.bottomAlpha, eps)
    }

    @Test
    fun adaptiveDarkOnLightRaisesClearGlassAlphaStopsToPrototypeCurve() {
        val defaultOptics = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.5f))
        val adaptive = resolveDarkClearGlassAlphas(defaultOptics.opacityScale, hasLiveBackdrop = true, adaptiveDark = true)
        assertEquals(0.54f, adaptive.topAlpha, eps)
        assertEquals(0.64f, adaptive.midAlpha, eps)
        assertEquals(0.58f, adaptive.bottomAlpha, eps)

        val standard = resolveDarkClearGlassAlphas(defaultOptics.opacityScale, hasLiveBackdrop = true, adaptiveDark = false)
        assertEquals(0.34f, standard.topAlpha, eps)
        assertEquals(0.40f, standard.midAlpha, eps)
        assertEquals(0.33f, standard.bottomAlpha, eps)
    }

    @Test
    fun sourceOffsetRoundTripsWindowOriginsWithoutStretching() {
        val host = Offset(91.5f, 32.25f)
        val surface = Offset(13.25f, 777.5f)
        val localPoint = Offset(251.75f, 99.25f)
        for (scale in listOf(0.125f, 0.33f, 1f)) {
            val offset = scaledBackdropOffset(surface, host, scale)
            val sampled = (surface + localPoint - host) * scale - offset
            assertEquals(localPoint.x, sampled.x / scale, eps)
            assertEquals(localPoint.y, sampled.y / scale, eps)
        }
    }

    @Test
    fun rapidScrollRelaxesRefreshBudgetAndSettlingRestoresIt() {
        val idle = backdropInvalidateIntervalNanos(false)
        val fast = backdropInvalidateIntervalNanos(true)
        assertEquals(8_000_000L, idle)
        assertTrue(fast in 16_000_000L..33_000_000L)
        assertTrue(shouldThrottleBackdropInvalidation(0L, idle, fast))
        assertFalse(shouldThrottleBackdropInvalidation(0L, idle, idle))
        assertFalse(shouldThrottleBackdropInvalidation(0L, fast, fast))
    }

    @Test
    fun shaderKeepsAllTouchLightingInTheGlazeLayer() {
        assertFalse(LIQUID_GLASS_AGSL_SOURCE.contains("uTouchPos"))
        assertFalse(LIQUID_GLASS_AGSL_SOURCE.contains("uTouchWeight"))
        assertFalse(LIQUID_GLASS_AGSL_SOURCE.contains("exp("))
    }

    @Test
    fun backdropInvalidationThrottleGuardsWithinMinimumFrameInterval() {
        val minInterval = 8_000_000L
        assertFalse(shouldThrottleBackdropInvalidation(lastNanos = Long.MIN_VALUE, nowNanos = 1_000L, minIntervalNanos = minInterval))
        assertTrue(shouldThrottleBackdropInvalidation(lastNanos = 10_000_000L, nowNanos = 17_999_999L, minIntervalNanos = minInterval))
        assertFalse(shouldThrottleBackdropInvalidation(lastNanos = 10_000_000L, nowNanos = 18_000_000L, minIntervalNanos = minInterval))
        assertFalse(shouldThrottleBackdropInvalidation(lastNanos = 10_000_000L, nowNanos = 25_000_000L, minIntervalNanos = minInterval))
        assertFalse(shouldThrottleBackdropInvalidation(lastNanos = 10_000_000L, nowNanos = 10_000_001L, minIntervalNanos = 0L))
    }

    @Test
    fun lightClearGlassAlphasRespondContinuouslyToTransparencySlider() {
        val lowTransOptics = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.2f))
        val midTransOptics = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.5f))
        val highTransOptics = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.9f))

        // At 0.2f mode is Tinted (opacityScale = 1f), while Clear range 0.35f..0.9f varies smoothly.
        val clearLowOptics = resolveLiquidGlassOptics(LiquidGlassConfig(darkTheme = false, glassTransparency = 0.35f))
        val aClearLow = resolveLightClearGlassAlphas(clearLowOptics.opacityScale, hasLiveBackdrop = true)
        val aMid = resolveLightClearGlassAlphas(midTransOptics.opacityScale, hasLiveBackdrop = true)
        val aHigh = resolveLightClearGlassAlphas(highTransOptics.opacityScale, hasLiveBackdrop = true)

        assertTrue(lowTransOptics.mode == LiquidGlassMode.Tinted)
        assertTrue(aClearLow.topAlpha > aMid.topAlpha)
        assertTrue(aMid.topAlpha > aHigh.topAlpha)
        assertTrue(aClearLow.bottomAlpha > aMid.bottomAlpha)
        assertTrue(aMid.bottomAlpha > aHigh.bottomAlpha)

        // Default 0.5f lands in crisp translucent band (~0.46f..0.58f), never locked at 0.72f..0.80f.
        assertTrue(aMid.topAlpha in 0.46f..0.60f)
        assertTrue(aMid.bottomAlpha in 0.38f..0.42f)
        assertTrue(aHigh.topAlpha < 0.45f)
        assertEquals(17f, midTransOptics.blurDp, eps)
    }

    @Test
    fun statusViewRenderPlanIsStrictlyMutuallyExclusiveAndOpaqueForNonContent() {
        StatusKind.entries.forEach { kind ->
            val plan = resolveStatusRenderPlan(kind)
            assertEquals(kind, plan.activeKind)
            val activeSlots = listOf(plan.showLoading, plan.showEmpty, plan.showError, plan.showContent).count { it }
            assertEquals(1, activeSlots)
            assertEquals(kind != StatusKind.Content, plan.requiresOpaqueBackground)
        }
    }
}
