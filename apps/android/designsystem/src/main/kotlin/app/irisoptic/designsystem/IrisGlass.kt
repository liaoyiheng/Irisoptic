package app.irisoptic.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Optical Prism glass materials. Cinema and PlayerDock always use obsidian cinema styling. */
enum class IrisGlassVariant { Surface, Strong, Cinema, Sheet, PlayerDock, PhoneLiquidDock }

private val DefaultGlassShape = RoundedCornerShape(IrisRadiusTokens.lg.dp)

/** Paints high-contrast translucent glass over the current layer. */
@Composable
fun Modifier.irisGlass(
    variant: IrisGlassVariant = IrisGlassVariant.Surface,
    shape: Shape = DefaultGlassShape,
): Modifier = glassMaterial(variant, shape)

/**
 * Draws [background] normally, then positions the glass panel with [glassModifier] and [alignment].
 */
@Composable
fun IrisGlassBackdrop(
    modifier: Modifier = Modifier,
    variant: IrisGlassVariant = IrisGlassVariant.Surface,
    shape: Shape = DefaultGlassShape,
    alignment: Alignment = Alignment.Center,
    glassModifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        Box(content = background)
        Box(Modifier.align(alignment)) {
            Box(glassModifier.glassMaterial(variant, shape), content = content)
        }
    }
}

private data class GlassMaterial(
    val topFill: Color,
    val bottomFill: Color,
    val border: Color,
    val topHighlight: Color,
)

private fun material(variant: IrisGlassVariant, palette: IrisColorPalette, dark: Boolean): GlassMaterial =
    when (variant) {
        IrisGlassVariant.Cinema -> GlassMaterial(
            topFill = Color(0xD612141EL),
            bottomFill = Color(0xE60B0D14L),
            border = IrisCinemaGlassTokens.border,
            topHighlight = IrisCinemaGlassTokens.rimTop,
        )

        IrisGlassVariant.Sheet -> GlassMaterial(
            topFill = if (dark) Color(0xF2141722L) else Color(0xF7FFFFFFL),
            bottomFill = palette.sheetBg,
            border = palette.sheetBorder,
            topHighlight = if (dark) Color(0x24FFFFFFL) else Color(0xE6FFFFFFL),
        )

        IrisGlassVariant.PlayerDock -> GlassMaterial(
            topFill = Color(0xE611131CL),
            bottomFill = Color(0xED0B0D14L),
            border = palette.playerDockBorder,
            topHighlight = Color(0x29FFFFFFL),
        )

        IrisGlassVariant.PhoneLiquidDock -> GlassMaterial(
            topFill = if (dark) Color(0xE0161926L) else Color(0xF2FFFFFFL),
            bottomFill = if (dark) Color(0xEB10121CL) else Color(0xE8F3F6FCL),
            border = if (dark) palette.phoneDockBorder else Color(0x2411131AL),
            topHighlight = if (dark) Color(0x38FFFFFFL) else Color(0xFFFFFFFFL),
        )

        IrisGlassVariant.Strong -> GlassMaterial(
            topFill = if (dark) Color(0xE6181B28L) else Color(0xF5FFFFFFL),
            bottomFill = if (dark) Color(0xF010121AL) else Color(0xEBFAFBFFL),
            border = if (dark) Color(0x2EFFFFFFL) else Color(0x2411131AL),
            topHighlight = if (dark) palette.glassRimTop else Color(0xFFFFFFFFL),
        )

        IrisGlassVariant.Surface -> GlassMaterial(
            topFill = if (dark) Color(0xD1191D2AL) else Color(0xEBFFFFFFL),
            bottomFill = if (dark) Color(0xE011131CL) else Color(0xE0F4F6FBL),
            border = if (dark) palette.glassBorder else Color(0x1F11131AL),
            topHighlight = if (dark) palette.glassRimTop else Color(0xF2FFFFFFL),
        )
    }

@Composable
private fun Modifier.glassMaterial(variant: IrisGlassVariant, shape: Shape): Modifier {
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val colors = remember(variant, palette, dark) { material(variant, palette, dark) }
    val fillBrush = remember(colors) {
        Brush.verticalGradient(listOf(colors.topFill, colors.bottomFill))
    }
    return this
        .clip(shape)
        .background(fillBrush, shape)
        .drawWithCache {
            val stroke = 1.dp.toPx()
            val y = stroke * 1.25f
            onDrawBehind {
                drawLine(
                    color = colors.topHighlight,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = stroke,
                )
            }
        }
        .border(1.dp, colors.border, shape)
}
