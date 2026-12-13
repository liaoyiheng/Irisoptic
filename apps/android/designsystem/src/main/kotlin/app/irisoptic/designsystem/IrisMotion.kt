package app.irisoptic.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable

val EaseCinema = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
val EaseLiquid = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
val EaseSpring = CubicBezierEasing(0.28f, 1.18f, 0.48f, 1f)

@Immutable
data class IrisMotionTokens(val reduced: Boolean) {
    val instantMs = if (reduced) 0 else 80
    val fastMs = if (reduced) 0 else 150
    val baseMs = if (reduced) 50 else 240
    val liquidMs = if (reduced) 60 else 340
    val ambientMs = if (reduced) 80 else 540

    fun <T> cinemaTween(durationMs: Int = baseMs) = tween<T>(durationMs, easing = EaseCinema)
    fun <T> liquidTween(durationMs: Int = liquidMs) = tween<T>(durationMs, easing = EaseLiquid)
    fun <T> springOrFast(durationMs: Int = liquidMs) = if (reduced) {
        tween<T>(durationMs.coerceAtMost(fastMs), easing = LinearOutSlowInEasing)
    } else {
        tween<T>(durationMs, easing = EaseSpring)
    }
}
