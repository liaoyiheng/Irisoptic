package app.irisoptic.uitv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.CastResult
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiDlnaDevice

@Composable
internal fun TvCastMorphPanel(
    localFile: Boolean,
    state: IrisUiState,
    activeCastDeviceName: String?,
    entryFocus: FocusRequester,
    closeFocus: FocusRequester,
    onDiscover: () -> Unit,
    onSelect: (FfiDlnaDevice) -> Unit,
    onDisconnect: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TvPlayerPanelHeading(
            title = "AirPlay / DLNA 空间投屏",
            closeFocus = closeFocus,
            onClose = onClose,
            subtitle = "局域网零转码直推当前片源流",
            trailingActions = {
                if (activeCastDeviceName != null) {
                    TvFocusablePill(
                        onClick = onDisconnect,
                        bgColor = IrisDarkPalette.err.copy(alpha = 0.22f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.LinkOff, null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Text("断开投屏", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (!localFile && !state.castDiscovering && !state.castSending) {
                    TvFocusablePill(
                        onClick = onDiscover,
                        bgColor = Color.White.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Text(
                                text = if (state.castError != null) "重试搜索" else "重新搜索",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            },
        )
        Column(
            modifier = Modifier
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvCastMorphContent(
                state = state,
                localFile = localFile,
                activeCastDeviceName = activeCastDeviceName,
                entryFocus = entryFocus,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun TvCastMorphContent(
    state: IrisUiState,
    localFile: Boolean,
    activeCastDeviceName: String?,
    entryFocus: FocusRequester,
    onSelect: (FfiDlnaDevice) -> Unit,
) {
    val result = state.castResult
    val status = when {
        localFile -> "本地文件暂不支持局域网 DLNA 投屏"
        state.castDiscovering -> "正在搜索同一局域网下的 DLNA 设备…"
        state.castSending -> "正在发送投屏播放请求…"
        state.castError != null -> "搜索失败：${state.castError}"
        activeCastDeviceName != null -> "正在推送至 $activeCastDeviceName"
        result is CastResult.Failure -> "投屏失败：${result.message}"
        state.castDevices.isEmpty() -> "未发现可用设备，请确认接收端已开启 DLNA 且与本机处于同一局域网。"
        else -> null
    }
    if (status != null) {
        Text(
            text = status,
            color = if (state.castError != null || result is CastResult.Failure) IrisDarkPalette.err else IrisDarkPalette.tx2,
            fontSize = 15.sp,
        )
    }
    if (localFile || state.castDiscovering || state.castSending || state.castDevices.isEmpty()) return

    val activeIdx = state.castDevices.indexOfFirst {
        (it.friendlyName.ifBlank { "DLNA 设备" }) == activeCastDeviceName
    }.let { if (it >= 0) it else 0 }
    val rows = state.castDevices.withIndex().chunked(2)
    rows.forEach { pair ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            pair.forEach { (idx, device) ->
                val name = device.friendlyName.ifBlank { "DLNA 设备" }
                val active = activeCastDeviceName == name
                TvCastDeviceTile(
                    name = name,
                    active = active,
                    onClick = { onSelect(device) },
                    modifier = Modifier
                        .weight(1f)
                        .then(if (idx == activeIdx) Modifier.focusRequester(entryFocus) else Modifier),
                )
            }
            if (pair.size == 1) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TvCastDeviceTile(
    name: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .tvPlayerButton(shape, onClick = onClick)
            .background(Color.White.copy(alpha = if (active) .16f else .07f), shape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Cast,
            contentDescription = null,
            tint = if (active) IrisDarkPalette.ok else palette.cinemaAccent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (active) "播放中" else "推送",
            color = if (active) IrisDarkPalette.ok else palette.cinemaAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun TvCastStatus(
    deviceName: String?,
    visible: Boolean,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (enter, exit) = tvHudMotion((-12).dp, top = true)
    AnimatedVisibility(visible && deviceName != null, modifier.padding(top = 84.dp), enter, exit) {
        var name by remember { mutableStateOf(deviceName.orEmpty()) }
        if (deviceName != null) SideEffect { name = deviceName }
        Row(
            modifier = Modifier
                .tvHudGlass()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Cast, null, tint = IrisDarkPalette.ok, modifier = Modifier.size(17.dp))
            Text("正在推送至 $name", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier
                    .tvPlayerButton(CircleShape, onClick = onDisconnect)
                    .background(Color.White.copy(alpha = 0.14f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.LinkOff, "断开投屏", tint = Color.White, modifier = Modifier.size(14.dp))
                Text("断开", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
