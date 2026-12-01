package app.irisoptic.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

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
    CompositionLocalProvider(LocalIrisPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
