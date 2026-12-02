package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.overlayFade
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import app.irisoptic.featurestate.CastResult
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiDlnaDevice

@Composable
internal fun MobileCastSheet(
    visible: Boolean,
    localFile: Boolean,
    state: IrisUiState,
    onDiscover: () -> Unit,
    onSelect: (FfiDlnaDevice) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    castActive: Boolean = state.castResult is CastResult.Success,
    onDisconnectCast: (() -> Unit)? = null,
) {
    val (scrimEnter, scrimExit) = overlayFade()
    val drawerShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    Box(modifier) {
        AnimatedVisibility(visible, enter = scrimEnter, exit = scrimExit) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = .52f)).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = "关闭投屏面板",
                    onClick = onClose,
                ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = sheetEnter(),
            exit = sheetExit(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .irisGlass(IrisGlassVariant.Cinema, drawerShape)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Spacer(Modifier.width(40.dp).height(4.dp).background(Color.White.copy(alpha = 0.28f), CircleShape))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Cast, contentDescription = null, tint = Color(0xFF70B7FF))
                    Text("局域网流式推送", Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "关闭投屏", tint = Color.White) }
                }
                MobileCastContent(
                    state = state,
                    localFile = localFile,
                    castActive = castActive,
                    onDiscover = onDiscover,
                    onSelect = onSelect,
                    onDisconnectCast = onDisconnectCast,
                )
            }
        }
    }
}

@Composable
private fun MobileCastContent(
    state: IrisUiState,
    localFile: Boolean,
    castActive: Boolean,
    onDiscover: () -> Unit,
    onSelect: (FfiDlnaDevice) -> Unit,
    onDisconnectCast: (() -> Unit)?,
) {
    val result = state.castResult
    val status = when {
        localFile -> "本地文件暂不支持投屏"
        state.castDiscovering -> "正在搜索局域网设备…"
        state.castSending -> "正在发送投屏请求…"
        state.castError != null -> "搜索失败：${state.castError}"
        result is CastResult.Success && castActive -> "正在推送至 ${result.deviceName}"
        result is CastResult.Failure -> "投屏失败：${result.message}"
        state.castDevices.isEmpty() -> "未找到设备，请确认设备已开启 DLNA 且连接同一局域网。"
        else -> null
    }
    if (status != null) {
        Text(
            text = status,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 13.sp,
        )
    }
    if (result is CastResult.Success && castActive && onDisconnectCast != null) {
        OutlinedButton(
            onClick = onDisconnectCast,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6961)),
            shape = CircleShape,
        ) {
            Text("断开投屏", fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
    if (localFile || state.castDiscovering) return
    LazyColumn(Modifier.heightIn(max = 180.dp)) {
        items(state.castDevices, key = { it.location }) { device ->
            TextButton(onClick = { onSelect(device) }, enabled = !state.castSending, modifier = Modifier.fillMaxWidth()) {
                Text(
                    device.friendlyName.ifBlank { "DLNA 设备" },
                    Modifier.fillMaxWidth(),
                    color = Color.White.copy(alpha = if (state.castSending) .5f else 1f),
                )
            }
        }
    }
    if (!state.castSending) {
        TextButton(onClick = onDiscover) {
            Text(if (state.castError != null) "重试" else "重新搜索", color = Color(0xFF70B7FF))
        }
    }
}
