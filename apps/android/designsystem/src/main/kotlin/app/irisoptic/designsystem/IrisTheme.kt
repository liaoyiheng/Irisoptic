package app.irisoptic.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val LocalIrisThemeTokens = staticCompositionLocalOf { darkIrisTokens }
private val LocalIrisRealm = staticCompositionLocalOf { IrisRealm.DRAMA }
private val LocalIrisMotion = staticCompositionLocalOf { IrisMotionTokens(false) }

private val irisShapes = Shapes(
    small = RoundedCornerShape(IrisRadius.sm),
    medium = RoundedCornerShape(IrisRadius.md),
    large = RoundedCornerShape(IrisRadius.lg),
    extraLarge = RoundedCornerShape(IrisRadius.slab),
)
private val irisTypography = Typography().let { defaults ->
    Typography(
        headlineSmall = defaults.headlineSmall.copy(
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
        ),
        titleLarge = defaults.titleLarge.copy(
            fontSize = IrisFontSizes.title,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
        ),
        titleMedium = defaults.titleMedium.copy(
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
        ),
        bodyLarge = defaults.bodyLarge.copy(
            fontSize = IrisFontSizes.body,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = defaults.bodyMedium.copy(
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = defaults.labelLarge.copy(
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        labelMedium = defaults.labelMedium.copy(
            fontSize = IrisFontSizes.label,
            fontWeight = FontWeight.Medium,
        ),
    )
}

object IrisTheme {
    val tokens: IrisThemeTokens @Composable get() = LocalIrisThemeTokens.current
    val realm: IrisRealm @Composable get() = LocalIrisRealm.current
    val accent: IrisRealmAccent @Composable get() = tokens.accentFor(realm)
    val motion: IrisMotionTokens @Composable get() = LocalIrisMotion.current
    val isDark: Boolean @Composable get() = tokens.isDark
    val reducedMotion: Boolean @Composable get() = motion.reduced
}

@Composable
fun IrisTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    IrisTheme(darkTheme = darkTheme, realm = IrisRealm.DRAMA, content = content)
}

@Composable
fun IrisTheme(
    darkTheme: Boolean = true,
    realm: IrisRealm = IrisRealm.DRAMA,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) darkIrisTokens else lightIrisTokens
    val motion = remember(reducedMotion) { IrisMotionTokens(reducedMotion) }
    val scheme = remember(tokens, realm) {
        val defaults = if (darkTheme) darkColorScheme() else lightColorScheme()
        val accent = tokens.accentFor(realm)
        defaults.copy(
            primary = tokens.focusBg, onPrimary = tokens.focusInk,
            primaryContainer = accent.tint, onPrimaryContainer = accent.fg,
            secondary = accent.fg, onSecondary = tokens.canvas,
            secondaryContainer = accent.tint, onSecondaryContainer = accent.fg,
            tertiary = accent.fg, onTertiary = tokens.canvas,
            tertiaryContainer = accent.tint, onTertiaryContainer = accent.fg,
            surface = tokens.canvas, background = tokens.canvas,
            surfaceVariant = tokens.elevated, onSurfaceVariant = tokens.textSecondary,
            onSurface = tokens.textPrimary, onBackground = tokens.textPrimary,
            error = tokens.error, errorContainer = tokens.errorBg, onErrorContainer = tokens.error,
            outline = tokens.textMuted, surfaceTint = accent.solid,
        )
    }
    CompositionLocalProvider(
        LocalIrisThemeTokens provides tokens,
        LocalIrisRealm provides realm,
        LocalIrisMotion provides motion,
    ) {
        MaterialTheme(colorScheme = scheme, shapes = irisShapes, typography = irisTypography, content = content)
    }
}
