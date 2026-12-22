package app.irisoptic.uimobile.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackState

/**
 * Multi-row 2-column player diagnostics card aligned with prototype `player.css:286-298`.
 */
@Composable
internal fun PlayerPersistentStatsBadge(
    playback: PlaybackPresenter,
    state: PlaybackState,
    isProtectedSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!state.showInformation) return
    val event by playback.torrentStats.collectAsStateWithLifecycle()
    val torrent = event.torrentTelemetry()
    val scroll = if (torrent == null) Modifier else Modifier.verticalScroll(rememberScrollState())
    val rows = buildPlayerStatsRows(
        stats = playback.displayStats(),
        engineKind = state.engine.engineKind,
        isProtectedSurface = isProtectedSurface,
        protectionReason = state.surfaceProtectionReason ?: state.engine.surfaceProtectionReason,
    )
    PlayerAdaptiveHudSurface(
        isHardwareProtectedSurface = isProtectedSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.widthIn(min = 216.dp, max = 330.dp),
    ) {
        Column(
            modifier = scroll.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "播放信息",
                color = DarkLiquidColors.darkHudFg,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            (torrent?.rows().orEmpty().chunked(2) + rows.chunked(2)).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEach { entry ->
                        PlayerStatCell(entry, Modifier.weight(1f))
                    }
                    if (pair.size == 1) {
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerStatCell(entry: PlayerStatRow, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = entry.label,
            color = DarkLiquidColors.muted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = entry.value,
            color = DarkLiquidColors.darkHudFg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
