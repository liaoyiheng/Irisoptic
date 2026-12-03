package app.irisoptic.uitv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.NavTab
import app.irisoptic.featurestate.SiteSearchGroup
import app.irisoptic.featurestate.SiteSearchState
import app.irisoptic.featurestate.isUnplayableSite
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiPlayLine

@Composable
internal fun TvWorkspace(
    state: IrisUiState,
    viewModel: IrisAppViewModel,
    showConnect: Boolean,
    mineSection: TvMineSection,
    onOpenDetail: (String, String) -> Unit,
    onOpenTmdbDetail: (FfiMediaCard) -> Unit,
    onOpenTmdbSettings: () -> Unit,
    onBackFromSearch: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onOpenLocalPlayer: () -> Unit,
    onInstallApk: (String) -> Unit = {},
    settingsJumpToAccountsTick: Int = 0,
    settingsJumpToSourcesTick: Int = 0,
    onActiveLiveChannelChange: (String?) -> Unit = {},
) {
    if (showConnect) {
        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            TvConnectScreen(
                state = state,
                onRefreshLanAddress = viewModel::refreshLocalLanAddress,
                onDiscoverCastDevices = viewModel::discoverCastDevices,
            )
        }
        return
    }
    val lanRemoteUrl = state.localLanAddress.trim().takeIf { it.isNotEmpty() }?.let { "http://$it:9978/remote" } ?: "未连接局域网"
    when (state.selectedTab) {
        NavTab.Vod -> TvCatalogStage(
            state = state,
            onSelectCategory = viewModel::selectCategory,
            onUpdateFilter = viewModel::updateFilter,
            onClearFilters = viewModel::clearFilters,
            onLoadMoreCatalog = viewModel::loadMoreCatalog,
            onOpenTmdbDetail = onOpenTmdbDetail,
            onOpenTmdbSettings = onOpenTmdbSettings,
            fillParentHeight = true,
        )
        NavTab.Live -> TvLiveTabScreen(
            state = state,
            onLoadLiveChannels = viewModel::loadLiveChannels,
            onSelectLiveGroup = viewModel::selectLiveGroup,
            onPlayLiveChannel = viewModel::playLiveChannel,
            onAddCustomChannel = viewModel::addCustomLiveChannel,
            onRemoveCustomChannel = viewModel::removeCustomLiveChannel,
            onOpenSourceDrawer = onOpenSourceDrawer,
            onActiveChannelChange = onActiveLiveChannelChange,
        )
        NavTab.Search -> TvSearchScreen(
            state = state,
            lanRemoteUrl = lanRemoteUrl,
            onQueryChange = viewModel::updateSearchQuery,
            onSearch = viewModel::search,
            onClearHistory = viewModel::clearSearchHistory,
            onOpenDetail = onOpenDetail,
            onBack = onBackFromSearch,
        )
        NavTab.Mine -> Box(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            val context = LocalContext.current
            TvMineScreen(
                state = state,
                section = mineSection,
                onOpenDetail = onOpenDetail,
                onRemoveFavorite = viewModel::removeFavorite,
                onResumeWatchHistory = viewModel::resumeWatchHistory,
                onDeleteWatchHistoryItem = { siteKey, itemId ->
                    IrisHistoryThumbStore.deleteThumb(context, siteKey, itemId)
                    viewModel.deleteWatchHistoryItem(siteKey, itemId)
                },
                onClearWatchHistory = {
                    IrisHistoryThumbStore.clearAll(context)
                    viewModel.clearWatchHistory()
                },
                onOpenLocalPlayer = onOpenLocalPlayer,
            )
        }
        NavTab.Settings -> TvSettingsScreen(
            state = state,
            onSetHomeRecommendMode = viewModel::setHomeRecommendMode,
            onSaveTmdbConfig = viewModel::saveTmdbConfig,
            onTestTmdbConnection = viewModel::testTmdbConnection,
            onUpdatePlaybackPrefs = viewModel::updatePlaybackPrefs,
            onExportBackup = viewModel::exportLocalBackup,
            onRestoreBackup = viewModel::restoreLocalBackup,
            onAddMount = viewModel::addMount,
            onRemoveMount = viewModel::removeMount,
            onRefreshLanAddress = viewModel::refreshLocalLanAddress,
            onRefreshCore = viewModel::refreshCoreStatus,
            onOpenSourceDrawer = onOpenSourceDrawer,
            onInstallSourcePack = viewModel::installOrUpdateSourcePack,
            onCheckSourcePackUpdate = viewModel::checkSourcePackUpdate,
            onUninstallSourcePack = viewModel::uninstallSourcePack,
            onRefreshPanAccounts = viewModel::refreshPanAccountsAndCapabilities,
            onSavePanCreds = viewModel::savePanCreds,
            onDeletePanCreds = viewModel::deletePanCreds,
            onVerifyPanCreds = viewModel::verifyPanCreds,
            onCleanupPanTemp = viewModel::cleanupPanTemp,
            onStartPanQrLogin = viewModel::startPanQrLogin,
            onDismissPanQrDialog = viewModel::dismissPanQrDialog,
            onCheckAppUpdate = { viewModel.checkAppUpdate(includeIgnored = true) },
            onStartAppUpdateDownload = viewModel::startAppUpdateDownload,
            onCancelAppUpdateDownload = viewModel::cancelAppUpdateDownload,
            onResetAppUpdateDownload = viewModel::resetAppUpdateDownload,
            onInstallAppUpdateApk = onInstallApk,
            onIgnoreAppUpdateVersion = viewModel::ignoreAppUpdateVersion,
            onSaveAppUpdateConfig = viewModel::saveAppUpdateConfig,
            jumpToAccountsTick = settingsJumpToAccountsTick,
            jumpToSourcesTick = settingsJumpToSourcesTick,
        )
    }
}

