package app.irisoptic.designsystem.liquid.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.sqrt

/**
 * Tactile press scale targets aligned with `components.css` and `docs/14-mobile-interaction.md`.
 */
enum class TactilePressScale(val factor: Float) {
    Icon(0.90f),
    Pill(0.95f),
    Card(0.975f),
    Row(0.985f),
}

/**
 * Exact spring physics and transition durations ported from `lens.mjs`, `motion.mjs`, and `shared-flight.mjs`.
 *
 * Web prototype springs are specified as `[stiffness, damping]` with unit mass (`m = 1`),
 * converted to Compose `dampingRatio = damping / (2 * sqrt(stiffness))`.
 */
object LiquidMotionTokens {
    // --- Droplet lens 4-spring physics (lens.mjs) ---
    const val LensRestStiffness: Float = 520f
    const val LensRestDamping: Float = 40f

    const val LensDragStiffness: Float = 2500f
    const val LensDragDamping: Float = 94f

    const val LensLiftStiffness: Float = 1400f
    const val LensLiftDamping: Float = 46f

    const val LensDropStiffness: Float = 1400f
    const val LensDropDamping: Float = 52f

    const val LensJellyStiffness: Float = 650f
    const val LensJellyDamping: Float = 24f

    const val LensLiftDurationMs: Int = 230
    const val BarGrowScale: Float = 0.049f
    const val JellyStretch: Float = 0.18f
    const val JellyReach: Float = 1.2f
    const val JellyThin: Float = 0.55f

    // --- Page, sheet, panel, and shared-flight durations (motion.mjs / shared-flight.mjs) ---
    const val PushDurationMs: Int = 360
    const val SheetDurationMs: Int = 350
    const val PanelEnterMs: Int = 340
    const val PanelExitMs: Int = 260
    const val SharedFlightEnterMs: Int = 400
    const val SharedFlightReturnMs: Int = 340
    const val PressDurationMs: Int = 90

    const val SharedFlightDepart: Float = 0.08f
    const val SharedFlightArrive: Float = 0.82f

    val StandardEasing: Easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val SheetEasing: Easing = CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)

    fun dampingRatio(stiffness: Float, damping: Float): Float =
        damping / (2f * sqrt(stiffness))

    fun <T> lensRestSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio(LensRestStiffness, LensRestDamping),
        stiffness = LensRestStiffness,
        visibilityThreshold = visibilityThreshold,
    )

    fun <T> lensDragSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio(LensDragStiffness, LensDragDamping),
        stiffness = LensDragStiffness,
        visibilityThreshold = visibilityThreshold,
    )

    fun <T> lensLiftSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio(LensLiftStiffness, LensLiftDamping),
        stiffness = LensLiftStiffness,
        visibilityThreshold = visibilityThreshold,
    )

    fun <T> lensDropSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio(LensDropStiffness, LensDropDamping),
        stiffness = LensDropStiffness,
        visibilityThreshold = visibilityThreshold,
    )

    fun <T> lensJellySpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingRatio(LensJellyStiffness, LensJellyDamping),
        stiffness = LensJellyStiffness,
        visibilityThreshold = visibilityThreshold,
    )

    val LensRest: SpringSpec<Float> = lensRestSpring()
    val LensDrag: SpringSpec<Float> = lensDragSpring()
    val LensLift: SpringSpec<Float> = lensLiftSpring()
    val LensDrop: SpringSpec<Float> = lensDropSpring()
    val LensJelly: SpringSpec<Float> = lensJellySpring()
}
