package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisLightPalette
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import app.irisoptic.featurestate.IrisUiState
import kotlin.math.roundToInt
import uniffi.iris_ffi.FfiPanQrSession

private data class TvPanQrStatusMeta(
    val title: String,
    val color: Color,
    val isLoading: Boolean,
    val isConfirmed: Boolean,
    val isExpiredOrFailed: Boolean,
)

/**
 * TV 端大屏居中的网盘扫码登录弹窗，支持 D-pad 焦点导航与返回键自动取消。
 */
@Composable
internal fun TvPanQrDialog(
    state: IrisUiState,
    fallbackPanId: String,
    onRefresh: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val visible = state.activePanQrSession != null || state.panQrBusy || state.panQrState.isNotEmpty()
    if (!visible) return

    val session = state.activePanQrSession
    val panId = session?.panId?.takeIf { it.isNotBlank() } ?: fallbackPanId
    val panName = remember(panId, state.panCapabilities) {
        state.panCapabilities.firstOrNull { it.id == panId }?.name?.takeIf { it.isNotBlank() }
            ?: panId.takeIf { it.isNotBlank() }?.let(::tvPanDisplayName)
            ?: "网盘"
    }
    val statusMeta = resolvePanQrStatusMeta(state)

    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        val palette = IrisTheme.palette
        val refreshFocus = remember { FocusRequester() }
        val closeFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
        LaunchedEffect(state.panQrState, statusMeta.isExpiredOrFailed, statusMeta.isConfirmed) {
            when {
                statusMeta.isExpiredOrFailed && panId.isNotBlank() -> runCatching { refreshFocus.requestFocus() }
                statusMeta.isConfirmed -> runCatching { closeFocus.requestFocus() }
            }
        }

        Row(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(0.76f)
                .irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(28.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvPanQrCodeCard(session = session, statusMeta = statusMeta)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "$panName · 扫码登录",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = IrisTracking.heading,
                    color = palette.tx,
                )
                Surface(
                    shape = CircleShape,
                    color = statusMeta.color.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusMeta.color.copy(alpha = 0.36f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(9.dp).background(statusMeta.color, CircleShape))
                        Text(
                            text = statusMeta.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = statusMeta.color,
                        )
                    }
                }
                val tipText = session?.tip?.takeIf { it.isNotBlank() }
                if (tipText != null) {
                    Text(tipText, style = MaterialTheme.typography.bodyMedium, color = palette.tx2)
                }
                val detailMsg = state.panQrMessage?.takeIf { it.isNotBlank() && it != tipText }
                if (detailMsg != null) {
                    Text(detailMsg, style = MaterialTheme.typography.bodyMedium, color = if (state.panQrState == "failed") palette.err else palette.tx3)
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!statusMeta.isConfirmed && panId.isNotBlank()) {
                        TvFocusButton(
                            text = "刷新二维码",
                            onClick = { onRefresh(panId) },
                            modifier = Modifier.focusRequester(refreshFocus),
                            icon = Icons.Rounded.Refresh,
                            primary = statusMeta.isExpiredOrFailed,
                            enabled = !statusMeta.isLoading,
                        )
                    }
                    val closeLabel = when {
                        statusMeta.isConfirmed -> "完成"
                        statusMeta.isExpiredOrFailed -> "关闭"
                        else -> "取消"
                    }
                    TvFocusButton(
                        text = closeLabel,
                        onClick = close,
                        modifier = Modifier.focusRequester(closeFocus),
                        icon = if (statusMeta.isConfirmed) Icons.Rounded.CheckCircle else Icons.Rounded.Close,
                        primary = statusMeta.isConfirmed,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvPanQrCodeCard(session: FfiPanQrSession?, statusMeta: TvPanQrStatusMeta) {
    val palette = IrisTheme.palette
    val matrixSession = session?.takeIf { it.qrSize > 0u && it.qrBits.isNotEmpty() }
    Surface(
        modifier = Modifier.size(260.dp),
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, palette.line2),
    ) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            if (matrixSession != null) {
                TvQrMatrixCanvas(matrixSession.qrSize.toInt(), matrixSession.qrBits, Modifier.fillMaxSize())
            }
            if (matrixSession == null || statusMeta.isConfirmed || statusMeta.isExpiredOrFailed) {
                val overlayAlpha = if (matrixSession != null) 0.90f else 1f
                Column(
                    modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = overlayAlpha)),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        statusMeta.isLoading -> {
                            CircularProgressIndicator(color = palette.accent, strokeWidth = 3.dp)
                            Text("正在生成二维码…", style = MaterialTheme.typography.bodyMedium, color = IrisLightPalette.tx2)
                        }
                        statusMeta.isConfirmed -> {
                            Icon(Icons.Rounded.CheckCircle, null, tint = palette.ok, modifier = Modifier.size(48.dp))
                            Text("登录成功", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = IrisLightPalette.tx)
                        }
                        else -> {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = statusMeta.color, modifier = Modifier.size(44.dp))
                            Text(statusMeta.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = IrisLightPalette.tx, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvQrMatrixCanvas(qrSize: Int, qrBits: String, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (qrSize <= 0 || qrBits.length < qrSize * qrSize) return@Canvas
        val side = size.minDimension
        val offsetX = (size.width - side) / 2f
        val offsetY = (size.height - side) / 2f
        for (row in 0 until qrSize) {
            val y0 = offsetY + (row * side / qrSize).roundToInt().toFloat()
            val y1 = offsetY + ((row + 1) * side / qrSize).roundToInt().toFloat()
            val rowOffset = row * qrSize
            for (col in 0 until qrSize) {
                if (qrBits[rowOffset + col] == '1') {
                    val x0 = offsetX + (col * side / qrSize).roundToInt().toFloat()
                    val x1 = offsetX + ((col + 1) * side / qrSize).roundToInt().toFloat()
                    drawRect(Color.Black, Offset(x0, y0), Size((x1 - x0).coerceAtLeast(1f), (y1 - y0).coerceAtLeast(1f)))
                }
            }
        }
    }
}

@Composable
private fun resolvePanQrStatusMeta(state: IrisUiState): TvPanQrStatusMeta {
    val palette = IrisTheme.palette
    val qrState = state.panQrState
    val isLoading = state.panQrBusy || qrState == "loading"
    return when {
        isLoading -> TvPanQrStatusMeta("加载中，请稍候…", palette.tx2, isLoading = true, isConfirmed = false, isExpiredOrFailed = false)
        qrState == "waiting" -> TvPanQrStatusMeta("等待扫码", palette.accent, isLoading = false, isConfirmed = false, isExpiredOrFailed = false)
        qrState == "scanned" -> TvPanQrStatusMeta("已扫码，请在手机确认", palette.warn, isLoading = false, isConfirmed = false, isExpiredOrFailed = false)
        qrState == "confirmed" -> {
            val nick = state.panQrNickname?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
            TvPanQrStatusMeta("登录成功$nick", palette.ok, isLoading = false, isConfirmed = true, isExpiredOrFailed = false)
        }
        qrState == "expired" -> TvPanQrStatusMeta("二维码已过期", palette.warn, isLoading = false, isConfirmed = false, isExpiredOrFailed = true)
        qrState == "cancelled" -> TvPanQrStatusMeta("已取消扫码", palette.tx3, isLoading = false, isConfirmed = false, isExpiredOrFailed = true)
        qrState == "failed" -> TvPanQrStatusMeta("扫码登录失败", palette.err, isLoading = false, isConfirmed = false, isExpiredOrFailed = true)
        else -> TvPanQrStatusMeta("准备扫码…", palette.tx2, isLoading = false, isConfirmed = false, isExpiredOrFailed = false)
    }
}
