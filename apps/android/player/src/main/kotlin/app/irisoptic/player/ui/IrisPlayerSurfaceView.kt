package app.irisoptic.player.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.exo.exoResizeMode
import app.irisoptic.player.mpv.MpvPlayerEngine

/** The caller owns the controller across fullscreen changes and releases it on session exit. */
@OptIn(UnstableApi::class)
@Composable
fun IrisPlayerSurfaceView(controller: UnifiedIrisPlayerController, modifier: Modifier = Modifier) {
    val surfaceState by remember(controller) {
        controller.snapshot.map { Triple(it.engineKind, it.aspectMode, it.hasConfirmedFirstFrame) }.distinctUntilChanged()
    }.collectAsState(controller.snapshot.value.let { Triple(it.engineKind, it.aspectMode, it.hasConfirmedFirstFrame) })
    val (engineKind, aspectMode, hasConfirmedFirstFrame) = surfaceState
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        key(engineKind, controller) {
            when (val engine = controller.activeEngine) {
                is ExoPlayerEngine -> AndroidView(
                    factory = { context -> PlayerView(context).apply { useController = false } },
                    modifier = aspectMode.exoViewport(),
                    onReset = null,
                    onRelease = engine::unbindView,
                    update = { view ->
                        engine.bindView(view)
                        view.resizeMode = aspectMode.exoResizeMode()
                    },
                )
                is MpvPlayerEngine -> AndroidView(
                    factory = { context -> MpvTextureView(context, engine) },
                    modifier = Modifier.fillMaxSize(),
                    onReset = null,
                    onRelease = MpvTextureView::releaseSurface,
                )
                else -> Unit
            }
        }
        if (!hasConfirmedFirstFrame) Box(Modifier.matchParentSize().background(Color.Black))
    }
}

private fun VideoAspectMode.exoViewport(): Modifier = when (this) {
    VideoAspectMode.FIT, VideoAspectMode.FILL -> Modifier.fillMaxSize()
    VideoAspectMode.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f)
    VideoAspectMode.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f)
    VideoAspectMode.RATIO_239 -> Modifier.aspectRatio(2.39f)
}

private class MpvTextureView(context: Context, private val engine: MpvPlayerEngine) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var surface: Surface? = null

    init { surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        releaseSurface()
        surface = Surface(texture).also { engine.bindSurface(it, this, width, height) }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        surface?.let { engine.resizeSurface(it, width, height) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        releaseSurface()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        surface?.let(engine::onSurfaceFrame)
    }

    fun releaseSurface() {
        val target = surface ?: return
        surface = null
        engine.unbindSurface(target)
        target.release()
    }
}
