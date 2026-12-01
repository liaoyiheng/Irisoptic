package app.irisoptic.uimobile

import androidx.compose.runtime.Immutable

@Immutable
data class MobilePlaybackPrefs(
    val engineName: String = "ExoPlayer + FFmpeg",
    val softDecodePreferred: Boolean = true,
    val danmakuEnabled: Boolean = true,
    val skipIntroOutro: Boolean = true,
    val autoEnterPip: Boolean = true,
)
