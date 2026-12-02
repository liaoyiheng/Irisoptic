package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.featurestate.IrisFormatUtils
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiPanNotice

internal const val PAN_ERROR_AUTH_EXPIRED = "PAN_AUTH_EXPIRED"
internal const val PAN_ERROR_SITE_UNAVAILABLE = "SITE_UNAVAILABLE"

private data class TvPanNoticeVisual(val title: String, val icon: ImageVector, val accent: Color)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvPanNoticeBanner(
    notice: FfiPanNotice?,
    busy: Boolean,
    onOpenSettings: () -> Unit,
    onCleanup: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cinema: Boolean = false,
) {
    if (notice == null) return
    val palette = IrisTheme.palette
    val visual = when (notice.errorCode) {
        IrisUiState.PAN_ERROR_AUTH_REQUIRED -> TvPanNoticeVisual("需要配置网盘凭证", Icons.Rounded.VpnKey, palette.warn)
        PAN_ERROR_AUTH_EXPIRED -> TvPanNoticeVisual("网盘授权已过期", Icons.Rounded.VpnKey, palette.err)
        IrisUiState.PAN_ERROR_QUOTA_FULL -> TvPanNoticeVisual("网盘临时空间已满", Icons.Rounded.CleaningServices, palette.warn)
        PAN_ERROR_SITE_UNAVAILABLE -> TvPanNoticeVisual("站点暂不可用", Icons.Rounded.CloudOff, palette.err)
        else -> TvPanNoticeVisual("网盘解析提示", Icons.Rounded.Info, palette.info)
    }
    val panId = notice.pan?.trim().orEmpty()
    val panSuffix = panId.takeIf { it.isNotEmpty() }?.let { " · ${IrisFormatUtils.panDisplayName(it)}" }.orEmpty()
    val titleColor = if (cinema) Color.White else palette.tx
    val bodyColor = if (cinema) Color.White.copy(alpha = 0.78f) else palette.tx2
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .irisGlass(if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface, shape)
            .border(1.dp, visual.accent.copy(alpha = 0.45f), shape)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(visual.icon, contentDescription = null, tint = visual.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = "${visual.title}$panSuffix",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = visual.accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, visual.accent.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = notice.errorCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = visual.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            if (notice.message.isNotBlank()) {
                Text(notice.message, style = MaterialTheme.typography.bodyMedium, color = bodyColor, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (notice.errorCode) {
                    IrisUiState.PAN_ERROR_AUTH_REQUIRED, PAN_ERROR_AUTH_EXPIRED -> {
                        TvFocusButton("前往网盘设置", onOpenSettings, icon = Icons.Rounded.Settings, primary = true, enabled = !busy)
                        TvFocusButton("重试", onRetry, icon = Icons.Rounded.Refresh, enabled = !busy)
                    }
                    IrisUiState.PAN_ERROR_QUOTA_FULL -> {
                        TvFocusButton(
                            text = if (busy) "清理中…" else "清理临时目录",
                            onClick = { if (panId.isNotEmpty()) onCleanup(panId) },
                            icon = Icons.Rounded.CleaningServices,
                            primary = true,
                            enabled = !busy && panId.isNotEmpty(),
                        )
                        TvFocusButton("重试", onRetry, icon = Icons.Rounded.Refresh, enabled = !busy)
                    }
                    else -> TvFocusButton("重试", onRetry, icon = Icons.Rounded.Refresh, primary = true, enabled = !busy)
                }
                TvFocusButton("关闭", onDismiss, icon = Icons.Rounded.Close)
            }
        }
}

internal fun tvPanDisplayName(panId: String): String = IrisFormatUtils.panDisplayName(panId)
