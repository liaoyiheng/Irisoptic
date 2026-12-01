package app.irisoptic.player.danmaku

import android.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.kuaishou.akdanmaku.ui.DanmakuView
import java.util.concurrent.atomic.AtomicLong

enum class IrisDanmakuMode {
    SCROLL,
    TOP,
    BOTTOM,
}

data class IrisDanmakuEntry(
    val timeMs: Long,
    val mode: IrisDanmakuMode = IrisDanmakuMode.SCROLL,
    val colorRgb: Int = 0xFFFFFF,
    val text: String,
)

data class DanmakuOverlayConfig(
    val enabled: Boolean = true,
    val alpha: Float = 0.85f,
    val textScale: Float = 1.0f,
    val speedFactor: Float = 1.0f,
)

internal fun mapIrisDanmakuEntryToAkItem(
    entry: IrisDanmakuEntry,
    danmakuId: Long,
): DanmakuItemData {
    val akMode = when (entry.mode) {
        IrisDanmakuMode.SCROLL -> DanmakuItemData.DANMAKU_MODE_ROLLING
        IrisDanmakuMode.TOP -> DanmakuItemData.DANMAKU_MODE_CENTER_TOP
        IrisDanmakuMode.BOTTOM -> DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
    }
    val argbColor = (0xFF shl 24) or (entry.colorRgb and 0x00FFFFFF)
    return DanmakuItemData(
        danmakuId = danmakuId,
        position = entry.timeMs.coerceAtLeast(0L),
        content = entry.text.trim(),
        mode = akMode,
        textSize = 22,
        textColor = argbColor,
        score = 5,
        danmakuStyle = DanmakuItemData.DANMAKU_STYLE_NONE,
    )
}

@Stable
class IrisDanmakuController {
    private val player: DanmakuPlayer = DanmakuPlayer(SimpleRenderer())
    private val idGenerator = AtomicLong(1L)
    private var config: DanmakuConfig = DanmakuConfig(
        visibility = true,
        alpha = 0.85f,
        textSizeScale = 1.0f,
        timeFactor = 1.0f,
        screenPart = 0.75f,
    )
    private var started = false
    private var sampleIndex = 0
    private var boundView: DanmakuView? = null
    private var currentDanmakuData: List<DanmakuItemData> = emptyList()
    private var lastAppliedEntries: List<IrisDanmakuEntry>? = null

    internal fun bindView(view: DanmakuView) {
        val isNewView = boundView !== view
        runCatching {
            if (isNewView) {
                player.bindView(view)
                boundView = view
            }
            if (!started) {
                player.start(config)
                started = true
            }
            if (isNewView && currentDanmakuData.isNotEmpty()) {
                player.updateData(currentDanmakuData)
            }
        }
    }

    fun setDanmakuList(items: List<IrisDanmakuEntry>) {
        if (lastAppliedEntries == items) return
        lastAppliedEntries = items
        val mapped = items
            .asSequence()
            .filter { it.text.isNotBlank() }
            .sortedBy { it.timeMs.coerceAtLeast(0L) }
            .map { entry -> mapIrisDanmakuEntryToAkItem(entry, idGenerator.getAndIncrement()) }
            .toList()
        currentDanmakuData = mapped
        runCatching {
            if (boundView != null) {
                if (!started) {
                    player.start(config)
                    started = true
                }
                player.updateData(mapped)
            }
        }
    }

    fun applyConfig(overlayConfig: DanmakuOverlayConfig) {
        val safeAlpha = overlayConfig.alpha.coerceIn(0.1f, 1.0f)
        val safeScale = overlayConfig.textScale.coerceIn(0.6f, 2.0f)
        val safeSpeed = overlayConfig.speedFactor.coerceIn(0.5f, 2.0f)
        val updated = config.copy(
            visibility = overlayConfig.enabled,
            alpha = safeAlpha,
            textSizeScale = safeScale,
            timeFactor = safeSpeed,
        )
        updated.updateVisibility()
        updated.updateMeasure()
        updated.updateLayout()
        updated.updateRender()
        config = updated
        runCatching {
            player.updateConfig(updated)
            player.updatePlaySpeed(safeSpeed)
        }
    }

    fun syncPlayback(isPlaying: Boolean, positionMs: Long) {
        runCatching {
            if (!started) {
                player.start(config)
                started = true
            }
            if (isPlaying) {
                val drift = kotlin.math.abs(player.getCurrentTimeMs() - positionMs)
                if (drift > 1500L) {
                    player.seekTo(positionMs)
                }
                player.start(config)
            } else {
                player.pause()
            }
        }
    }

    fun sendSampleDanmaku(customText: String? = null) {
        val text = customText?.takeIf { it.isNotBlank() }
            ?: SAMPLE_LINES[sampleIndex++ % SAMPLE_LINES.size]
        val position = runCatching { player.getCurrentTimeMs() }.getOrDefault(0L) + 120L
        val item = DanmakuItemData(
            danmakuId = idGenerator.getAndIncrement(),
            position = position,
            content = text,
            mode = DanmakuItemData.DANMAKU_MODE_ROLLING,
            textSize = 24,
            textColor = SAMPLE_COLORS[(sampleIndex) % SAMPLE_COLORS.size],
            score = 9,
            danmakuStyle = DanmakuItemData.DANMAKU_STYLE_SELF_SEND,
        )
        runCatching {
            if (!started) {
                player.start(config)
                started = true
            }
            player.send(item)
        }
    }

    fun release() {
        boundView = null
        currentDanmakuData = emptyList()
        lastAppliedEntries = null
        runCatching {
            if (!player.isReleased) {
                player.release()
            }
        }
    }

    companion object {
        private val SAMPLE_LINES = listOf(
            "Irisoptic 弹幕测试：画面流畅！",
            "Media3 + Jellyfin FFmpeg 软解就绪",
            "支持一键切换 libmpv 内核",
            "高能预警 233333",
            "AkDanmaku 叠层渲染正常",
        )
        private val SAMPLE_COLORS = listOf(
            Color.WHITE,
            0xFF7DD3FC.toInt(),
            0xFFFDE047.toInt(),
            0xFF86EFAC.toInt(),
            0xFFFCA5A5.toInt(),
        )
    }
}

@Composable
fun rememberIrisDanmakuController(): IrisDanmakuController {
    val controller = remember { IrisDanmakuController() }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    return controller
}

@Composable
fun IrisDanmakuOverlay(
    controller: IrisDanmakuController,
    config: DanmakuOverlayConfig,
    isPlaying: Boolean,
    positionMs: Long,
    modifier: Modifier = Modifier,
    danmakuItems: List<IrisDanmakuEntry> = emptyList(),
) {
    LaunchedEffect(config) {
        controller.applyConfig(config)
    }
    LaunchedEffect(danmakuItems) {
        controller.setDanmakuList(danmakuItems)
    }
    LaunchedEffect(isPlaying, positionMs / 1000L) {
        controller.syncPlayback(isPlaying = isPlaying, positionMs = positionMs)
    }
    if (!config.enabled) return

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            DanmakuView(context).also { view ->
                controller.bindView(view)
            }
        },
        update = { view ->
            controller.bindView(view)
        },
    )
}
