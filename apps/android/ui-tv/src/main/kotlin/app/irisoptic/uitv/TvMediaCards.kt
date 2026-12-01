package app.irisoptic.uitv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal fun tvFocusRingColor(isDark: Boolean): Color =
    if (isDark) Color.White else Color(0xFF007AFF)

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
    val isDark = palette == IrisDarkPalette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "posterScale",
    )
    val elevation by animateDpAsState(
        targetValue = if (focused) 16.dp else 0.dp,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "posterElevation",
    )
    val titleColor by animateColorAsState(
        targetValue = if (focused) palette.accent else palette.tx,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "posterTitleColor",
    )
    val seed = title.hashCode()

    Column(
        modifier = modifier
            .width(cardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .focusable()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
            shape = RoundedCornerShape(12.dp),
            color = tvArchivalToneColor(seed),
            border = if (focused) {
                BorderStroke(3.dp, tvFocusRingColor(isDark))
            } else {
                BorderStroke(1.dp, palette.line)
            },
            shadowElevation = elevation,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                IrisPosterImage(
                    url = posterUrl,
                    contentDescription = title,
                    fallbackTone = tvArchivalToneColor(seed),
                    fallbackTitle = title,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!badge.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = palette.bgSunk.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, palette.line),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.tx2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TvMediaPosterCard(
    card: FfiMediaCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 152.dp,
    subtitleOverride: String? = null,
    onFocused: (() -> Unit)? = null,
) {
    TvPosterCard(
        title = card.title,
        posterUrl = card.posterUrl,
        badge = card.remarks?.takeIf { it.isNotBlank() } ?: card.year,
        subtitle = subtitleOverride ?: listOfNotNull(
            card.year?.takeIf { it.isNotBlank() },
            card.remarks?.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { null },
        onClick = onClick,
        modifier = modifier,
        cardWidth = cardWidth,
        onFocused = onFocused,
    )
}

@Composable
fun TvWideContinueCard(
    record: FfiWatchHistoryRecord,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 264.dp,
    onFocused: (() -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    val isDark = palette == IrisDarkPalette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "continueScale",
    )
    val elevation by animateDpAsState(
        targetValue = if (focused) 16.dp else 0.dp,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "continueElevation",
    )
    val metaColor by animateColorAsState(
        targetValue = if (focused) palette.tx else palette.tx2,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "continueMetaColor",
    )
    val seed = record.title.hashCode()
    val progress = record.durationMs?.takeIf { it > 0UL }?.let { dur ->
        (record.positionMs.toFloat() / dur.toFloat()).coerceIn(0.04f, 1f)
    } ?: 0.15f

    Column(
        modifier = modifier
            .width(cardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .focusable()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            shape = RoundedCornerShape(12.dp),
            color = tvArchivalToneColor(seed),
            border = if (focused) {
                BorderStroke(3.dp, tvFocusRingColor(isDark))
            } else {
                BorderStroke(1.dp, palette.line)
            },
            shadowElevation = elevation,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                IrisPosterImage(
                    url = record.posterUrl,
                    contentDescription = record.title,
                    fallbackTone = tvArchivalToneColor(seed),
                    fallbackTitle = record.title,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.38f to Color.Transparent,
                                    1.0f to palette.bgSunk.copy(alpha = 0.90f),
                                ),
                            ),
                        ),
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = palette.bgSunk.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, palette.line),
                ) {
                    Text(
                        text = record.episodeName,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.tx,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(palette.fill3),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(palette.accent),
                        )
                    }
                }
            }
        }
        Text(
            text = "${record.episodeName} · ${record.mediaKey.siteKey}",
            style = MaterialTheme.typography.bodySmall,
            color = metaColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
