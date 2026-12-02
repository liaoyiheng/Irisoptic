package app.irisoptic.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * 1:1 Compose implementation of `AvantGardePlayer.tsx`'s Morphing Liquid Glass Island.
 *
 * Uses a single continuous `.cinema-glass` container anchored at the bottom so that opening
 * [drawerContent] expands the capsule smoothly upward in-place with `IrisMotion.springMorph`.
 */
@Composable
fun IrisMorphIsland(
    expanded: Boolean,
    barContent: @Composable () -> Unit,
    drawerContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    drawerKey: Any? = expanded,
    maxDrawerHeight: Dp = 300.dp,
    shape: Shape = RoundedCornerShape(IrisRadiusTokens.dock.dp),
) {
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    val slideOffsetPx = with(density) { 12.dp.roundToPx() }
    val sizeSpec = IrisMotion.springMorph<IntSize>(reduced)

    Box(
        modifier = modifier
            .irisGlass(IrisGlassVariant.Cinema, shape)
            .clip(shape)
            .animateContentSize(
                animationSpec = sizeSpec,
                alignment = Alignment.BottomCenter,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(IrisMotion.medium(reduced)) +
                        slideInVertically(IrisMotion.springMorph(reduced)) { slideOffsetPx },
                    exit = fadeOut(IrisMotion.tween(110, reduced)) +
                        shrinkVertically(IrisMotion.springMorph(reduced), shrinkTowards = Alignment.Bottom),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxDrawerHeight),
                        ) {
                            AnimatedContent(
                                targetState = drawerKey,
                                transitionSpec = {
                                    fadeIn(IrisMotion.fast(reduced)) togetherWith
                                        fadeOut(IrisMotion.popover(reduced))
                                },
                                label = "Iris morph island drawer content",
                            ) { _ ->
                                drawerContent()
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.12f)),
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    barContent()
                }
            }
        }
    }
}
