package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.roundToInt

internal object MobilePlayerMotion {
    const val hudTopMs = 220
    const val vignetteMs = 400
    const val levelFillMs = 100
    const val flashHoldMs = 780L
    const val levelHoldMs = 1_300L
}

internal data class PlayerFlash(val label: String, val icon: ImageVector, val direction: Int = 0)

@Composable
internal fun BoxScope.MobilePlayerScenery(controlsVisible: Boolean, cinema: Boolean, ambientHue: Color) {
    val reduced = rememberReducedMotion()
    val hue by animateColorAsState(ambientHue, IrisMotion.tween(IrisMotionTokens.durAmbientMs, reduced), label = "Ambient hue")
    val vignette by animateFloatAsState(if (controlsVisible) 1f else .2f, IrisMotion.tween(MobilePlayerMotion.vignetteMs, reduced), label = "HUD vignette")
    val bars by animateFloatAsState(if (cinema) .14f else 0f, IrisMotion.springBars(reduced), label = "Cinema bars")
    Box(Modifier.matchParentSize().drawWithCache {
        val glow = Brush.radialGradient(
            0f to Color.Transparent,
            .44f to Color.Transparent,
            .78f to hue.copy(alpha = .12f),
            1f to hue.copy(alpha = .24f),
            radius = size.maxDimension * .62f,
        )
        onDrawBehind { drawRect(glow) }
    })
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(bars.coerceIn(0f, 1f)).background(Color.Black))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(bars.coerceIn(0f, 1f)).background(Color.Black))
    Box(Modifier.matchParentSize().graphicsLayer { alpha = vignette }.background(
        Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .58f),
            .22f to Color.Transparent,
            .66f to Color.Transparent,
            1f to Color.Black.copy(alpha = .76f),
        ),
    ))
}

@Composable
internal fun MobilePlayerFlash(visible: Boolean, flash: PlayerFlash?, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val distance = with(LocalDensity.current) { (12.dp * (flash?.direction ?: 0)).roundToPx() }
    AnimatedVisibility(
        visible,
        modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + scaleIn(IrisMotion.fast(reduced), initialScale = .88f) +
            slideInHorizontally(IrisMotion.fast(reduced)) { distance },
        exit = fadeOut(IrisMotion.fast(reduced)) + scaleOut(IrisMotion.fast(reduced), targetScale = 1.06f) +
            slideOutHorizontally(IrisMotion.fast(reduced)) { distance },
    ) {
        flash?.let { PlayerNotice(it.label, it.icon) }
    }
}

@Composable
internal fun MobilePlayerScrubOverlay(
    targetMs: Long?,
    deltaMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val lastTarget = remember { mutableStateOf(0L) }
    val lastDelta = remember { mutableStateOf(0L) }
    SideEffect {
        if (targetMs != null) {
            lastTarget.value = targetMs
            lastDelta.value = deltaMs
        }
    }
    AnimatedVisibility(
        visible = targetMs != null,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + scaleIn(IrisMotion.fast(reduced), initialScale = .92f),
        exit = fadeOut(IrisMotion.fast(reduced)) + scaleOut(IrisMotion.fast(reduced), targetScale = .96f),
    ) {
        val displayTarget = targetMs ?: lastTarget.value
        val displayDelta = if (targetMs != null) deltaMs else lastDelta.value
        val deltaSec = (displayDelta / 1000L)
        val deltaLabel = when {
            deltaSec > 0L -> "+${deltaSec}s"
            deltaSec < 0L -> "-${abs(deltaSec)}s"
            else -> "0s"
        }
        val icon = if (displayDelta >= 0L) Icons.Rounded.FastForward else Icons.Rounded.FastRewind
        val palette = IrisTheme.palette
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .irisGlass(IrisGlassVariant.PlayerDock, shape)
                .border(1.dp, palette.playerDockBorder, shape)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = CinemaAccent)
                Text(
                    text = deltaLabel,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = TabularNums,
                )
            }
            val totalLabel = if (durationMs > 0L) " / ${formatTimeMs(durationMs)}" else ""
            Text(
                text = "${formatTimeMs(displayTarget)}$totalLabel",
                color = Color.White.copy(alpha = .85f),
                fontSize = 13.sp,
                style = TabularNums,
            )
        }
    }
}

@Composable
internal fun MobilePlayerPillar(edge: PlayerEdge, shown: Boolean, level: Float, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val distance = with(LocalDensity.current) { (-12).dp.roundToPx() }
    val fill by animateFloatAsState(level, IrisMotion.tween(MobilePlayerMotion.levelFillMs, reduced), label = "Level pillar")
    val lastEdge = remember { mutableStateOf(edge) }
    SideEffect { if (shown) lastEdge.value = edge }
    val activeEdge = if (shown) edge else lastEdge.value
    AnimatedVisibility(
        shown,
        modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { distance },
        exit = fadeOut(IrisMotion.fast(reduced)) + slideOutVertically(IrisMotion.fast(reduced)) { distance },
    ) {
        Row(
            Modifier
                .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
                .border(1.dp, palette.playerDockBorder, CircleShape)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val icon = when {
                activeEdge == PlayerEdge.Brightness -> Icons.Rounded.Brightness6
                level <= 0.01f -> Icons.AutoMirrored.Rounded.VolumeOff
                else -> Icons.AutoMirrored.Rounded.VolumeUp
            }
            Icon(icon, if (activeEdge == PlayerEdge.Brightness) "亮度" else "音量", Modifier.size(16.dp), CinemaAccent)
            Box(Modifier.width(112.dp).height(5.dp).background(Color.White.copy(alpha = .2f), CircleShape)) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth(fill.coerceIn(0f, 1f))
                        .background(
                            Brush.horizontalGradient(listOf(palette.prismStart, palette.prismMid, palette.prismEnd)),
                            CircleShape,
                        ),
                )
            }
            Text(
                text = "${(level * 100).roundToInt()}%",
                style = TabularNums,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun MobilePlayerSpeedCapsule(visible: Boolean, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val distance = with(LocalDensity.current) { (-12).dp.roundToPx() }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { distance },
        exit = fadeOut(IrisMotion.fast(reduced)) + slideOutVertically(IrisMotion.fast(reduced)) { distance },
    ) {
        Row(
            Modifier
                .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
                .border(1.dp, palette.playerDockBorder, CircleShape)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(15.dp), tint = CinemaAccent)
            Text(
                text = "2.0× 倍速播放中",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                style = TabularNums,
            )
        }
    }
}

