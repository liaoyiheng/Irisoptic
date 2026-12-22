package app.irisoptic.uimobile.live

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.player.danmaku.DanmakuStyleConfig

private const val LIVE_DANMAKU_BASE_DURATION_MS = 7_500L
private const val LIVE_DANMAKU_MAX_ACTIVE = 48

private data class FlyingDanmakuEntry(
    val id: String,
    val text: String,
    val colorArgb: Int,
    val spawnedAtMs: Long,
    val laneSeed: Int,
)

/**
 * Real-time flying danmaku overlay for live rooms, consuming [LiveDanmakuUi] items
 * with configurable display area, opacity, font size, speed, and reduced-motion fallback.
 */
@Composable
fun LiveDanmakuOverlay(
    danmaku: List<LiveDanmakuUi>,
    enabled: Boolean,
    styleConfig: DanmakuStyleConfig,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    blocklist: List<String> = emptyList(),
) {
    val visibleDanmaku = remember(danmaku, blocklist) { filterBlockedDanmaku(danmaku, blocklist) }
    if (!enabled || visibleDanmaku.isEmpty()) return

    val fontSp = styleConfig.fontSizeSp.takeIf { it.isFinite() && it > 0f }?.coerceIn(11f, 28f) ?: 16f
    val opacity = styleConfig.opacity.takeIf(Float::isFinite)?.coerceIn(0.15f, 1f) ?: 0.9f
    val areaRatio = styleConfig.areaRatio.takeIf(Float::isFinite)?.coerceIn(0.2f, 1f) ?: 0.5f
    val speedFactor = styleConfig.speedFactor.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.5f, 2f) ?: 1f

    if (reducedMotion) {
        ReducedMotionLiveDanmaku(
            danmaku = visibleDanmaku,
            fontSp = fontSp,
            opacity = opacity,
            modifier = modifier,
        )
        return
    }

    val durationMs = (LIVE_DANMAKU_BASE_DURATION_MS / speedFactor).toLong().coerceAtLeast(3_000L)
    val entries = rememberFlyingEntries(visibleDanmaku, blocklist, durationMs)
    if (entries.isNotEmpty()) {
        FlyingDanmakuCanvas(entries, fontSp, areaRatio, opacity, durationMs, modifier)
    }
}

@Composable
private fun rememberFlyingEntries(
    visibleDanmaku: List<LiveDanmakuUi>,
    blocklist: List<String>,
    durationMs: Long,
): List<FlyingDanmakuEntry> {
    val seenIds = remember { LinkedHashSet<String>() }
    val activeEntries = remember { mutableStateListOf<FlyingDanmakuEntry>() }
    var laneCounter by remember { mutableLongStateOf(0L) }
    LaunchedEffect(visibleDanmaku, blocklist) {
        val currentNow = SystemClock.uptimeMillis()
        val keywords = blocklist.map { it.trim() }.filter { it.isNotEmpty() }
        if (keywords.isNotEmpty()) {
            activeEntries.removeAll { entry -> keywords.any { entry.text.contains(it, ignoreCase = true) } }
        }
        for (item in visibleDanmaku) {
            if (seenIds.add(item.id)) {
                val seed = (laneCounter++).toInt()
                activeEntries.add(
                    FlyingDanmakuEntry(
                        id = item.id,
                        text = item.text,
                        colorArgb = item.colorArgb,
                        spawnedAtMs = currentNow,
                        laneSeed = seed,
                    ),
                )
            }
        }
        while (activeEntries.size > LIVE_DANMAKU_MAX_ACTIVE) {
            activeEntries.removeAt(0)
        }
        if (seenIds.size > 240) {
            val activeSet = activeEntries.mapTo(HashSet()) { it.id }
            seenIds.retainAll(activeSet)
        }
    }

    val oldest = activeEntries.firstOrNull()?.spawnedAtMs
    LaunchedEffect(oldest, durationMs) {
        if (oldest == null) return@LaunchedEffect
        kotlinx.coroutines.delay((oldest + durationMs - SystemClock.uptimeMillis()).coerceAtLeast(0L))
        val cutoff = SystemClock.uptimeMillis() - durationMs
        while (activeEntries.isNotEmpty() && activeEntries[0].spawnedAtMs <= cutoff) {
            activeEntries.removeAt(0)
        }
    }
    return activeEntries.toList()
}

