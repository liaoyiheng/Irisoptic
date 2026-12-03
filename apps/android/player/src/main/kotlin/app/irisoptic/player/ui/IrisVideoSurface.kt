package app.irisoptic.player.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.mpv.IrisMpvView

@OptIn(UnstableApi::class)
@Composable
fun IrisVideoSurface(
    controller: UnifiedIrisPlayerController,
    engine: PlayerEngineKind,
    aspectMode: VideoAspectMode,
    modifier: Modifier = Modifier,
) {
    val surfaceModifier = when (aspectMode) {
        VideoAspectMode.RATIO_16_9 -> Modifier
            .aspectRatio(16f / 9f)
            .fillMaxSize()
        VideoAspectMode.RATIO_4_3 -> Modifier
            .aspectRatio(4f / 3f)
            .fillMaxSize()
        VideoAspectMode.FIT,
        VideoAspectMode.FILL,
        -> Modifier.fillMaxSize()
    }

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when (engine) {
            PlayerEngineKind.EXO -> {
                DisposableEffect(controller) {
                    onDispose {
                        controller.detachExoPlayerView()
                    }
                }
                AndroidView(
                    modifier = surfaceModifier,
                    factory = { context ->
                        PlayerView(context).apply {
                            useController = false
                            keepScreenOn = true
                            player = controller.exoPlayer()
                            resizeMode = aspectMode.toExoResizeMode()
                            controller.attachExoPlayerView(this)
                        }
                    },
                    update = { view ->
                        val activePlayer = controller.exoPlayer()
                        if (view.player !== activePlayer) {
                            view.player = activePlayer
                        }
                        view.resizeMode = aspectMode.toExoResizeMode()
                        controller.attachExoPlayerView(view)
                    },
                )
            }

            PlayerEngineKind.MPV -> {
                DisposableEffect(controller) {
                    onDispose {
                        controller.detachMpvView()
                    }
                }
                AndroidView(
                    modifier = surfaceModifier,
                    factory = { context ->
                        IrisMpvView(context).apply {
                            keepScreenOn = true
                            controller.attachMpvView(this)
                        }
                    },
                    update = { view ->
                        controller.attachMpvView(view)
                    },
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun VideoAspectMode.toExoResizeMode(): Int = when (this) {
    VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    VideoAspectMode.RATIO_16_9,
    VideoAspectMode.RATIO_4_3,
    -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}
