package app.irisoptic.uimobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.player.engine.PlayerEngineKind

private val ErrorCardSurfaceBg = Color(0xEB12131A)
private val ErrorCardBorder = Color.White.copy(alpha = 0.18f)
private val ErrorActionPrimaryInk = Color(0xFF15151A)

/**
 * High-contrast dark frosted playback failure card. Rendered outside HUD auto-hide layers
 * so tapping the canvas or waiting 4500ms never dismisses it into a black screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerErrorRecoveryCard(
    reason: String,
    isLocal: Boolean,
    currentEngine: PlayerEngineKind,
    onRetry: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchLine: (() -> Unit)? = null,
    onOpenSources: (() -> Unit)? = null,
    onPickLocalVideo: (() -> Unit)? = null,
    quotaFull: Boolean = false,
) {
    val nextEngine = alternatePlayerEngineKind(currentEngine)
    val actions = remember(isLocal, onSwitchLine, onOpenSources, onPickLocalVideo, quotaFull) {
        resolvePlayerRecoveryActions(
            isLocal = isLocal,
            canSwitchLine = !isLocal && onSwitchLine != null,
            canSearchSources = !isLocal && onOpenSources != null,
            canPickLocalVideo = isLocal && onPickLocalVideo != null,
        ).filterNot { quotaFull && (it == PlayerRecoveryAction.RETRY || it == PlayerRecoveryAction.SWITCH_ENGINE) }
    }

    Box(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 384.dp)
            .shadow(elevation = 20.dp, shape = RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(24.dp))
            .background(ErrorCardSurfaceBg, RoundedCornerShape(24.dp))
            .border(1.dp, ErrorCardBorder, RoundedCornerShape(24.dp)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "播放失败",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = reason,
                color = Color.White.copy(alpha = 0.88f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                maxLines = if (quotaFull) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                actions.forEach { action ->
                    RecoveryAction(action, nextEngine, quotaFull, onRetry, onSwitchEngine,
                        onSwitchLine, onOpenSources, onPickLocalVideo, onBack)
                }
            }
        }
    }
}

@Composable
private fun RecoveryAction(
    action: PlayerRecoveryAction,
    nextEngine: PlayerEngineKind,
    quotaFull: Boolean,
    onRetry: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onSwitchLine: (() -> Unit)?,
    onOpenSources: (() -> Unit)?,
    onPickLocalVideo: (() -> Unit)?,
    onBack: () -> Unit,
) {
    when (action) {
        PlayerRecoveryAction.RETRY -> RecoveryActionPill(
            label = "重试",
            primary = true,
            onClick = onRetry,
        )
        PlayerRecoveryAction.SWITCH_LINE -> onSwitchLine?.let { click ->
            RecoveryActionPill(label = "换线", primary = quotaFull, onClick = click)
        }
        PlayerRecoveryAction.SEARCH_SOURCES -> onOpenSources?.let { click ->
            RecoveryActionPill(label = "重新搜源", primary = false, onClick = click)
        }
        PlayerRecoveryAction.SWITCH_ENGINE -> RecoveryActionPill(
            label = "切换 ${engineKindLabel(nextEngine)}",
            primary = false,
            onClick = { onSwitchEngine(nextEngine) },
        )
        PlayerRecoveryAction.PICK_LOCAL_VIDEO -> onPickLocalVideo?.let { click ->
            RecoveryActionPill(label = "选择其他视频", primary = false, onClick = click)
        }
        PlayerRecoveryAction.BACK -> RecoveryActionPill(
            label = "返回",
            primary = false,
            onClick = onBack,
        )
    }
}

/**
 * Lightweight status capsule shown when playback automatically fell back to MPV decoding,
 * offering one-tap switching back to Media3 (EXO).
 */
@Composable
internal fun AutoFallbackMpvNoticePill(
    isProtectedSurface: Boolean,
    onSwitchBackToExo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerAdaptiveHudPill(
        isHardwareProtectedSurface = isProtectedSurface,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "已自动切换 MPV 解码",
                color = Color.White.copy(alpha = 0.92f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                    .tactilePress(TactilePressScale.Pill, role = Role.Button, onClick = onSwitchBackToExo)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "切回 Media3",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun RecoveryActionPill(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (primary) Color.White else Color.White.copy(alpha = 0.14f)
    val fg = if (primary) ErrorActionPrimaryInk else Color.White
    val border = if (primary) Color.White else Color.White.copy(alpha = 0.22f)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(1.dp, border, CircleShape)
            .tactilePress(TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
