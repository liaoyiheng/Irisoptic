package app.irisoptic.player.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.player.mpv.MpvPlayerEngine
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Non-blocking video frame capturer for watch-history thumbnails across ExoPlayer and libmpv.
 */
internal object PlayerFrameCapture {
    private const val TARGET_MAX_WIDTH = 640
    private const val TARGET_MAX_HEIGHT = 360

    private val inFlight = AtomicBoolean(false)
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "iris-history-thumb-io").apply { isDaemon = true }
    }
    private val pixelCopyHandler: Handler by lazy {
        val thread = HandlerThread("iris-history-pixelcopy").apply {
            isDaemon = true
            start()
        }
        Handler(thread.looper)
    }

    @OptIn(UnstableApi::class)
    fun captureFromExo(
        context: Context,
        playerView: PlayerView?,
        siteKey: String,
        itemId: String,
    ) {
        if (playerView == null) return
        if (IrisHistoryThumbStore.computeHashKey(siteKey, itemId) == null) return
        if (!inFlight.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        val surfaceView = playerView.videoSurfaceView
        if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0) {
            inFlight.set(false)
            return
        }

        val (targetW, targetH) = computeTargetSize(surfaceView.width, surfaceView.height)
        when (surfaceView) {
            is TextureView -> {
                if (!surfaceView.isAvailable) {
                    inFlight.set(false)
                    return
                }
                val bitmap = runCatching { surfaceView.getBitmap(targetW, targetH) }.getOrNull()
                if (bitmap == null) {
                    inFlight.set(false)
                    return
                }
                ioExecutor.execute {
                    try {
                        IrisHistoryThumbStore.saveBitmapAtomically(appContext, siteKey, itemId, bitmap)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                        inFlight.set(false)
                    }
                }
            }

            is SurfaceView -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !surfaceView.holder.surface.isValid) {
                    inFlight.set(false)
                    return
                }
                val bitmap = runCatching {
                    Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                }.getOrNull()
                if (bitmap == null) {
                    inFlight.set(false)
                    return
                }
                try {
                    PixelCopy.request(
                        surfaceView,
                        bitmap,
                        { result ->
                            if (result == PixelCopy.SUCCESS) {
                                ioExecutor.execute {
                                    try {
                                        IrisHistoryThumbStore.saveBitmapAtomically(appContext, siteKey, itemId, bitmap)
                                    } finally {
                                        if (!bitmap.isRecycled) bitmap.recycle()
                                        inFlight.set(false)
                                    }
                                }
                            } else {
                                if (!bitmap.isRecycled) bitmap.recycle()
                                inFlight.set(false)
                            }
                        },
                        pixelCopyHandler,
                    )
                } catch (_: Throwable) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    inFlight.set(false)
                }
            }

            else -> inFlight.set(false)
        }
    }

    fun captureFromMpv(
        context: Context,
        mpvEngine: MpvPlayerEngine,
        siteKey: String,
        itemId: String,
    ) {
        if (IrisHistoryThumbStore.computeHashKey(siteKey, itemId) == null) return
        if (!inFlight.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        ioExecutor.execute {
            val rawFile = IrisHistoryThumbStore.rawTempFile(appContext, siteKey, itemId)
            try {
                if (rawFile == null) return@execute
                val ok = mpvEngine.captureVideoFrameToFile(rawFile.absolutePath)
                if (!ok || !rawFile.exists() || rawFile.length() <= 0L) return@execute

                val bitmap = decodeBoundedBitmap(rawFile.absolutePath) ?: return@execute
                try {
                    IrisHistoryThumbStore.saveBitmapAtomically(appContext, siteKey, itemId, bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            } finally {
                runCatching { rawFile?.delete() }
                inFlight.set(false)
            }
        }
    }

    private fun computeTargetSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        if (srcW <= TARGET_MAX_WIDTH && srcH <= TARGET_MAX_HEIGHT) {
            return max(1, srcW) to max(1, srcH)
        }
        val scale = min(
            TARGET_MAX_WIDTH.toFloat() / srcW.toFloat(),
            TARGET_MAX_HEIGHT.toFloat() / srcH.toFloat(),
        )
        return max(1, (srcW * scale).roundToInt()) to max(1, (srcH * scale).roundToInt())
    }

    private fun decodeBoundedBitmap(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_MAX_WIDTH &&
            bounds.outHeight / (sample * 2) >= TARGET_MAX_HEIGHT
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
    }
}