@Composable
internal fun MobilePlayerCastBanner(
    deviceName: String?,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val offset = with(LocalDensity.current) { (-12).dp.roundToPx() }
    val lastDevice = remember { mutableStateOf(deviceName.orEmpty()) }
    SideEffect { if (deviceName != null) lastDevice.value = deviceName }
    AnimatedVisibility(
        visible = deviceName != null,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { offset },
        exit = fadeOut(IrisMotion.fast(reduced)) + slideOutVertically(IrisMotion.fast(reduced)) { offset },
    ) {
        Row(
            modifier = Modifier
                .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
                .border(1.dp, palette.playerDockBorder, CircleShape)
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Cast, contentDescription = null, modifier = Modifier.size(15.dp), tint = CinemaAccent)
            Text(
                text = "已投屏至 ${deviceName ?: lastDevice.value}",
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "断开",
                color = CinemaError,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = .12f))
                    .clickable(onClick = onDisconnect)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
internal fun MobilePlayerNotice(message: String?, icon: ImageVector, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val offset = with(LocalDensity.current) { (-12).dp.roundToPx() }
    AnimatedVisibility(
        message != null,
        modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { offset },
        exit = fadeOut(IrisMotion.fast(reduced)) + slideOutVertically(IrisMotion.fast(reduced)) { offset },
    ) {
        val last = remember { mutableStateOf(message.orEmpty() to icon) }
        SideEffect { if (message != null) last.value = message to icon }
        val (text, image) = if (message != null) message to icon else last.value
        PlayerNotice(text, image)
    }
}

@Composable
private fun PlayerNotice(label: String, icon: ImageVector) {
    val palette = IrisTheme.palette
    Row(
        Modifier
            .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
            .border(1.dp, palette.playerDockBorder, CircleShape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), CinemaAccent)
        Text(label, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MobilePlayerCenterIndicator(
    buffering: Boolean,
    bufferedPercent: Int,
    paused: Boolean,
    pausedCaption: String,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = buffering,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + scaleIn(IrisMotion.fast(reduced), initialScale = .94f),
        exit = fadeOut(IrisMotion.fast(reduced)) + scaleOut(IrisMotion.fast(reduced), targetScale = .97f),
    ) {
        val shape = RoundedCornerShape(18.dp)
        Row(
            modifier = Modifier
                .irisGlass(IrisGlassVariant.PlayerDock, shape)
                .border(1.dp, palette.playerDockBorder, shape)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OpticalPrismSpinner(sizeDp = 32)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("正在缓冲", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (bufferedPercent > 0) "已缓冲 $bufferedPercent%" else "正在缓冲…",
                    color = CinemaTextSecondary,
                    fontSize = 11.5.sp,
                    style = TabularNums,
                )
            }
        }
    }
    AnimatedVisibility(
        visible = !buffering && paused,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + scaleIn(IrisMotion.fast(reduced), initialScale = .92f),
        exit = fadeOut(IrisMotion.fast(reduced)) + scaleOut(IrisMotion.fast(reduced), targetScale = 1.04f),
    ) {
        val interactions = remember { MutableInteractionSource() }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .pressScale(interactions, pressedScale = .95f)
                    .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
                    .border(1.5.dp, Brush.linearGradient(listOf(palette.prismStart.copy(alpha = 0.75f), palette.prismEnd.copy(alpha = 0.75f))), CircleShape)
                    .clip(CircleShape)
                    .clickable(interactionSource = interactions, indication = null, onClick = onResume),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, "继续播放", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            if (pausedCaption.isNotBlank()) {
                Text(
                    text = pausedCaption,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 11.5.sp,
                    style = TabularNums,
                    modifier = Modifier
                        .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
                        .border(1.dp, palette.playerDockBorder, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun OpticalPrismSpinner(sizeDp: Int) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val angle = if (reduced) 45f else {
        val transition = rememberInfiniteTransition(label = "OpticalSpinner")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 950, easing = LinearEasing)),
            label = "OpticalSpinnerAngle",
        )
        anim
    }
    Box(Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }) {
            val stroke = 2.6.dp.toPx()
            drawCircle(color = Color.White.copy(alpha = 0.16f), style = Stroke(width = 1.6.dp.toPx()))
            drawArc(
                brush = Brush.sweepGradient(listOf(palette.prismStart, palette.prismMid, palette.prismEnd, Color.Transparent)),
                startAngle = 0f,
                sweepAngle = 250f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Box(Modifier.size(5.dp).background(palette.cinemaAccent, CircleShape))
    }
}
