package app.irisoptic.uimobile.cast

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.CastState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.PlaybackState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

internal data class CastControls(
    val remoteActive: Boolean,
    val deviceName: String,
    val title: String,
    val episode: String,
    val phase: String,
    val scene: String,
    val isPlaying: Boolean,
    val reportsProgress: Boolean,
    val durationMs: Long,
    val error: String?,
    val canSend: Boolean,
    val discovering: Boolean,
    val devices: List<JsonObject>,
) {
    val programTitle get() = listOf(title, episode).filter(String::isNotBlank).joinToString(" · ")

    fun duration(local: CastLocalMedia) =
        if (durationMs >= 0L) durationMs else local.matchingDuration(title)
}

internal fun CastState.controls(): CastControls {
    val phase = remote.text("phase", remote.text("state"))
    return CastControls(
        remoteActive, remote.castDeviceName(), remote.text("title"), remote.text("episodeName"),
        phase, remote.text("scene"), phase == "playing" || phase == "buffering" || remote.bool("isPlaying"),
        reportsProgress && remote.bool("reportsProgress", true), remote.number("durationMs", -1L),
        error?.message, canSend, discovering, devices,
    )
}

internal data class CastLocalMedia(val title: String, val scene: PlaybackScene?, val durationMs: Long) {
    fun matchingDuration(remoteTitle: String) =
        if (scene == PlaybackScene.VOD && title == remoteTitle) durationMs else 0L
}

private fun PlaybackState.castLocalMedia() = CastLocalMedia(target.text("title"), scene, engine.durationMs)

@Composable
internal fun IrisAppViewModel.castControls(): CastControls {
    val controls by remember(this) {
        cast.state.map { it.controls() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(cast.state.value.controls())
    return controls
}

@Composable
internal fun IrisAppViewModel.castMedia(): CastLocalMedia {
    val media by remember(this) {
        playback.stableState.map { it.castLocalMedia() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.stableState.value.castLocalMedia())
    return media
}

internal fun CastState.remotePositionMs() =
    lastConfirmedPositionMs.takeIf { it >= 0L } ?: remote.number("positionMs", -1L)

@Composable
internal fun IrisAppViewModel.castPositionMs(): Long {
    val position by remember(this) {
        cast.state.map { it.remotePositionMs() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(cast.state.value.remotePositionMs())
    return position
}

// A local timeline can supply missing duration for matching VOD, never the receiver position.
@Composable
internal fun IrisAppViewModel.castTimelineDuration(controls: CastControls, media: CastLocalMedia): Long {
    if (controls.durationMs >= 0L) return controls.durationMs
    if (media.scene != PlaybackScene.VOD || media.title != controls.title) return 0L
    val duration by remember(this) {
        playback.progress.map { it.durationMs }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.progress.value.durationMs)
    return duration
}
