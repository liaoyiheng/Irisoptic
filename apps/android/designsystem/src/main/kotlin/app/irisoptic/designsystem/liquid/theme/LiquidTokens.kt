package app.irisoptic.designsystem.liquid.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride

/**
 * Dark / Light color tokens aligned 1:1 with `public/mobile/base.css`.
 */
@Immutable
data class LiquidColorTokens(
    val darkTheme: Boolean,
    val bg: Color,
    val grouped: Color,
    val elevated: Color,
    val hairline: Color,
    val fg: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val surface: Color,
    val ctrlBg: Color,
    val ctrlBorder: Color,
    val segThumb: Color,
    val tintedGradientStart: Color,
    val tintedGradientEnd: Color,
    val solidFallbackCard: Color,
    val specularHighlight: Color,
    val darkHudSurface: Color,
    val darkHudBorder: Color,
    val darkHudFg: Color,
)

val DarkLiquidColors = LiquidColorTokens(
    darkTheme = true,
    bg = Color(0xFF000000),
    grouped = Color(0xFF1C1C1E),
    elevated = Color(0xFF141416),
    hairline = Color(0x1AFFFFFF), // rgba(255,255,255,0.10)
    fg = Color(0xFFF5F5F7),
    muted = Color(0xFF98989D),
    accent = Color(0xFF0A84FF),
    accentSoft = Color(0x2E0A84FF), // rgba(10,132,255,0.18)
    surface = Color(0xAB232329), // rgba(35,35,41,0.67)
    ctrlBg = Color(0x17FFFFFF), // rgba(255,255,255,0.09)
    ctrlBorder = Color(0x1CFFFFFF), // rgba(255,255,255,0.11)
    segThumb = Color(0x2EFFFFFF), // rgba(255,255,255,0.18)
    tintedGradientStart = Color(0xDB202026), // rgba(32,32,38,0.86)
    tintedGradientEnd = Color(0xE616161C), // rgba(22,22,28,0.90)
    solidFallbackCard = Color(0xFF27272E),
    specularHighlight = Color(0xFFFFFFFF),
    darkHudSurface = Color(0xC7141418), // rgba(20,20,24,0.78)
    darkHudBorder = Color(0x29FFFFFF), // rgba(255,255,255,0.16)
    darkHudFg = Color(0xFFF5F5F7),
)

val LightLiquidColors = LiquidColorTokens(
    darkTheme = false,
    bg = Color(0xFFFFFFFF),
    grouped = Color(0xFFF2F2F7),
    elevated = Color(0xFFFFFFFF),
    hairline = Color(0x14000000), // rgba(0,0,0,0.08)
    fg = Color(0xFF1D1D1F),
    muted = Color(0xFF6E6E73),
    accent = Color(0xFF007AFF),
    accentSoft = Color(0x1F007AFF), // rgba(0,122,255,0.12)
    surface = Color(0xD1F2F2F7), // rgba(242,242,247,0.82)
    ctrlBg = Color(0x17767680), // rgba(118,118,128,0.09)
    ctrlBorder = Color(0x0F000000), // rgba(0,0,0,0.06)
    segThumb = Color(0xFFFFFFFF),
    tintedGradientStart = Color(0xDBFAFAFE), // rgba(250,250,254,0.86)
    tintedGradientEnd = Color(0xD1F2F3F8), // rgba(242,243,248,0.82)
    solidFallbackCard = Color(0xFFF2F2F7),
    specularHighlight = Color(0xFFFFFFFF),
    darkHudSurface = Color(0xCC141418), // rgba(20,20,24,0.80)
    darkHudBorder = Color(0x29FFFFFF),
    darkHudFg = Color(0xFFF5F5F7),
)

enum class LiquidGlassMode {
    Clear,
    Tinted,
}

@Immutable
data class LiquidGlassConfig(
    val darkTheme: Boolean = true,
    val glassTransparency: Float = 0.5f,
    val modeOverride: LiquidGlassMode? = null,
    val reducedMotion: Boolean = false,
    val reduceTransparency: Boolean = false,
    val renderTierOverride: LiquidRenderTierOverride = LiquidRenderTierOverride.Auto,
) {
    val clampedTransparency: Float
        get() = glassTransparency.coerceIn(0f, 1f)

    val effectiveMode: LiquidGlassMode
        get() = modeOverride ?: if (clampedTransparency <= TINTED_THRESHOLD) {
            LiquidGlassMode.Tinted
        } else {
            LiquidGlassMode.Clear
        }

    companion object {
        const val TINTED_THRESHOLD: Float = 0.30f
    }
}

@Immutable
data class LiquidGlassOpticsParams(
    val mode: LiquidGlassMode,
    val opacityScale: Float,
    val blurDp: Float,
    val saturation: Float,
    val brightness: Float,
    val tintedGradientStart: Color,
    val tintedGradientEnd: Color,
    val refractionEnabled: Boolean,
)

/**
 * Resolves optical parameters for Clear / Tinted Liquid Glass modes.
 * Clear preserves edge detail on controls. Sheets and tinted glass use stronger diffusion.
 */
fun resolveLiquidGlassOptics(
    config: LiquidGlassConfig,
    isSheet: Boolean = false,
): LiquidGlassOpticsParams {
    val t = config.clampedTransparency
    val mode = config.effectiveMode
    val colors = if (config.darkTheme) DarkLiquidColors else LightLiquidColors

    return when (mode) {
        LiquidGlassMode.Clear -> LiquidGlassOpticsParams(
            mode = LiquidGlassMode.Clear,
            opacityScale = 1.55f - 0.92f * t,
            blurDp = if (isSheet) 44f - 20f * t else 25f - 16f * t,
            saturation = if (config.darkTheme) 2.15f else 2.05f,
            brightness = if (config.darkTheme) 1.10f else 1.01f,
            tintedGradientStart = colors.tintedGradientStart,
            tintedGradientEnd = colors.tintedGradientEnd,
            refractionEnabled = !config.reduceTransparency,
        )

        LiquidGlassMode.Tinted -> LiquidGlassOpticsParams(
            mode = LiquidGlassMode.Tinted,
            opacityScale = 1f,
            blurDp = if (isSheet) 38f else 28f,
            saturation = if (config.darkTheme) 1.65f else 1.55f,
            brightness = if (config.darkTheme) 1f else 0.99f,
            tintedGradientStart = colors.tintedGradientStart,
            tintedGradientEnd = colors.tintedGradientEnd,
            refractionEnabled = false,
        )
    }
}
