package app.irisoptic.featurestate

import kotlinx.coroutines.CompletableDeferred
import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateConfig
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus
import uniffi.iris_ffi.FfiAppUpdatePackage
import uniffi.iris_ffi.FfiConfigCandidate
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiException
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiImportUrlOutcome
import uniffi.iris_ffi.FfiIrisCoreInterface
import uniffi.iris_ffi.FfiJarSpiderHost
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiLiveGroup
import uniffi.iris_ffi.FfiMediaDetail
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiMediaPage
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanCleanupResult
import uniffi.iris_ffi.FfiPanQrPollResult
import uniffi.iris_ffi.FfiPanQrSession
import uniffi.iris_ffi.FfiPanVerifyResult
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiPlayRequest
import uniffi.iris_ffi.FfiPlaybackHealth
import uniffi.iris_ffi.FfiPlaybackRecoveryAction
import uniffi.iris_ffi.FfiPlayerErrorKind
import uniffi.iris_ffi.FfiResolveOutcome
import uniffi.iris_ffi.FfiRestoreSummary
import uniffi.iris_ffi.FfiSiteDescriptor
import uniffi.iris_ffi.FfiSiteHomeData
import uniffi.iris_ffi.FfiSkipIntroOutro
import uniffi.iris_ffi.FfiSourcePackBenchmarkReport
import uniffi.iris_ffi.FfiSourcePackDetailOutcome
import uniffi.iris_ffi.FfiSourcePackPlayOutcome
import uniffi.iris_ffi.FfiSourcePackStatus
import uniffi.iris_ffi.FfiSourceProtocol
import uniffi.iris_ffi.FfiTmdbConfig
import uniffi.iris_ffi.FfiTmdbTestResult
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal fun sampleDetail(lines: List<FfiPlayLine>): FfiMediaDetail = FfiMediaDetail(
    mediaKey = FfiMediaKey("cfg", "site-1", "item-1"),
    title = "测试剧集",
    posterUrl = null,
    remarks = "HD",
    year = "2026",
    area = "CN",
    actors = null,
    director = null,
    description = null,
    lines = lines,
)

