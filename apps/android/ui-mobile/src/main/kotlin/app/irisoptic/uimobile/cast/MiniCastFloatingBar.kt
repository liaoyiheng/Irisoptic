package app.irisoptic.uimobile.cast

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.IrisAppViewModel

/**
 * Floating mini cast pill anchored above the mobile navigation chrome whenever a LAN cast session is active.
 */
@Composable
fun MiniCastFloatingBar(
    model: IrisAppViewModel,
    onOpenRemote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val castState = model.castControls()
    val playbackState = model.castMedia()

    AnimatedVisibility(
        visible = castState.remoteActive,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val isPlaying = castState.isPlaying
        MiniCastPillBody(
            model = model,
            controls = castState,
            media = playbackState,
            onOpenRemote = onOpenRemote,
            onTogglePlay = { if (isPlaying) model.cast.pause() else model.cast.play() },
        )
    }
}

@Composable
private fun MiniCastPillBody(
    model: IrisAppViewModel,
    controls: CastControls,
    media: CastLocalMedia,
    onOpenRemote: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val deviceName = controls.deviceName
    val phase = controls.phase
    val title = controls.programTitle.ifBlank { "投屏会话" }
    val isPlaying = controls.isPlaying
    val reportsProgress = controls.reportsProgress
    val showProgress = reportsProgress && controls.duration(media) > 0L
    val statusLine = when {
        phase == "connecting" -> "正在连接 $deviceName…"
        !reportsProgress -> "已投屏 · $deviceName"
        else -> "正在投屏 · $deviceName"
    }

    LiquidGlassPill(
        adaptiveDarkOnLight = true,
        modifier = Modifier
            .wrapContentWidth()
            .widthIn(min = 240.dp, max = 460.dp)
            .tactilePress(TactilePressScale.Row, onClick = onOpenRemote),
    ) {
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = if (showProgress) 9.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MiniCastLeadIcon()
            MiniCastLabelColumn(
                statusLine = statusLine,
                title = title,
                modifier = Modifier.weight(1f, fill = false),
            )
            MiniCastToggleButton(
                isPlaying = isPlaying,
                enabled = phase != "connecting" && phase != "stopping",
                onClick = onTogglePlay,
            )
        }

        if (showProgress) MiniCastProgress(model, controls, media)
    }
}

@Composable
private fun MiniCastLeadIcon() {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(DarkLiquidColors.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = LiquidIcons.Cast,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = DarkLiquidColors.accent,
        )
    }
}

@Composable
private fun MiniCastLabelColumn(
    statusLine: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = statusLine,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = title,
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiniCastToggleButton(
    isPlaying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.11f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .semantics { contentDescription = if (isPlaying) "暂停投屏" else "继续投屏" }
            .tactilePress(scale = TactilePressScale.Icon, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) LiquidIcons.Pause else LiquidIcons.Play,
            contentDescription = if (isPlaying) "暂停" else "播放",
            modifier = Modifier.size(17.dp),
            tint = Color.White,
        )
    }
}

@Composable
private fun BoxScope.MiniCastProgress(model: IrisAppViewModel, controls: CastControls, media: CastLocalMedia) {
    val duration = model.castTimelineDuration(controls, media)
    val position = model.castPositionMs()
    if (duration <= 0L || position < 0L) return
    LiquidProgressBar(
        progress = (position.toFloat() / duration).coerceIn(0f, 1f),
        activeColor = Color.White,
        trackColor = Color.White.copy(alpha = 0.25f),
        bufferedColor = Color.Transparent,
        height = 2.5.dp,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 24.dp, vertical = 2.dp),
    )
}
