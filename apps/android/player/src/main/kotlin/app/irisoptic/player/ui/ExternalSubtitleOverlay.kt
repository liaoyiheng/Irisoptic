package app.irisoptic.player.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.Subtitle
import androidx.media3.ui.SubtitleView
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.readWebVtt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Shares a clock with either engine without replacing the playing MediaSource or reloading mpv. */
@Composable
@OptIn(UnstableApi::class)
internal fun ExternalSubtitleOverlay(controller: UnifiedIrisPlayerController, spec: SubtitleSpec) {
    val resolver = LocalContext.current.contentResolver
    val parsed by produceState<Subtitle?>(null, controller, spec) {
        value = readWebVtt(resolver, spec)
        if (value == null) controller.subtitleReadFailed(spec)
    }
    val subtitle = parsed ?: return
    val cues by remember(controller, subtitle) {
        controller.snapshot.map { state ->
            if (state.externalSubtitleVisible && state.externalSubtitle == spec && state.hasConfirmedFirstFrame) {
                subtitle.getCues(state.positionMs * 1000)
            } else emptyList()
        }.distinctUntilChanged()
    }.collectAsState(emptyList())
    AndroidView(
        factory = { SubtitleView(it) },
        modifier = Modifier.fillMaxSize(),
        update = { it.setCues(cues) },
    )
}
