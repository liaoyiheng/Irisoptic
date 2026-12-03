package app.irisoptic.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Local storage for 16:9 watch-history video frame thumbnails.
 *
 * Files are named `<sha256_prefix_24(siteKey|itemId)>_<epochMs>.jpg` inside app-private
 * `filesDir/history_thumbs` so every updated frame produces a distinct URI (no stale Coil
 * memory cache) while keeping SQLite / UniFFI records untouched.
 */
object IrisHistoryThumbStore {
    private const val THUMB_DIR = "history_thumbs"
    private const val THUMB_MAX_WIDTH = 640
    private const val THUMB_MAX_HEIGHT = 360
    private const val JPEG_QUALITY = 82
    private const val BLANK_GRID_SIZE = 8
    private const val BLANK_AVG_LUMA_MAX = 14.0
    private const val BLANK_PEAK_LUMA_MAX = 36.0
    private const val FLAT_DARK_SPREAD_MAX = 6.0
    private const val FLAT_DARK_AVG_LUMA_MAX = 24.0

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var initialized = false
    private var cachedDir: File? = null
    private val latestFileByHash = HashMap<String, File>()

    var thumbRevision: Long by mutableLongStateOf(0L)
        private set

    fun computeHashKey(siteKey: String, itemId: String): String? {
        val s = siteKey.trim()
        val i = itemId.trim()
        if (s.isEmpty() || i.isEmpty()) return null
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$s|$i".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(24)
        for (idx in 0 until 12) {
            sb.append(String.format(Locale.ROOT, "%02x", bytes[idx].toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun resolveThumbUri(context: Context, siteKey: String, itemId: String): String? {
        val hash = computeHashKey(siteKey, itemId) ?: return null
        val file = synchronized(lock) {
            hydrateLocked(context)
            latestFileByHash[hash]
        } ?: return null

        if (!file.exists() || file.length() <= 0L) {
            synchronized(lock) {
                if (latestFileByHash[hash] == file) {
                    latestFileByHash.remove(hash)
                }
            }
            return null
        }
        return Uri.fromFile(file).toString()
    }

    fun resolvePreferredArtworkUrl(
        context: Context,
        siteKey: String,
        itemId: String,
        fallbackPosterUrl: String?,
    ): String? {
        return resolveThumbUri(context, siteKey, itemId)
            ?: fallbackPosterUrl?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun rawTempFile(context: Context, siteKey: String, itemId: String): File? {
        val hash = computeHashKey(siteKey, itemId) ?: return null
        val dir = synchronized(lock) { resolveDirLocked(context) } ?: return null
        return File(dir, ".raw_${hash}_${System.currentTimeMillis()}.jpg")
    }

    fun isLikelyBlankFrame(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return true

        val xStart = max(0, (w * 0.15).toInt())
        val xEnd = max(xStart + 1, (w * 0.85).toInt())
        val yStart = max(0, (h * 0.15).toInt())
        val yEnd = max(yStart + 1, (h * 0.85).toInt())

        var sumLuma = 0.0
        var minLuma = 255.0
        var maxLuma = 0.0
        var count = 0

        for (gy in 0 until BLANK_GRID_SIZE) {
            val y = (yStart + ((yEnd - yStart) * (gy * 2 + 1)) / (BLANK_GRID_SIZE * 2))
                .coerceIn(0, h - 1)
            for (gx in 0 until BLANK_GRID_SIZE) {
                val x = (xStart + ((xEnd - xStart) * (gx * 2 + 1)) / (BLANK_GRID_SIZE * 2))
                    .coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                val luma = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                sumLuma += luma
                minLuma = min(minLuma, luma)
                maxLuma = max(maxLuma, luma)
                count++
            }
        }
        if (count == 0) return true
        val avgLuma = sumLuma / count.toDouble()
        val spread = maxLuma - minLuma
        return (avgLuma < BLANK_AVG_LUMA_MAX && maxLuma < BLANK_PEAK_LUMA_MAX) ||
            (spread < FLAT_DARK_SPREAD_MAX && avgLuma < FLAT_DARK_AVG_LUMA_MAX)
    }

    fun saveBitmapAtomically(
        context: Context,
        siteKey: String,
        itemId: String,
        source: Bitmap,
    ): Boolean {
        val hash = computeHashKey(siteKey, itemId) ?: return false
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return false
        val dir = synchronized(lock) { resolveDirLocked(context) } ?: return false

        val (scaled, createdScaled) = scaleDownIfNeeded(source)
        try {
            if (isLikelyBlankFrame(scaled)) return false
            val ts = System.currentTimeMillis()
            val fileName = "${hash}_${ts}.jpg"
            val tmpFile = File(dir, "${hash}_${ts}.tmp")
            val finalFile = File(dir, fileName)

            val compressed = runCatching {
                FileOutputStream(tmpFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }
            }.getOrDefault(false)

            if (!compressed || !tmpFile.exists() || tmpFile.length() <= 0L) {
                tmpFile.delete()
                return false
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.delete()
                return false
            }

            synchronized(lock) {
                hydrateLocked(context)
                latestFileByHash[hash] = finalFile
            }
            pruneOlderVersions(dir, hash, keepFileName = fileName)
            bumpRevision()
            return true
        } finally {
            if (createdScaled && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    fun deleteThumb(context: Context, siteKey: String, itemId: String) {
        val hash = computeHashKey(siteKey, itemId) ?: return
        val dir = synchronized(lock) {
            hydrateLocked(context)
            latestFileByHash.remove(hash)
            cachedDir
        } ?: return
        pruneOlderVersions(dir, hash, keepFileName = null)
        bumpRevision()
    }

    fun clearAll(context: Context) {
        val dir = synchronized(lock) {
            val target = resolveDirLocked(context)
            latestFileByHash.clear()
            initialized = true
            target
        } ?: return
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                runCatching { file.delete() }
            }
        }
        bumpRevision()
    }

    private fun scaleDownIfNeeded(source: Bitmap): Pair<Bitmap, Boolean> {
        val w = source.width
        val h = source.height
        if (w <= THUMB_MAX_WIDTH && h <= THUMB_MAX_HEIGHT) {
            return source to false
        }
        val scale = min(
            THUMB_MAX_WIDTH.toFloat() / w.toFloat(),
            THUMB_MAX_HEIGHT.toFloat() / h.toFloat(),
        )
        val targetW = max(1, (w * scale).roundToInt())
        val targetH = max(1, (h * scale).roundToInt())
        return Bitmap.createScaledBitmap(source, targetW, targetH, true) to true
    }

    private fun resolveDirLocked(context: Context): File? {
        cachedDir?.let { if (it.exists() || it.mkdirs()) return it }
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, THUMB_DIR)
        if (!dir.exists() && !dir.mkdirs()) return null
        cachedDir = dir
        return dir
    }

    private fun hydrateLocked(context: Context) {
        if (initialized) return
        initialized = true
        val dir = resolveDirLocked(context) ?: return
        val files = dir.listFiles() ?: return
        val bestTsByHash = HashMap<String, Long>()
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(".jpg") || file.name.startsWith(".raw_")) continue
            if (file.length() <= 0L) continue
            val stem = file.name.removeSuffix(".jpg")
            val sep = stem.indexOf('_')
            if (sep <= 0) continue
            val hash = stem.substring(0, sep)
            val ts = stem.substring(sep + 1).toLongOrNull() ?: file.lastModified()
            val prev = bestTsByHash[hash]
            if (prev == null || ts >= prev) {
                bestTsByHash[hash] = ts
                latestFileByHash[hash] = file
            }
        }
    }

    private fun pruneOlderVersions(dir: File, hash: String, keepFileName: String?) {
        val prefix = "${hash}_"
        dir.listFiles()?.forEach { file ->
            val name = file.name
            if (file.isFile && name.startsWith(prefix) && name != keepFileName &&
                (name.endsWith(".jpg") || name.endsWith(".tmp"))
            ) {
                runCatching { file.delete() }
            }
        }
    }

    private fun bumpRevision() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            thumbRevision += 1L
        } else {
            mainHandler.post { thumbRevision += 1L }
        }
    }
}
