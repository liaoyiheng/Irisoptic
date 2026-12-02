package app.irisoptic.uitv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.VideoAspectMode
import kotlinx.coroutines.flow.StateFlow

private val TV_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvPlayerSettingsPanel(
    snapshot: PlayerSnapshot,
    progressFlow: StateFlow<PlayerProgress>,
    cinemaMode: Boolean,
    isLive: Boolean,
    skipIntroMs: Long,
    skipOutroMs: Long,
    danmakuEnabled: Boolean,
    entryFocus: FocusRequester,
    closeFocus: FocusRequester,
    onClose: () -> Unit,
    onSelectAspect: (VideoAspectMode?) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectAudioTrack: (String) -> Unit,
    onSelectSubtitleTrack: (String) -> Unit,
    onMarkIntro: (Long) -> Unit,
    onMarkOutro: (Long) -> Unit,
    onClearSkipMarkers: () -> Unit,
    onToggleDanmaku: () -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvPlayerPanelHeading(
            title = "影院播放设置",
            closeFocus = closeFocus,
            onClose = onClose,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 288.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. 画幅比例
            val aspectModes = listOf(VideoAspectMode.FIT, null, VideoAspectMode.FILL)
            val selectedAspectIdx = when {
                cinemaMode -> 1
                snapshot.aspectMode == VideoAspectMode.FILL -> 2
                else -> 0
            }
            TvCinemaSettingsGroup(title = "画幅比例") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    aspectModes.forEachIndexed { index, mode ->
                        TvCinemaOptionButton(
                            label = mode?.tvLabel() ?: "2.39:1 影院",
                            selected = index == selectedAspectIdx,
                            modifier = if (index == selectedAspectIdx) Modifier.focusRequester(entryFocus) else Modifier,
                            onClick = { onSelectAspect(mode) },
                        )
                    }
                }
            }

            // 2. 播放倍速
            if (!isLive) {
                TvCinemaSettingsGroup(title = "播放倍速") {
                    val speedIdx = TV_SPEEDS.indexOfFirst { kotlin.math.abs(it - snapshot.speed) < 0.05f }.coerceAtLeast(0)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TV_SPEEDS.forEachIndexed { index, speed ->
                            TvCinemaOptionButton(
                                label = formatTvSpeed(speed),
                                selected = index == speedIdx,
                                onClick = { onSelectSpeed(speed) },
                            )
                        }
                    }
                }
            }

            // 3. 音轨
            if (snapshot.audioTracks.isNotEmpty()) {
                TvTrackGroup(
                    title = "音轨",
                    tracks = snapshot.audioTracks,
                    onSelect = onSelectAudioTrack,
                )
            }

            // 4. 字幕与弹幕
            if (!isLive || snapshot.subtitleTracks.isNotEmpty()) {
                TvCinemaSettingsGroup(title = "字幕") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (snapshot.subtitleTracks.isNotEmpty()) {
                            snapshot.subtitleTracks.forEach { option ->
                                TvCinemaOptionButton(
                                    label = option.label,
                                    selected = option.selected,
                                    onClick = { onSelectSubtitleTrack(option.id) },
                                )
                            }
                        } else {
                            Text(
                                text = "当前片源无内封字幕",
                                color = IrisDarkPalette.tx2,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        }
                        if (!isLive) {
                            TvCinemaOptionButton(
                                label = if (danmakuEnabled) "弹幕：开启" else "弹幕：关闭",
                                selected = danmakuEnabled,
                                onClick = onToggleDanmaku,
                            )
                        }
                    }
                }
            }

            // 5. 跳过片头尾
            if (!isLive) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                val markerParts = buildList {
                    if (skipIntroMs > 0L) add("片头 ${formatTvTime(skipIntroMs)}")
                    if (skipOutroMs > 0L) add("片尾 末${formatTvTime(skipOutroMs)}")
                }
                val markerTitle = if (markerParts.isEmpty()) {
                    "跳过片头尾"
                } else {
                    "跳过片头尾 · ${markerParts.joinToString(" / ")}"
                }
                TvCinemaSettingsGroup(title = markerTitle) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TvCinemaActionChip(
                            icon = Icons.Rounded.BookmarkAdd,
                            label = "设为片头",
                            onClick = { onMarkIntro(progress.positionMs) },
                        )
                        TvCinemaActionChip(
                            icon = Icons.Rounded.BookmarkAdd,
                            label = "设为片尾",
                            onClick = {
                                val outroDuration = (progress.durationMs - progress.positionMs).coerceAtLeast(0L)
                                onMarkOutro(outroDuration)
                            },
                        )
                        if (skipIntroMs > 0L || skipOutroMs > 0L) {
                            TvCinemaActionChip(
                                icon = Icons.Rounded.Clear,
                                label = "清除标记",
                                onClick = onClearSkipMarkers,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvCinemaSettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            color = IrisDarkPalette.tx2,
            style = IrisTypography.label.tabularNums().copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvTrackGroup(
    title: String,
    tracks: List<TrackOption>,
    onSelect: (String) -> Unit,
) {
    TvCinemaSettingsGroup(title = title) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tracks.forEach { option ->
                TvCinemaOptionButton(
                    label = option.label,
                    selected = option.selected,
                    onClick = { onSelect(option.id) },
                )
            }
        }
    }
}

@Composable
private fun TvCinemaOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IrisCinemaButton(
        onClick = onClick,
        variant = if (selected) IrisCinemaButtonVariant.PrimaryWhite else IrisCinemaButtonVariant.CinemaGlass,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = IrisTypography.label.tabularNums().copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
        )
    }
}

@Composable
private fun TvCinemaActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    IrisCinemaButton(
        onClick = onClick,
        variant = IrisCinemaButtonVariant.CinemaGlass,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = IrisTypography.label.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
    }
}
