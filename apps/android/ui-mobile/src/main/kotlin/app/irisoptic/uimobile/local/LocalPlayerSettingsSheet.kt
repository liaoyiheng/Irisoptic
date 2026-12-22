package app.irisoptic.uimobile.local

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.uimobile.player.CinemaDarkTheme
import app.irisoptic.uimobile.player.cinemaDrawer
import app.irisoptic.uimobile.player.cinemaTopInset
import app.irisoptic.uimobile.player.engineKindLabel
import kotlin.math.abs

internal val LocalPlaybackSpeeds: List<Float> = listOf(
    0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f,
)

internal val LocalAspectOptions: List<Pair<VideoAspectMode, String>> = listOf(
    VideoAspectMode.FIT to "适应",
    VideoAspectMode.FILL to "填充",
    VideoAspectMode.RATIO_16_9 to "16:9",
    VideoAspectMode.RATIO_4_3 to "4:3",
    VideoAspectMode.RATIO_239 to "2.39:1",
)

internal fun formatPlaybackRateLabel(rate: Float): String {
    val formatted = when {
        abs(rate - 0.5f) < 0.01f -> "0.5"
        abs(rate - 0.75f) < 0.01f -> "0.75"
        abs(rate - 1.0f) < 0.01f -> "1.0"
        abs(rate - 1.25f) < 0.01f -> "1.25"
        abs(rate - 1.5f) < 0.01f -> "1.5"
        abs(rate - 1.75f) < 0.01f -> "1.75"
        abs(rate - 2.0f) < 0.01f -> "2.0"
        abs(rate - 2.5f) < 0.01f -> "2.5"
        abs(rate - 3.0f) < 0.01f -> "3.0"
        else -> String.format(java.util.Locale.US, "%.2f", rate).trimEnd('0').trimEnd('.')
    }
    return "${formatted}×"
}

internal fun aspectModeLabel(mode: VideoAspectMode): String =
    LocalAspectOptions.firstOrNull { it.first == mode }?.second ?: "适应"

/**
 * Local playback settings sheet built on [LiquidGlassSheet] with dark cinema contrast:
 * 9 playback speeds, 5 aspect modes, and external `.vtt` subtitle controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalPlayerSettingsSheet(
    currentSpeed: Float,
    currentAspect: VideoAspectMode,
    currentEngine: PlayerEngineKind,
    autoFallbackToMpv: Boolean,
    subtitleFileName: String?,
    subtitleVisible: Boolean,
    subtitleMessage: String?,
    onSelectSpeed: (Float) -> Unit,
    onSelectAspect: (VideoAspectMode) -> Unit,
    onSelectEngine: (PlayerEngineKind) -> Unit,
    onPickSubtitle: () -> Unit,
    onToggleSubtitleVisible: () -> Unit,
    onRemoveSubtitle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val drawer = cinemaDrawer()
    val scrimInteraction = remember { MutableInteractionSource() }
    val sheetInteraction = remember { MutableInteractionSource() }

    CinemaDarkTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x8A000000))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = drawer.alignment,
        ) {
            LiquidGlassSheet(
                adaptiveDarkOnLight = true,
                shape = drawer.shape,
                modifier = drawer.frame
                    .clickable(
                        interactionSource = sheetInteraction,
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinemaTopInset().navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    SettingsSheetHeader(onDismiss = onDismiss)
                    SettingsSpeedSection(currentSpeed, onSelectSpeed)
                    SettingsAspectSection(currentAspect, onSelectAspect)
                    SettingsEngineSection(
                        currentEngine = currentEngine,
                        autoFallbackToMpv = autoFallbackToMpv,
                        onSelectEngine = onSelectEngine,
                    )
                    SettingsSubtitleSection(
                        subtitleFileName = subtitleFileName,
                        subtitleVisible = subtitleVisible,
                        subtitleMessage = subtitleMessage,
                        onPickSubtitle = onPickSubtitle,
                        onToggleSubtitleVisible = onToggleSubtitleVisible,
                        onRemoveSubtitle = onRemoveSubtitle,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSheetHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "本地播放设置",
            color = DarkLiquidColors.fg,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color(0x24FFFFFF))
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = LiquidIcons.Close,
                contentDescription = "关闭设置",
                tint = DarkLiquidColors.fg,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSpeedSection(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "倍速",
            color = DarkLiquidColors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LocalPlaybackSpeeds.forEach { rate ->
                val selected = abs(currentSpeed - rate) < 0.02f
                CinemaOptionChip(
                    label = formatPlaybackRateLabel(rate),
                    selected = selected,
                    onClick = { onSelectSpeed(rate) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAspectSection(
    currentAspect: VideoAspectMode,
    onSelectAspect: (VideoAspectMode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "画面比例",
            color = DarkLiquidColors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LocalAspectOptions.forEach { (mode, label) ->
                CinemaOptionChip(
                    label = label,
                    selected = currentAspect == mode,
                    onClick = { onSelectAspect(mode) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsEngineSection(
    currentEngine: PlayerEngineKind,
    autoFallbackToMpv: Boolean,
    onSelectEngine: (PlayerEngineKind) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "播放内核",
            color = DarkLiquidColors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerEngineKind.entries.forEach { kind ->
                CinemaOptionChip(
                    label = engineKindLabel(kind),
                    selected = currentEngine == kind,
                    onClick = { onSelectEngine(kind) },
                )
            }
        }
        if (autoFallbackToMpv) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "已自动切换 MPV 解码",
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                )
                CinemaOptionChip(
                    label = "切回 Media3",
                    selected = false,
                    onClick = { onSelectEngine(PlayerEngineKind.EXO) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSubtitleSection(
    subtitleFileName: String?,
    subtitleVisible: Boolean,
    subtitleMessage: String?,
    onPickSubtitle: () -> Unit,
    onToggleSubtitleVisible: () -> Unit,
    onRemoveSubtitle: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "外挂字幕",
            color = DarkLiquidColors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CinemaOptionChip(
                label = "加载 .vtt 字幕",
                selected = false,
                onClick = onPickSubtitle,
            )
            if (!subtitleFileName.isNullOrBlank()) {
                CinemaOptionChip(
                    label = if (subtitleVisible) "隐藏字幕" else "显示字幕",
                    selected = subtitleVisible,
                    onClick = onToggleSubtitleVisible,
                )
                CinemaOptionChip(
                    label = "移除",
                    selected = false,
                    onClick = onRemoveSubtitle,
                )
            }
        }
        if (!subtitleFileName.isNullOrBlank()) {
            Text(
                text = "当前字幕：$subtitleFileName",
                color = DarkLiquidColors.fg.copy(alpha = 0.85f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!subtitleMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitleMessage,
                color = Color(0xFFFF9F0A),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun CinemaOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(percent = 50)
    val bg = if (selected) Color(0xE6132031) else Color(0x1FFFFFFF)
    val fg = DarkLiquidColors.fg
    val border = if (selected) Color(0x990A84FF) else Color(0x26FFFFFF)

    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
