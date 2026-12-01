package app.irisoptic.featurestate

import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSiteHomeData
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
)

data class PlaybackLaunchSpec(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0L,
    val requestId: Long = 0L,
)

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

    // Home recommendations
    val homeRecommendMode: String = HOME_MODE_DOUBAN,
    val doubanCategory: String = DOUBAN_CATEGORY_ALL,
    val doubanRecommendations: List<FfiMediaCard> = emptyList(),
    val isLoadingDouban: Boolean = false,
    val doubanError: String? = null,

    // Configs, active sites, and dynamic catalog
    val configs: List<FfiConfigRecord> = emptyList(),
    val activeSites: List<FfiSiteDescriptor> = emptyList(),
    val selectedSiteKey: String? = DOUBAN_CATALOG_SITE_KEY,
    val nonCatalogSiteKeys: Set<String> = emptySet(),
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

    // Direct danmaku
    val danmakuEnabled: Boolean = true,
    val activeDanmakuItems: List<FfiDanmakuItem> = emptyList(),
    val isLoadingDanmaku: Boolean = false,
) {
    val activeConfig: FfiConfigRecord?
        get() = configs.firstOrNull { it.active } ?: configs.firstOrNull()

    val effectiveCatalogSiteKey: String
        get() = selectedSiteKey ?: DOUBAN_CATALOG_SITE_KEY

    val isDoubanCatalogSelected: Boolean
        get() = effectiveCatalogSiteKey == DOUBAN_CATALOG_SITE_KEY

    val selectedSite: FfiSiteDescriptor?
        get() = activeSites.firstOrNull { it.key == selectedSiteKey }
            ?: activeSites.firstOrNull { it.enabled }
            ?: activeSites.firstOrNull()

    val selectedCatalogSiteName: String
        get() = if (isDoubanCatalogSelected) {
            DOUBAN_CATALOG_SITE_NAME
        } else {
            selectedSite?.name ?: DOUBAN_CATALOG_SITE_NAME
        }

    val catalogSites: List<FfiSiteDescriptor>
        get() = activeSites.filter { it.enabled && it.key !in nonCatalogSiteKeys }

    val currentCategoryFilters: List<FfiFilterGroup>
        get() {
            val catId = selectedCategoryId ?: return emptyList()
            return siteHome?.filters?.get(catId).orEmpty()
        }

    val canFilter: Boolean
        get() = currentCategoryFilters.isNotEmpty()

    val activeDanmakuCount: Int
        get() = activeDanmakuItems.size

    fun detailProbeStatusFor(line: FfiPlayLine): FfiLineProbeStatus? =
        detailLineProbeMap[line.key] ?: detailLineProbeMap[line.name]

    fun playerProbeStatusFor(line: FfiPlayLine): FfiLineProbeStatus? =
        activePlayerLineProbeMap[line.key] ?: activePlayerLineProbeMap[line.name]

    companion object {
        const val DOUBAN_CATALOG_SITE_KEY = "douban"
        const val DOUBAN_CATALOG_SITE_NAME = "豆瓣片库"
        const val HOME_RECOMMEND_LIMIT = 10

        const val HOME_MODE_DOUBAN = "douban"
        const val HOME_MODE_SITE = "site"
        const val HOME_MODE_OFF = "off"

        const val SETTING_DANMAKU_ENABLED = "player.danmaku_enabled"

        const val LINE_PROBE_STATUS_OK = "ok"
        const val LINE_PROBE_STATUS_SLOW = "slow"
        const val LINE_PROBE_STATUS_FAILED = "failed"
        const val LINE_PROBE_STATUS_UNKNOWN = "unknown"

        const val DOUBAN_CATEGORY_ALL = "all"
        const val DOUBAN_CATEGORY_MOVIE = "movie"
        const val DOUBAN_CATEGORY_TV = "tv"
        const val DOUBAN_CATEGORY_VARIETY = "variety"
        const val DOUBAN_CATEGORY_ANIME = "anime"

        val DOUBAN_CATEGORIES: List<Pair<String, String>> = listOf(
            DOUBAN_CATEGORY_ALL to "全部",
            DOUBAN_CATEGORY_MOVIE to "电影",
            DOUBAN_CATEGORY_TV to "剧集",
            DOUBAN_CATEGORY_VARIETY to "综艺",
            DOUBAN_CATEGORY_ANIME to "动漫",
        )
    }
}
