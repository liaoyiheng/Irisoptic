package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisPrismUnderline
import app.irisoptic.designsystem.IrisSlidingPill
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.featurestate.IrisMountEntry
import app.irisoptic.featurestate.IrisUiState
import java.util.Locale
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiWatchHistoryRecord

internal enum class MobileMineSection(val label: String) {
    Favorites("收藏"),
    History("历史"),
    Connections("本地与连接"),
    Settings("设置"),
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun MobileMineScreen(
    state: IrisUiState,
    onOpenDetail: (siteKey: String, itemId: String) -> Unit,
    onResumeWatchHistory: (FfiWatchHistoryRecord) -> Unit,
    onDeleteWatchHistoryItem: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
    onRemoveFavorite: (FfiMediaKey) -> Unit,
    onPickLocalVideo: () -> Unit,
    onAddMount: (IrisMountEntry) -> Unit,
    onRemoveMount: (String) -> Unit,
    onOpenSourceSheet: () -> Unit,
    section: MobileMineSection,
    onSelectSection: (MobileMineSection) -> Unit,
    onSetDarkTheme: (Boolean) -> Unit = {},
    settings: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val standalone = settings == null
    val visibleSections = if (standalone) {
        MobileMineSection.entries.filterNot { it == MobileMineSection.Settings }
    } else {
        MobileMineSection.entries
    }
    val activeSection = if (standalone && section == MobileMineSection.Settings) {
        MobileMineSection.History
    } else {
        section
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = navBottom + 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = if (standalone) "我的" else "我的与设置",
            style = IrisTypography.pageTitle,
            color = palette.tx,
        )

        MineSectionTabs(
            sections = visibleSections,
            activeSection = activeSection,
            onSelectSection = onSelectSection,
        )

        when (activeSection) {
            MobileMineSection.Favorites -> MineFavorites(state, onOpenDetail, onRemoveFavorite)
            MobileMineSection.History -> MineWatchHistory(
                state = state,
                onResume = onResumeWatchHistory,
                onDeleteItem = onDeleteWatchHistoryItem,
                onClearWatchHistory = onClearWatchHistory,
            )
            MobileMineSection.Connections -> MineMountsAndLocal(
                state = state,
                onPickLocalVideo = onPickLocalVideo,
                onOpenSettingsMounts = if (standalone) null else ({ onSelectSection(MobileMineSection.Settings) }),
            )
            MobileMineSection.Settings -> settings?.invoke()
        }
    }
}

