package app.irisoptic.uitv

import android.media.AudioManager
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import kotlinx.coroutines.delay

internal const val TV_PANEL_MOTION_MS = 220
private const val TV_VIGNETTE_MOTION_MS = 400
private const val TV_VOLUME_FILL_MOTION_MS = 100
private const val TV_FLASH_HOLD_MS = 780L
private const val TV_VOLUME_HOLD_MS = 1_300L
private const val TV_CINEMA_BAR_FRACTION = .115f

@Composable
internal fun Modifier.tvHudGlass(shape: Shape = CircleShape): Modifier = irisGlass(IrisGlassVariant.PlayerDock, shape)

@Composable
internal fun Modifier.tvPlayerButton(
    shape: Shape = CircleShape,
    enabled: Boolean = true,
    isCta: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    return pressScale(source, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.97f)
        .irisPrismFocusRing(focused = focused && enabled, shape = shape, isCta = isCta)
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
internal fun tvHudMotion(offset: Dp, top: Boolean = false): Pair<EnterTransition, ExitTransition> {
    if (rememberReducedMotion()) return EnterTransition.None to ExitTransition.None
    val pixels = with(LocalDensity.current) { offset.roundToPx() }
    return if (top) {
        (fadeIn(IrisMotion.tween(TV_PANEL_MOTION_MS)) + slideInVertically(IrisMotion.tween(TV_PANEL_MOTION_MS)) { pixels }) to
            (fadeOut(IrisMotion.tween(TV_PANEL_MOTION_MS)) + slideOutVertically(IrisMotion.tween(TV_PANEL_MOTION_MS)) { pixels })
    } else {
        (fadeIn(IrisMotion.sheet()) + slideInVertically(IrisMotion.sheet()) { pixels }) to
            (fadeOut(IrisMotion.sheet()) + slideOutVertically(IrisMotion.sheet()) { pixels })
    }
}

@Composable
internal fun TvCinemaShading(cinema: Boolean, controlsVisible: Boolean) {
    val reduced = rememberReducedMotion()
    val barFraction by animateFloatAsState(
        if (cinema) TV_CINEMA_BAR_FRACTION else 0f,
        IrisMotion.springBars(reduced),
        label = "Cinema bars",
    )
    val aura by animateColorAsState(
        if (controlsVisible) Color(0x32C27829) else Color.Transparent,
        IrisMotion.tween(IrisMotionTokens.durAmbientMs, reduced),
        label = "Cinema ambient light",
    )
    val vignette by animateFloatAsState(
        if (controlsVisible) 1f else .20f,
        IrisMotion.tween(TV_VIGNETTE_MOTION_MS, reduced),
        label = "Cinema vignette",
    )
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.radialGradient(
                0f to Color.Transparent,
                .58f to Color.Transparent,
                1f to aura,
                center = center,
                radius = size.width * .56f,
            ),
        )
        val barHeight = size.height * barFraction
        if (barHeight > 0f) {
            drawRect(Color.Black, size = Size(size.width, barHeight))
            drawRect(Color.Black, topLeft = Offset(0f, size.height - barHeight), size = Size(size.width, barHeight))
        }
        drawRect(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .58f),
                .22f to Color.Transparent,
                .66f to Color.Transparent,
                1f to Color.Black.copy(alpha = .76f),
            ),
            alpha = vignette,
        )
    }
}

internal enum class TvPlaybackFlash(val label: String) {
    Play("继续播放"),
    Pause("已暂停"),
    Back("−10 秒"),
    Forward("+10 秒"),
    SkipIntro("已跳过片头"),
}

@Stable
internal class TvPlayerFeedback(private val audio: AudioManager) {
    var flash by mutableStateOf<TvPlaybackFlash?>(null)
        private set
    var flashRevision by mutableIntStateOf(0)
        private set
    var volume by mutableStateOf<Int?>(null)
        private set
    var volumeRevision by mutableIntStateOf(0)
        private set
    val canAdjustVolume: Boolean get() = !audio.isVolumeFixed

    fun show(value: TvPlaybackFlash) {
        flash = value
        flashRevision++
    }

    fun adjustVolume(direction: Int): Boolean {
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        } catch (denied: SecurityException) {
            Log.w("TvPlayerFeedback", "Media volume adjustment denied", denied)
            return false
        }
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volume = if (max <= 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            0
        } else {
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        }
        volumeRevision++
        return true
    }

    fun clearFlash() { flash = null }
    fun clearVolume() { volume = null }
}

