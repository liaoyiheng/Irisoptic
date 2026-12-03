package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.featurestate.IrisUiState
import kotlin.math.roundToInt
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanQrSession

@Composable
fun MobilePanQrDialog(
    state: IrisUiState,
    fallbackPanId: String?,
    onStartQrLogin: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val session = state.activePanQrSession
    if (session == null && !state.panQrBusy && state.panQrState.isEmpty()) return

    val palette = IrisTheme.palette
    val targetPanId = session?.panId?.takeIf { it.isNotBlank() } ?: fallbackPanId
    val panLabel = remember(targetPanId, state.panCapabilities) { resolvePanLabel(targetPanId, state.panCapabilities) }
    val qrState = state.panQrState
    val isRetryable = qrState == "expired" || qrState == "failed"
    val isConfirmed = qrState == "confirmed"
    val (statusText, statusColor) = when {
        state.panQrBusy || qrState == "loading" -> "正在生成二维码…" to palette.info
        qrState == "waiting" -> "请用手机对应网盘 App 扫描二维码" to palette.tx
        qrState == "scanned" -> "已扫码，请在手机确认" to palette.info
        isConfirmed -> {
            val nick = state.panQrNickname?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
            "登录成功$nick" to palette.ok
        }
        qrState == "expired" -> "二维码已过期" to palette.warn
        qrState == "cancelled" -> "已取消扫码" to palette.tx2
        qrState == "failed" -> "登录失败" to palette.err
        else -> qrState to palette.tx2
    }
    val tipText = session?.tip?.takeIf { it.isNotBlank() }
    val detailMessage = state.panQrMessage?.takeIf { it.isNotBlank() && it != tipText && it != statusText }
    val sheetShape = RoundedCornerShape(24.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .irisGlass(IrisGlassVariant.Sheet, sheetShape)
                .border(1.dp, palette.sheetBorder, sheetShape)
                .clip(sheetShape)
                .padding(20.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(palette.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp), tint = palette.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${panLabel}扫码登录", style = IrisTypography.sectionTitle, color = palette.tx)
                        Text(
                            text = targetPanId?.uppercase().orEmpty().ifBlank { "PAN AUTH" },
                            style = IrisTypography.micro,
                            color = palette.tx3,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, "关闭", Modifier.size(18.dp), tint = palette.tx2)
                    }
                }

                QrMatrixCard(
                    session = session,
                    isLoading = state.panQrBusy || qrState == "loading",
                    isFailed = qrState == "failed",
                    isConfirmed = isConfirmed,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceWell)
                        .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isConfirmed) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = palette.ok)
                    } else if (qrState == "failed") {
                        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp), tint = palette.err)
                    } else {
                        Box(Modifier.size(8.dp).background(statusColor, CircleShape))
                    }
                    Text(statusText, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = statusColor)
                }

                tipText?.let {
                    Text(it, style = IrisTypography.caption, color = palette.tx2, textAlign = TextAlign.Center)
                }
                detailMessage?.let {
                    Text(
                        text = it,
                        style = IrisTypography.micro,
                        color = if (qrState == "failed") palette.err else palette.tx3,
                        textAlign = TextAlign.Center,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isConfirmed) {
                        IrisCinemaButton(
                            onClick = onDismiss,
                            variant = IrisCinemaButtonVariant.SurfaceGlass,
                            tvFocusRing = false,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(if (qrState in setOf("loading", "waiting", "scanned")) "取消" else "关闭", style = IrisTypography.caption)
                        }
                    }
                    when {
                        isConfirmed -> MobilePrimaryButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text("完成", style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = palette.priTx))
                        }
                        isRetryable && targetPanId != null -> MobilePrimaryButton(
                            onClick = { onStartQrLogin(targetPanId) },
                            enabled = !state.panQrBusy,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text("刷新二维码", style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = palette.priTx))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrMatrixCard(
    session: FfiPanQrSession?,
    isLoading: Boolean,
    isFailed: Boolean,
    isConfirmed: Boolean,
) {
    val palette = IrisTheme.palette
    val qrSize = session?.qrSize?.toInt() ?: 0
    val bits = session?.qrBits.orEmpty()
    val hasValidMatrix = qrSize > 0 && bits.length >= qrSize * qrSize

    Surface(
        modifier = Modifier.size(220.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            when {
                isConfirmed -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(64.dp), tint = palette.ok)
                isLoading && !hasValidMatrix -> CircularProgressIndicator(Modifier.size(32.dp), color = palette.accent)
                hasValidMatrix -> QrBitsCanvas(qrSize = qrSize, qrBits = bits)
                isFailed -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(48.dp), tint = palette.err)
                else -> CircularProgressIndicator(Modifier.size(32.dp), color = palette.accent)
            }
        }
    }
}

@Composable
private fun QrBitsCanvas(qrSize: Int, qrBits: String) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val side = minOf(size.width, size.height)
        val originX = (size.width - side) / 2f
        val originY = (size.height - side) / 2f
        for (row in 0 until qrSize) {
            val top = originY + (row * side / qrSize).roundToInt()
            val bottom = originY + ((row + 1) * side / qrSize).roundToInt()
            val rowOffset = row * qrSize
            for (col in 0 until qrSize) {
                if (qrBits[rowOffset + col] == '1') {
                    val left = originX + (col * side / qrSize).roundToInt()
                    val right = originX + ((col + 1) * side / qrSize).roundToInt()
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(left.toFloat(), top.toFloat()),
                        size = Size((right - left).toFloat(), (bottom - top).toFloat()),
                    )
                }
            }
        }
    }
}

private fun resolvePanLabel(panId: String?, capabilities: List<FfiPanCapability>): String {
    if (panId.isNullOrBlank()) return "网盘"
    capabilities.firstOrNull { it.id == panId }?.name?.takeIf { it.isNotBlank() }?.let { return it }
    return when (panId.lowercase()) {
        "quark" -> "夸克网盘"
        "uc" -> "UC 网盘"
        "aliyun" -> "阿里云盘"
        "baidu" -> "百度网盘"
        "p115", "115" -> "115 网盘"
        "p189", "189" -> "天翼云盘"
        else -> panId.uppercase()
    }
}