@Composable
internal fun MobileAppearanceThemeCard(
    darkTheme: Boolean,
    onSetDarkTheme: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    MobileGroupCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "外观主题",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.tx,
                    maxLines = 1,
                )
                Text(
                    text = if (darkTheme) "深色影院模式" else "浅色陶瓷模式",
                    fontSize = 11.sp,
                    color = palette.tx3,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.surfaceWell)
                    .border(1.dp, palette.line, CircleShape)
                    .padding(3.dp)
                    .semantics { contentDescription = "手机端外观主题" },
            ) {
                IrisSlidingPill(
                    items = listOf(true, false),
                    selectedIndex = if (darkTheme) 0 else 1,
                    onSelect = { index -> onSetDarkTheme(index == 0) },
                    pillColor = palette.priBg,
                    selectedColor = palette.priTx,
                    unselectedColor = palette.tx3,
                ) { isDarkOption, _ ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isDarkOption) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (isDarkOption) "深色" else "浅色",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MineSectionTabs(
    sections: List<MobileMineSection>,
    activeSection: MobileMineSection,
    onSelectSection: (MobileMineSection) -> Unit,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Surface, CircleShape)
            .clip(CircleShape)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        sections.forEach { item ->
            val selected = item == activeSection
            val interactions = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .height(40.dp)
                    .clickable(interactions, indication = null, role = Role.Tab) { onSelectSection(item) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) palette.tx else palette.tx3,
                    maxLines = 1,
                )
                if (selected) {
                    IrisPrismUnderline(
                        height = 2.5.dp,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun MineFavorites(
    state: IrisUiState,
    onOpenDetail: (String, String) -> Unit,
    onRemoveFavorite: (FfiMediaKey) -> Unit,
) {
    val palette = IrisTheme.palette
    IrisHairlineSectionHeader(
        title = "收藏片单",
        showDivider = false,
        trailing = {
            Text(
                text = "${state.favorites.size} 部",
                style = IrisTypography.caption.merge(TabularNums),
                color = palette.tx3,
            )
        },
    )
    if (state.favorites.isEmpty()) {
        EmptyStateCard(
            title = "暂无收藏影片",
            subtitle = "在影片详情页或放映室点击片单图标，即可收藏影片。",
        )
        return
    }
    MobileGroupCard {
        state.favorites.forEachIndexed { index, favorite ->
            IrisHairlineRow(
                title = favorite.title,
                subtitle = listOfNotNull(
                    favorite.remarks?.takeIf { it.isNotBlank() },
                    favorite.mediaKey.siteKey,
                ).joinToString(" · "),
                onClick = { onOpenDetail(favorite.mediaKey.siteKey, favorite.mediaKey.itemId) },
                leading = {
                    MobilePosterFrame(
                        posterUrl = favorite.posterUrl,
                        title = favorite.title,
                        toneIndex = favorite.title.hashCode(),
                        cornerRadius = 10.dp,
                        modifier = Modifier.width(40.dp).height(56.dp),
                    )
                },
                trailing = {
                    IconButton(onClick = { onRemoveFavorite(favorite.mediaKey) }) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkBorder,
                            contentDescription = "移出片单：${favorite.title}",
                            tint = palette.tx3,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                showDivider = index < state.favorites.lastIndex,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun MineWatchHistory(
    state: IrisUiState,
    onResume: (FfiWatchHistoryRecord) -> Unit,
    onDeleteItem: (siteKey: String, itemId: String) -> Unit,
    onClearWatchHistory: () -> Unit,
) {
    val palette = IrisTheme.palette
    IrisHairlineSectionHeader(
        title = "观看记录",
        subtitle = "${state.watchHistory.size} 条",
        showDivider = false,
        trailing = {
            if (state.watchHistory.isNotEmpty()) {
                TextButton(onClick = onClearWatchHistory, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("清空记录", color = palette.tx2, fontSize = 12.sp)
                }
            }
        },
    )
    if (state.watchHistory.isEmpty()) {
        EmptyStateCard(title = "暂无观看记录", subtitle = "播放影片后，剧集与真实进度会显示在这里。")
        return
    }
    val context = LocalContext.current
    val thumbRevision = IrisHistoryThumbStore.thumbRevision
    MobileGroupCard {
        state.watchHistory.forEachIndexed { index, record ->
            val durationMs = record.durationMs?.toLong()?.takeIf { it > 0L }
            val positionMs = record.positionMs.toLong().coerceAtLeast(0L)
            val progressFraction = durationMs?.let { (positionMs.toFloat() / it.toFloat()).coerceIn(0.02f, 1f) }
            val progressText = when {
                durationMs != null && positionMs >= durationMs -> "已看完"
                durationMs != null -> "剩余 ${formatRemainingDuration(durationMs - positionMs)}"
                positionMs > 0L -> "已看 ${formatClockShort(positionMs)}"
                else -> "刚开始"
            }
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
            Column(Modifier.fillMaxWidth()) {
                IrisHairlineRow(
                    title = record.title,
                    subtitle = listOf(
                        record.episodeName.ifBlank { "正片" },
                        progressText,
                        record.mediaKey.siteKey,
                    ).joinToString(" · "),
                    onClick = { onResume(record) },
                    leading = {
                        MobilePosterFrame(
                            posterUrl = artworkUrl,
                            title = record.title,
                            toneIndex = record.title.hashCode(),
                            progressFraction = progressFraction,
                            cornerRadius = 10.dp,
                            modifier = Modifier.width(72.dp).height(42.dp),
                        )
                    },
                    trailing = {
                        IconButton(onClick = { onDeleteItem(record.mediaKey.siteKey, record.mediaKey.itemId) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除观看记录：${record.title}",
                                tint = palette.tx3,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    },
                    showDivider = progressFraction == null && index < state.watchHistory.lastIndex,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                )
                if (progressFraction != null) {
                    IrisPrismProgressBar(
                        progress = progressFraction,
                        height = 2.5.dp,
                        trackColor = palette.fill2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = if (index < state.watchHistory.lastIndex) 10.dp else 12.dp),
                    )
                    if (index < state.watchHistory.lastIndex) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
                    }
                }
            }
        }
    }
}

@Composable
private fun MineMountsAndLocal(
    state: IrisUiState,
    onPickLocalVideo: () -> Unit,
    onOpenSettingsMounts: (() -> Unit)?,
) {
    val palette = IrisTheme.palette

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IrisHairlineSectionHeader(title = "本地媒体与设备", showDivider = false)
            MobileGroupCard {
                IrisHairlineRow(
                    title = "选择本地视频播放",
                    subtitle = "调用系统文件选择器，直连硬解/软解播放",
                    trailing = {
                        Text("选择", style = IrisTypography.caption, color = palette.tx3)
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = palette.tx3)
                    },
                    onClick = onPickLocalVideo,
                    leading = {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp), tint = palette.accent)
                    },
                    showDivider = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                )
                IrisHairlineRow(
                    title = "本机核心状态",
                    subtitle = state.localLanAddress.takeIf { it.isNotBlank() }?.let { "局域网 $it" },
                    trailing = {
                        Text(
                            text = if (state.coreReady) "已连接" else "未就绪",
                            color = if (state.coreReady) palette.ok else palette.tx3,
                            style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium),
                        )
                    },
                    showDivider = onOpenSettingsMounts != null,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                )
                if (onOpenSettingsMounts != null) {
                    IrisHairlineRow(
                        title = "AList / WebDAV 远程挂载",
                        subtitle = if (state.userMounts.isEmpty()) "前往设置页添加或管理远程挂载凭据" else "已配置 ${state.userMounts.size} 个挂载，前往设置管理",
                        leading = {
                            Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp), tint = palette.accent)
                        },
                        trailing = {
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = palette.tx3)
                        },
                        onClick = onOpenSettingsMounts,
                        showDivider = false,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                    )
                }
            }
        }
    }
}

private fun formatRemainingDuration(remainingMs: Long): String {
    val totalMinutes = (remainingMs.coerceAtLeast(0L) / 60_000L)
    return when {
        totalMinutes >= 60L -> "${totalMinutes / 60L} 小时 ${totalMinutes % 60L} 分"
        totalMinutes >= 1L -> "$totalMinutes 分钟"
        else -> "不足 1 分钟"
    }
}

private fun formatClockShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
