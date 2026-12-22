package app.irisoptic.featurestate

import app.irisoptic.corebridge.obj
import app.irisoptic.player.engine.PlayerEngineKind
import kotlinx.serialization.json.JsonObject

data class SettingsState(
    val coreReady: Boolean? = null,
    val coreError: String? = null,
    val preview: Boolean = false,
    val darkTheme: Boolean = true,
    val tmdb: JsonObject = obj(),
    val bangumi: JsonObject = obj(),
    val panCapabilities: List<JsonObject> = emptyList(),
    val panAccounts: List<JsonObject> = emptyList(),
    val panAuth: JsonObject? = null,
    val backup: String? = null,
    val message: String? = null,
    val defaultEngine: PlayerEngineKind = PlayerEngineKind.EXO,
    val reducedMotion: Boolean = false,
    val soundFxEnabled: Boolean = true,
    val savingTmdb: Boolean = false,
    val testingTmdb: Boolean = false,
    val savingBangumi: Boolean = false,
    val openingPanAuth: Boolean = false,
    val submittingPanAuth: Boolean = false,
    val busyPanId: String? = null,
    val glassTransparency: Float = 0.5f,
    val renderTierOverride: String = "",
    val catalogPreferences: JsonObject = obj(),
    val liveDanmakuBlocklist: List<String> = emptyList(),
    val sourcePacks: List<JsonObject> = emptyList(),
    val packUpdateResults: List<JsonObject> = emptyList(),
    val panSmsSession: JsonObject? = null,
    val sendingPanSms: Boolean = false,
    val verifyingPanSms: Boolean = false,
    val loggingInPanPassword: Boolean = false,
    val verifyingPanId: String? = null,
    val cleaningPanId: String? = null,
    val torrentCacheUsageBytes: Long = 0L,
    val torrentCacheLimitBytes: Long = 2L * 1024 * 1024 * 1024,
    val clearingTorrentCache: Boolean = false,
)
