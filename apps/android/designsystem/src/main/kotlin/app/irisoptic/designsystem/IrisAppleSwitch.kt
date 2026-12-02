package app.irisoptic.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Dimensions matching prototype Phone (`48×28`) and TV (`56×32`) liquid capsule switches. */
enum class IrisAppleSwitchSize(
    val width: Dp,
    val height: Dp,
    val thumbSize: Dp,
    val inset: Dp,
) {
    Compact(width = 48.dp, height = 28.dp, thumbSize = 24.dp, inset = 2.dp),
    Tv(width = 56.dp, height = 32.dp, thumbSize = 24.dp, inset = 4.dp),
}

/**
 * Apple-style liquid capsule switch with spring thumb travel, smooth track color transition,
 * and optional TV D-pad white focus ring.
 */
@Composable
fun IrisAppleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    size: IrisAppleSwitchSize = IrisAppleSwitchSize.Compact,
    enabled: Boolean = true,
    tvFocusRing: Boolean = size == IrisAppleSwitchSize.Tv,
    contentDescription: String? = null,
) {
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val reduced = rememberReducedMotion()
    val interactions = remember { MutableInteractionSource() }

    val uncheckedTrack = if (dark) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.15f)
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.ok else uncheckedTrack,
        animationSpec = IrisMotion.fast(reduced),
        label = "Iris switch track",
    )

    val travel = size.width - size.thumbSize - size.inset * 2
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) travel else 0.dp,
        animationSpec = IrisMotion.springPill(reduced),
        label = "Iris switch thumb",
    )

    val focusModifier = if (tvFocusRing) Modifier.irisTvFocusRing(interactions, CircleShape) else Modifier
    val semanticModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(semanticModifier)
            .pressScale(interactions, hoverScale = 1.03f, pressedScale = 0.95f)
            .then(focusModifier)
            .size(width = size.width, height = size.height)
            .clip(CircleShape)
            .background(trackColor)
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactions,
                indication = null,
                onValueChange = onCheckedChange,
            )
            .padding(size.inset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(size.thumbSize)
                .shadow(elevation = 2.dp, shape = CircleShape, clip = false)
                .background(Color.White, CircleShape),
        )
    }
}
