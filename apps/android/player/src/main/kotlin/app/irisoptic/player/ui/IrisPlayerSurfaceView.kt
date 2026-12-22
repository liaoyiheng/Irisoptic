package app.irisoptic.player.ui

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.exo.exoResizeMode
import app.irisoptic.player.mpv.MpvPlayerEngine

private data class OutputState(
    val engine: PlayerEngineKind,
    val aspect: VideoAspectMode,
    val secure: Boolean,
    val firstFrame: Boolean,
    val subtitle: SubtitleSpec?,
)

private fun PlayerSnapshot.output(secure: Boolean) = OutputState(engineKind, aspectMode, secure, hasConfirmedFirstFrame, externalSubtitle)

/** The caller owns the controller across fullscreen changes and releases it on session exit. */
@OptIn(UnstableApi::class)
@Composable
fun IrisPlayerSurfaceView(controller: UnifiedIrisPlayerController, modifier: Modifier = Modifier) {
    val surfaceState by remember(controller) {
        controller.snapshot.map { it.output(controller.requiresSecureSurface) }.distinctUntilChanged()
    }.collectAsState(controller.snapshot.value.output(controller.requiresSecureSurface))
    val (engineKind, aspectMode, secure, hasConfirmedFirstFrame, subtitle) = surfaceState
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        // Track metadata must never recreate a decoder's live output view.
        key(engineKind, secure, controller) {
            when (val engine = controller.activeEngine) {
                is ExoPlayerEngine -> AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            useController = false
                            if (secure) (videoSurfaceView as SurfaceView).setSecure(true)
                        }
                    },
                    modifier = aspectMode.exoViewport(),
                    onReset = null,
                    onRelease = engine::unbindView,
                    update = { view ->
                        engine.bindView(view, secure)
                        view.resizeMode = aspectMode.exoResizeMode()
                    },
                )
                is MpvPlayerEngine -> AndroidView(
                    factory = { context -> MpvSurfaceView(context, engine, secure) },
                    modifier = Modifier.fillMaxSize(),
                    onReset = null,
                    onRelease = MpvSurfaceView::releaseSurface,
                )
                else -> Unit
            }
        }
        if (subtitle != null) key(controller, subtitle) { ExternalSubtitleOverlay(controller, subtitle) }
        if (!hasConfirmedFirstFrame) Box(Modifier.matchParentSize().background(Color.Black))
    }
}

private fun VideoAspectMode.exoViewport(): Modifier = when (this) {
    VideoAspectMode.FIT, VideoAspectMode.FILL -> Modifier.fillMaxSize()
    VideoAspectMode.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f)
    VideoAspectMode.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f)
    VideoAspectMode.RATIO_239 -> Modifier.aspectRatio(2.39f)
}

private class MpvSurfaceView(context: Context, private val engine: MpvPlayerEngine, private val secure: Boolean) :
    SurfaceView(context), SurfaceHolder.Callback {
    init {
        if (secure) setSecure(true)
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        engine.bindSurface(holder.surface, this, width, height, secure)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        engine.resizeSurface(holder.surface, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = engine.unbindSurface(holder.surface)

    fun releaseSurface() {
        holder.removeCallback(this)
        engine.unbindSurface(holder.surface)
    }
}
