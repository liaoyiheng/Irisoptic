package app.irisoptic.featurestate

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiRestoreSummary
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal class IrisViewModelHost(
    @Volatile var core: FfiIrisCoreInterface?,
    @Volatile var initialError: String?,
    val scope: CoroutineScope,
    val ioDispatcher: CoroutineDispatcher,
    val clockMs: () -> Long,
    val httpGetText: suspend (String, Int) -> String,
    val probeSiteLatencyMs: suspend (String, Int) -> Long?,
    val lanIpDetector: () -> String,
) {
    private val _uiState = MutableStateFlow(IrisUiState(lastError = initialError))
    val uiState: StateFlow<IrisUiState> = _uiState.asStateFlow()

    val currentState: IrisUiState
        get() = _uiState.value

    inline fun updateState(transform: (IrisUiState) -> IrisUiState) {
        _uiState.update(transform)
    }

    var tmdbHomeJob: Job? = null
    var tmdbTestJob: Job? = null
    var tmdbDetailJob: Job? = null
    var tmdbSeasonJob: Job? = null
    var tmdbCollectionJob: Job? = null
    var siteHomeJob: Job? = null
    var catalogJob: Job? = null
    var detailJob: Job? = null
    var lineProbeJob: Job? = null
    var playbackJob: Job? = null
    var danmakuJob: Job? = null
    var liveJob: Job? = null
    var benchmarkJob: Job? = null

    var userSelectedDetailLine: Boolean = false
    var activeDetailProbeTag: String? = null
    val lineProbeCache: LinkedHashMap<String, Map<String, FfiLineProbeStatus>> = LinkedHashMap()

    var activePlayerDetail: FfiMediaDetail? = null
    var activePlayerEpisode: FfiEpisodeItem? = null
    var activePlayerEpisodeIndex: Int = 0
    val triedPlayerLineIndices: MutableSet<Int> = mutableSetOf()
    val triedPlayerLineKeys: MutableSet<String> = mutableSetOf()
    val retriedPlayerLineKeys: MutableSet<String> = mutableSetOf()
    var autoSwitchAttempts: Int = 0
    var midPlaybackRefreshAttempts: Int = 0
    private var nextPlaybackRequestIdValue: Long = 1L
    var lastObservedPlaybackPositionMs: Long = 0L
    var lastHistoryPersistRequestId: Long = -1L
    var lastHistoryPersistAtMs: Long = 0L
    var lastHistoryPersistPositionMs: Long = 0L
    val sessionFailedSiteKeys: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    fun nextPlaybackRequestId(): Long = nextPlaybackRequestIdValue++

    fun resetPlaybackRecoveryTracking(initialLineIndex: Int? = null, initialLineKey: String? = null) {
        autoSwitchAttempts = 0
        midPlaybackRefreshAttempts = 0
        triedPlayerLineIndices.clear()
        triedPlayerLineKeys.clear()
        retriedPlayerLineKeys.clear()
        lastObservedPlaybackPositionMs = 0L
        lastHistoryPersistRequestId = -1L
        if (initialLineIndex != null) triedPlayerLineIndices.add(initialLineIndex)
        if (!initialLineKey.isNullOrBlank()) triedPlayerLineKeys.add(initialLineKey)
    }

    fun clearActivePlaybackSession() {
        playbackJob?.cancel()
        danmakuJob?.cancel()
        activePlayerDetail = null
        activePlayerEpisode = null
        activePlayerEpisodeIndex = 0
        resetPlaybackRecoveryTracking()
    }

    fun onCleared() {
        tmdbHomeJob?.cancel()
        tmdbTestJob?.cancel()
        tmdbDetailJob?.cancel()
        tmdbSeasonJob?.cancel()
        tmdbCollectionJob?.cancel()
        siteHomeJob?.cancel()
        catalogJob?.cancel()
        lineProbeJob?.cancel()
        danmakuJob?.cancel()
        liveJob?.cancel()
        benchmarkJob?.cancel()
        (core as? AutoCloseable)?.let { closeable ->
            runCatching { closeable.close() }
        }
    }
}

internal data class LineEpisodeCandidate(
    val lineIndex: Int,
    val line: FfiPlayLine,
    val episodeIndex: Int,
    val episode: FfiEpisodeItem,
)

internal data class ResolvedFallbackLine(
    val lineIndex: Int,
    val line: FfiPlayLine,
    val episodeIndex: Int,
    val episode: FfiEpisodeItem,
    val request: FfiPlayRequest,
)

internal data class ImportedConfigBundle(
    val configName: String,
    val configs: List<FfiConfigRecord>,
    val sites: List<FfiSiteDescriptor>,
    val lives: List<IrisLiveSourceEntry>,
)

internal data class RestoredBackupBundle(
    val summary: FfiRestoreSummary,
    val favorites: List<FfiFavoriteRecord>,
    val history: List<FfiWatchHistoryRecord>,
    val searchHistory: List<String>,
    val playbackPrefs: IrisPlaybackPrefs,
    val darkTheme: Boolean,
    val customLiveChannels: List<IrisCustomLiveChannel>,
    val userMounts: List<IrisMountEntry>,
    val homeRecommendMode: String,
)

internal data class BootstrapSnapshot(
    val version: String,
    val pong: String,
    val mode: String,
    val tmdbConfig: TmdbConfigState,
    val configs: List<FfiConfigRecord>,
    val sites: List<FfiSiteDescriptor>,
    val history: List<FfiWatchHistoryRecord>,
    val favorites: List<FfiFavoriteRecord>,
    val searchHistory: List<String>,
    val playbackPrefs: IrisPlaybackPrefs,
    val darkTheme: Boolean,
    val customLiveChannels: List<IrisCustomLiveChannel>,
    val liveSources: List<IrisLiveSourceEntry>,
    val userMounts: List<IrisMountEntry>,
    val localLanAddress: String,
)
