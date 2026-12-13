package app.irisoptic.uimobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.SeekWindow
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.findActivity()
    else -> null
}

@Composable
internal fun MobileImmersiveWindow(fullscreen: Boolean) {
    val activity = LocalContext.current.findActivity()
    if (!fullscreen || activity == null) return
    val originalOrientation = rememberSaveable { activity.requestedOrientation }
    DisposableEffect(activity) {
        val window = activity.window
        val originalBrightness = window.attributes.screenBrightness
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val originalBehavior = controller.systemBarsBehavior
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
            controller.systemBarsBehavior = originalBehavior
            controller.show(WindowInsetsCompat.Type.systemBars())
            if (!activity.isChangingConfigurations) activity.requestedOrientation = originalOrientation
        }
    }
}

internal data class TouchFeedback(
    val text: String,
    val speed: Boolean = false,
    val dragging: Boolean = false,
    val region: PlayerTouchRegion? = null,
    val progress: Float? = null,
)

@Composable
internal fun MobilePlayerGestures(
    playback: PlaybackPresenter,
    locked: Boolean,
    fullscreen: Boolean,
    onTap: () -> Unit,
    onFeedback: (TouchFeedback?) -> Unit,
    onTouch: (Boolean) -> Unit = {},
) {
    val activity = LocalContext.current.findActivity()
    val tap by rememberUpdatedState(onTap)
    val feedback by rememberUpdatedState(onFeedback)
    val touching by rememberUpdatedState(onTouch)
    Box(Modifier.fillMaxSize().pointerInput(playback, locked, fullscreen, activity) {
        coroutineScope {
            var lastTapAt = 0L
            var lastTap = Offset.Unspecified
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                if (locked) {
                    if (waitForUpOrCancellation() != null) tap()
                    return@awaitEachGesture
                }
                val state = playback.state.value
                touching(true)
                try {
                    val motion = withTimeoutOrNull(360L) { awaitPlayerTouch(down) }
                    when {
                        motion == null && state.scene == PlaybackScene.VOD -> holdPlayerSpeed(playback, state, feedback)
                        motion != null && motion.pressed && !motion.isConsumed -> handlePlayerDrag(down, motion, playback, state, activity, feedback)
                        motion != null && !motion.pressed && !motion.isConsumed -> {
                            val now = System.currentTimeMillis()
                            if (now - lastTapAt <= 260L && lastTap != Offset.Unspecified && (down.position - lastTap).getDistance() <= 72.dp.toPx()) {
                                lastTapAt = 0L
                                lastTap = Offset.Unspecified
                                applyDoubleTap(playback, down.position.x / size.width, feedback)
                            } else {
                                lastTapAt = now
                                lastTap = down.position
                                tap()
                            }
                        }
                    }
                } finally {
                    touching(false)
                }
            }
        }
    })
}

private suspend fun AwaitPointerEventScope.holdPlayerSpeed(playback: PlaybackPresenter, state: PlaybackState, feedback: (TouchFeedback?) -> Unit) {
    playback.setSpeed(2f)
    feedback(TouchFeedback("⚡ 2.0× 快进中 · 松手恢复", speed = true))
    try {
        waitForUpOrCancellation()
    } finally {
        if (playback.state.value.engine.requestId == state.engine.requestId) playback.setSpeed(state.engine.playbackSpeed)
        feedback(null)
    }
}

