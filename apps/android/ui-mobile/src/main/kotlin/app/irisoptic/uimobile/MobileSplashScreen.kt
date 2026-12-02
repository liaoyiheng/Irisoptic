package app.irisoptic.uimobile

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import kotlinx.coroutines.delay

private const val SplashMinDisplayMs = 1000L
private const val SplashMaxDisplayMs = 3000L
private const val SplashFadeDurationMs = 350
private val SplashFadeEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
fun MobileSplashScreen(
    homeReady: Boolean,
    onFinished: () -> Unit,
) {
    var fadingOut by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val latestHomeReady by rememberUpdatedState(homeReady)
    val latestOnFinished by rememberUpdatedState(onFinished)

    fun notifyFinishedOnce() {
        if (!finished) {
            finished = true
            latestOnFinished()
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (fadingOut) 0f else 1f,
        animationSpec = tween(durationMillis = SplashFadeDurationMs, easing = SplashFadeEasing),
        label = "MobileSplashFade",
        finishedListener = { value ->
            if (value == 0f) notifyFinishedOnce()
        },
    )

    LaunchedEffect(Unit) {
        val startMs = SystemClock.elapsedRealtime()
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - startMs
            if ((elapsed >= SplashMinDisplayMs && latestHomeReady) || elapsed >= SplashMaxDisplayMs) {
                fadingOut = true
                break
            }
            delay(40L)
        }
    }

    LaunchedEffect(fadingOut) {
        if (fadingOut) {
            delay(SplashFadeDurationMs.toLong() + 40L)
            notifyFinishedOnce()
        }
    }

    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(palette.bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        IrisOpticBackdrop(
            darkMode = dark,
            accentTint = palette.accent,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            val markShape = RoundedCornerShape(22.dp)
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(markShape)
                    .background(palette.bgElev)
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(listOf(palette.prismStart.copy(alpha = 0.7f), palette.prismEnd.copy(alpha = 0.7f))),
                        shape = markShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(38.dp)) {
                    val stroke = 3.2.dp.toPx()
                    drawArc(
                        brush = Brush.sweepGradient(listOf(palette.prismStart, palette.prismMid, palette.prismEnd, palette.prismStart)),
                        startAngle = -35f,
                        sweepAngle = 290f,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    drawCircle(
                        color = palette.accent,
                        radius = 4.5.dp.toPx(),
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Irisoptic",
                    color = palette.tx,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = IrisTracking.heading,
                )
                Text(
                    text = "虹膜视界 · 个人影音媒体中心",
                    color = palette.tx2,
                    fontSize = 12.5.sp,
                )
            }
        }
    }
}
