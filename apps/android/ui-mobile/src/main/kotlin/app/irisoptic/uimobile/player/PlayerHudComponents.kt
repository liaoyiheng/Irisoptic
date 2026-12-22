package app.irisoptic.uimobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.components.controls.LiquidScrubber
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.SeekWindow

private val CinemaPlayGlyphInk = Color(0xFF15151A)
private val CinemaPlayGradient = Brush.verticalGradient(
    colors = listOf(Color.White, Color(0xFFEEEEF4)),
)

/**
 * Pure white high-contrast center Play/Pause button matching prototype `player.css` / `local.css`.
 */
@Composable
internal fun CinemaPrimaryPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 64.dp,
    iconSize: Dp = 28.dp,
) {
    val description = if (isPlaying) "暂停" else "播放"
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(
                elevation = 14.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f),
            )
            .clip(CircleShape)
            .background(CinemaPlayGradient, CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.92f), CircleShape)
            .semantics { contentDescription = description }
            .tactilePress(
                scale = TactilePressScale.Icon,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) LiquidIcons.Pause else LiquidIcons.Play,
            contentDescription = description,
            modifier = Modifier.size(iconSize),
            tint = CinemaPlayGlyphInk,
        )
    }
}

@Composable
internal fun PlayerResumeBanner(
    positionMs: Long,
    isProtectedSurface: Boolean,
    onRestart: () -> Unit,
) {
    PlayerAdaptiveHudPill(isHardwareProtectedSurface = isProtectedSurface) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "已从 ${formatPlayerTime(positionMs)} 继续播放",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(DarkLiquidColors.accent.copy(alpha = 0.28f))
                    .border(1.dp, DarkLiquidColors.accent.copy(alpha = 0.6f), CircleShape)
                    .tactilePress(TactilePressScale.Pill, onClick = onRestart)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "重头播放",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun PlayerSeekTimeline(
    playback: PlaybackPresenter,
    window: SeekWindow,
    isProtectedSurface: Boolean,
    onSeek: (Long) -> Unit,
    onScrubbing: (Boolean) -> Unit,
) {
    val progress by playback.progress.collectAsStateWithLifecycle()
    val positionMs = progress.positionMs
    val bufferedDurationMs = progress.bufferedMs
    val span = (window.endMs - window.startMs).coerceAtLeast(1L)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val liveFraction = ((positionMs - window.startMs).toFloat() / span).coerceIn(0f, 1f)
    val displayFraction = if (dragging) dragFraction else liveFraction
    val displayMs = window.startMs + (displayFraction * span).toLong()
    val bufferedFraction = (((positionMs + bufferedDurationMs) - window.startMs).toFloat() / span).coerceIn(0f, 1f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (dragging) {
            PlayerAdaptiveHudPill(
                isHardwareProtectedSurface = isProtectedSurface,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    text = "${formatPlayerTime(displayMs)} / ${formatPlayerTime(window.endMs)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = formatPlayerTime(displayMs),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
            LiquidScrubber(
                progress = liveFraction,
                bufferedProgress = bufferedFraction,
                activeColor = Color.White,
                trackColor = Color.White.copy(alpha = 0.22f),
                bufferedColor = Color.White.copy(alpha = 0.44f),
                onScrubStateChanged = { isDragging, preview ->
                    if (dragging != isDragging) onScrubbing(isDragging)
                    dragging = isDragging
                    if (isDragging) dragFraction = preview
                },
                onSeek = { targetFraction ->
                    dragging = false
                    onSeek(window.startMs + (targetFraction * span).toLong())
                },
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatPlayerTime(window.endMs),
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerBottomDock(
    playback: PlaybackPresenter,
    state: PlaybackState,
    episodeNav: VodEpisodeNav,
    sessionRate: Float,
    isLandscape: Boolean,
    isLocal: Boolean,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleLandscape: () -> Unit,
    isProtectedSurface: Boolean = false,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        val chipMod = Modifier.align(Alignment.CenterVertically)
        if (!isLocal && episodeNav.prev != null) {
            DockChipButton(icon = PlayerIcons.Prev, label = "上一集", modifier = chipMod, onClick = onPrevEpisode)
        }
        if (!isLocal && episodeNav.next != null) {
            DockChipButton(icon = PlayerIcons.Next, label = "下一集", modifier = chipMod, onClick = onNextEpisode)
        }
        DockChipButton(
            label = formatSpeedLabel(sessionRate),
            highlighted = sessionRate != 1.0f,
            modifier = chipMod,
            onClick = onOpenSettings,
        )
        if (!isLocal) {
            DockChipButton(icon = PlayerIcons.Episodes, label = "选集 / 换线", modifier = chipMod, onClick = onOpenEpisodes)
        }
        DockChipButton(
            label = aspectModeLabel(state.engine.aspectMode),
            modifier = chipMod,
            onClick = onCycleAspect,
        )
        HudCircleIconButton(
            icon = if (isLandscape) PlayerIcons.FullscreenExit else PlayerIcons.FullscreenEnter,
            description = if (isLandscape) "退出横屏" else "切换横屏",
            isProtectedSurface = isProtectedSurface,
            modifier = chipMod,
            size = 34.dp,
            iconSize = 18.dp,
            onClick = onToggleLandscape,
        )
    }
}

@Composable
internal fun HudCircleIconButton(
    icon: ImageVector,
    description: String,
    isProtectedSurface: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 19.dp,
    highlighted: Boolean = false,
) {
    PlayerAdaptiveHudCircle(
        isHardwareProtectedSurface = isProtectedSurface,
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
            .tactilePress(TactilePressScale.Icon, onClick = onClick),
    ) {
        val bg = if (highlighted) DarkLiquidColors.accent.copy(alpha = 0.85f) else Color.Transparent
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                modifier = Modifier.size(iconSize),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun DockChipButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    highlighted: Boolean = false,
) {
    val bg = if (highlighted) DarkLiquidColors.accent.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.09f)
    val borderColor = if (highlighted) DarkLiquidColors.accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .tactilePress(TactilePressScale.Pill, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color.White)
        }
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
