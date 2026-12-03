package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.cardImageZoom
import app.irisoptic.designsystem.cardLift
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiWatchHistoryRecord

@Composable
internal fun TvMineScreen(
    state: IrisUiState,
    section: TvMineSection,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onRemoveFavorite: (FfiMediaKey) -> Unit,
    onResumeWatchHistory: (FfiWatchHistoryRecord) -> Unit,
    onDeleteWatchHistoryItem: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
    onOpenLocalPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val siteNameMap = remember(state.activeSites) {
        state.activeSites.associate { it.key to it.name.ifBlank { it.key } }
    }
    TvPageEntrance(modifier.fillMaxSize()) {
        when (section) {
            TvMineSection.Library -> TvLibrarySection(
                state = state,
                siteNameMap = siteNameMap,
                onOpenDetail = onOpenDetail,
                onRemoveFavorite = onRemoveFavorite,
                onOpenLocalPlayer = onOpenLocalPlayer,
            )
            TvMineSection.Records -> TvRecordsSection(
                state = state,
                siteNameMap = siteNameMap,
                onResumeWatchHistory = onResumeWatchHistory,
                onDeleteWatchHistoryItem = onDeleteWatchHistoryItem,
                onClearWatchHistory = onClearWatchHistory,
            )
        }
    }
}

