package app.irisoptic.uitv

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.danmaku.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale

@Composable
internal fun TvPlayerTimeline(state: PlaybackState, ui: TvPlayerUiState, toggle: () -> Unit) {
    val window = state.engine.seekWindow?.takeIf { it.isValid }
    val engine = state.engine
    val position = engine.positionMs
    val total = if (window != null) (window.endMs - window.startMs).coerceAtLeast(1L) else engine.durationMs.coerceAtLeast(0L)
    val progress = if (window != null) ((position - window.startMs).toFloat() / total).coerceIn(0f, 1f) else 0f
    val bufMs = engine.stats.bufferedDurationMs ?: 0L
    val bufProgress = if (window != null) ((position + bufMs - window.startMs).toFloat() / total).coerceIn(progress, 1f) else 0f
    val remainMs = if (window != null) (window.endMs - position).coerceAtLeast(0L) else (engine.durationMs - position).coerceAtLeast(0L)
    val handle = rememberTvFocusHandle("vod-seek", onFocus = { ui.seekFocused = it })
    val focused by handle.focus
    val motion = IrisTheme.motion
    val trackHeight = animateFloatAsState(if (focused) 9f else 5f, motion.springOrFast(), label = "seek height")
    val thumbScale = animateFloatAsState(if (focused) 1.12f else 0.75f, motion.springOrFast(), label = "thumb scale")
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxWidth().height(54.dp)) {
        val trackWidthPx = with(density) { maxWidth.toPx() }
        val cardWidthPx = with(density) { 196.dp.toPx() }
        val anchorPct = progress.coerceIn(0.10f, 0.90f)
        val previewX = (trackWidthPx * anchorPct - cardWidthPx / 2f).coerceIn(0f, (trackWidthPx - cardWidthPx).coerceAtLeast(0f))
        if (focused && window != null) {
            LiquidGlassSurface(
                Modifier.align(Alignment.TopStart).width(196.dp).wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer {
                    translationX = previewX
                    translationY = -146.dp.toPx()
                },
                shape = RoundedCornerShape(15.dp),
                tier = LiquidGlassTier.SLAB,
                forceDark = true,
            ) {
                Column(Modifier.padding(5.dp)) {
                    val image = state.target.tvBackdrop()
                    IrisMediaPoster(
                        image, null, Modifier.fillMaxWidth(),
                        aspectRatio = 16f / 9f, cornerRadius = 11.dp, fallbackTitle = state.target.tvName(),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tvTime(position), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(
                            state.target.text("episodeName").ifBlank { "当前章节" },
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxSize().then(handle.modifier).clickable(remember { MutableInteractionSource() }, null, onClick = toggle),
            verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.Bottom),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tvTime(position), color = Color.White.copy(alpha = 0.90f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (window != null) {
                        Text("剩余 -${tvTime(remainMs)}", color = Color.White.copy(alpha = 0.60f), fontSize = 13.sp)
                    }
                }
                if (focused) {
                    Text(
                        if (window != null) "聚焦进度条时 ←/→ 步进 ±15s" else "当前片源暂不支持拖动进度",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                    )
                }
                Text(if (window != null) tvTime(window.endMs) else "直播/未知时长", color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(trackHeight.value.dp).background(Color.White.copy(alpha = 0.24f), CircleShape)) {
                    if (bufProgress > 0f) {
                        Box(Modifier.fillMaxWidth(bufProgress).fillMaxHeight().background(Color.White.copy(alpha = 0.36f), CircleShape))
                    }
                    if (progress > 0f) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(IrisTheme.accent.solid, CircleShape))
                    }
                }
                val thumbPx = with(density) { 18.dp.toPx() }
                Box(Modifier.size(18.dp).graphicsLayer {
                    translationX = (trackWidthPx * progress - thumbPx / 2f).coerceIn(0f, (trackWidthPx - thumbPx).coerceAtLeast(0f))
                    scaleX = thumbScale.value
                    scaleY = thumbScale.value
                }.background(Color.White, CircleShape))
            }
        }
    }
}

