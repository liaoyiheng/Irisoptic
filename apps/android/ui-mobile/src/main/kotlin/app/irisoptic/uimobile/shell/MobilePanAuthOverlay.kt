package app.irisoptic.uimobile.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.uimobile.settings.PanAuthDialog
import app.irisoptic.uimobile.settings.normalizedPanId
import kotlinx.serialization.json.JsonObject

/**
 * Shared global cloud-drive authorization dialog delegating directly to [PanAuthDialog] so
 * playback, source selection, and Settings use one unified glass modal experience.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun GlobalPanAuthSheet(
    auth: JsonObject,
    onStart: (String) -> Unit,
    onConfirm: (JsonObject) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (auth.normalizedPanId() == "direct") return
    PanAuthDialog(
        auth = auth,
        onStartMethod = onStart,
        onAdvance = onConfirm,
        onCancel = onCancel,
    )
}

@Composable
internal fun AuthInfoBanner(text: String) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.accentSoft)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(text = text, color = colors.fg, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun AuthActionButton(
    label: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val bg = when {
        !enabled -> colors.ctrlBg.copy(alpha = 0.45f)
        primary -> colors.accent
        else -> colors.ctrlBg
    }
    val fg = when {
        !enabled -> colors.muted
        primary -> Color.White
        else -> colors.fg
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, if (primary) Color.Transparent else colors.ctrlBorder, CircleShape)
            .tactilePress(TactilePressScale.Pill, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}
