package app.irisoptic.uitv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState

@Composable
fun TvMineScreen(
    state: IrisUiState,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
    onOpenLocalPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "我的影库",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                Text(
                    text = "SQLite 本机观看续播记录、片单收藏与本地视频播放器",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.tx2,
                )
            }
            TvFocusButton(
                text = "打开本地视频 / 播放器",
                icon = Icons.Rounded.FolderOpen,
                onClick = onOpenLocalPlayer,
            )
        }

        // Section 1: Watch History
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvSectionTitleRow(
                    title = "观看历史 (${state.watchHistory.size})",
                    trailingHint = "跨站独立记录剧集进度",
                )
                if (state.watchHistory.isNotEmpty()) {
                    TvFocusButton(
                        text = "清空历史",
                        icon = Icons.Rounded.DeleteOutline,
                        onClick = onClearWatchHistory,
                    )
                }
            }
            if (state.watchHistory.isEmpty()) {
                TvNoticeBox("暂无观看历史，播放影片后将自动记录进度。")
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                ) {
                    items(
                        items = state.watchHistory,
                        key = { "tv-mine-hist-${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                    ) { record ->
                        TvWideContinueCard(
                            record = record,
                            onClick = { onOpenDetail(record.mediaKey.siteKey, record.mediaKey.itemId) },
                        )
                    }
                }
            }
        }

        // Section 2: Favorites
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TvSectionTitleRow(
                title = "我的收藏 (${state.favorites.size})",
                trailingHint = "在详情页点击收藏即可同步至此",
            )
            if (state.favorites.isEmpty()) {
                TvNoticeBox("暂无收藏影片，前往首页或搜索进入详情页收藏喜欢的片单。")
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                ) {
                    items(
                        items = state.favorites,
                        key = { "tv-mine-fav-${it.mediaKey.configId}:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                    ) { fav ->
                        TvPosterCard(
                            title = fav.title,
                            posterUrl = fav.posterUrl,
                            badge = fav.remarks,
                            subtitle = fav.mediaKey.siteKey,
                            onClick = { onOpenDetail(fav.mediaKey.siteKey, fav.mediaKey.itemId) },
                        )
                    }
                }
            }
        }
    }
}
