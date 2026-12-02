package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.featurestate.IrisFormatUtils
import uniffi.iris_ffi.FfiPanNotice

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobilePanNoticeBanner(
    notice: FfiPanNotice?,
    busy: Boolean,
    onOpenSettings: () -> Unit,
    onCleanup: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (notice == null) return
    val palette = IrisTheme.palette
    val code = notice.errorCode.trim().uppercase()
    val isAuthError = code == "PAN_AUTH_REQUIRED" || code == "PAN_AUTH_EXPIRED"
    val isQuotaError = code == "PAN_QUOTA_FULL"
    val panId = notice.pan?.trim()?.takeIf { it.isNotEmpty() }
    val toneColor = if (isAuthError || isQuotaError) palette.warn else palette.err
    val panTag = panId?.let { "（${IrisFormatUtils.panDisplayName(it)}）" }.orEmpty()
    val title = when (code) {
        "PAN_AUTH_REQUIRED" -> "需要配置网盘凭证$panTag"
        "PAN_AUTH_EXPIRED" -> "网盘凭证已失效$panTag"
        "PAN_QUOTA_FULL" -> "网盘临时空间已满$panTag"
        "SITE_UNAVAILABLE" -> "站源暂不可用"
        else -> "网盘解析提示$panTag"
    }

    val primaryAction: Triple<String, ImageVector, () -> Unit>? = when {
        isAuthError -> Triple("前往网盘设置", Icons.Rounded.Key, onOpenSettings)
        isQuotaError && panId != null -> Triple("一键清理临时目录", Icons.Rounded.CleaningServices) { onCleanup(panId) }
        isQuotaError -> Triple("前往网盘设置", Icons.Rounded.Key, onOpenSettings)
        else -> null
    }

    val bannerShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Sheet, bannerShape)
            .border(1.dp, toneColor.copy(alpha = 0.45f), bannerShape)
            .clip(bannerShape),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(toneColor.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(16.dp), tint = toneColor)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = IrisTypography.label.copy(fontWeight = FontWeight.SemiBold), color = palette.tx)
                    if (notice.message.isNotBlank()) {
                        Text(notice.message, fontSize = 12.sp, lineHeight = 17.sp, color = palette.tx2)
                    }
                }
                IconButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(16.dp), tint = palette.tx3)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                primaryAction?.let { (label, icon, action) ->
                    NoticeActionButton(label, icon, primary = true, busy = busy, onClick = action)
                }
                NoticeActionButton("重试", Icons.Rounded.Refresh, primary = primaryAction == null, busy = false, enabled = !busy, onClick = onRetry)
            }
        }
    }
}

@Composable
private fun NoticeActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    busy: Boolean,
    enabled: Boolean = !busy,
    onClick: () -> Unit,
) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        val fg = LocalContentColor.current
        if (busy) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = fg)
        } else {
            Icon(icon, null, Modifier.size(14.dp), tint = fg)
        }
        Text(label, style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium, color = fg))
    }
    if (primary) {
        MobilePrimaryButton(
            onClick = onClick,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            content = content,
        )
    } else {
        IrisCinemaButton(
            onClick = onClick,
            enabled = enabled,
            variant = IrisCinemaButtonVariant.SurfaceGlass,
            tvFocusRing = false,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            content = content,
        )
    }
}
