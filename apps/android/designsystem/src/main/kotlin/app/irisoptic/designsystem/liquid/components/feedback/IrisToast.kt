package app.irisoptic.designsystem.liquid.components.feedback

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.coroutines.delay

enum class IrisToastTone {
    Info,
    Success,
    Warning,
    Error,
}

@Immutable
data class IrisToastMessage(
    val id: Long,
    val message: String,
    val tone: IrisToastTone = IrisToastTone.Info,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = 1800L,
)

internal fun shouldShowToastToneIndicator(tone: IrisToastTone): Boolean =
    tone == IrisToastTone.Error

private val ToastSuccessColor = Color(0xFF30D158)
private val ToastWarningColor = Color(0xFFFFD60A)
private val ToastErrorColor = Color(0xFFFF453A)

/**
 * Top-layer floating Liquid Glass pill toast host with spring enter/exit motion,
 * semantic tone indicators, optional inline action button, and automatic dismissal.
 */
@Composable
fun IrisToastHost(
    toast: IrisToastMessage?,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    var renderedToast by remember { mutableStateOf<IrisToastMessage?>(toast) }
    if (toast != null) {
        renderedToast = toast
    }

    LaunchedEffect(toast?.id, toast?.durationMs) {
        val active = toast ?: return@LaunchedEffect
        if (active.durationMs <= 0L) return@LaunchedEffect
        delay(active.durationMs)
        onDismiss(active.id)
    }

    val enterTransition = if (reducedMotion) {
        fadeIn(animationSpec = tween(durationMillis = 120))
    } else {
        fadeIn(animationSpec = tween(durationMillis = 180)) +
            slideInVertically(animationSpec = LiquidMotionTokens.lensDropSpring<IntOffset>()) { -it / 2 } +
            scaleIn(initialScale = 0.92f, animationSpec = LiquidMotionTokens.lensDropSpring())
    }

    val exitTransition = if (reducedMotion) {
        fadeOut(animationSpec = tween(durationMillis = 100))
    } else {
        fadeOut(animationSpec = tween(durationMillis = 150)) +
            slideOutVertically(animationSpec = tween(durationMillis = 180)) { -it / 3 } +
            scaleOut(targetScale = 0.94f, animationSpec = tween(durationMillis = 160))
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = enterTransition,
            exit = exitTransition,
        ) {
            val message = renderedToast ?: return@AnimatedVisibility
            IrisToastPill(
                toast = message,
                onDismiss = { onDismiss(message.id) },
            )
        }
    }
}

@Composable
private fun IrisToastPill(
    toast: IrisToastMessage,
    onDismiss: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors

    LiquidGlassPill(
        modifier = Modifier
            .widthIn(min = 120.dp, max = 360.dp)
            .defaultMinSize(minHeight = 42.dp),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (shouldShowToastToneIndicator(toast.tone)) {
                ToastToneIndicator(tone = toast.tone, infoColor = colors.accent)
            }
            Text(
                text = toast.message,
                color = colors.fg,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!toast.actionLabel.isNullOrBlank() && toast.onAction != null) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = toast.actionLabel,
                    color = colors.accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier
                        .tactilePress(
                            scale = TactilePressScale.Pill,
                            role = Role.Button,
                            onClick = {
                                toast.onAction.invoke()
                                onDismiss()
                            },
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ToastToneIndicator(
    tone: IrisToastTone,
    infoColor: Color,
) {
    when (tone) {
        IrisToastTone.Success -> {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(ToastSuccessColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = LiquidIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        IrisToastTone.Info -> ToneDot(color = infoColor)
        IrisToastTone.Warning -> ToneDot(color = ToastWarningColor)
        IrisToastTone.Error -> ToneDot(color = ToastErrorColor)
    }
}

@Composable
private fun ToneDot(color: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}