@Composable
internal fun BoxScope.TvPlayerFeedbackOverlays(feedback: TvPlayerFeedback) {
    val reduced = rememberReducedMotion()
    LaunchedEffect(feedback.flashRevision) {
        if (feedback.flash != null) {
            delay(TV_FLASH_HOLD_MS)
            feedback.clearFlash()
        }
    }
    LaunchedEffect(feedback.volumeRevision) {
        if (feedback.volume != null) {
            delay(TV_VOLUME_HOLD_MS)
            feedback.clearVolume()
        }
    }
    val flash = feedback.flash
    val center = flash == TvPlaybackFlash.Play || flash == TvPlaybackFlash.Pause || flash == TvPlaybackFlash.SkipIntro
    AnimatedVisibility(
        visible = center,
        enter = fadeIn(IrisMotion.fast(reduced)) + scaleIn(IrisMotion.fast(reduced), initialScale = .88f),
        exit = fadeOut(IrisMotion.fast(reduced)) + scaleOut(IrisMotion.fast(reduced), targetScale = 1.06f),
        modifier = Modifier.align(Alignment.Center),
    ) {
        val displayed = remember { mutableStateOf(TvPlaybackFlash.Play) }
        if (center) {
            SideEffect { displayed.value = flash }
        }
        Row(
            Modifier.tvHudGlass().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = when (displayed.value) {
                TvPlaybackFlash.Pause -> Icons.Rounded.Pause
                TvPlaybackFlash.SkipIntro -> Icons.Rounded.FastForward
                else -> Icons.Rounded.PlayArrow
            }
            Icon(icon, contentDescription = null, tint = Color.White)
            Text(displayed.value.label, color = Color.White)
        }
    }
    TvSeekFlash(flash, TvPlaybackFlash.Back, Modifier.align(Alignment.CenterStart).padding(start = 56.dp), (-12).dp)
    TvSeekFlash(flash, TvPlaybackFlash.Forward, Modifier.align(Alignment.CenterEnd).padding(end = 112.dp), 12.dp)
    TvVolumePillar(feedback.volume, Modifier.align(Alignment.CenterEnd).padding(end = 48.dp))
}

@Composable
private fun TvSeekFlash(current: TvPlaybackFlash?, target: TvPlaybackFlash, modifier: Modifier, offset: Dp) {
    val (enter, exit) = tvSideMotion(offset)
    AnimatedVisibility(current == target, modifier, enter, exit) {
        Text(target.label, Modifier.tvHudGlass().padding(horizontal = 16.dp, vertical = 8.dp), color = Color.White, style = TabularNums)
    }
}

@Composable
private fun TvVolumePillar(volume: Int?, modifier: Modifier) {
    val (enter, exit) = tvSideMotion(12.dp)
    val reduced = rememberReducedMotion()
    AnimatedVisibility(volume != null, modifier, enter, exit) {
        val displayed = remember { mutableIntStateOf(volume ?: 0) }
        if (volume != null) SideEffect { displayed.intValue = volume }
        val fraction by animateFloatAsState(
            displayed.intValue / 100f,
            IrisMotion.tween(TV_VOLUME_FILL_MOTION_MS, reduced),
            label = "Volume pillar fill",
        )
        Column(
            Modifier.tvHudGlass().padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val icon = if (displayed.intValue == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp
            Icon(icon, "媒体音量", Modifier.size(18.dp), tint = Color.White)
            Box(Modifier.width(6.dp).height(112.dp).background(Color.White.copy(alpha = .20f), CircleShape)) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(fraction)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    IrisTheme.palette.prismEnd,
                                    IrisTheme.palette.prismMid,
                                    IrisTheme.palette.prismStart,
                                ),
                            ),
                            CircleShape,
                        ),
                )
            }
            Text(displayed.intValue.toString(), color = Color.White, style = TabularNums)
        }
    }
}

@Composable
internal fun TvRestoreHud(visible: Boolean, focus: FocusRequester, modifier: Modifier, onRestore: () -> Unit) {
    val (enter, exit) = tvHudMotion(12.dp)
    AnimatedVisibility(visible, modifier.padding(24.dp), enter, exit) {
        Row(
            Modifier
                .focusRequester(focus)
                .tvPlayerButton(onClick = onRestore)
                .tvHudGlass()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Visibility, null, tint = Color.White)
            Text("恢复控台", color = Color.White)
        }
    }
}

@Composable
internal fun tvSideMotion(offset: Dp, spring: Boolean = false): Pair<EnterTransition, ExitTransition> {
    if (rememberReducedMotion()) return EnterTransition.None to ExitTransition.None
    val pixels = with(LocalDensity.current) { offset.roundToPx() }
    val movement = if (spring) IrisMotion.springPanel<IntOffset>() else IrisMotion.fast()
    return (fadeIn(IrisMotion.fast()) + slideInHorizontally(movement) { pixels }) to
        (fadeOut(IrisMotion.fast()) + slideOutHorizontally(movement) { pixels })
}