internal class FakeIrisCore(
    private val parserLineKeys: Set<String> = emptySet(),
    private val detailByKey: Map<String, FfiMediaDetail> = emptyMap(),
    private val probeResults: List<FfiLineProbeStatus> = emptyList(),
    private val probeDeferred: CompletableDeferred<List<FfiLineProbeStatus>>? = null,
    private val danmakuItems: List<FfiDanmakuItem> = emptyList(),
    initialSettings: MutableMap<String, String> = mutableMapOf(),
    private val sites: List<FfiSiteDescriptor> = emptyList(),
    private val searchPages: Map<String, CompletableDeferred<FfiMediaPage>> = emptyMap(),
    private val castDevices: List<FfiDlnaDevice> = emptyList(),
    val skipByKey: MutableMap<FfiMediaKey, FfiSkipIntroOutro> = mutableMapOf(),
    private val backupJsonToExport: String = "{}",
    private val restoreSummary: FfiRestoreSummary = FfiRestoreSummary(0u, 0u, 0u),
    private val parsedLiveGroups: List<FfiLiveGroup> = emptyList(),
    private val parsedEpgGuide: FfiEpgGuide = FfiEpgGuide(emptyList(), emptyList()),
) : FfiIrisCoreInterface {
    val settings: MutableMap<String, String> = initialSettings
    val savedHistory: MutableList<FfiWatchHistoryRecord> = mutableListOf()
    val restoreCalls: MutableList<Pair<String, Boolean>> = mutableListOf()
    var probeCallCount: Int = 0
        private set
    var danmakuCallCount: Int = 0
        private set
    var lastDanmakuTitle: String? = null
        private set
    var lastDanmakuEpisode: String? = null
        private set
    var lastDanmakuYear: String? = null
        private set

    override fun classifySourceHint(rawType: Int, api: String): FfiSourceProtocol = FfiSourceProtocol.CMS_JSON
    override fun coreVersion(): String = "0.1.0-test"
    override fun ping(): String = "pong"

    val castCalls = mutableListOf<Triple<String, String, String?>>()
    val playbackReports = mutableListOf<Triple<String, UInt?, Long>>()
    var currentSourcePackStatus: FfiSourcePackStatus = uninstalledSourcePackStatus()
    var cachedSourcePackStatus: FfiSourcePackStatus? = null
    var installedSourcePackStatus: FfiSourcePackStatus? = null
    var updatedSourcePackSites: List<FfiSiteDescriptor>? = null
    var panCapabilitiesList: List<FfiPanCapability> = emptyList()
    val panCredsStore: MutableMap<String, String> = mutableMapOf()
    val savedPanCredsCalls = mutableListOf<Pair<String, String>>()
    val deletedPanIds = mutableListOf<String>()
    val verifyResultsByPan: MutableMap<String, FfiPanVerifyResult> = mutableMapOf()
    val cleanupResultsByPan: MutableMap<String, FfiPanCleanupResult> = mutableMapOf()
    val detailRichByKey: MutableMap<String, FfiSourcePackDetailOutcome> = mutableMapOf()
    val playRichByLineKey: MutableMap<String, FfiSourcePackPlayOutcome> = mutableMapOf()
    val playRichQueueByLineKey: MutableMap<String, ArrayDeque<FfiSourcePackPlayOutcome>> = mutableMapOf()
    var resolveEpisodeRichCallCount: Int = 0
        private set
    var restoreCachedCallCount: Int = 0
    var checkUpdateCallCount: Int = 0
    var uninstallCallCount: Int = 0
    var supportedPanQrIdsList: List<String> = emptyList()
    val qrSessionByPan: MutableMap<String, FfiPanQrSession> = mutableMapOf()
    val qrPollQueueBySession: MutableMap<String, ArrayDeque<FfiPanQrPollResult>> = mutableMapOf()
    val cancelledQrSessionIds = mutableListOf<String>()
    val importUrlOutcomesByUrl: MutableMap<String, FfiImportUrlOutcome> = mutableMapOf()
    val importUrlCalls = mutableListOf<Triple<String, String, String>>()
    var currentAppUpdateConfig: FfiAppUpdateConfig = FfiAppUpdateConfig("", emptyList(), "")
    var appUpdateCheckResultProvider: ((Boolean) -> FfiAppUpdateCheckResult)? = null
    var appUpdateCheckError: Throwable? = null
    var appUpdateCheckCallCount: Int = 0
    val appUpdateCheckIncludeIgnoredCalls = mutableListOf<Boolean>()
    var currentAppUpdateDownloadStatus: FfiAppUpdateDownloadStatus = defaultAppUpdateDownloadStatus()
    var appUpdateDownloadDeferred: CompletableDeferred<FfiAppUpdateDownloadStatus>? = null
    var appUpdateDownloadResultProvider: ((String, FfiAppUpdatePackage, String) -> FfiAppUpdateDownloadStatus)? = null
    var appUpdateDownloadError: Throwable? = null
    var appUpdateDownloadCancelled: Boolean = false

    var tmdbConfigState: FfiTmdbConfig = FfiTmdbConfig("", TMDB_DEFAULT_REGION, TMDB_DEFAULT_LANGUAGE, "", "")
    var tmdbTestResultProvider: ((FfiTmdbConfig?) -> FfiTmdbTestResult)? = null
    var tmdbHomeFeedJsonProvider: (() -> String)? = null
    var tmdbDetailJsonProvider: ((String, ULong) -> String)? = null
    var tmdbSeasonJsonProvider: ((ULong, UInt) -> String)? = null
    var tmdbCollectionJsonProvider: ((ULong) -> String)? = null

    override fun getTmdbConfig(): FfiTmdbConfig = tmdbConfigState
    override fun setTmdbConfig(config: FfiTmdbConfig) {
        tmdbConfigState = config
    }
    override suspend fun testTmdbConnection(config: FfiTmdbConfig?): FfiTmdbTestResult =
        tmdbTestResultProvider?.invoke(config) ?: FfiTmdbTestResult(true, "ok", 42uL)
    override suspend fun tmdbHomeFeedJson(): String =
        tmdbHomeFeedJsonProvider?.invoke() ?: "{}"
    override suspend fun tmdbDetailJson(mediaType: String, tmdbId: ULong): String =
        tmdbDetailJsonProvider?.invoke(mediaType, tmdbId) ?: "{}"
    override suspend fun tmdbSeasonDetailJson(seriesId: ULong, seasonNumber: UInt): String =
        tmdbSeasonJsonProvider?.invoke(seriesId, seasonNumber) ?: "{}"
    override suspend fun tmdbCollectionDetailJson(collectionId: ULong): String =
        tmdbCollectionJsonProvider?.invoke(collectionId) ?: "{}"

    override suspend fun discoverDlnaRenderers(timeoutMs: ULong): List<FfiDlnaDevice> = castDevices
    override suspend fun castToDlnaRenderer(location: String, uri: String, metadata: String?) {
        castCalls += Triple(location, uri, metadata)
    }
    override fun reportPlaybackVerified(candidateId: String, startupLatencyMs: UInt?, checkedAtMs: Long) {
        playbackReports += Triple(candidateId, startupLatencyMs, checkedAtMs)
    }
    override fun playbackHealth(candidateId: String): FfiPlaybackHealth? = null
    override fun getHomeRecommendMode(): String = IrisUiState.HOME_MODE_OFF
    override fun setHomeRecommendMode(mode: String) = Unit
    override fun listConfigs(): List<FfiConfigRecord> = emptyList()
    override fun activeSites(): List<FfiSiteDescriptor> =
        if (currentSourcePackStatus.installed && updatedSourcePackSites != null) {
            updatedSourcePackSites!!
        } else {
            sites
        }
    override fun listWatchHistory(limit: UInt): List<FfiWatchHistoryRecord> =
        savedHistory.take(limit.toInt())
    override fun listFavorites(limit: UInt): List<FfiFavoriteRecord> = emptyList()
    override fun listSearchHistory(limit: UInt): List<String> = emptyList()
    override fun clearSearchHistory() = Unit
    override fun clearWatchHistory() {
        savedHistory.clear()
    }
    override fun saveWatchHistory(record: FfiWatchHistoryRecord) {
        savedHistory.removeAll { it.mediaKey == record.mediaKey }
        savedHistory.add(0, record)
    }
    override fun isFavorite(key: FfiMediaKey): Boolean = false
    override fun upsertFavorite(fav: FfiFavoriteRecord) = Unit
    override fun removeFavorite(key: FfiMediaKey) = Unit
    override fun getSetting(key: String): String? = settings[key]
    override fun setSetting(key: String, value: String) {
        settings[key] = value
    }
    override fun setSiteEnabled(siteKey: String, enabled: Boolean) = Unit
    override fun setJarSpiderHost(host: FfiJarSpiderHost, cacheDir: String, timeoutMs: ULong) = Unit
    override fun clearJarSpiderHost() = Unit
    override fun switchActiveConfig(configId: String) = Unit
    override fun getSkipIntroOutro(key: FfiMediaKey): FfiSkipIntroOutro? = skipByKey[key]
    override fun setSkipIntroOutro(key: FfiMediaKey, skip: FfiSkipIntroOutro) {
        skipByKey[key] = skip
    }
    override fun computeEffectiveStartMs(savedPosMs: ULong, skip: FfiSkipIntroOutro?): ULong {
        val intro = skip?.introMs ?: 0UL
        return if (savedPosMs > intro) savedPosMs else intro
    }
    override fun shouldSkipOutro(positionMs: ULong, durationMs: ULong?, skip: FfiSkipIntroOutro?): Boolean {
        val dur = durationMs ?: return false
        val outro = skip?.outroMs ?: return false
        if (outro == 0UL || dur <= outro) return false
        return positionMs >= dur - outro
    }
    override fun parseDanmakuAuto(raw: String): List<FfiDanmakuItem> = emptyList()
    override fun exportLocalBackupJson(nowMs: Long): String = backupJsonToExport
    override fun restoreLocalBackupJson(json: String, overwriteExisting: Boolean): FfiRestoreSummary {
        restoreCalls += json to overwriteExisting
        return restoreSummary
    }
    override fun parseLivePlaylist(rawText: String): List<FfiLiveGroup> = parsedLiveGroups
    override fun parseXmltvGuide(rawXml: String): FfiEpgGuide = parsedEpgGuide
    override fun previewConfigText(sourceUrl: String, rawText: String): FfiConfigCandidate =
        throw UnsupportedOperationException()
    override suspend fun previewConfigUrl(sourceUrl: String): FfiConfigCandidate =
        throw UnsupportedOperationException()
    override fun activateConfig(
        id: String,
        name: String,
        candidate: FfiConfigCandidate,
        nowMs: Long,
    ): FfiConfigRecord = throw UnsupportedOperationException()
    override fun decidePlaybackRecovery(
        lines: List<FfiPlayLine>,
        currentLineKey: String,
        currentEpisodeName: String,
        triedLineKeys: List<String>,
        errorKind: FfiPlayerErrorKind,
        autoSwitchEnabled: Boolean,
    ): FfiPlaybackRecoveryAction {
        if (!autoSwitchEnabled) {
            return FfiPlaybackRecoveryAction.ManualIntervention("auto switch disabled")
        }
        if (errorKind is FfiPlayerErrorKind.Drm || errorKind is FfiPlayerErrorKind.Unauthorized) {
            return FfiPlaybackRecoveryAction.ManualIntervention("manual required")
        }
        val candidate = lines.firstOrNull { it.key != currentLineKey && it.key !in triedLineKeys }
            ?: return FfiPlaybackRecoveryAction.ManualIntervention("no untried lines")
        val epIdx = IrisAppViewModel.matchEpisodeIndexForLine(candidate, currentEpisodeName, 0)
        val ep = candidate.episodes.getOrNull(epIdx)
            ?: return FfiPlaybackRecoveryAction.PromptSelectEpisode(candidate.key, "no matched episode")
        return FfiPlaybackRecoveryAction.SwitchLine(candidate.key, ep)
    }
    override suspend fun siteHome(siteKey: String): FfiSiteHomeData =
        FfiSiteHomeData(emptyList(), emptyMap(), emptyList())
    override suspend fun siteList(siteKey: String, categoryId: String, filtersJson: String, page: UInt): FfiMediaPage =
        FfiMediaPage(page, 1u, emptyList())
    override suspend fun searchSite(siteKey: String, keyword: String, page: UInt): FfiMediaPage =
        searchPages[siteKey]?.await() ?: FfiMediaPage(page, 1u, emptyList())
    override suspend fun siteDetail(siteKey: String, itemId: String): FfiMediaDetail =
        detailByKey["$siteKey::$itemId"] ?: throw UnsupportedOperationException()
    override suspend fun demoResolvePlay(
        mediaKey: FfiMediaKey,
        episodeKey: String,
        lineKey: String,
        testUrl: String,
    ): FfiPlayRequest = throw UnsupportedOperationException()

    override suspend fun resolveEpisode(
        siteKey: String,
        itemId: String,
        lineKey: String,
        episode: FfiEpisodeItem,
    ): FfiResolveOutcome {
        if (lineKey in parserLineKeys) {
            return FfiResolveOutcome.NeedsParser(rawUrl = episode.token, headers = emptyList())
        }
        return FfiResolveOutcome.Direct(
            request = FfiPlayRequest(
                mediaKey = FfiMediaKey("cfg", siteKey, itemId),
                episodeKey = episode.key,
                lineKey = lineKey,
                url = episode.token,
                headers = emptyList(),
                subtitles = emptyList(),
                startPositionMs = 0UL,
                formatHint = "hls",
                requestGeneration = 1UL,
                danmakuUrl = null,
                formatHintOverride = null,
            ),
        )
    }

    override suspend fun probePlayLines(lines: List<FfiPlayLine>, maxLines: UInt): List<FfiLineProbeStatus> {
        probeCallCount++
        return probeDeferred?.await() ?: probeResults
    }

    override suspend fun fetchDanmakuByTitle(
        title: String,
        episodeName: String,
        year: String?,
        directUrl: String?,
    ): List<FfiDanmakuItem> {
        danmakuCallCount++
        lastDanmakuTitle = title
        lastDanmakuEpisode = episodeName
        lastDanmakuYear = year
        return danmakuItems
    }

    override suspend fun benchmarkSourcePackSearch(
        keyword: String,
        maxConcurrency: UInt,
        cancelAfterMs: ULong?,
    ): FfiSourcePackBenchmarkReport = FfiSourcePackBenchmarkReport(
        keyword = keyword,
        totalSites = 0u,
        completedSites = 0u,
        succeededSites = 0u,
        failedSites = 0u,
        cancelledSites = 0u,
        totalElapsedMs = 0uL,
        cancelLatencyMs = null,
        peakJsMemoryBytes = 0uL,
        currentJsMemoryBytes = 0uL,
        timings = emptyList(),
    )

    override suspend fun checkSourcePackUpdate(): FfiSourcePackStatus {
        checkUpdateCallCount++
        installedSourcePackStatus?.let { currentSourcePackStatus = it }
        return currentSourcePackStatus
    }

    override suspend fun cleanupPanTemp(panId: String): FfiPanCleanupResult =
        cleanupResultsByPan[panId] ?: FfiPanCleanupResult(
            deletedCount = 3uL,
            freedBytes = 1024uL,
            errorCode = null,
            message = null,
        )

    override fun deletePanCreds(panId: String) {
        deletedPanIds += panId
        panCredsStore.remove(panId)
    }

    override suspend fun getPanCapabilities(): List<FfiPanCapability> = panCapabilitiesList

    override suspend fun installOrUpdateSourcePack(manifestUrl: String): FfiSourcePackStatus {
        val status = installedSourcePackStatus ?: FfiSourcePackStatus(
            installed = true,
            manifestUrl = manifestUrl,
            packId = "irisoptic-sources",
            name = "Irisoptic Sources",
            version = "2.0.0",
            sitesVersion = "2026.12.02",
            enabledSiteCount = (updatedSourcePackSites ?: sites).size.toUInt(),
            hostApiVersion = 2u,
            minHostVersion = "0.1.0",
            hostVersionWarning = null,
            updatedAtMs = 1000L,
            lastError = null,
        )
        currentSourcePackStatus = status
        return status
    }

    override fun listPanAccountSummaries(): List<FfiPanAccountSummary> =
        panCredsStore.entries.sortedBy { it.key }.map { (panId, _) ->
            FfiPanAccountSummary(
                panId = panId,
                configured = true,
                fieldKeys = listOf("cookie"),
                maskedHint = "****",
            )
        }

    override suspend fun resolveEpisodeRich(
        siteKey: String,
        itemId: String,
        lineKey: String,
        episode: FfiEpisodeItem,
    ): FfiSourcePackPlayOutcome {
        resolveEpisodeRichCallCount++
        playRichQueueByLineKey[lineKey]?.removeFirstOrNull()?.let { return it }
        return playRichByLineKey[lineKey] ?: FfiSourcePackPlayOutcome(
            outcome = resolveEpisode(siteKey, itemId, lineKey, episode),
            qualityOptions = emptyList(),
            panNotice = null,
            pan = null,
        )
    }

    override suspend fun restoreCachedSourcePack(): FfiSourcePackStatus {
        restoreCachedCallCount++
        cachedSourcePackStatus?.let { currentSourcePackStatus = it }
        return currentSourcePackStatus
    }

    override fun savePanCredsJson(panId: String, credsJson: String): FfiPanAccountSummary {
        savedPanCredsCalls += panId to credsJson
        panCredsStore[panId] = credsJson
        return FfiPanAccountSummary(
            panId = panId,
            configured = true,
            fieldKeys = listOf("cookie"),
            maskedHint = "ab****yz",
        )
    }

    override suspend fun siteDetailRich(siteKey: String, itemId: String): FfiSourcePackDetailOutcome =
        detailRichByKey["$siteKey::$itemId"] ?: FfiSourcePackDetailOutcome(
            detail = siteDetail(siteKey, itemId),
            panNotice = null,
        )

    override fun sourcePackStatus(): FfiSourcePackStatus = currentSourcePackStatus

    override fun uninstallSourcePack() {
        uninstallCallCount++
        currentSourcePackStatus = uninstalledSourcePackStatus()
    }

    override suspend fun verifyPanCreds(panId: String): FfiPanVerifyResult =
        verifyResultsByPan[panId] ?: FfiPanVerifyResult(
            valid = panId in panCredsStore,
            nickname = if (panId in panCredsStore) "测试用户" else null,
            isVip = null,
            vipExpireAt = null,
            usedBytes = null,
            totalBytes = null,
            errorCode = if (panId in panCredsStore) null else "PAN_AUTH_REQUIRED",
            message = if (panId in panCredsStore) null else "未配置凭证",
        )

    override fun supportedPanQrIds(): List<String> = supportedPanQrIdsList
    override suspend fun startPanQrLogin(panId: String): FfiPanQrSession =
        qrSessionByPan[panId] ?: FfiPanQrSession("qr-$panId-1", panId, "https://qr.example/$panId", 21u, "1".repeat(441), 180uL, "请扫码")
    override suspend fun pollPanQrLogin(sessionId: String): FfiPanQrPollResult {
        val queue = qrPollQueueBySession[sessionId]
        val res = if (queue != null && queue.isNotEmpty()) {
            if (queue.size > 1) queue.removeFirst() else queue.first()
        } else {
            FfiPanQrPollResult(sessionId, "quark", "waiting", null, null, null)
        }
        if (res.state == "confirmed") panCredsStore[res.panId] = "{\"qr\":true}"
        return res
    }
    override fun cancelPanQrLogin(sessionId: String): Boolean {
        cancelledQrSessionIds += sessionId
        return true
    }
    override suspend fun importConfigOrSourcePackUrl(id: String, name: String, sourceUrl: String, nowMs: Long): FfiImportUrlOutcome {
        importUrlCalls += Triple(id, name, sourceUrl)
        val custom = importUrlOutcomesByUrl[sourceUrl] ?: throw UnsupportedOperationException()
        if (custom.isSourcePack) custom.sourcePackStatus?.let { currentSourcePackStatus = it }
        return custom
    }

    override fun getAppUpdateConfig(): FfiAppUpdateConfig = currentAppUpdateConfig

    override fun saveAppUpdateConfig(manifestUrl: String, mirrorUrls: List<String>): FfiAppUpdateConfig {
        currentAppUpdateConfig = currentAppUpdateConfig.copy(
            manifestUrl = manifestUrl,
            mirrorUrls = mirrorUrls,
        )
        return currentAppUpdateConfig
    }

    override fun setIgnoredUpdateVersion(version: String) {
        currentAppUpdateConfig = currentAppUpdateConfig.copy(ignoredVersion = version)
    }

    override suspend fun checkAppUpdate(
        currentVersion: String,
        currentVersionCode: ULong,
        platform: String,
        arch: String,
        includeIgnored: Boolean,
    ): FfiAppUpdateCheckResult {
        appUpdateCheckCallCount++
        appUpdateCheckIncludeIgnoredCalls += includeIgnored
        appUpdateCheckError?.let { throw it }
        return appUpdateCheckResultProvider?.invoke(includeIgnored) ?: FfiAppUpdateCheckResult(
            hasUpdate = false,
            isIgnored = false,
            currentVersion = currentVersion,
            latestVersion = currentVersion,
            versionCode = currentVersionCode,
            channel = "stable",
            publishedAt = "",
            releaseNotes = "",
            mandatory = false,
            sourceUrl = currentAppUpdateConfig.manifestUrl,
            `package` = null,
        )
    }

    override suspend fun downloadAppUpdate(
        version: String,
        `package`: FfiAppUpdatePackage,
        cacheDir: String,
    ): FfiAppUpdateDownloadStatus {
        appUpdateDownloadError?.let { throw it }
        val deferred = appUpdateDownloadDeferred
        if (deferred != null) {
            val result = deferred.await()
            currentAppUpdateDownloadStatus = result
            return result
        }
        val status = appUpdateDownloadResultProvider?.invoke(version, `package`, cacheDir)
            ?: FfiAppUpdateDownloadStatus(
                state = "ready",
                version = version,
                packageType = `package`.packageType,
                downloadedBytes = `package`.size,
                totalBytes = `package`.size,
                percent = 100u,
                speedBytesPerSec = 0uL,
                localPath = "$cacheDir/updates/app-$version.${`package`.packageType}",
                error = null,
            )
        currentAppUpdateDownloadStatus = status
        return status
    }

    override fun getAppUpdateDownloadStatus(): FfiAppUpdateDownloadStatus = currentAppUpdateDownloadStatus

    override fun cancelAppUpdateDownload(): Boolean {
        appUpdateDownloadCancelled = true
        currentAppUpdateDownloadStatus = currentAppUpdateDownloadStatus.copy(state = "cancelled")
        appUpdateDownloadDeferred?.completeExceptionally(FfiException.Cancelled())
        return true
    }

    override fun resetAppUpdateDownloadStatus() {
        appUpdateDownloadCancelled = false
        currentAppUpdateDownloadStatus = defaultAppUpdateDownloadStatus()
    }

    private fun defaultAppUpdateDownloadStatus() = FfiAppUpdateDownloadStatus(
        state = "idle",
        version = "",
        packageType = "",
        downloadedBytes = 0uL,
        totalBytes = 0uL,
        percent = 0u,
        speedBytesPerSec = 0uL,
        localPath = null,
        error = null,
    )

    private fun uninstalledSourcePackStatus() = FfiSourcePackStatus(
        installed = false,
        manifestUrl = "",
        packId = "",
        name = "",
        version = "",
        sitesVersion = "",
        enabledSiteCount = 0u,
        hostApiVersion = 1u,
        minHostVersion = "0.1.0",
        hostVersionWarning = null,
        updatedAtMs = 0L,
        lastError = null,
    )
}
