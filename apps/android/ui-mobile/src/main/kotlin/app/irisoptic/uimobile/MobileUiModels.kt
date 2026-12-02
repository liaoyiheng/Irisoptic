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

enum class MobileLocalCatalogSort(val key: String, val label: String) {
    Default("default", "默认排序"),
    Score("score", "评分最高"),
    Year("year", "最新上线"),
    ;

    companion object {
        fun fromKey(key: String?): MobileLocalCatalogSort =
            entries.firstOrNull { it.key == key } ?: Default
    }
}
