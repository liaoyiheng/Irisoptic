package app.irisoptic.player.danmaku

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.player.engine.PlayerSnapshot
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader

private const val SCROLL_DURATION_MS = 8_000L
private const val FIXED_DURATION_MS = 4_000L

enum class DanmakuMode { SCROLL, BOTTOM, TOP }

@Immutable
data class DanmakuStyleConfig(
    val fontSizeSp: Float = 17f,
    val opacity: Float = 0.9f,
    val areaRatio: Float = 0.75f,
    val speedFactor: Float = 1.0f,
)

data class DanmakuComment(val positionMs: Long, val mode: DanmakuMode, val text: String, val rgb: Int = 0xFFFFFF)

class DanmakuState private constructor(
    val requestId: Long,
    val enabled: Boolean,
    private val entries: List<Entry>,
) {
    val isEmpty: Boolean get() = entries.isEmpty()

    internal data class Entry(val index: Int, val comment: DanmakuComment) {
        val durationMs = if (comment.mode == DanmakuMode.SCROLL) SCROLL_DURATION_MS else FIXED_DURATION_MS
    }

    fun reset(requestId: Long): DanmakuState = empty(requestId, enabled)

    fun replace(requestId: Long, comments: List<DanmakuComment>): DanmakuState {
        if (this.requestId != requestId) return this
        val sorted = comments.filter { it.positionMs >= 0 && it.text.isNotBlank() }.sortedBy { it.positionMs }
        return DanmakuState(requestId, enabled, sorted.mapIndexed(::Entry))
    }

    fun setEnabled(enabled: Boolean): DanmakuState = DanmakuState(requestId, enabled, entries)

    internal fun visible(requestId: Long, positionMs: Long, speedFactor: Float): Sequence<Entry> {
        if (!enabled || this.requestId != requestId) return emptySequence()
        val start = positionMs - (SCROLL_DURATION_MS.toDouble() / speedFactor).toLong()
        val index = entries.binarySearchBy(start) { it.comment.positionMs }
        var first = if (index < 0) -index - 1 else index
        while (first > 0 && entries[first - 1].comment.positionMs == start) first--
        return entries.subList(first, entries.size).asSequence().takeWhile { it.comment.positionMs <= positionMs }
            .filter { (positionMs - it.comment.positionMs) * speedFactor < it.durationMs }
    }

    companion object {
        fun empty(requestId: Long, enabled: Boolean = true) = DanmakuState(requestId, enabled, emptyList())
    }
}

/** Reads the Bilibili XML `d` records and ignores unsupported display modes. */
fun parseBilibiliDanmaku(reader: Reader): List<DanmakuComment> {
    val parser = XmlPullParserFactory.newInstance().newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(reader)
    val comments = mutableListOf<DanmakuComment>()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG || parser.name != "d") continue
        val attributes = parser.getAttributeValue(null, "p")?.split(',').orEmpty()
        val seconds = attributes.getOrNull(0)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
        val mode = when (attributes.getOrNull(1)) {
            "1" -> DanmakuMode.SCROLL
            "4" -> DanmakuMode.BOTTOM
            "5" -> DanmakuMode.TOP
            else -> null
        }
        val rgb = attributes.getOrNull(3)?.toIntOrNull()?.takeIf { it in 0..0xFFFFFF } ?: 0xFFFFFF
        val text = parser.nextText().trim()
        if (seconds != null && mode != null && text.isNotEmpty()) {
            comments.add(DanmakuComment((seconds * 1000).toLong(), mode, text, rgb))
        }
    }
    return comments
}

@Composable
fun IrisDanmakuOverlay(
    state: DanmakuState,
    playback: PlayerSnapshot,
    modifier: Modifier = Modifier,
    subtitleInset: Dp = 56.dp,
    styleConfig: DanmakuStyleConfig = DanmakuStyleConfig(),
) {
    if (!state.enabled || state.isEmpty || state.requestId != playback.requestId || !playback.hasConfirmedFirstFrame) return
    val measurer = rememberTextMeasurer()
    val elapsedMs = danmakuElapsed(playback)
    val font = styleConfig.fontSizeSp.takeIf { it.isFinite() && it > 0f } ?: 17f
    val opacity = styleConfig.opacity.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.9f
    val area = styleConfig.areaRatio.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.75f
    val speed = styleConfig.speedFactor.takeIf { it.isFinite() && it > 0f } ?: 1f
    val style = remember(font) { TextStyle(fontSize = font.sp, shadow = Shadow(Color.Black, Offset(1f, 1f), 3f)) }
    Canvas(modifier.clipToBounds()) {
        val positionMs = playback.positionMs + elapsedMs.longValue
        val laneHeight = font.sp.toPx() + 9.dp.toPx()
        val visibleHeight = minOf(size.height * area, size.height - subtitleInset.toPx()).coerceAtLeast(0f)
        val lanes = (visibleHeight / laneHeight).toInt()
        if (lanes == 0 || opacity == 0f) return@Canvas
        val occupied = mutableMapOf<Int, MutableList<ClosedFloatingPointRange<Float>>>()
        for (entry in state.visible(playback.requestId, positionMs, speed)) {
            val comment = entry.comment
            val lane = laneFor(comment.mode, entry.index, lanes) ?: continue
            val layout = measurer.measure(comment.text, style, softWrap = false, maxLines = 1)
            val width = layout.size.width.toFloat()
            val x = if (comment.mode == DanmakuMode.SCROLL) {
                val elapsed = (positionMs - comment.positionMs) * speed / entry.durationMs
                size.width - (size.width + width) * elapsed
            } else {
                (size.width - width) / 2
            }
            val spans = occupied.getOrPut(lane) { mutableListOf() }
            if (spans.any { x < it.endInclusive && x + width > it.start }) continue
            spans.add(x..(x + width))
            drawText(layout, color = Color(0xFF000000.toInt() or comment.rgb).copy(alpha = opacity), topLeft = Offset(x, lane * laneHeight))
        }
    }
}

private fun laneFor(mode: DanmakuMode, index: Int, lanes: Int): Int? {
    val fixedLanes = if (lanes >= 5) (lanes / 5).coerceAtLeast(1) else 0
    return when (mode) {
        DanmakuMode.TOP -> if (fixedLanes == 0) 0 else index % fixedLanes
        DanmakuMode.BOTTOM -> if (fixedLanes == 0) lanes - 1 else lanes - 1 - index % fixedLanes
        DanmakuMode.SCROLL -> {
            val first = if (fixedLanes == 0 && lanes >= 3) 1 else fixedLanes
            val count = lanes - 2 * first
            if (count > 0) first + index % count else null
        }
    }
}

@Composable
private fun danmakuElapsed(playback: PlayerSnapshot): LongState {
    val elapsedMs = remember(playback.requestId, playback.positionMs, playback.isPlaying, playback.playbackSpeed) {
        mutableLongStateOf(0L)
    }
    LaunchedEffect(playback.requestId, playback.positionMs, playback.isPlaying, playback.playbackSpeed, playback.hasConfirmedFirstFrame) {
        if (!playback.isPlaying || !playback.hasConfirmedFirstFrame) return@LaunchedEffect
        val origin = withFrameNanos { it }
        while (true) withFrameNanos { elapsedMs.longValue = ((it - origin) / 1_000_000.0 * playback.playbackSpeed).toLong() }
    }
    return elapsedMs
}
