package app.irisoptic.player.session

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.session.MediaSession

class IrisMediaSessionManager(
    private val context: Context,
) {
    private var mediaSession: MediaSession? = null

    fun attach(player: Player, sessionId: String = DEFAULT_SESSION_ID): MediaSession? {
        release()
        return runCatching {
            MediaSession.Builder(context.applicationContext, player)
                .setId(sessionId)
                .build()
                .also { mediaSession = it }
        }.getOrNull()
    }

    fun release() {
        mediaSession?.let { session ->
            runCatching { session.release() }
        }
        mediaSession = null
    }

    companion object {
        private const val DEFAULT_SESSION_ID = "irisoptic_player_session"
    }
}
