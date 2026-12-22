package app.irisoptic.uimobile.live

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisIcons
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import coil.compose.AsyncImage
import java.util.Locale

internal val LiveDotRed = Color(0xFFFF453A)
private val ReplayBadgeAmber = Color(0xFFD97706)
private val SuperChatGold = Color(0xFFE11D48)

internal enum class LiveGestureKind { Brightness, Volume }

internal data class LiveGestureFeedback(
    val kind: LiveGestureKind,
    val fraction: Float,
)

@Composable
internal fun LiveSuperChatPinnedCapsule(
    superChats: List<LiveSuperChatUi>,
    modifier: Modifier = Modifier,
) {
    val latest = superChats.lastOrNull() ?: return
    val accent = latest.backgroundColor ?: SuperChatGold
    val priceText = latest.priceCny?.let { String.format(Locale.US, "¥%.0f", it) } ?: "SC"
    DarkFrostedHudSurface(shape = RoundedCornerShape(14.dp), modifier = modifier) {
        Row(
            modifier = Modifier.background(accent.copy(alpha = 0.28f)).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SuperChatAvatar(latest, accent, 26.dp)
            Column(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                PinnedSender(latest, priceText, accent)
                Text(latest.message, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!latest.messageJpn.isNullOrBlank()) Text(
                    text = latest.messageJpn,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun LiveGestureFeedbackPill(
    feedback: LiveGestureFeedback,
    modifier: Modifier = Modifier,
) {
    val percent = (feedback.fraction.coerceIn(0f, 1f) * 100f).toInt()
    val icon = when (feedback.kind) {
        LiveGestureKind.Brightness -> LiquidIcons.Sun
        LiveGestureKind.Volume -> if (percent == 0) IrisIcons.Mute else IrisIcons.Volume
    }
    val label = if (feedback.kind == LiveGestureKind.Brightness) "亮度" else "音量"
    DarkFrostedHudSurface(shape = RoundedCornerShape(18.dp), modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(18.dp))
            Text("$label $percent%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LiquidProgressBar(
                progress = feedback.fraction.coerceIn(0f, 1f),
                activeColor = Color.White,
                trackColor = Color.White.copy(alpha = 0.25f),
                height = 4.dp,
                modifier = Modifier.width(72.dp),
            )
        }
    }
}

@Composable
internal fun LiveStagePlaceholder(
    room: LiveRoomUi,
    connecting: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val brand = room.platformSpec.brandColor
    val gradient = remember(brand) {
        Brush.linearGradient(listOf(brand.copy(alpha = 0.42f), Color(0xFF14151C), Color(0xFF0A0B0F)))
    }
    Box(modifier = modifier.background(gradient), contentAlignment = Alignment.Center) {
        if (!room.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = remember(room.coverUrl, context) {
                    buildIrisImageRequest(
                        context = context,
                        url = room.coverUrl,
                        usage = IrisImageUsage.LiveCover,
                    )
                },
                contentDescription = room.title,
                contentScale = ContentScale.Crop,
                alpha = 0.28f,
                modifier = Modifier.matchParentSize(),
            )
        }
        RoomConnectionStatus(errorMessage, onRetry, brand, connecting, room)
    }
}

@Composable
internal fun LiveStageGestureLayer(
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onDragBrightness: (Float) -> Unit,
    onDragVolume: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tapState by rememberUpdatedState(onTap)
    val doubleTapState by rememberUpdatedState(onDoubleTap)
    val brightnessState by rememberUpdatedState(onDragBrightness)
    val volumeState by rememberUpdatedState(onDragVolume)
    val dragEndState by rememberUpdatedState(onDragEnd)

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tapState() },
                    onDoubleTap = { doubleTapState() },
                )
            }
            .pointerInput(Unit) {
                var isLeftSide = true
                detectVerticalDragGestures(
                    onDragStart = { offset -> isLeftSide = offset.x < size.width / 2f },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        val delta = -dragAmount / (heightPx * 0.85f)
                        if (isLeftSide) brightnessState(delta) else volumeState(delta)
                    },
                    onDragEnd = { dragEndState() },
                    onDragCancel = { dragEndState() },
                )
            },
    )
}

@Composable
internal fun LiveStatusPill(isReplay: Boolean, modifier: Modifier = Modifier) {
    Text(
        text = if (isReplay) "轮播录像" else "LIVE",
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (isReplay) ReplayBadgeAmber else LiveDotRed)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun RoomConnectionStatus(errorMessage: String?, onRetry: () -> Unit, brand: Color, connecting: Boolean, room: LiveRoomUi) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(horizontal = 24.dp),
    ) {
        if (errorMessage != null) {
            Text(errorMessage, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            DarkFrostedHudSurface(
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onRetry),
            ) {
                Text("重新连接", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp, 8.dp))
            }
        } else {
            val pulse = rememberInfiniteTransition(label = "liveBufferingPulse").animateFloat(
                initialValue = 0.2f,
                targetValue = 0.95f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 950, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "liveBufferingFraction",
            )
            LiquidProgressBar(
                progress = pulse.value,
                activeColor = brand,
                trackColor = Color.White.copy(alpha = 0.22f),
                height = 4.dp,
                modifier = Modifier.width(128.dp),
            )
            Text(
                text = if (connecting) "正在连接 ${room.platformSpec.label} 直播流…" else "缓冲首帧画面…",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun SuperChatAvatar(latest: LiveSuperChatUi, accent: Color, size: Dp) {
    val context = LocalContext.current
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(accent),
        contentAlignment = Alignment.Center,
    ) {
        if (!latest.avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = remember(latest.avatarUrl, context) {
                    buildIrisImageRequest(context, latest.avatarUrl, IrisImageUsage.Avatar)
                },
                contentDescription = latest.user,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(latest.user.take(1), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PinnedSender(latest: LiveSuperChatUi, priceText: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = latest.user,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "$priceText · ${latest.durationSecs}s",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(accent).padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}