private data class MeasuredEntry(val entry: FlyingDanmakuEntry, val layout: TextLayoutResult)

@Composable
private fun FlyingDanmakuCanvas(
    entries: List<FlyingDanmakuEntry>,
    fontSp: Float,
    areaRatio: Float,
    opacity: Float,
    durationMs: Long,
    modifier: Modifier,
) {
    var nowMs by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { nowMs = SystemClock.uptimeMillis() }
    }
    val textMeasurer = rememberTextMeasurer(cacheSize = 128)
    val textStyle = remember(fontSp) {
        TextStyle(
            fontSize = fontSp.sp,
            fontWeight = FontWeight.Medium,
            shadow = Shadow(
                color = Color(0xCC000000),
                offset = Offset(1.2f, 1.2f),
                blurRadius = 3.5f,
            ),
        )
    }

    val measured = remember(entries, textMeasurer, textStyle, LocalLayoutDirection.current) {
        entries.map { entry ->
            MeasuredEntry(entry, textMeasurer.measure(entry.text, style = textStyle, softWrap = false, maxLines = 1))
        }
    }
    val lanes = remember { LaneBuffer() }
    Canvas(modifier = modifier.clipToBounds()) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val frame = nowMs
        val laneHeight = fontSp.sp.toPx() + 8.dp.toPx()
        val laneCount = (size.height * areaRatio / laneHeight).toInt().coerceAtLeast(1)
        val gap = 18.dp.toPx()
        val top = 6.dp.toPx()
        lanes.reset()
        for (index in measured.indices) {
            val (entry, layout) = measured[index]
            val elapsed = (frame - entry.spawnedAtMs).coerceAtLeast(0L)
            if (elapsed >= durationMs) continue
            val width = layout.size.width.toFloat()
            val x = size.width - (size.width + width) * (elapsed.toFloat() / durationMs)
            val lane = lanes.claim(entry.laneSeed, laneCount, x, x + width + gap)
            if (lane < 0) continue
            drawText(
                textLayoutResult = layout,
                color = Color(entry.colorArgb).copy(alpha = opacity),
                topLeft = Offset(x, top + lane * laneHeight),
            )
        }
    }
}

private class LaneBuffer {
    private val lanes = IntArray(LIVE_DANMAKU_MAX_ACTIVE)
    private val starts = FloatArray(LIVE_DANMAKU_MAX_ACTIVE)
    private val ends = FloatArray(LIVE_DANMAKU_MAX_ACTIVE)
    private var used = 0

    fun reset() { used = 0 }

    fun claim(seed: Int, count: Int, start: Float, end: Float): Int {
        val preferred = (seed % count + count) % count
        for (offset in 0 until count) {
            val lane = (preferred + offset) % count
            if (overlaps(lane, start, end)) continue
            lanes[used] = lane
            starts[used] = start
            ends[used++] = end
            return lane
        }
        return -1
    }

    private fun overlaps(lane: Int, start: Float, end: Float): Boolean {
        for (i in 0 until used) {
            if (lanes[i] == lane && start < ends[i] && end > starts[i]) return true
        }
        return false
    }
}

@Composable
private fun ReducedMotionLiveDanmaku(
    danmaku: List<LiveDanmakuUi>,
    fontSp: Float,
    opacity: Float,
    modifier: Modifier = Modifier,
) {
    val latest = remember(danmaku) { danmaku.takeLast(3) }
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        latest.forEach { item ->
            Text(
                text = "${item.sender}: ${item.text}",
                color = Color(item.colorArgb).copy(alpha = opacity),
                fontSize = (fontSp - 2f).coerceAtLeast(11f).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x88000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}
