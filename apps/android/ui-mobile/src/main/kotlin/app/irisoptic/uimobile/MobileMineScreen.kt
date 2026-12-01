package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiMediaKey

@Composable
fun MobileMineScreen(
    state: IrisUiState,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
    onRemoveFavorite: (FfiMediaKey) -> Unit,
    onOpenLocalPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var recordTab by rememberSaveable { mutableIntStateOf(0) } // 0=观看历史, 1=我的收藏

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Watch History / Favorites switcher (100% SQLite backed)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MobileSegmentedControl(
                options = listOf("观看历史 (${state.watchHistory.size})", "我的收藏 (${state.favorites.size})"),
                selectedIndex = recordTab,
                onSelect = { recordTab = it },
            )

            if (recordTab == 0) {
                if (state.watchHistory.isEmpty()) {
                    EmptyStateCard(
                        title = "暂无观看历史",
                        subtitle = "播放影片后将自动记录剧集与进度到本机 SQLite 数据库。",
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = "清空观看历史",
                            fontSize = 12.sp,
                            color = palette.tx3,
                            modifier = Modifier.clickable(onClick = onClearWatchHistory),
                        )
                    }
                    MobileGroupCard {
                        state.watchHistory.forEachIndexed { idx, record ->
                            val progress = record.durationMs?.takeIf { it > 0UL }?.let { dur ->
                                (record.positionMs.toFloat() / dur.toFloat()).coerceIn(0.04f, 1f)
                            } ?: 0.15f
                            MobileGroupRow(
                                title = record.title,
                                subtitle = "${record.episodeName} · ${record.mediaKey.siteKey}",
                                showDivider = idx < state.watchHistory.lastIndex,
                                onClick = { onOpenDetail(record.mediaKey.siteKey, record.mediaKey.itemId) },
                                leading = {
                                    MobilePosterFrame(
                                        posterUrl = record.posterUrl,
                                        title = record.title,
                                        toneIndex = record.title.hashCode(),
                                        progressFraction = progress,
                                        cornerRadius = 6.dp,
                                        modifier = Modifier
                                            .width(72.dp)
                                            .height(42.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                if (state.favorites.isEmpty()) {
                    EmptyStateCard(
                        title = "暂无收藏影片",
                        subtitle = "在影片详情页点击右上角心形图标即可加入收藏。",
                    )
                } else {
                    MobileGroupCard {
                        state.favorites.forEachIndexed { idx, fav ->
                            MobileGroupRow(
                                title = fav.title,
                                subtitle = listOfNotNull(
                                    fav.remarks?.takeIf { it.isNotBlank() },
                                    fav.mediaKey.siteKey,
                                ).joinToString(" · "),
                                showDivider = idx < state.favorites.lastIndex,
                                onClick = { onOpenDetail(fav.mediaKey.siteKey, fav.mediaKey.itemId) },
                                leading = {
                                    MobilePosterFrame(
                                        posterUrl = fav.posterUrl,
                                        title = fav.title,
                                        toneIndex = fav.title.hashCode(),
                                        cornerRadius = 6.dp,
                                        modifier = Modifier
                                            .width(40.dp)
                                            .height(58.dp),
                                    )
                                },
                                trailing = {
                                    IconButton(
                                        onClick = { onRemoveFavorite(fav.mediaKey) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "取消收藏",
                                            tint = palette.tx3,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        // Local video playback entry
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MobileGroupCaption(text = "本地媒体与播放器")
            MobileGroupCard {
                MobileGroupRow(
                    title = "打开本地视频 / 调试播放器",
                    subtitle = "支持本机文件选择、ExoPlayer + FFmpeg / libmpv 与弹幕层",
                    valueText = "打开 ›",
                    showDivider = false,
                    onClick = onOpenLocalPlayer,
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
        }

        // Core summary badge
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "本机数据状态",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                Text(
                    text = "已导入 ${state.configs.size} 个配置 · ${state.activeSites.count { it.enabled }} 个启用站点 · ${state.favorites.size} 条收藏 · ${state.watchHistory.size} 条历史",
                    fontSize = 12.sp,
                    color = palette.tx2,
                )
            }
        }
    }
}
