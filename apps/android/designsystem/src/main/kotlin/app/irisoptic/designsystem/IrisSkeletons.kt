package app.irisoptic.designsystem

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val LocalSkeletonPulse = compositionLocalOf<State<Float>?> { null }

@Composable
fun IrisSkeletonBox(modifier: Modifier = Modifier, cornerRadius: Dp = IrisRadius.md) {
    val neutral = IrisTheme.tokens.textPrimary
    val pulse = if (IrisTheme.reducedMotion) null else LocalSkeletonPulse.current ?: skeletonPulse()
    Box(modifier.drawBehind {
        drawRoundRect(
            color = neutral.copy(alpha = pulse?.value ?: 0.11f),
            cornerRadius = CornerRadius(cornerRadius.toPx()),
        )
    })
}

@Composable
fun IrisSkeletonPosterRow(
    count: Int = 4,
    cardWidth: Dp = 118.dp,
    aspectRatio: Float = 2f / 3f,
    horizontalPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
) = SkeletonGroup {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(IrisSpacing.small),
    ) {
        repeat(count) { SkeletonPoster(aspectRatio, Modifier.width(cardWidth)) }
    }
}

@Composable
fun IrisSkeletonPosterGridRow(
    columns: Int,
    aspectRatio: Float = 2f / 3f,
    modifier: Modifier = Modifier,
) = SkeletonGroup {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(columns) { SkeletonPoster(aspectRatio, Modifier.weight(1f)) }
    }
}

@Composable
fun IrisSkeletonWideGridRow(columns: Int, modifier: Modifier = Modifier) = SkeletonGroup {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(columns) { IrisSkeletonBox(Modifier.weight(1f).aspectRatio(16f / 9f)) }
    }
}

@Composable
fun IrisSkeletonLines(lines: Int = 3, modifier: Modifier = Modifier) = SkeletonGroup {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(lines) { index ->
            SkeletonText(if (index == lines - 1) 0.65f else 1f)
        }
    }
}

@Composable
fun IrisSkeletonAvatarRow(
    count: Int = 5,
    avatarSize: Dp = 62.dp,
    modifier: Modifier = Modifier,
) = SkeletonGroup {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(count) {
            Column(
                Modifier.width(avatarSize),
                verticalArrangement = Arrangement.spacedBy(IrisSpacing.small),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IrisSkeletonBox(Modifier.size(avatarSize), IrisRadius.pill)
                SkeletonText(0.7f)
            }
        }
    }
}

@Composable
fun IrisSkeletonChipRow(count: Int = 5, modifier: Modifier = Modifier) = SkeletonGroup {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(count) { IrisSkeletonBox(Modifier.size(width = 64.dp, height = 32.dp), IrisRadius.pill) }
    }
}

@Composable
fun IrisSkeletonCardRows(count: Int = 4, rowHeight: Dp = 64.dp, modifier: Modifier = Modifier) = SkeletonGroup {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        repeat(count) { IrisSkeletonBox(Modifier.fillMaxWidth().height(rowHeight)) }
    }
}

@Composable
private fun SkeletonPoster(aspectRatio: Float, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(IrisSpacing.small)) {
        IrisSkeletonBox(Modifier.fillMaxWidth().aspectRatio(aspectRatio))
        SkeletonText(0.85f)
        SkeletonText(0.55f)
    }
}

@Composable
private fun SkeletonText(fraction: Float) {
    IrisSkeletonBox(Modifier.fillMaxWidth(fraction).height(10.dp), IrisRadius.pill)
}

@Composable
private fun SkeletonGroup(content: @Composable () -> Unit) {
    val pulse = if (IrisTheme.reducedMotion) null else LocalSkeletonPulse.current ?: skeletonPulse()
    CompositionLocalProvider(LocalSkeletonPulse provides pulse, content = content)
}

@Composable
private fun skeletonPulse(): State<Float> {
    val transition = rememberInfiniteTransition(label = "Iris skeleton")
    return transition.animateFloat(
        initialValue = 0.07f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 950), RepeatMode.Reverse),
        label = "Skeleton opacity",
    )
}
