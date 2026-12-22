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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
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
private const val TEXT_CACHE_SIZE = 128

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

    internal fun visible(requestId: Long, positionMs: Long, speedFactor: Float): Sequence<Entry> = sequence {
        forEachVisible(requestId, positionMs, speedFactor) { yield(it) }
    }

    internal inline fun forEachVisible(
        requestId: Long,
        positionMs: Long,
        speedFactor: Float,
        draw: (Entry) -> Unit,
    ) {
        if (!enabled || this.requestId != requestId) return
        val start = positionMs - (SCROLL_DURATION_MS.toDouble() / speedFactor).toLong()
        var first = 0
        var end = entries.size
        while (first < end) {
            val middle = first + (end - first) / 2
            if (entries[middle].comment.positionMs < start) first = middle + 1 else end = middle
        }
        while (first < entries.size) {
            val entry = entries[first++]
            val timestamp = entry.comment.positionMs
            if (timestamp > positionMs) break
            if ((positionMs - timestamp) * speedFactor < entry.durationMs) draw(entry)
        }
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
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val elapsedMs = danmakuElapsed(playback)
    val font = styleConfig.fontSizeSp.takeIf { it.isFinite() && it > 0f } ?: 17f
    val opacity = styleConfig.opacity.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.9f
    val area = styleConfig.areaRatio.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.75f
    val speed = styleConfig.speedFactor.takeIf { it.isFinite() && it > 0f } ?: 1f
    val style = remember(font) { TextStyle(fontSize = font.sp, shadow = Shadow(Color.Black, Offset(1f, 1f), 3f)) }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val layouts = remember(measurer, style, density, layoutDirection) { DanmakuTextLayouts() }
    val occupied = remember { DanmakuLaneOccupancy() }
    Canvas(modifier.clipToBounds()) {
        val positionMs = playback.positionMs + elapsedMs.longValue
        val laneHeight = font.sp.toPx() + 9.dp.toPx()
        val visibleHeight = minOf(size.height * area, size.height - subtitleInset.toPx()).coerceAtLeast(0f)
        val lanes = (visibleHeight / laneHeight).toInt()
        if (lanes == 0 || opacity == 0f) return@Canvas
        occupied.reset(lanes)
        state.forEachVisible(playback.requestId, positionMs, speed) { entry ->
            val comment = entry.comment
            val lane = laneFor(comment.mode, entry.index, lanes)
            if (lane < 0) return@forEachVisible
            val layout = layouts.getOrPut(comment.text) {
                measurer.measure(comment.text, style, softWrap = false, maxLines = 1)
            }
            val width = layout.size.width.toFloat()
            val x = if (comment.mode == DanmakuMode.SCROLL) {
                val elapsed = (positionMs - comment.positionMs) * speed / entry.durationMs
                size.width - (size.width + width) * elapsed
            } else {
                (size.width - width) / 2
            }
            if (!occupied.tryOccupy(lane, x, x + width)) return@forEachVisible
            drawText(layout, color = Color(0xFF000000.toInt() or comment.rgb).copy(alpha = opacity), topLeft = Offset(x, lane * laneHeight))
        }
    }
}

// Keep full results so repeated strings can bypass TextMeasurer input creation and result copies.
private class DanmakuTextLayouts : LinkedHashMap<String, TextLayoutResult>(TEXT_CACHE_SIZE, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TextLayoutResult>): Boolean =
        size > TEXT_CACHE_SIZE
}

internal class DanmakuLaneOccupancy {
    private var laneHeads = IntArray(0)
    private var next = IntArray(64)
    private var leftEdges = FloatArray(64)
    private var rightEdges = FloatArray(64)
    private var spanCount = 0

    fun reset(lanes: Int) {
        if (lanes > laneHeads.size) laneHeads = IntArray(lanes)
        laneHeads.fill(-1, toIndex = lanes)
        spanCount = 0
    }

    fun tryOccupy(lane: Int, left: Float, right: Float): Boolean {
        var span = laneHeads[lane]
        while (span >= 0) {
            if (left < rightEdges[span] && right > leftEdges[span]) return false
            span = next[span]
        }
        if (spanCount == next.size) {
            val capacity = next.size * 2
            next = next.copyOf(capacity)
            leftEdges = leftEdges.copyOf(capacity)
            rightEdges = rightEdges.copyOf(capacity)
        }
        val slot = spanCount++
        leftEdges[slot] = left
        rightEdges[slot] = right
        next[slot] = laneHeads[lane]
        laneHeads[lane] = slot
        return true
    }
}

private fun laneFor(mode: DanmakuMode, index: Int, lanes: Int): Int {
    val fixedLanes = if (lanes >= 5) (lanes / 5).coerceAtLeast(1) else 0
    return when (mode) {
        DanmakuMode.TOP -> if (fixedLanes == 0) 0 else index % fixedLanes
        DanmakuMode.BOTTOM -> if (fixedLanes == 0) lanes - 1 else lanes - 1 - index % fixedLanes
        DanmakuMode.SCROLL -> {
            val first = if (fixedLanes == 0 && lanes >= 3) 1 else fixedLanes
            val count = lanes - 2 * first
            if (count > 0) first + index % count else -1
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
