package app.irisoptic.uimobile.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlayerStats
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// Brightness has no persistent UI. Volume and transfer rate have dedicated readers.
internal fun PlaybackState.screenState() = copy(
    coreState = obj("phase" to coreState.text("phase")),
    volume = 1f,
    muted = false,
    brightness = -1f,
    engine = engine.copy(
        volume = 1f,
        muted = false,
        stats = engine.stats.copy(downloadBytesPerSec = null),
    ),
)

@Composable
internal fun PlaybackPresenter.screenPlaybackState(): PlaybackState {
    val state by remember(this) {
        stableState.map { it.screenState() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(stableState.value.screenState())
    return state
}

internal data class PlayerVolume(val level: Float, val muted: Boolean)

@Composable
internal fun PlaybackPresenter.playerVolume(): PlayerVolume {
    val initial = stableState.value
    val volume by remember(this) {
        stableState.map { PlayerVolume(it.volume, it.muted) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(PlayerVolume(initial.volume, initial.muted))
    return volume
}

@Composable
internal fun PlaybackPresenter.displayStats(): PlayerStats {
    val stats by remember(this) {
        stableState.map { it.engine.stats }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(stableState.value.engine.stats)
    val seconds by remember(this) {
        progress.map { it.bufferedMs / 1000L }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(progress.value.bufferedMs / 1000L)
    return stats.copy(bufferedDurationMs = seconds * 1000L)
}
