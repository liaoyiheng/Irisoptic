package app.irisoptic.featurestate

import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateConfig
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus
import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveGroup
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanNotice
import uniffi.iris_ffi.FfiPanQrSession
import uniffi.iris_ffi.FfiPanVerifyResult
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiQualityOption
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSiteHomeData
import uniffi.iris_ffi.FfiSourcePackStatus
import uniffi.iris_ffi.FfiWatchHistoryRecord

enum class SiteSearchState {
    Idle,
    Loading,
    Done,
    Empty,
    Error,
}

data class SiteSearchGroup(
    val siteKey: String,
    val siteName: String,
    val status: SiteSearchState = SiteSearchState.Idle,
    val items: List<FfiMediaCard> = emptyList(),
    val error: String? = null,
    val elapsedMs: Long = 0L,
    val playCapability: SitePlayCapability? = null,
    val arrivalOrder: Int = Int.MAX_VALUE,
)

data class PlaybackLaunchSpec(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0L,
    val requestId: Long = 0L,
    val candidateId: String? = null,
    val verifiedStartupLatencyMs: UInt? = null,
    val isLive: Boolean = false,
    val skipIntroMs: Long = 0L,
    val skipOutroMs: Long = 0L,
    val effectiveStartMs: Long = 0L,
    val siteKey: String = "",
    val itemId: String = "",
) {
    fun matches(requestId: Long, candidateId: String?): Boolean =
        this.requestId == requestId && this.candidateId == candidateId
}

sealed interface CastResult {
    data class Success(val deviceName: String) : CastResult
    data class Failure(val message: String) : CastResult
}

fun isDlnaCastUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

data class DemoPlayResult(
    val url: String,
    val episodeKey: String,
    val lineKey: String,
    val formatHint: String?,
    val requestGeneration: ULong,
)