private suspend fun AwaitPointerEventScope.awaitPlayerTouch(down: PointerInputChange): PointerInputChange {
    while (true) {
        val change = awaitPointerEvent().changes.first { it.id == down.id }
        if (!change.pressed || change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return change
    }
}

private suspend fun AwaitPointerEventScope.handlePlayerDrag(
    down: PointerInputChange, first: PointerInputChange, playback: PlaybackPresenter,
    state: PlaybackState, activity: Activity?, feedback: (TouchFeedback?) -> Unit,
) {
    val initial = first.position - down.position
    val axis = playerDragAxis(initial.x, initial.y, down.position.x / size.width)
    val horizontal = axis == PlayerDragAxis.SEEK
    val window = state.engine.seekWindow?.takeIf { state.scene == PlaybackScene.VOD && it.isValid }
    if (horizontal && window == null) return
    val brightness = axis == PlayerDragAxis.BRIGHTNESS
    val originalBrightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: .5f
    var seek: Long? = null
    var change = first
    try {
        while (change.pressed && !change.isConsumed) {
            if (playback.state.value.engine.requestId != state.engine.requestId) return
            val delta = change.position - down.position
            if (horizontal && window != null) {
                seek = playerDragSeek(state.engine.positionMs, delta.x / size.width, window.startMs, window.endMs)
                feedback(TouchFeedback("进度 ${mobileTime(seek)} / ${mobileTime(window.endMs)}", dragging = true))
            } else if (brightness) {
                val value = (originalBrightness - delta.y / size.height).coerceIn(.02f, 1f)
                activity?.window?.let { it.attributes = it.attributes.apply { screenBrightness = value } }
                playback.setBrightness(value)
                feedback(TouchFeedback("亮度 ${(value * 100).toInt()}%", dragging = true, progress = value))
            } else {
                val value = (state.volume - delta.y / size.height).coerceIn(0f, 1f)
                playback.setVolume(value)
                feedback(TouchFeedback("音量 ${(value * 100).toInt()}%", dragging = true, progress = value))
            }
            change.consume()
            change = awaitPointerEvent().changes.first { it.id == down.id }
        }
        if (!change.isConsumed && !change.pressed) seek?.let(playback::seek)
    } finally {
        feedback(null)
    }
}

private fun applyDoubleTap(playback: PlaybackPresenter, fraction: Float, feedback: (TouchFeedback?) -> Unit) {
    val state = playback.state.value
    val region = playerTouchRegion(fraction)
    if (region == PlayerTouchRegion.CENTER) {
        if (state.engine.isPlaying) playback.pause() else playback.play()
        feedback(TouchFeedback(if (state.engine.isPlaying) "已暂停" else "继续播放"))
        return
    }
    val window = state.engine.seekWindow?.takeIf { state.scene == PlaybackScene.VOD && it.isValid } ?: return
    val forward = region == PlayerTouchRegion.RIGHT
    playback.seek(playerTapSeek(state.engine.positionMs, forward, window.startMs, window.endMs))
    feedback(TouchFeedback(if (forward) "前进 10 秒" else "后退 10 秒", region = region))
}

@Composable
internal fun MobileCastMiniBar(cast: CastPresenter, state: CastState, modifier: Modifier = Modifier) {
    val remote = state.remote
    val phase = remote.text("phase", remote.text("state"))
    val heading = if (phase == "connecting") "正在投屏连接…" else "正在投屏至 ${remote.deviceLabel()}"
    val episode = remote.text("episodeName")
    val detail = listOfNotNull(
        remote.text("title").takeIf(String::isNotBlank),
        episode.takeIf(String::isNotBlank),
        if (!state.reportsProgress) "无进度回报" else null,
    ).joinToString(" · ")
    LiquidGlassSurface(modifier, RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
        Row(Modifier.fillMaxWidth().clickable(onClick = cast::openRemote).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(IrisTheme.accent.tint),
                contentAlignment = Alignment.Center) {
                Icon(IrisIcons.Cast, null, Modifier.size(18.dp), tint = IrisTheme.accent.fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelMedium, color = IrisTheme.tokens.textMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            LiquidGlassButton("遥控", cast::openRemote, style = LiquidGlassButtonStyle.Accent, compact = true)
        }
    }
}

@Composable
internal fun MobileCastRemoteSheet(
    cast: CastPresenter,
    playback: PlaybackPresenter,
    onDismiss: () -> Unit,
    onTransfer: () -> Unit,
    onEnd: () -> Unit,
) {
    val state by cast.state.collectAsStateWithLifecycle()
    val remote = state.remote
    val local = playback.state.value
    val position = state.lastConfirmedPositionMs
    val localDuration = local.engine.durationMs.takeIf { local.scene == PlaybackScene.VOD && local.target.text("title") == remote.text("title") } ?: 0L
    val duration = remote.number("durationMs", localDuration)
    val playing = remote.text("phase", remote.text("state")) in setOf("playing", "buffering") || remote.bool("isPlaying")
    val isVod = remote.text("scene").ifBlank { local.scene?.wireName.orEmpty() } == "vod" || duration > 0L
    val statusText = when {
        state.error != null -> "连接异常"
        !state.reportsProgress -> "无进度回报"
        playing -> "播放中"
        else -> "已暂停"
    }
    MobilePanel("投屏遥控 · ${remote.deviceLabel()}", onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val subtitle = listOf(remote.text("title"), remote.text("episodeName")).filter(String::isNotBlank).joinToString(" · ")
            Text(subtitle.ifBlank { "投屏会话" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val toneBg = if (state.error != null) IrisTheme.tokens.errorBg else if (!state.reportsProgress) IrisTheme.tokens.warningBg else IrisTheme.tokens.successBg
            val toneFg = if (state.error != null) IrisTheme.tokens.error else if (!state.reportsProgress) IrisTheme.tokens.warning else IrisTheme.tokens.success
            Box(Modifier.clip(CircleShape).background(toneBg).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(statusText, color = toneFg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        state.error?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Error) }
        if (isVod) {
            if (!state.reportsProgress) {
                val lastConfirmed = if (position >= 0L) mobileTime(position) else "等待确认"
                IrisStatusBanner("接收端不回报实时进度 · 上次确认 $lastConfirmed", tone = IrisStatusTone.Warning)
            } else if (duration > 0L) {
                MobileSeekSlider(position.coerceAtLeast(0L), SeekWindow(0L, duration), cast::seek)
            }
            val safePos = position.coerceAtLeast(0L)
            val maxSeek = if (duration > 0L) (safePos + 15_000L).coerceAtMost(duration) else safePos + 15_000L
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidGlassButton("-15s", { cast.seek((safePos - 15_000L).coerceAtLeast(0L)) }, Modifier.weight(1f), compact = true)
                LiquidGlassButton(if (playing) "暂停" else "播放", if (playing) cast::pause else cast::play, Modifier.weight(1f),
                    style = LiquidGlassButtonStyle.Accent, compact = true)
                LiquidGlassButton("+15s", { cast.seek(maxSeek) }, Modifier.weight(1f), compact = true)
            }
            Text("选集切换请在片源选集面板点击目标集数直接推送至远端。", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.bodySmall)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidGlassButton(if (playing) "暂停远端" else "继续播放", if (playing) cast::pause else cast::play, Modifier.weight(1f),
                    style = LiquidGlassButtonStyle.Accent, compact = true)
            }
            Text("频道切换请在电视频道列表直接点击新频道推送至远端。", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassButton("转回本机续播", onTransfer, Modifier.weight(1f), style = LiquidGlassButtonStyle.Primary)
            LiquidGlassButton("结束投屏", onEnd, Modifier.weight(1f), style = LiquidGlassButtonStyle.Danger)
        }
    }
}

@Composable
internal fun MobileCastRemote(cast: CastPresenter, playback: PlaybackPresenter, onTransfer: () -> Unit, onEnd: () -> Unit) =
    MobileCastRemoteSheet(cast, playback, cast::leaveRemote, onTransfer, onEnd)

private fun JsonObject.deviceLabel() = text("deviceName", text("deviceId", "电视"))
