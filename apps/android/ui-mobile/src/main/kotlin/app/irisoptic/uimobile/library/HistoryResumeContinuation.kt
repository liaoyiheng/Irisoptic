package app.irisoptic.uimobile.library

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.LibraryResumeOutcome
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.historyFailure
import kotlinx.serialization.json.JsonObject
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlaybackPhase

internal class HistoryResumeContinuation(
    private val item: LibraryHistoryItem,
    private val requestBefore: Long,
    private val targetAtPrompt: JsonObject = item.raw,
    private val attempt: Long? = null,
) {
    fun matchesTarget(playback: PlaybackState): Boolean {
        val target = playback.target
        return playback.scene == PlaybackScene.VOD && playback.historyAttempt == attempt &&
            target.child("mediaKey").takeIf { it.isNotEmpty() }?.let(MediaKey::fromJson) == item.mediaKey &&
            target.text("lineKey") == targetAtPrompt.text("lineKey") &&
            target.text("episodeKey") == targetAtPrompt.text("episodeKey")
    }

    fun action(playback: PlaybackState): LibraryResumeAction? {
        if (!matchesTarget(playback)) return null
        playback.error?.let { return resolveHistoryResumeAction(item, historyFailure(it.code, it.message)) }
        if (playback.sniffRequest != null) return resolveHistoryResumeAction(item, LibraryResumeOutcome.Started(playback.target))
        val engine = playback.engine
        if (engine.requestId <= requestBefore || engine.phase == PlaybackPhase.IDLE ||
            engine.phase == PlaybackPhase.FAILED || engine.phase == PlaybackPhase.ENDED
        ) return null
        return resolveHistoryResumeAction(item, LibraryResumeOutcome.Started(playback.target))
    }
}
