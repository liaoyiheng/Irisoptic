package app.irisoptic.designsystem

import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val PrimaryCinemaInk = Color(0xFF0B0D14L)
private val FrostedCinemaInk = Color(0xFFF5F7FCL)

/** Visual presets for stage and player action buttons. */
enum class IrisCinemaButtonVariant {
    PrimaryWhite,
    CinemaGlass,
    SurfaceGlass,
    CircleGlass,
}

/**
 * Optical Prism cinema action button with tactile press scale (`0.97f`) and TV D-pad prism
 * focus ring (`1.03f` + `#9B7BFF`/`#5EE0EA` halo).
 */
@Composable
fun IrisCinemaButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: IrisCinemaButtonVariant = IrisCinemaButtonVariant.PrimaryWhite,
    enabled: Boolean = true,
    tvFocusRing: Boolean = true,
    shape: Shape = CircleShape,
    contentPadding: PaddingValues = defaultCinemaButtonPadding(variant),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()

    val materialModifier = when (variant) {
        IrisCinemaButtonVariant.PrimaryWhite -> Modifier
            .primaryCinemaHalo(
                shape = shape,
                violetRim = palette.prismStart,
                cyanGlow = palette.prismEnd,
            )
            .background(Color.White, shape)
            .border(1.dp, Color.White.copy(alpha = 0.92f), shape)

        IrisCinemaButtonVariant.CinemaGlass,
        IrisCinemaButtonVariant.CircleGlass -> Modifier
            .irisGlass(IrisGlassVariant.Cinema, shape)
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)

        IrisCinemaButtonVariant.SurfaceGlass -> Modifier.irisGlass(IrisGlassVariant.Surface, shape)
    }

    val contentColor = when (variant) {
        IrisCinemaButtonVariant.PrimaryWhite -> PrimaryCinemaInk
        IrisCinemaButtonVariant.CinemaGlass,
        IrisCinemaButtonVariant.CircleGlass -> FrostedCinemaInk
        IrisCinemaButtonVariant.SurfaceGlass -> palette.tx
    }

    val minSizeModifier = if (variant == IrisCinemaButtonVariant.CircleGlass) {
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
    } else {
        Modifier.defaultMinSize(minHeight = 44.dp)
    }

    val focusModifier = if (tvFocusRing && enabled) {
        Modifier.irisPrismFocusRing(
            focused = focused,
            shape = shape,
            isCta = variant == IrisCinemaButtonVariant.PrimaryWhite,
        )
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .then(minSizeModifier)
            .pressScale(
                interactionSource = interactions,
                hoverScale = 1.03f,
                focusScale = 1.03f,
                pressedScale = 0.97f,
            )
            .then(focusModifier)
            .then(materialModifier)
            .clip(shape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            LocalTextStyle provides IrisTypography.label.copy(color = contentColor),
        ) {
            content()
        }
    }
}

private fun defaultCinemaButtonPadding(variant: IrisCinemaButtonVariant): PaddingValues =
    when (variant) {
        IrisCinemaButtonVariant.PrimaryWhite -> PaddingValues(horizontal = 24.dp, vertical = 12.dp)
        IrisCinemaButtonVariant.CinemaGlass,
        IrisCinemaButtonVariant.SurfaceGlass -> PaddingValues(horizontal = 18.dp, vertical = 11.dp)
        IrisCinemaButtonVariant.CircleGlass -> PaddingValues(0.dp)
    }

private fun Modifier.primaryCinemaHalo(
    shape: Shape,
    violetRim: Color,
    cyanGlow: Color,
): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val rimWidth = 3.dp.toPx()
    val rimColor = violetRim.copy(alpha = 0.36f)
    val paints = if (Build.VERSION.SDK_INT >= 28) {
        listOf(
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.Black.copy(alpha = 0.55f).toArgb()
                setShadowLayer(15.dp.toPx(), 0f, 12.dp.toPx(), color)
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cyanGlow.copy(alpha = 0.34f).toArgb()
                setShadowLayer(9.dp.toPx(), 0f, 4.dp.toPx(), color)
            },
        )
    } else {
        emptyList()
    }
    onDrawWithContent {
        clipPath(path, ClipOp.Difference) {
            for (paint in paints) {
                drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), paint) }
            }
            drawPath(path, rimColor, style = Stroke(rimWidth))
        }
        drawContent()
    }
}
