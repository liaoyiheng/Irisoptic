package app.irisoptic.player.engine

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.annotation.RequiresApi
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.mpv.MpvPlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.coroutines.resume

/** The recipient owns the bitmap and can commit it only against the original checkpoint. */
data class CapturedPlayerFrame(val requestId: Long, val positionMs: Long, val bitmap: Bitmap)

fun interface PlayerFrameCapture {
    suspend fun capture(requestId: Long, positionMs: Long): CapturedPlayerFrame?
}

class SurfacePlayerFrameCapture(
    private val controller: UnifiedIrisPlayerController,
    private val maxEdgePx: Int = 480,
) : PlayerFrameCapture {
    init { require(maxEdgePx > 0) }

    override suspend fun capture(requestId: Long, positionMs: Long): CapturedPlayerFrame? = withContext(Dispatchers.Main.immediate) {
        if (!matches(requestId, positionMs)) return@withContext null
        val generation = controller.outputGeneration
        val engine = controller.activeEngine
        val target = captureTarget(engine) ?: return@withContext null
        if (!target.isAttachedToWindow || target.width <= 0 || target.height <= 0) return@withContext null
        val scale = minOf(1f, maxEdgePx.toFloat() / maxOf(target.width, target.height))
        val width = (target.width * scale).roundToInt().coerceAtLeast(1)
        val height = (target.height * scale).roundToInt().coerceAtLeast(1)
        val bitmap = when (target) {
            is TextureView -> if (target.isAvailable) target.getBitmap(width, height) else null
            is SurfaceView -> if (Build.VERSION.SDK_INT >= 24) copySurface(target, width, height) else null
            else -> null
        } ?: return@withContext null
        if (controller.outputGeneration != generation || captureTarget(engine) !== target || !matches(requestId, positionMs)) {
            bitmap.recycle()
            return@withContext null
        }
        CapturedPlayerFrame(requestId, positionMs, bitmap)
    }

    private fun captureTarget(engine: IrisPlayerEngine): View? = when (engine) {
        is ExoPlayerEngine -> engine.captureView
        is MpvPlayerEngine -> engine.captureView
        else -> null
    }

    private fun matches(requestId: Long, positionMs: Long): Boolean = controller.snapshot.value.let {
        !it.isHardwareProtectedSurface && it.hasConfirmedFirstFrame && it.requestId == requestId && it.positionMs == positionMs &&
            (it.phase == PlaybackPhase.PLAYING || it.phase == PlaybackPhase.PAUSED)
    }

    @RequiresApi(24)
    private suspend fun copySurface(view: SurfaceView, width: Int, height: Int): Bitmap? = suspendCancellableCoroutine { continuation ->
        val surface = view.holder.surface
        if (!surface.isValid) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surface, bitmap, { status ->
                if (status == PixelCopy.SUCCESS) {
                    continuation.resume(bitmap) { _, frame, _ -> frame?.recycle() }
                } else {
                    bitmap.recycle()
                    continuation.resume(null)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (error: IllegalArgumentException) {
            bitmap.recycle()
            continuation.resume(null)
        }
    }
}
