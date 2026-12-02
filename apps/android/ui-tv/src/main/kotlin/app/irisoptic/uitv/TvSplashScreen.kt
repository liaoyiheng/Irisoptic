package app.irisoptic.uitv

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisOpticBackdrop
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import kotlinx.coroutines.delay

private const val TV_SPLASH_MIN_MS = 1000L
private const val TV_SPLASH_MAX_MS = 3000L
private const val TV_SPLASH_FADE_MS = 350
private val TvSplashBg = Color(0xFF090A0E)
private val TvSplashFadeEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * 深色光学影院 TV 启动遮罩。
 * 使用 #090A0E 深色影院底色与高对比浅色品牌标识，避免暗厅开屏强光刺眼；
 * 最少展示 1000ms，最多 3000ms 后以 350ms 淡出。
 */
@Composable
fun TvSplashScreen(
    homeReady: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val startMs = remember { SystemClock.elapsedRealtime() }
    var minElapsedReached by remember { mutableStateOf(false) }
    var maxElapsedReached by remember { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    val alpha = remember { Animatable(1f) }
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(Unit) {
        val toMin = (TV_SPLASH_MIN_MS - (SystemClock.elapsedRealtime() - startMs)).coerceAtLeast(0L)
        if (toMin > 0L) delay(toMin)
        minElapsedReached = true

        val toMax = (TV_SPLASH_MAX_MS - (SystemClock.elapsedRealtime() - startMs)).coerceAtLeast(0L)
        if (toMax > 0L) delay(toMax)
        maxElapsedReached = true
    }

    LaunchedEffect(minElapsedReached, homeReady, maxElapsedReached) {
        if (!exiting && ((minElapsedReached && homeReady) || maxElapsedReached)) {
            exiting = true
        }
    }

    LaunchedEffect(exiting) {
        if (!exiting) return@LaunchedEffect
        alpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = TV_SPLASH_FADE_MS, easing = TvSplashFadeEasing),
        )
        currentOnFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .background(TvSplashBg),
        contentAlignment = Alignment.Center,
    ) {
        IrisOpticBackdrop(
            darkMode = true,
            accentTint = Color.Unspecified,
            isHero = true,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            IrisDarkPalette.prismStart.copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Row(
            modifier = Modifier.padding(horizontal = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            TvCrystalBrandIcon(cinema = true, size = 76.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Irisoptic",
                    style = IrisTypography.pageTitle.copy(
                        fontSize = 44.sp,
                        lineHeight = 48.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = IrisTracking.title,
                    ),
                    color = IrisDarkPalette.tx,
                )
                Text(
                    text = "客厅光学影院",
                    style = IrisTypography.body.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = IrisTracking.heading,
                    ),
                    color = IrisDarkPalette.tx2,
                )
            }
        }
    }
}
