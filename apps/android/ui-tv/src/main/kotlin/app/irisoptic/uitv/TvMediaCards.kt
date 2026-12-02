package app.irisoptic.uitv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.cardImageZoom
import app.irisoptic.designsystem.cardLift
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import uniffi.iris_ffi.FfiWatchHistoryRecord

@Composable
fun TvPosterCard(
    title: String,
    badge: String?,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    posterUrl: String? = null,
    cardWidth: Dp = 152.dp,
    onFocused: (() -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    var focused by remember { mutableStateOf(false) }
    val seed = title.hashCode()
    val widthModifier = if (cardWidth != Dp.Unspecified) Modifier.width(cardWidth) else Modifier.fillMaxWidth()

    Column(
        modifier = modifier
            .then(widthModifier)
            .zIndex(if (focused) 1f else 0f)
            .cardLift(interactions, shape, lift = 5.dp, liftedScale = 1.03f, tvFocusRing = false)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .irisPrismFocusRing(focused = focused, shape = shape),
            shape = shape,
            color = tvArchivalToneColor(seed),
            border = if (focused) null else BorderStroke(1.dp, palette.line),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                IrisPosterImage(
                    url = posterUrl,
                    contentDescription = title,
                    fallbackTone = tvArchivalToneColor(seed),
                    fallbackTitle = title,
                    modifier = Modifier.fillMaxSize().cardImageZoom(interactions),
                )
                if (!badge.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.60f)),
                    ) {
                        Text(
                            text = badge,
                            style = IrisTypography.caption.copy(fontSize = 14.sp).tabularNums(),
                            color = Color.White.copy(alpha = 0.94f),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 104.dp).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = title,
            modifier = Modifier.padding(top = 8.dp),
            style = IrisTypography.label.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
            color = if (focused) palette.accent else palette.tx,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = IrisTypography.caption.copy(fontSize = 14.5.sp).tabularNums(),
                color = palette.tx3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun tvWatchProgress(record: FfiWatchHistoryRecord): Float? =
    record.durationMs?.takeIf { it > 0UL }?.let { duration ->
        (record.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun TvCinemaThumbnail(
    title: String,
    posterUrl: String?,
    badge: String?,
    progress: Float?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 320.dp,
    subtitle: String? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) { if (hovered) onFocused() }
    val active = selected || focused
    val reduced = rememberReducedMotion()
    val liftY by animateDpAsState(
        targetValue = if (active) (-6).dp else 0.dp,
        animationSpec = IrisMotion.press(reduced),
        label = "thumbnail lift",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else if (active) 1.02f else 1f,
        animationSpec = IrisMotion.tween(IrisMotionTokens.durProgressMs, reduced),
        label = "thumbnail scale",
    )
    val opacity by animateFloatAsState(
        targetValue = if (active) 1f else if (hovered) 0.95f else 0.72f,
        animationSpec = IrisMotion.tween(IrisMotionTokens.durProgressMs, reduced),
        label = "thumbnail opacity",
    )
    val shape = RoundedCornerShape(14.dp)
    val tone = tvArchivalToneColor(title.hashCode())

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                translationY = liftY.toPx()
                scaleX = scale
                scaleY = scale
                alpha = opacity
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .hoverable(interactions)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .irisPrismFocusRing(focused = active, shape = shape)
                .then(if (!active) Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), shape) else Modifier)
                .clip(shape)
                .background(tone),
        ) {
            IrisPosterImage(posterUrl, null, Modifier.matchParentSize(), fallbackTone = tone)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(80.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))),
                    ),
            )
            if (progress != null) {
                IrisPrismProgressBar(
                    progress = progress.coerceIn(0.03f, 1f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    height = 3.5.dp,
                    trackColor = Color.White.copy(alpha = 0.24f),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = IrisTypography.label.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = if (active) Color.White else Color.White.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badge.isNullOrBlank()) {
                Text(
                    text = badge,
                    modifier = Modifier.widthIn(max = 104.dp),
                    style = IrisTypography.caption.copy(fontSize = 14.5.sp).tabularNums(),
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
