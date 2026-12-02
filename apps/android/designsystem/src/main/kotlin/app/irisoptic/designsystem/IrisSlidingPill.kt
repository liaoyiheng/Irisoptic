package app.irisoptic.designsystem

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** A single spring-driven selection pill. Items are selectable by touch, keyboard, and TV D-pad. */
@Composable
fun <T> IrisSlidingPill(
    items: List<T>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pillColor: Color = IrisTheme.palette.priBg,
    selectedColor: Color = IrisTheme.palette.priTx,
    unselectedColor: Color = IrisTheme.palette.tx2,
    tvFocusRing: Boolean = false,
    itemContent: @Composable (item: T, selected: Boolean) -> Unit = { item, _ -> Text(item.toString()) },
) {
    val bounds = remember(items) { mutableStateMapOf<Int, Rect>() }
    val pill = Modifier.slidingIndicator(bounds[selectedIndex], pillColor)
    Row(
        modifier.then(pill).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val interactions = remember { MutableInteractionSource() }
            val selected = index == selectedIndex
            val ring = if (tvFocusRing) Modifier.irisTvFocusRing(interactions, CircleShape) else Modifier
            Box(
                Modifier.onGloballyPositioned {
                    val origin = it.positionInParent()
                    bounds[index] = Rect(origin, Size(it.size.width.toFloat(), it.size.height.toFloat()))
                },
            ) {
                Box(
                    Modifier.pressScale(interactions).then(ring).clip(CircleShape).selectable(
                        selected = selected,
                        interactionSource = interactions,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    ).padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    CompositionLocalProvider(LocalContentColor provides if (selected) selectedColor else unselectedColor) {
                        itemContent(item, selected)
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.slidingIndicator(target: Rect?, color: Color): Modifier {
    if (target == null) return this
    val spec = IrisMotion.springPill<Float>(rememberReducedMotion())
    val left by animateFloatAsState(target.left, spec, label = "Iris pill left")
    val top by animateFloatAsState(target.top, spec, label = "Iris pill top")
    val width by animateFloatAsState(target.width, spec, label = "Iris pill width")
    val height by animateFloatAsState(target.height, spec, label = "Iris pill height")
    val shadowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    }
    return drawBehind {
        if (width <= 0f || height <= 0f) return@drawBehind
        val cornerRadius = height / 2f
        if (Build.VERSION.SDK_INT >= 28) {
            shadowPaint.color = color.toArgb()
            shadowPaint.setShadowLayer(
                5.dp.toPx(),
                0f,
                1.5.dp.toPx(),
                Color.Black.copy(alpha = 0.16f).toArgb(),
            )
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRoundRect(
                    left,
                    top,
                    left + width,
                    top + height,
                    cornerRadius,
                    cornerRadius,
                    shadowPaint,
                )
            }
        } else {
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.10f),
                topLeft = Offset(left, top + 1.5.dp.toPx()),
                size = Size(width, height),
                cornerRadius = CornerRadius(cornerRadius),
            )
            drawRoundRect(color, Offset(left, top), Size(width, height), CornerRadius(cornerRadius))
        }
    }
}