internal fun formatTvTelemetry(state: PlaybackState): String {
    val stats = state.engine.stats
    val dimensions = if (stats.videoWidth != null && stats.videoHeight != null) "${stats.videoWidth}×${stats.videoHeight}" else null
    val speed = stats.downloadBytesPerSec?.let {
        if (it >= 1_048_576) "%.1f MB/s".format(it / 1_048_576.0) else "%.0f KB/s".format(it / 1024.0)
    }
    val line = state.target.text("lineName", state.target.text("siteName")).ifBlank { null }
    return listOfNotNull(state.engine.engineKind.tvLabel(), dimensions, line, speed).joinToString(" · ")
}

@Composable
internal fun TvPlayerTelemetry(state: PlaybackState, modifier: Modifier = Modifier) {
    val info = formatTvTelemetry(state).ifBlank { "正在采样…" }
    LiquidGlassSurface(modifier, CircleShape, forceDark = true) {
        Text(info, Modifier.padding(horizontal = 15.dp, vertical = 7.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun TvDanmakuLayer(
    model: IrisAppViewModel,
    scene: PlaybackScene,
    hudVisible: Boolean,
    modifier: Modifier,
) {
    val playback by model.playback.state.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    val requestId = playback.engine.requestId
    val reduced = IrisTheme.motion.reduced
    val subtitleInset = if (hudVisible) 112.dp else 44.dp
    val danmakuState = if (scene == PlaybackScene.LIVE) {
        val anchorPos = playback.engine.positionMs
        val anchorPlaying = playback.engine.isPlaying && playback.engine.hasConfirmedFirstFrame
        val anchorRealtime = remember(requestId, anchorPos, anchorPlaying, playback.engine.playbackSpeed) {
            SystemClock.elapsedRealtime()
        }
        val cache = remember(requestId) { IdentityHashMap<JsonObject, DanmakuComment>() }
        remember(cache, live.danmaku, playback.danmaku, reduced, anchorPos, anchorRealtime, anchorPlaying) {
            val liveNow = anchorPos + if (anchorPlaying) {
                ((SystemClock.elapsedRealtime() - anchorRealtime) * playback.engine.playbackSpeed).toLong().coerceAtLeast(0L)
            } else 0L
            val mode = if (reduced) DanmakuMode.TOP else DanmakuMode.SCROLL
            val entries = live.danmaku.mapNotNull { entry ->
                val text = entry.text("text").trim()
                if (text.isEmpty()) null
                else cache[entry] ?: DanmakuComment(liveNow, mode, text, 0xFFFFFF).also { cache[entry] = it }
            }
            cache.keys.retainAll(live.danmaku.toSet())
            DanmakuState.empty(requestId, playback.danmaku).replace(requestId, entries)
        }
    } else {
        val xml = playback.coreState.text("danmakuXml").ifBlank { playback.target.text("danmakuXml") }
        val items = playback.coreState.items("danmaku").ifEmpty { playback.target.items("danmaku") }
        remember(requestId, xml, items, playback.danmaku, reduced) {
            val mode = if (reduced) DanmakuMode.TOP else DanmakuMode.SCROLL
            val parsed = when {
                xml.isNotBlank() -> runCatching { parseBilibiliDanmaku(StringReader(xml)) }.getOrDefault(emptyList())
                items.isNotEmpty() -> items.mapNotNull { entry ->
                    val text = entry.text("text").trim()
                    if (text.isEmpty()) null else DanmakuComment(
                        entry.number("positionMs", entry.number("timeMs")),
                        mode,
                        text,
                        entry.number("rgb", 0xFFFFFFL).toInt(),
                    )
                }
                else -> emptyList()
            }
            DanmakuState.empty(requestId, playback.danmaku).replace(requestId, parsed)
        }
    }
    IrisDanmakuOverlay(danmakuState, playback.engine, modifier, subtitleInset = subtitleInset, styleConfig = playback.danmakuStyle)
}

@Composable
internal fun rememberHudClock24(): String {
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var label by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(formatter) {
        while (true) {
            label = formatter.format(Date())
            delay((60_000L - System.currentTimeMillis() % 60_000L).coerceAtLeast(1000L))
        }
    }
    return label
}