@Composable
internal fun TvRootStatus(message: String, cinema: Boolean, onDismiss: () -> Unit) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp)
            .irisGlass(if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface, shape)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            color = if (cinema) Color.White else palette.tx,
            style = MaterialTheme.typography.bodySmall,
            maxLines = if (cinema) 2 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "关闭",
            modifier = Modifier
                .pressScale(interactions, hoverScale = 1.04f, focusScale = 1.04f)
                .irisPrismFocusRing(focused = focused, shape = CircleShape)
                .clip(CircleShape)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onDismiss)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            color = if (cinema) palette.cinemaAccent else palette.accent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun TvRootDetail(
    state: IrisUiState,
    viewModel: IrisAppViewModel,
    fallbackSiteKey: String?,
    fallbackItemId: String?,
    fromSearch: Boolean = false,
    searchAnchorTitle: String? = null,
    onSelectSiteMatch: ((String, String) -> Unit)? = null,
    onRequestCastEpisode: (FfiDlnaDevice, FfiPlayLine, FfiEpisodeItem) -> Unit,
    onOpenPanSettings: () -> Unit = {},
) {
    val activeSiteKey = state.detailSiteKey ?: fallbackSiteKey
    val detailSiteName = remember(activeSiteKey, state.activeSites, state.searchResults) {
        activeSiteKey?.let { key ->
            state.activeSites.firstOrNull { it.key == key }?.name
                ?: state.searchResults.firstOrNull { it.siteKey == key }?.siteName
                ?: key
        }
    }
    val retryTarget = state.detail?.mediaKey?.let { it.siteKey to it.itemId }
        ?: if (fallbackSiteKey != null && fallbackItemId != null) fallbackSiteKey to fallbackItemId else null
    val matchTitle = searchAnchorTitle?.takeIf(String::isNotBlank) ?: state.detail?.title
    val siteMatches = remember(fromSearch, state.searchResults, matchTitle, activeSiteKey, detailSiteName, state.detail?.mediaKey?.itemId, fallbackItemId) {
        if (!fromSearch) emptyList()
        else buildTvDetailSiteMatches(
            groups = state.searchResults,
            targetTitle = matchTitle,
            currentSiteKey = activeSiteKey,
            currentSiteName = detailSiteName,
            currentItemId = state.detail?.mediaKey?.itemId ?: fallbackItemId,
        )
    }
    TvTitleDetailPage(
        detail = state.detail,
        isLoading = state.isLoadingDetail,
        error = state.detailError,
        isFavorite = state.detailIsFavorite,
        isResolvingEpisode = state.isResolvingEpisode,
        fromSearch = fromSearch,
        siteMatches = siteMatches,
        activeSiteKey = activeSiteKey,
        onSelectSiteMatch = onSelectSiteMatch,
        lineProbeMap = state.detailLineProbeMap,
        isProbingLines = state.isProbingDetailLines,
        selectedLineIndex = state.detailPreferredLineIndex,
        onSelectLine = viewModel::selectDetailLine,
        onToggleFavorite = viewModel::toggleFavorite,
        onPlayEpisode = viewModel::playEpisode,
        onBack = viewModel::closeDetail,
        siteName = detailSiteName,
        watchHistory = state.watchHistory,
        onReprobeLines = viewModel::reprobeActiveLines,
        onRetryLoad = retryTarget?.let { (siteKey, itemId) -> { viewModel.openDetail(siteKey, itemId) } },
        castDevices = state.castDevices,
        isDiscoveringCast = state.castDiscovering,
        onDiscoverCastDevices = viewModel::discoverCastDevices,
        onCastEpisode = onRequestCastEpisode,
        panNotice = state.detailPanNotice ?: state.playerPanNotice,
        isPlayPanNotice = state.playerPanNotice != null,
        panBusyIds = state.panBusyIds,
        onOpenPanSettings = onOpenPanSettings,
        onCleanupPanTemp = viewModel::cleanupPanTemp,
        onDismissPanNotice = viewModel::dismissPanNotice,
        siteUnplayable = state.activeSites.firstOrNull { it.key == activeSiteKey }?.isUnplayableSite() == true,
    )
}

