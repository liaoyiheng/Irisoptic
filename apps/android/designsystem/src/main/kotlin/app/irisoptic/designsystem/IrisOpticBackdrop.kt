package app.irisoptic.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

/**
 * Cinema Atelier optical lens ambient backdrop shared across Mobile and TV.
 * Renders the top optical lens photography dissolved smoothly into [IrisColorPalette.bg].
 */
@Composable
fun IrisOpticBackdrop(
    darkMode: Boolean = IrisTheme.palette == IrisDarkPalette,
    accentTint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val backdropRes = if (darkMode) R.drawable.optic_bg_dark else R.drawable.optic_bg_light

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg),
    ) {
        Image(
            painter = painterResource(id = backdropRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            alpha = if (darkMode) 0.56f else 0.48f,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.68f)
                .align(Alignment.TopCenter),
        )

        if (accentTint != Color.Unspecified && accentTint.alpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.56f)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to accentTint.copy(alpha = if (darkMode) 0.22f else 0.14f),
                                0.52f to accentTint.copy(alpha = if (darkMode) 0.08f else 0.04f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                    ),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.bg.copy(alpha = if (darkMode) 0.16f else 0.10f),
                            0.36f to palette.bg.copy(alpha = if (darkMode) 0.50f else 0.42f),
                            0.62f to palette.bg.copy(alpha = 0.94f),
                            0.72f to palette.bg,
                            1.0f to palette.bg,
                        ),
                    ),
                ),
        )
    }
}