data class IrisUiState(
    val selectedTab: NavTab = NavTab.Vod,
    val coreVersion: String = "未连接",
    val pingStatus: String = "未检测",
    val coreReady: Boolean = false,
    val isResolvingDemo: Boolean = false,
    val demoPlayResult: DemoPlayResult? = null,
    val lastError: String? = null,
    val statusMessage: String? = null,

    // Home recommendations & TMDB configuration
    val homeRecommendMode: String = HOME_MODE_TMDB,
    val tmdbConfig: TmdbConfigState = TmdbConfigState(),
    val tmdbTesting: Boolean = false,
    val tmdbTestResult: TmdbTestUiResult? = null,
    val tmdbHomeFeed: TmdbHomeFeedState = TmdbHomeFeedState(),
    val tmdbHomeLoading: Boolean = false,
    val tmdbHomeError: String? = null,
    val tmdbMissingKey: Boolean = false,

    // TMDB media detail & navigation back stack
    val tmdbDetailOpen: Boolean = false,
    val tmdbDetailLoading: Boolean = false,
    val tmdbDetailError: String? = null,
    val tmdbDetail: TmdbDetailState? = null,
    val tmdbDetailHistory: List<Pair<String, Long>> = emptyList(),
    val selectedTmdbSeasonNumber: Int? = null,
    val tmdbSeasonLoading: Boolean = false,
    val tmdbSeasonDetail: TmdbSeasonDetailState? = null,
    val tmdbCollectionDetail: TmdbCollectionDetailState? = null,

    // Configs, active sites, and TMDB Discover catalog
    val configs: List<FfiConfigRecord> = emptyList(),
    val activeSites: List<FfiSiteDescriptor> = emptyList(),
    val siteHome: FfiSiteHomeData? = null,
    val isLoadingSiteHome: Boolean = false,
    val siteHomeError: String? = null,
    val selectedCategoryId: String? = null,
    val selectedFilters: Map<String, String> = emptyMap(),
    val catalogItems: List<FfiMediaCard> = emptyList(),
    val catalogPage: UInt = 1u,
    val catalogPageCount: UInt? = null,
    val isLoadingCatalog: Boolean = false,
    val catalogError: String? = null,

    // Config import preview
    val configCandidatePreview: FfiConfigCandidate? = null,
    val isImportingConfig: Boolean = false,
    val configImportError: String? = null,

    // Search
    val searchQuery: String = "",
    val searchHistory: List<String> = emptyList(),
    val searchResults: List<SiteSearchGroup> = emptyList(),
    val isSearching: Boolean = false,

    // Watch history & favorites (SQLite)
    val watchHistory: List<FfiWatchHistoryRecord> = emptyList(),
    val favorites: List<FfiFavoriteRecord> = emptyList(),

    // Detail & playback
    val detail: FfiMediaDetail? = null,
    val detailSiteKey: String? = null,
    val detailIsFavorite: Boolean = false,
    val isLoadingDetail: Boolean = false,
    val detailError: String? = null,
    val detailLineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    val isProbingDetailLines: Boolean = false,
    val detailPreferredLineIndex: Int = 0,
    val isResolvingEpisode: Boolean = false,
    val activePlayback: PlaybackLaunchSpec? = null,
    val activePlayerLines: List<FfiPlayLine> = emptyList(),
    val activePlayerLineIndex: Int = 0,
    val activePlayerEpisodeName: String = "",
    val activePlayerLineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    val playerSwitchNotice: String? = null,
    val castDevices: List<FfiDlnaDevice> = emptyList(),
    val castDiscovering: Boolean = false,
    val castError: String? = null,
    val castSending: Boolean = false,
    val castResult: CastResult? = null,

    // Direct danmaku
    val danmakuEnabled: Boolean = true,
    val activeDanmakuItems: List<FfiDanmakuItem> = emptyList(),
    val isLoadingDanmaku: Boolean = false,

    // Playback & UI preferences
    val playbackPrefs: IrisPlaybackPrefs = IrisPlaybackPrefs(),
    val darkTheme: Boolean = true,

    // Live TV & EPG
    val liveSources: List<IrisLiveSourceEntry> = emptyList(),
    val liveGroups: List<FfiLiveGroup> = emptyList(),
    val customLiveChannels: List<IrisCustomLiveChannel> = emptyList(),
    val selectedLiveGroupIndex: Int = 0,
    val liveEpgGuide: FfiEpgGuide? = null,
    val liveLoading: Boolean = false,
    val liveError: String? = null,

    // Multi-repo site benchmark
    val siteLatenciesMs: Map<String, Long> = emptyMap(),
    val siteBenchmarking: Boolean = false,

    // Local backup, LAN address & mounts
    val backupStatusMessage: String? = null,
    val lastExportedBackupJson: String? = null,
    val localLanAddress: String = "",
    val userMounts: List<IrisMountEntry> = emptyList(),

    // Source pack & cloud drive (pan) credentials
    val sourcePackStatus: FfiSourcePackStatus? = null,
    val sourcePackBusy: Boolean = false,
    val sourcePackMessage: String? = null,
    val panCapabilities: List<FfiPanCapability> = emptyList(),
    val panAccounts: List<FfiPanAccountSummary> = emptyList(),
    val panVerifyResults: Map<String, FfiPanVerifyResult> = emptyMap(),
    val panBusyIds: Set<String> = emptySet(),
    val panMessage: String? = null,
    val detailPanNotice: FfiPanNotice? = null,
    val playerPanNotice: FfiPanNotice? = null,
    val playerQualityOptions: List<FfiQualityOption> = emptyList(),
    val playerFailedQualityUrls: Set<String> = emptySet(),
    val playerActivePanId: String? = null,
    val supportedPanQrIds: List<String> = emptyList(),
    val activePanQrSession: FfiPanQrSession? = null,
    val panQrState: String = "",
    val panQrMessage: String? = null,
    val panQrNickname: String? = null,
    val panQrBusy: Boolean = false,

    // App update
    val appUpdateVersionName: String = "",
    val appUpdateConfig: FfiAppUpdateConfig? = null,
    val appUpdateCheckResult: FfiAppUpdateCheckResult? = null,
    val appUpdateChecking: Boolean = false,
    val appUpdateDownloadStatus: FfiAppUpdateDownloadStatus? = null,
    val appUpdateMessage: String? = null,
    val appUpdateHasAvailable: Boolean = false,
) {
    val activeConfig: FfiConfigRecord?
        get() = configs.firstOrNull { it.active } ?: configs.firstOrNull()

    val currentCategoryFilters: List<FfiFilterGroup>
        get() {
            val catId = selectedCategoryId ?: return emptyList()
            return siteHome?.filters?.get(catId).orEmpty()
        }

    val canFilter: Boolean
        get() = currentCategoryFilters.isNotEmpty()

    val activeDanmakuCount: Int
        get() = activeDanmakuItems.size

    val visiblePlayerQualityOptions: List<FfiQualityOption>
        get() = playerQualityOptions.filter { it.url.isNotBlank() && it.url !in playerFailedQualityUrls }

    val isAdaptiveSingleQualityStream: Boolean
        get() = playerQualityOptions.size == 1 && playerQualityOptions[0].adaptive

    val activePlayerQualityIndex: Int
        get() {
            val url = activePlayback?.url ?: return -1
            val idx = visiblePlayerQualityOptions.indexOfFirst { it.url == url }
            return if (idx >= 0) idx else if (visiblePlayerQualityOptions.isNotEmpty()) 0 else -1
        }

    val activePlayerQualityLabel: String
        get() = visiblePlayerQualityOptions.getOrNull(activePlayerQualityIndex)?.label.orEmpty()

    fun detailProbeStatusFor(line: FfiPlayLine): FfiLineProbeStatus? =
        detailLineProbeMap[line.key] ?: detailLineProbeMap[line.name]

    fun playerProbeStatusFor(line: FfiPlayLine): FfiLineProbeStatus? =
        activePlayerLineProbeMap[line.key] ?: activePlayerLineProbeMap[line.name]

    companion object {
        const val CATALOG_SITE_KEY = TMDB_SITE_KEY

        const val HOME_MODE_TMDB = "tmdb"
        const val HOME_MODE_OFF = "off"

        const val SETTING_DANMAKU_ENABLED = "player.danmaku_enabled"
        const val SETTING_UI_THEME_MODE = "ui_theme_mode"
        const val THEME_MODE_DARK = "dark"
        const val THEME_MODE_LIGHT = "light"

        const val LINE_PROBE_STATUS_OK = "ok"
        const val LINE_PROBE_STATUS_SLOW = "slow"
        const val LINE_PROBE_STATUS_FAILED = "failed"
        const val LINE_PROBE_STATUS_UNKNOWN = "unknown"

        const val PAN_ERROR_AUTH_REQUIRED = "PAN_AUTH_REQUIRED"
        const val PAN_ERROR_AUTH_EXPIRED = "PAN_AUTH_EXPIRED"
        const val PAN_ERROR_QUOTA_FULL = "PAN_QUOTA_FULL"
    }
}
