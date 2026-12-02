package app.irisoptic.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Optical Prism stage scrim presets matching `--veil-cinema-tv`, `--veil-hero-phone`,
 * `--veil-workspace`, and `--veil-hero-desktop` in `index.css`.
 */
enum class IrisStageVeilVariant { CinemaTv, CinemaPhone, Workspace, CinemaDesktop }

private val LightSeamlessBg = Color(0xFFF7F8FBL)
private val DarkSeamlessBg = Color(0xFF090A0EL)

/**
 * Full-bleed seamless cinema atmospheric scrim matching `index.css`.
 */
@Composable
fun IrisStageVeil(
    variant: IrisStageVeilVariant,
    modifier: Modifier = Modifier,
    dark: Boolean = IrisTheme.palette == IrisDarkPalette,
) {
    Box(modifier.fillMaxSize().irisStageVeil(variant, dark))
}

/** Paints the Optical Prism stage veil gradient layers behind the composable. */
@Composable
fun Modifier.irisStageVeil(
    variant: IrisStageVeilVariant,
    dark: Boolean = IrisTheme.palette == IrisDarkPalette,
): Modifier = irisStageVeil(variant = variant, palette = IrisTheme.palette, dark = dark)

/** Non-composable variant of [irisStageVeil] using an explicit [palette]. */
fun Modifier.irisStageVeil(
    variant: IrisStageVeilVariant,
    palette: IrisColorPalette,
    dark: Boolean,
): Modifier = drawBehind {
    if (size.width <= 0f || size.height <= 0f) return@drawBehind
    when (variant) {
        IrisStageVeilVariant.Workspace -> {
            val brush = if (dark) {
                Brush.verticalGradient(
                    0f to Color(0xDB090A0EL),
                    1f to Color(0xFA090A0EL),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0xE0F7F8FBL),
                    1f to Color(0xFAF7F8FBL),
                )
            }
            drawRect(brush)
        }

        IrisStageVeilVariant.CinemaTv -> {
            drawRect(
                Brush.horizontalGradient(
                    0f to Color(0xD108090EL),
                    0.46f to Color(0x5C08090EL),
                    1f to Color(0x0A08090EL),
                ),
            )
            if (dark) {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0xA308090EL),
                        0.24f to Color(0x1408090EL),
                        0.56f to Color(0x3808090EL),
                        0.88f to Color(0xF008090EL),
                        1f to DarkSeamlessBg,
                    ),
                )
            } else {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0xA308090EL),
                        0.24f to Color(0x1A08090EL),
                        0.56f to Color(0x3308090EL),
                        0.90f to Color(0xF008090EL),
                        1f to Color(0xFF08090CL),
                    ),
                )
            }
        }

        IrisStageVeilVariant.CinemaPhone -> {
            val brush = if (dark) {
                Brush.verticalGradient(
                    0f to Color(0xAD090A0EL),
                    0.30f to Color(0x1F090A0EL),
                    0.64f to Color(0x66090A0EL),
                    0.90f to Color(0xEB090A0EL),
                    1f to DarkSeamlessBg,
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x99080A10L),
                    0.30f to Color(0x24080A10L),
                    0.70f to Color(0x8A080A10L),
                    0.92f to Color(0xC7F7F8FBL),
                    1f to LightSeamlessBg,
                )
            }
            drawRect(brush)
        }

        IrisStageVeilVariant.CinemaDesktop -> {
            if (dark) {
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color(0xCC090A0EL),
                        0.45f to Color(0x4D090A0EL),
                        1f to Color(0x0A090A0EL),
                    ),
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0x9E090A0EL),
                        0.26f to Color(0x14090A0EL),
                        0.56f to Color(0x3D090A0EL),
                        0.86f to Color(0xE0090A0EL),
                        1f to DarkSeamlessBg,
                    ),
                )
            } else {
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color(0xC7080A10L),
                        0.44f to Color(0x5C080A10L),
                        1f to Color(0x0A080A10L),
                    ),
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0x8F080A10L),
                        0.26f to Color(0x1A080A10L),
                        0.68f to Color(0x6B080A10L),
                        0.91f to Color(0xB8F7F8FBL),
                        1f to LightSeamlessBg,
                    ),
                )
            }
        }
    }
}
