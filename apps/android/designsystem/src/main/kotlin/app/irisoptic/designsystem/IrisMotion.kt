package app.irisoptic.designsystem

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.sqrt

/** Default timing curve for Iris transitions. */
val EaseApple = IrisMotionTokens.easeApple.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }

/** Finite animation presets shared by mobile and TV. */
object IrisMotion {
    /** Backdrop reveal duration aligned with `IrisMotionTokens.durBackdropRevealMs` (420 ms). */
    const val durBackdropRevealMs: Int = IrisMotionTokens.durBackdropRevealMs

    /** Apple easing with a duration in milliseconds, or an immediate update for reduced motion. */
    fun <T> tween(durationMillis: Int, reducedMotion: Boolean = false): TweenSpec<T> =
        tween(durationMillis = if (reducedMotion) 0 else durationMillis, easing = EaseApple)

    /** Button press and hover feedback. */
    fun <T> press(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durPressMs, reducedMotion)

    /** Menu and compact feedback entry. */
    fun <T> popover(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durPopoverMs, reducedMotion)

    /** List item entry and other short feedback. */
    fun <T> fast(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durFastMs, reducedMotion)

    /** Medium UI transition. */
    fun <T> medium(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durMediumMs, reducedMotion)

    /** Sheet entry. */
    fun <T> sheet(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durSheetMs, reducedMotion)

    /** Scrim and full-screen overlay fades. */
    fun <T> overlay(reducedMotion: Boolean = false) = tween<T>(IrisMotionTokens.durOverlayMs, reducedMotion)

    /** Backdrop cross-dissolve reveal. */
    fun <T> backdropReveal(reducedMotion: Boolean = false) = tween<T>(durBackdropRevealMs, reducedMotion)

    /** Shared selection pill position and size (stiffness 420, damping 34). */
    fun <T> springPill(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        irisSpring(IrisMotionTokens.springPillStiffness, IrisMotionTokens.springPillDamping, reducedMotion)

    /** Player panel motion (stiffness 360, damping 32). */
    fun <T> springPanel(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        irisSpring(IrisMotionTokens.springPanelStiffness, IrisMotionTokens.springPanelDamping, reducedMotion)

    /** Morphing liquid glass island expand/collapse spring (stiffness 380, damping 34). */
    fun <T> springMorph(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        irisSpring(IrisMotionTokens.springMorphStiffness, IrisMotionTokens.springMorphDamping, reducedMotion)

    /** Floating toast / pill notification spring (stiffness 420, damping 32). */
    fun <T> springToast(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        irisSpring(IrisMotionTokens.springToastStiffness, IrisMotionTokens.springToastDamping, reducedMotion)

    /** Player letterbox bar motion (stiffness 320, damping 34). */
    fun <T> springBars(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        irisSpring(IrisMotionTokens.springBarsStiffness, IrisMotionTokens.springBarsDamping, reducedMotion)

    private fun <T> irisSpring(stiffness: Int, damping: Int, reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else spring(
            dampingRatio = damping / (2f * sqrt(stiffness.toFloat())),
            stiffness = stiffness.toFloat(),
        )
}

/** CompositionLocal carrying the system reduced-motion preference provided once by [IrisTheme]. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Observes Android's animator-duration setting once at theme root. Returns true while its scale is zero. */
@Composable
internal fun rememberSystemReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val setting = Settings.Global.ANIMATOR_DURATION_SCALE
    var reduced by remember(resolver) {
        mutableStateOf(Settings.Global.getFloat(resolver, setting, 1f) == 0f)
    }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = Settings.Global.getFloat(resolver, setting, 1f) == 0f
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(setting), false, observer)
        observer.onChange(false)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

/** Reads the reduced-motion flag provided by [IrisTheme] without per-node IPC or observers. */
@Composable
@ReadOnlyComposable
fun rememberReducedMotion(): Boolean = LocalReducedMotion.current
