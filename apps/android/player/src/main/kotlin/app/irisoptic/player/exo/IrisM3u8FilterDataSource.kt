package app.irisoptic.player.exo

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.net.URI

/**
 * In-process Media3 [DataSource] wrapper that intercepts `.m3u8` HLS media playlists
 * in memory and strips inserted `#EXT-X-DISCONTINUITY` ad splice blocks with zero local proxy ports.
 *
 * Non-playlist requests (`.ts`, `.mp4`, `.key`, etc.) pass directly through to [upstream]
 * without extra buffering.
 */
@OptIn(UnstableApi::class)
internal class IrisM3u8FilterDataSource(
    private val upstream: DataSource,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            IrisM3u8FilterDataSource(upstreamFactory.createDataSource())
    }

    private var bufferedBytes: ByteArray? = null
    private var readOffset: Int = 0
    private var activeUri: Uri? = null
    private var upstreamOpened: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        bufferedBytes = null
        readOffset = 0
        upstreamOpened = false

        val uri = dataSpec.uri
        if (isLocalStreamProxy(uri) || !looksLikeM3u8(uri)) {
            upstreamOpened = true
            val len = upstream.open(dataSpec)
            activeUri = upstream.uri ?: uri
            return len
        }

        upstreamOpened = true
        upstream.open(dataSpec)
        val resolvedUri = upstream.uri ?: uri
        activeUri = resolvedUri

        val rawBytes = readBounded(upstream, MAX_MANIFEST_BYTES)
        upstream.close()
        upstreamOpened = false

        val text = rawBytes.toString(Charsets.UTF_8)
        val outputBytes = if (text.contains("#EXTM3U") && !text.contains("#EXT-X-STREAM-INF")) {
            val cleaned = M3u8AdStripper.strip(text, resolvedUri.toString())
            cleaned.toByteArray(Charsets.UTF_8)
        } else {
            rawBytes
        }

        bufferedBytes = outputBytes
        readOffset = 0
        return outputBytes.size.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val mem = bufferedBytes
        if (mem != null) {
            if (readOffset >= mem.size) return C.RESULT_END_OF_INPUT
            val toRead = minOf(length, mem.size - readOffset)
            System.arraycopy(mem, readOffset, buffer, offset, toRead)
            readOffset += toRead
            return toRead
        }
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeUri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        bufferedBytes = null
        readOffset = 0
        activeUri = null
        if (upstreamOpened) {
            upstreamOpened = false
            upstream.close()
        }
    }

    private fun readBounded(source: DataSource, limitBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(8192)
        val buf = ByteArray(8192)
        var total = 0
        while (total < limitBytes) {
            val n = source.read(buf, 0, minOf(buf.size, limitBytes - total))
            if (n == C.RESULT_END_OF_INPUT || n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024

        private fun isLocalStreamProxy(uri: Uri): Boolean {
            val host = uri.host?.lowercase() ?: return false
            if (host != "127.0.0.1" && host != "localhost") return false
            return uri.path?.startsWith("/proxy/stream/") == true
        }

        private fun looksLikeM3u8(uri: Uri): Boolean {
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val path = uri.path?.lowercase().orEmpty()
            return path.endsWith(".m3u8") || uri.toString().lowercase().contains(".m3u8")
        }
    }
}

internal object M3u8AdStripper {
    private data class Seg(
        val duration: Double,
        val tags: List<String>,
        val uri: String,
        val keyLine: String?,
        val mapLine: String?,
    )

    private data class Block(val segs: MutableList<Seg> = mutableListOf()) {
        fun totalDuration(): Double = segs.sumOf { it.duration }
        fun dominantPrefix(): String =
            segs.groupingBy { dirPrefix(it.uri) }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        fun allExplicitAd(): Boolean = segs.isNotEmpty() && segs.all { isExplicitAd(it.uri) }
    }

    fun strip(playlist: String, baseUrl: String): String {
        val cleaned = playlist.trimStart('\uFEFF')
        if (!cleaned.contains("#EXTM3U") || cleaned.contains("#EXT-X-STREAM-INF")) return playlist

        val base = runCatching { URI(baseUrl.trim()) }.getOrNull()
        val headers = mutableListOf<String>()
        val blocks = mutableListOf(Block())
        val pendingTags = mutableListOf<String>()
        var pendingDuration = 0.0
        var activeKey: String? = null
        var activeMap: String? = null
        var hasEndlist = false
        var seenSegment = false

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line == "#EXT-X-ENDLIST" -> hasEndlist = true
                line == "#EXT-X-DISCONTINUITY" -> {
                    if (blocks.last().segs.isNotEmpty()) blocks.add(Block())
                }
                line.startsWith("#EXT-X-KEY:") -> activeKey = rewriteTagUri(line, base)
                line.startsWith("#EXT-X-MAP:") -> activeMap = rewriteTagUri(line, base)
                line.startsWith("#EXTINF:") -> {
                    seenSegment = true
                    pendingDuration = parseDuration(line)
                    pendingTags.add(line)
                }
                line.startsWith("#") -> {
                    if (!seenSegment) headers.add(line) else pendingTags.add(line)
                }
                else -> {
                    seenSegment = true
                    val resolved = resolveUri(line, base)
                    blocks.last().segs.add(
                        Seg(pendingDuration, pendingTags.toList(), resolved, activeKey, activeMap),
                    )
                    pendingTags.clear()
                    pendingDuration = 0.0
                }
            }
        }

        val nonEmpty = blocks.filter { it.segs.isNotEmpty() }
        if (nonEmpty.isEmpty()) return playlist

        val kept = selectKeptBlocks(nonEmpty)
        return render(headers, kept, hasEndlist)
    }

    private fun selectKeptBlocks(blocks: List<Block>): List<Block> {
        if (blocks.size == 1) {
            val keptSegs = blocks[0].segs.filterNot { isExplicitAd(it.uri) }.toMutableList()
            return if (keptSegs.isEmpty()) blocks else listOf(Block(keptSegs))
        }

        val totalDur = blocks.sumOf { it.totalDuration() }
        val totalSegs = blocks.sumOf { it.segs.size }
        val prefixDurs = HashMap<String, Double>()
        for (b in blocks) {
            val p = b.dominantPrefix()
            prefixDurs[p] = (prefixDurs[p] ?: 0.0) + b.totalDuration()
        }
        val mainPrefix = prefixDurs.maxByOrNull { it.value }?.key.orEmpty()

        val kept = mutableListOf<Block>()
        var removedDur = 0.0
        var removedSegs = 0
        for (i in blocks.indices) {
            val b = blocks[i]
            val dur = b.totalDuration()
            val count = b.segs.size
            val isShort = dur <= 45.0 && count <= 15 && (totalDur <= 0.0 || dur < totalDur * 0.15)
            val isAd = isShort && (
                b.allExplicitAd() ||
                    (mainPrefix.isNotEmpty() && b.dominantPrefix() != mainPrefix) ||
                    (i > 0 && i + 1 < blocks.size && count <= 10 && dur <= 35.0 &&
                        blocks[i - 1].dominantPrefix() == mainPrefix &&
                        blocks[i + 1].dominantPrefix() == mainPrefix &&
                        isStemOutlier(blocks[i - 1].segs, b.segs, blocks[i + 1].segs))
                )
            if (isAd) {
                removedDur += dur
                removedSegs += count
            } else {
                kept.add(b)
            }
        }

        if (kept.isEmpty() || (totalDur > 0.0 && removedDur > totalDur * 0.40) || removedSegs > totalSegs / 2) {
            return blocks
        }
        return kept
    }

    private fun render(headers: List<String>, blocks: List<Block>, hasEndlist: Boolean): String {
        val sb = StringBuilder(4096)
        if (headers.isEmpty() || !headers[0].startsWith("#EXTM3U")) sb.append("#EXTM3U\n")
        for (h in headers) sb.append(h).append('\n')

        var lastKey: String? = null
        var lastMap: String? = null
        blocks.forEachIndexed { idx, block ->
            if (idx > 0) sb.append("#EXT-X-DISCONTINUITY\n")
            for (seg in block.segs) {
                if (seg.keyLine != lastKey) {
                    seg.keyLine?.let { sb.append(it).append('\n') }
                    lastKey = seg.keyLine
                }
                if (seg.mapLine != lastMap) {
                    seg.mapLine?.let { sb.append(it).append('\n') }
                    lastMap = seg.mapLine
                }
                for (tag in seg.tags) sb.append(tag).append('\n')
                sb.append(seg.uri).append('\n')
            }
        }
        if (hasEndlist) sb.append("#EXT-X-ENDLIST\n")
        return sb.toString()
    }

    private fun parseDuration(line: String): Double =
        line.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0

    private fun resolveUri(raw: String, base: URI?): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
        return base?.let { runCatching { it.resolve(trimmed).toString() }.getOrNull() } ?: trimmed
    }

    private fun rewriteTagUri(line: String, base: URI?): String {
        val idx = line.indexOf("URI=\"")
        if (idx < 0) return line
        val start = idx + 5
        val end = line.indexOf('"', start)
        if (end < 0) return line
        val resolved = resolveUri(line.substring(start, end), base)
        return line.substring(0, start) + resolved + line.substring(end)
    }

    private fun dirPrefix(uri: String): String =
        runCatching {
            val u = URI(uri)
            val host = u.host?.lowercase().orEmpty()
            val path = u.path.orEmpty()
            val slash = path.lastIndexOf('/')
            host + if (slash >= 0) path.substring(0, slash + 1) else "/"
        }.getOrElse { uri.substringBeforeLast('/', "") }

    private fun isExplicitAd(uri: String): Boolean {
        val l = uri.lowercase()
        return l.contains("/ad/") || l.contains("/ads/") || l.contains("/advert") ||
            l.contains("guanggao") || l.contains("adjump")
    }

    private fun alphaStem(uri: String): String {
        val file = uri.substringBefore('?').substringAfterLast('/')
        return file.takeWhile { !it.isDigit() && it != '.' }.lowercase()
    }

    private fun isStemOutlier(prev: List<Seg>, mid: List<Seg>, next: List<Seg>): Boolean {
        val p = prev.lastOrNull()?.let { alphaStem(it.uri) }.orEmpty()
        val m = mid.firstOrNull()?.let { alphaStem(it.uri) }.orEmpty()
        val n = next.firstOrNull()?.let { alphaStem(it.uri) }.orEmpty()
        return p.isNotEmpty() && p == n && m != p
    }
}