private fun buildTvDetailSiteMatches(
    groups: List<SiteSearchGroup>,
    targetTitle: String?,
    currentSiteKey: String?,
    currentSiteName: String?,
    currentItemId: String?,
): List<TvDetailSiteMatch> {
    val normalized = targetTitle?.trim()?.lowercase()?.replace(Regex("\\s+"), "").orEmpty()
    val matched = if (normalized.isEmpty()) {
        emptyList()
    } else {
        groups.mapNotNull { group ->
            val card = group.items.firstOrNull {
                it.title.trim().lowercase().replace(Regex("\\s+"), "") == normalized
            } ?: return@mapNotNull null
            TvDetailSiteMatch(
                siteKey = group.siteKey,
                siteName = group.siteName,
                itemId = card.mediaKey.itemId,
                elapsedMs = group.elapsedMs,
                status = group.status,
            )
        }
    }
    val withAnchor = if (currentSiteKey != null && currentItemId != null && matched.none { it.siteKey == currentSiteKey }) {
        val currentGroup = groups.firstOrNull { it.siteKey == currentSiteKey }
        listOf(
            TvDetailSiteMatch(
                siteKey = currentSiteKey,
                siteName = currentGroup?.siteName ?: currentSiteName ?: currentSiteKey,
                itemId = currentItemId,
                elapsedMs = currentGroup?.elapsedMs ?: 0L,
                status = currentGroup?.status ?: SiteSearchState.Done,
            ),
        ) + matched
    } else {
        matched
    }
    return withAnchor
        .distinctBy { it.siteKey }
        .sortedWith(
            compareBy<TvDetailSiteMatch> { it.elapsedMs.takeIf { ms -> ms > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.siteName },
        )
}

@Composable
internal fun TvRootPlayback(
    state: IrisUiState,
    viewModel: IrisAppViewModel,
    onOpenPanSettings: () -> Unit = {},
) {
    val req = state.activePlayback ?: return
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TvTestPlayerScreen(
            onBack = viewModel::closePlayback,
            initialUrl = req.url.ifBlank { null },
            initialTitle = req.title,
            autoPlay = req.url.isNotBlank(),
            initialHeaders = req.headers,
            initialStartPositionMs = req.startPositionMs,
            playbackRequestId = req.requestId,
            lines = state.activePlayerLines,
            lineProbeMap = state.activePlayerLineProbeMap,
            currentLineIndex = state.activePlayerLineIndex,
            currentEpisodeName = state.activePlayerEpisodeName,
            switchNotice = state.playerSwitchNotice,
            danmakuEnabled = state.danmakuEnabled,
            danmakuItems = state.activeDanmakuItems,
            isLoadingDanmaku = state.isLoadingDanmaku,
            onDanmakuEnabledChange = viewModel::setDanmakuEnabled,
            onReloadDanmaku = viewModel::reloadActiveDanmaku,
            onTryAutoFallbackLine = viewModel::tryAutoFallbackNextLine,
            onSwitchLineEpisode = viewModel::switchPlayerLineAndEpisode,
            onClearSwitchNotice = viewModel::clearPlayerSwitchNotice,
            candidateId = req.candidateId,
            onPlaybackStarted = viewModel::reportPlaybackStarted,
            castState = state,
            onDiscoverCastDevices = viewModel::discoverCastDevices,
            onCastCurrent = viewModel::castCurrent,
            playbackPrefs = state.playbackPrefs,
            isLive = req.isLive,
            historySiteKey = req.siteKey,
            historyItemId = req.itemId,
            skipIntroMs = req.skipIntroMs,
            skipOutroMs = req.skipOutroMs,
            effectiveStartMs = req.effectiveStartMs,
            onReportProgress = viewModel::reportPlaybackProgress,
            onSaveSkipIntroOutro = viewModel::saveSkipIntroOutro,
            onShouldSkipOutro = viewModel::shouldSkipOutro,
            onPlayNextEpisode = viewModel::playNextEpisode,
            onReprobeLines = viewModel::reprobeActiveLines,
            onUpdatePlaybackPrefs = viewModel::updatePlaybackPrefs,
            qualityOptions = state.visiblePlayerQualityOptions,
            activeQualityIndex = state.activePlayerQualityIndex,
            activeQualityLabel = state.activePlayerQualityLabel,
            adaptiveSingleStream = state.isAdaptiveSingleQualityStream,
            onSelectQuality = viewModel::selectPlayerQuality,
        )
        state.playerPanNotice?.let { notice ->
            TvPanNoticeBanner(
                notice = notice,
                busy = notice.pan?.let { it in state.panBusyIds } ?: state.panBusyIds.isNotEmpty(),
                onOpenSettings = onOpenPanSettings,
                onCleanup = viewModel::cleanupPanTemp,
                onRetry = {
                    val line = state.activePlayerLines.getOrNull(state.activePlayerLineIndex)
                    val epIndex = line?.episodes?.indexOfFirst { it.name == state.activePlayerEpisodeName }
                        ?.takeIf { it >= 0 } ?: 0
                    viewModel.switchPlayerLineAndEpisode(state.activePlayerLineIndex, epIndex)
                },
                onDismiss = viewModel::dismissPanNotice,
                cinema = true,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp, start = 48.dp, end = 48.dp)
                    .widthIn(max = 760.dp),
            )
        }
    }
}

internal fun resolveTvDocumentDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()
    return queried?.trim()?.takeIf { it.isNotEmpty() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "本地视频"
}
