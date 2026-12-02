package app.irisoptic.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush

val LocalIrisPalette = staticCompositionLocalOf { IrisDarkPalette }

private fun IrisColorPalette.toDarkColorScheme(): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = accentTx,
    primaryContainer = accentSoft,
    onPrimaryContainer = tx,
    secondary = priBg,
    onSecondary = priTx,
    background = bg,
    onBackground = tx,
    surface = bgElev,
    onSurface = tx,
    surfaceVariant = bgElev2,
    onSurfaceVariant = tx2,
    outline = line2,
    error = err,
)

private fun IrisColorPalette.toLightColorScheme(): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = accentTx,
    primaryContainer = accentSoft,
    onPrimaryContainer = tx,
    secondary = priBg,
    onSecondary = priTx,
    background = bg,
    onBackground = tx,
    surface = bgElev,
    onSurface = tx,
    surfaceVariant = bgElev2,
    onSurfaceVariant = tx2,
    outline = line2,
    error = err,
)

object IrisTheme {
    val palette: IrisColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalIrisPalette.current

    val prismBrush: Brush
        @Composable
        @ReadOnlyComposable
        get() = Brush.horizontalGradient(
            listOf(palette.prismStart, palette.prismMid, palette.prismEnd),
        )

    val prismSoftBrush: Brush
        @Composable
        @ReadOnlyComposable
        get() = Brush.linearGradient(
            listOf(
                palette.prismStart.copy(alpha = 0.28f),
                palette.prismMid.copy(alpha = 0.22f),
                palette.prismEnd.copy(alpha = 0.32f),
            ),
        )
}

@Composable
fun IrisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) IrisDarkPalette else IrisLightPalette
    val colorScheme = if (darkTheme) {
        palette.toDarkColorScheme()
    } else {
        palette.toLightColorScheme()
    }
    val reducedMotion = rememberSystemReducedMotion()
    CompositionLocalProvider(
        LocalIrisPalette provides palette,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = irisTypography(),
        ) {
            // Text() 未指定 style 时也继承原型字体。
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = IrisFontFamily),
                content = content,
            )
        }
    }
}
