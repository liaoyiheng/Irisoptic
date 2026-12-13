package app.irisoptic.uitv

import app.irisoptic.featurestate.PlaybackScene

internal enum class TvPlayerKey { CONFIRM, UP, DOWN, LEFT, RIGHT }
internal enum class TvPlayerAction { PASS, SHOW_HUD, PREVIOUS_CHANNEL, NEXT_CHANNEL, SEEK_BACK, SEEK_FORWARD, PREVIOUS_ROOM, NEXT_ROOM, CONFIRM_ROOM }

internal object TvPlayerKeyHandler {
    fun action(scene: PlaybackScene, key: TvPlayerKey, hud: Boolean, panel: Boolean, seekFocused: Boolean, roomPending: Boolean = false): TvPlayerAction {
        if (panel) return TvPlayerAction.PASS
        return when {
            !hud && scene == PlaybackScene.LIVE && key == TvPlayerKey.CONFIRM && roomPending -> TvPlayerAction.CONFIRM_ROOM
            !hud && key == TvPlayerKey.CONFIRM -> TvPlayerAction.SHOW_HUD
            !hud && scene == PlaybackScene.IPTV && key == TvPlayerKey.UP -> TvPlayerAction.PREVIOUS_CHANNEL
            !hud && scene == PlaybackScene.IPTV && key == TvPlayerKey.DOWN -> TvPlayerAction.NEXT_CHANNEL
            !hud && scene == PlaybackScene.LIVE && key in listOf(TvPlayerKey.LEFT, TvPlayerKey.UP) -> TvPlayerAction.PREVIOUS_ROOM
            !hud && scene == PlaybackScene.LIVE && key in listOf(TvPlayerKey.RIGHT, TvPlayerKey.DOWN) -> TvPlayerAction.NEXT_ROOM
            hud && seekFocused && scene in listOf(PlaybackScene.VOD, PlaybackScene.RECEIVER) && key == TvPlayerKey.LEFT -> TvPlayerAction.SEEK_BACK
            hud && seekFocused && scene in listOf(PlaybackScene.VOD, PlaybackScene.RECEIVER) && key == TvPlayerKey.RIGHT -> TvPlayerAction.SEEK_FORWARD
            else -> TvPlayerAction.PASS
        }
    }

    fun seekDelta(action: TvPlayerAction): Long = when (action) {
        TvPlayerAction.SEEK_BACK -> -15_000
        TvPlayerAction.SEEK_FORWARD -> 15_000
        else -> 0
    }

    fun appendDigit(buffer: String, digit: Int): String = if (digit in 0..9 && buffer.length < 9) "$buffer$digit" else buffer
    fun channelNumber(buffer: String): Int? = buffer.toIntOrNull()?.takeIf { it > 0 }
}
