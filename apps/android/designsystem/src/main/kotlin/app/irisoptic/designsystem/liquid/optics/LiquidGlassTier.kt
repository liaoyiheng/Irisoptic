package app.irisoptic.designsystem.liquid.optics

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassConfig

/**
 * Three-tier native Liquid Glass rendering capability:
 * - [AgslRefraction]: Android 13+ (API 33+) full AGSL SDF bezel refraction + blur chain.
 * - [NativeBlur]: Android 12–12L (API 31..32) hardware RenderEffect blur + specular rim.
 * - [SolidFallback]: Android <= 11 (API <= 30) or reduced-transparency / high-contrast mode.
 */
enum class LiquidRenderCapability {
    AgslRefraction,
    NativeBlur,
    SolidFallback,
}

/**
 * Runtime / debug rendering tier override:
 * - [Auto]: selects tier automatically from device SDK and accessibility flags.
 * - [Api33Agsl]: requests AGSL refraction, safely clamped to device max on API < 33.
 * - [Api31Blur]: requests hardware blur tier, safely clamped to [LiquidRenderCapability.SolidFallback] on API < 31.
 * - [LegacyFallback]: forces the API <= 30 fallback visual path even on API 33+ devices/emulators.
 */
enum class LiquidRenderTierOverride {
    Auto,
    Api33Agsl,
    Api31Blur,
    LegacyFallback,
}

/**
 * Pure capability resolver for unit tests and runtime selection.
 */
fun resolveLiquidRenderCapability(
    sdkInt: Int,
    reduceTransparency: Boolean,
    systemHighContrast: Boolean = false,
    renderTierOverride: LiquidRenderTierOverride = LiquidRenderTierOverride.Auto,
): LiquidRenderCapability {
    if (reduceTransparency || systemHighContrast) {
        return LiquidRenderCapability.SolidFallback
    }
    return when (renderTierOverride) {
        LiquidRenderTierOverride.Auto,
        LiquidRenderTierOverride.Api33Agsl,
        -> when {
            sdkInt >= Build.VERSION_CODES.TIRAMISU -> LiquidRenderCapability.AgslRefraction
            sdkInt >= Build.VERSION_CODES.S -> LiquidRenderCapability.NativeBlur
            else -> LiquidRenderCapability.SolidFallback
        }

        LiquidRenderTierOverride.Api31Blur -> when {
            sdkInt >= Build.VERSION_CODES.S -> LiquidRenderCapability.NativeBlur
            else -> LiquidRenderCapability.SolidFallback
        }

        LiquidRenderTierOverride.LegacyFallback -> LiquidRenderCapability.SolidFallback
    }
}

internal val LocalLiquidTransparencyRestricted = staticCompositionLocalOf<Boolean?> { null }

internal data class LiquidRenderPolicy(
    val capability: LiquidRenderCapability,
    val accessibilitySolid: Boolean,
)

@Composable
internal fun rememberLiquidRenderPolicy(
    config: LiquidGlassConfig = IrisLiquidTheme.config,
): LiquidRenderPolicy {
    val restricted = rememberIsSystemTransparencyRestricted()
    return remember(config.reduceTransparency, config.renderTierOverride, restricted) {
        LiquidRenderPolicy(
            capability = resolveLiquidRenderCapability(
                sdkInt = Build.VERSION.SDK_INT,
                reduceTransparency = config.reduceTransparency,
                systemHighContrast = restricted,
                renderTierOverride = config.renderTierOverride,
            ),
            accessibilitySolid = config.reduceTransparency || restricted,
        )
    }
}

/**
 * Resolves the active [LiquidRenderCapability] from device SDK level, app [config],
 * and system accessibility reduced-transparency / high-contrast settings.
 */
@Composable
fun rememberLiquidRenderCapability(
    config: LiquidGlassConfig = IrisLiquidTheme.config,
): LiquidRenderCapability = rememberLiquidRenderPolicy(config).capability

/**
 * Returns true when system-level reduced-transparency / high-contrast accessibility is active.
 */
@Composable
internal fun rememberIsSystemTransparencyRestricted(): Boolean {
    val inherited = LocalLiquidTransparencyRestricted.current
    if (inherited != null) return inherited
    val context = LocalContext.current
    return remember(context) { isSystemTransparencyRestricted(context) }
}

private fun isSystemTransparencyRestricted(context: Context): Boolean {
    val resolver = context.contentResolver ?: return false
    val highContrast = runCatching {
        Settings.Secure.getInt(resolver, "high_text_contrast_enabled", 0) == 1
    }.getOrDefault(false)
    val blursDisabled = runCatching {
        Settings.Global.getInt(resolver, "disable_window_blurs", 0) == 1
    }.getOrDefault(false)
    return highContrast || blursDisabled
}

/**
 * Coordinates backdrop capture and fast-scroll throttling to stay within 120Hz (8.3ms) frame budgets.
 * When [isFastScrolling] is true, touch highlight and high-frequency refraction redraws are paused.
 */
@Stable
class LiquidBackdropController(
    downsampleScale: Float = DefaultBackdropDownsampleScale,
) {
    val downsampleScale: Float = normalizeBackdropScale(downsampleScale)

    var isFastScrolling: Boolean by mutableStateOf(false)

    var backdropLayer: GraphicsLayer? by mutableStateOf(null)

    val shouldRenderTouchHighlight: Boolean
        get() = !isFastScrolling
}

val LocalLiquidBackdropController = staticCompositionLocalOf<LiquidBackdropController?> { null }

@Composable
fun rememberLiquidBackdropController(
    downsampleScale: Float = DefaultBackdropDownsampleScale,
): LiquidBackdropController = remember(downsampleScale) {
    LiquidBackdropController(downsampleScale = downsampleScale)
}
