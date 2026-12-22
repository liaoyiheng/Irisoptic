package app.irisoptic.uimobile.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.coroutines.delay

internal enum class GestureZone { LEFT, CENTER, RIGHT }

internal enum class GestureFeedbackKind {
    SEEK_TAP,
    PLAY_PAUSE,
    SPEED_HOLD,
    BRIGHTNESS,
    VOLUME,
    SEEK_DRAG,
}

internal data class PlayerGestureFeedback(
    val kind: GestureFeedbackKind,
    val title: String,
    val subtitle: String? = null,
    val progress: Float? = null,
    val zone: GestureZone? = null,
    val persistent: Boolean = false,
    val muted: Boolean = kind == GestureFeedbackKind.VOLUME && (progress ?: 1f) <= 0.01f,
    val id: Any? = if (persistent) null else Any(),
)

internal class GestureFeedbackState {
    private var active by mutableStateOf<PlayerGestureFeedback?>(null)
    private var fraction by mutableFloatStateOf(0f)

    fun update(feedback: PlayerGestureFeedback?) {
        fraction = feedback?.progress ?: 0f
        active = if (feedback?.progress == null) feedback else feedback.copy(progress = 0f)
    }

    fun current() = active
    fun progress() = fraction
}

@Composable
internal fun BoxScope.PlayerGestureFeedbackOverlay(
    feedback: GestureFeedbackState,
    isProtectedSurface: Boolean,
) {
    val active = feedback.current() ?: return
    val reducedMotion = IrisLiquidTheme.config.reducedMotion

    if (!active.persistent) {
        LaunchedEffect(active.id) {
            delay(1_200L)
            if (feedback.current() === active) feedback.update(null)
        }
    }

    if (active.kind == GestureFeedbackKind.SEEK_TAP && active.zone != null && active.zone != GestureZone.CENTER && !reducedMotion) {
        key(active.id) {
            var started by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { started = true }
            val progress by animateFloatAsState(
                targetValue = if (started) 1f else 0f,
                animationSpec = tween(durationMillis = 420),
                label = "seekTapRipple",
            )
            val align = if (active.zone == GestureZone.LEFT) Alignment.CenterStart else Alignment.CenterEnd
            Box(
                modifier = Modifier
                    .align(align)
                    .padding(horizontal = 36.dp)
                    .size(96.dp)
                    .graphicsLayer {
                        val s = 0.65f + 0.55f * progress
                        scaleX = s
                        scaleY = s
                        alpha = 0.72f * (1f - progress)
                    }
                    .border(2.dp, DarkLiquidColors.accent, CircleShape),
            )
        }
    }

    if (active.kind == GestureFeedbackKind.SPEED_HOLD) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 18.dp)
                .clip(CircleShape)
                .background(DarkLiquidColors.accent)
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(PlayerIcons.Bolt, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
            Text(
                text = active.title,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        return
    }

    GesturePill(active, feedback, isProtectedSurface)
}

@Composable
private fun BoxScope.GesturePill(
    active: PlayerGestureFeedback,
    feedback: GestureFeedbackState,
    isProtectedSurface: Boolean,
) {
    PlayerAdaptiveHudPill(
        isHardwareProtectedSurface = isProtectedSurface,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .safeDrawingPadding()
            .padding(top = 58.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GestureLabel(active)
            if (active.progress != null) GestureProgressBar(feedback)
        }
    }
}

@Composable
private fun GestureProgressBar(feedback: GestureFeedbackState) {
    Box(
        modifier = Modifier
            .width(136.dp)
            .height(4.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.24f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = feedback.progress()
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .background(DarkLiquidColors.accent),
        )
    }
}

@Composable
private fun GestureLabel(active: PlayerGestureFeedback) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val icon = when (active.kind) {
            GestureFeedbackKind.BRIGHTNESS -> LiquidIcons.Sun
            GestureFeedbackKind.VOLUME -> if (active.muted) PlayerIcons.VolumeMute else PlayerIcons.Volume
            GestureFeedbackKind.SEEK_TAP -> if (active.zone == GestureZone.LEFT) PlayerIcons.Rewind10 else PlayerIcons.Forward10
            else -> null
        }
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
        }
        Text(
            text = active.title,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        active.subtitle?.let { sub ->
            Text(
                text = sub,
                color = DarkLiquidColors.accent,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
