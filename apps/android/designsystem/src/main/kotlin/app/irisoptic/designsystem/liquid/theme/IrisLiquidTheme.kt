package app.irisoptic.designsystem.liquid.theme

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

val LocalLiquidColors = compositionLocalOf { DarkLiquidColors }
val LocalLiquidGlassConfig = compositionLocalOf { LiquidGlassConfig() }
val LocalLiquidWindowSizeClass = compositionLocalOf { LiquidWindowSizeClass.Compact }
val LocalLiquidMetrics = compositionLocalOf { liquidMetricsFor(LiquidWindowSizeClass.Compact) }

object IrisLiquidTheme {
    val colors: LiquidColorTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidColors.current

    val config: LiquidGlassConfig
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidGlassConfig.current

    val windowSizeClass: LiquidWindowSizeClass
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidWindowSizeClass.current

    val metrics: LiquidMetrics
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidMetrics.current
}

@Composable
fun IrisLiquidTheme(
    config: LiquidGlassConfig = LiquidGlassConfig(),
    widthDp: Dp? = null,
    content: @Composable () -> Unit,
) {
    val colors = if (config.darkTheme) DarkLiquidColors else LightLiquidColors
    val configuration = LocalConfiguration.current
    val width = widthDp ?: configuration.screenWidthDp.dp
    val height = configuration.screenHeightDp.dp
    val windowSizeClass = liquidWindowSizeClassForWidth(width)
    val metrics = remember(width, height) { liquidMetricsFor(width, height) }
    val materialScheme = remember(colors) { colors.toMaterialColorScheme() }

    CompositionLocalProvider(
        LocalLiquidColors provides colors,
        LocalLiquidGlassConfig provides config,
        LocalLiquidWindowSizeClass provides windowSizeClass,
        LocalLiquidMetrics provides metrics,
        LocalContentColor provides colors.fg,
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content,
        )
    }
}

private fun LiquidColorTokens.toMaterialColorScheme(): ColorScheme = if (darkTheme) {
    darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accentSoft,
        onPrimaryContainer = fg,
        secondary = accent,
        onSecondary = Color.White,
        background = bg,
        onBackground = fg,
        surface = elevated,
        onSurface = fg,
        surfaceVariant = grouped,
        onSurfaceVariant = muted,
        outline = ctrlBorder,
        outlineVariant = hairline,
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accentSoft,
        onPrimaryContainer = fg,
        secondary = accent,
        onSecondary = Color.White,
        background = bg,
        onBackground = fg,
        surface = elevated,
        onSurface = fg,
        surfaceVariant = grouped,
        onSurfaceVariant = muted,
        outline = ctrlBorder,
        outlineVariant = hairline,
    )
}