@Composable
private fun TvLibrarySection(
    state: IrisUiState,
    siteNameMap: Map<String, String>,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onRemoveFavorite: (FfiMediaKey) -> Unit,
    onOpenLocalPlayer: () -> Unit,
) {
    val palette = IrisTheme.palette
    var manageFavorites by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.favorites.isEmpty()) {
        if (state.favorites.isEmpty()) manageFavorites = false
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "我的片单",
                    style = IrisTypography.pageTitle.copy(
                        fontSize = 38.sp,
                        lineHeight = 44.sp,
                        letterSpacing = IrisTracking.title,
                    ),
                    color = palette.tx,
                )
                Text("收藏 ${state.favorites.size} 部", style = IrisTypography.body.copy(fontSize = 15.5.sp).tabularNums(), color = palette.tx3)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.favorites.isNotEmpty()) {
                    TvWorkspacePillButton(
                        text = if (manageFavorites) "完成移出" else "管理移出",
                        onClick = { manageFavorites = !manageFavorites },
                        primary = manageFavorites,
                        fontSize = 15.sp,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
                TvWorkspacePillButton(
                    text = "打开本地视频",
                    onClick = onOpenLocalPlayer,
                    icon = Icons.Rounded.FolderOpen,
                    fontSize = 15.sp,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }

        if (state.favorites.isEmpty()) {
            TvNoticeBox("暂无收藏影片，可在放映室或详情页点击收藏加入片单。")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                items(
                    items = state.favorites,
                    key = { "fav:${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                    contentType = { "tv_favorite_poster" },
                ) { favorite ->
                    val siteName = siteNameMap[favorite.mediaKey.siteKey] ?: favorite.mediaKey.siteKey
                    TvFavoritePoster(
                        favorite = favorite,
                        siteName = siteName,
                        removeMode = manageFavorites,
                        onClick = {
                            if (manageFavorites) {
                                onRemoveFavorite(favorite.mediaKey)
                            } else {
                                onOpenDetail(favorite.mediaKey.siteKey, favorite.mediaKey.itemId)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvFavoritePoster(
    favorite: FfiFavoriteRecord,
    siteName: String,
    removeMode: Boolean,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .cardLift(interactions, shape, lift = 4.dp, liftedScale = 1.03f, tvFocusRing = false)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .irisPrismFocusRing(focused = focused, shape = shape)
                .then(
                    if (!focused) {
                        Modifier.border(1.dp, if (removeMode) palette.warn.copy(alpha = 0.6f) else palette.line, shape)
                    } else {
                        Modifier
                    },
                )
                .clip(shape),
        ) {
            IrisPosterImage(
                url = favorite.posterUrl,
                contentDescription = null,
                fallbackTone = tvArchivalToneColor(favorite.title.hashCode()),
                fallbackTitle = favorite.title,
                modifier = Modifier.fillMaxSize().cardImageZoom(interactions),
            )
            if (removeMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(palette.err, CircleShape)
                        .padding(4.dp),
                ) {
                    Icon(Icons.Rounded.Close, "移出收藏", Modifier.size(14.dp), tint = Color.White)
                }
            }
        }
        Text(
            text = favorite.title,
            modifier = Modifier.padding(top = 4.dp),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (focused) palette.accent else palette.tx,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(siteName, fontSize = 14.5.sp, color = palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TvRecordsSection(
    state: IrisUiState,
    siteNameMap: Map<String, String>,
    onResumeWatchHistory: (FfiWatchHistoryRecord) -> Unit,
    onDeleteWatchHistoryItem: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
) {
    val palette = IrisTheme.palette
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "观看记录",
                    style = IrisTypography.pageTitle.copy(
                        fontSize = 38.sp,
                        lineHeight = 44.sp,
                        letterSpacing = IrisTracking.title,
                    ),
                    color = palette.tx,
                )
                Text("${state.watchHistory.size} 条", style = IrisTypography.body.tabularNums(), color = palette.tx3)
            }
            if (state.watchHistory.isNotEmpty()) {
                TvWorkspacePillButton(
                    text = "清空全部",
                    onClick = onClearWatchHistory,
                    icon = Icons.Rounded.DeleteOutline,
                    fontSize = 14.5.sp,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }

        if (state.watchHistory.isEmpty()) {
            TvNoticeBox("暂无观看记录，播放影片后将自动记录剧集与播放进度。")
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(20.dp))
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 14.dp),
                ) {
                    items(
                        items = state.watchHistory,
                        key = { "history:${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                        contentType = { "tv_history_row" },
                    ) { record ->
                        val siteName = siteNameMap[record.mediaKey.siteKey] ?: record.mediaKey.siteKey
                        TvHistoryRecordRow(
                            record = record,
                            siteName = siteName,
                            onResume = { onResumeWatchHistory(record) },
                            onDelete = { onDeleteWatchHistoryItem(record.mediaKey.siteKey, record.mediaKey.itemId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvHistoryRecordRow(
    record: FfiWatchHistoryRecord,
    siteName: String,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = IrisTheme.palette
    val context = LocalContext.current
    val thumbRevision = IrisHistoryThumbStore.thumbRevision
    val artworkUrl = remember(
        context,
        record.mediaKey.siteKey,
        record.mediaKey.itemId,
        record.posterUrl,
        thumbRevision,
    ) {
        IrisHistoryThumbStore.resolvePreferredArtworkUrl(
            context = context,
            siteKey = record.mediaKey.siteKey,
            itemId = record.mediaKey.itemId,
            fallbackPosterUrl = record.posterUrl,
        )
    }
    val durationMs = record.durationMs?.toLong()?.takeIf { it > 0L }
    val positionMs = record.positionMs.toLong().coerceAtLeast(0L)
    val fraction = durationMs?.let { (positionMs.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
    val remainingLabel = tvRemainingDurationLabel(record) ?: if (positionMs > 0L) "已看 ${positionMs / 1000L} 秒" else "刚开始"
    val shape = RoundedCornerShape(10.dp)
    val meta = listOf(record.episodeName.ifBlank { "正片" }, remainingLabel, siteName).joinToString(" · ")

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(144.dp, 80.dp).clip(shape).border(1.dp, palette.line, shape)) {
                IrisPosterImage(
                    url = artworkUrl,
                    contentDescription = null,
                    fallbackTone = tvArchivalToneColor(record.title.hashCode()),
                    fallbackTitle = record.title,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = record.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = meta,
                    style = IrisTypography.caption.copy(fontSize = 14.5.sp).tabularNums(),
                    color = palette.tx3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (fraction != null) {
                    IrisPrismProgressBar(
                        progress = fraction,
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth(0.45f),
                        height = 3.dp,
                        trackColor = palette.line,
                    )
                }
            }
            TvWorkspacePillButton(
                text = "续播",
                onClick = onResume,
                icon = Icons.Rounded.PlayArrow,
                primary = true,
                fontSize = 15.sp,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 9.dp),
            )
            TvWorkspacePillButton(
                text = "删除",
                onClick = onDelete,
                icon = Icons.Rounded.DeleteOutline,
                fontSize = 14.5.sp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
            )
        }
        HorizontalDivider(thickness = Dp.Hairline, color = palette.line)
    }
}
