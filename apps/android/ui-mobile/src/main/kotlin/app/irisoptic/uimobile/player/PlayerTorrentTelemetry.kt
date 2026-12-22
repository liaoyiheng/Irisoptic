package app.irisoptic.uimobile.player

import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal fun formatTorrentBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0)
    return when {
        value >= (1L shl 30) -> String.format(Locale.US, "%.1f GB", value / 1073741824.0)
        value >= (1L shl 20) -> String.format(Locale.US, "%.1f MB", value / 1048576.0)
        value >= 1024 -> String.format(Locale.US, "%.1f KB", value / 1024.0)
        else -> "$value B"
    }
}

internal fun formatTorrentCacheBytes(bytes: Long) = formatTorrentBytes(bytes)
    .replace(".0 GB", " GB").replace(".0 MB", " MB")

internal data class TorrentTelemetry(
    val state: String,
    val download: String,
    val upload: String,
    val peers: String,
    val buffered: String,
    val progress: String,
    val cache: String,
) {
    private val label get() = when (state) {
        "fetching_metadata" -> "正在解析磁力元数据…"
        "buffering" -> "磁力缓冲中…"
        "streaming" -> "传输中"
        "stalled" -> "正在寻找更多加速节点…"
        "error" -> "磁力解析或连接失败"
        else -> "等待磁力状态"
    }

    fun hud(loading: Boolean, controlsVisible: Boolean): String? = when {
        state == "streaming" && !loading && !controlsVisible -> null
        state == "fetching_metadata" -> "$label · 已连 $peers 节点"
        state == "error" -> label
        state == "stalled" -> "$label · $download · $peers 节点"
        else -> "${if (loading) "磁力缓冲中…" else label} · $download · $peers 节点 · 已缓冲 $buffered"
    }

    fun rows() = listOf(
        PlayerStatRow("传输模式", "P2P 磁力边下边播"),
        PlayerStatRow("磁力状态", label),
        PlayerStatRow("下载速度", download),
        PlayerStatRow("上传速度", upload),
        PlayerStatRow("连接节点", peers),
        PlayerStatRow("已缓冲", buffered),
        PlayerStatRow("总进度", progress),
        PlayerStatRow("临时缓存 / 上限", cache),
    )
}

internal fun JsonObject?.torrentTelemetry(): TorrentTelemetry? {
    val event = this ?: return null
    fun field(key: String) = event[key] as? JsonPrimitive
    fun number(key: String) = field(key)?.longOrNull?.coerceAtLeast(0) ?: 0L
    fun size(key: String) = formatTorrentBytes(number(key))
    val connected = number("peersConnected")
    val total = number("peersTotal")
    val fraction = field("progress")?.doubleOrNull?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
    return TorrentTelemetry(
        state = field("state")?.content.orEmpty(),
        download = size("downloadSpeedBps") + "/s",
        upload = size("uploadSpeedBps") + "/s",
        peers = if (total > 0) "$connected/$total" else connected.toString(),
        buffered = size("bufferedBytes"),
        progress = String.format(Locale.US, "%.1f%%", fraction * 100),
        cache = formatTorrentCacheBytes(number("cacheBytes")) + " / " + size("cacheLimitBytes"),
    )
}
