package app.irisoptic.uitv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import kotlinx.coroutines.delay
import uniffi.iris_ffi.FfiDlnaDevice

@Composable
internal fun TvConnectScreen(
    state: IrisUiState,
    onRefreshLanAddress: () -> Unit,
    onDiscoverCastDevices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val clipboard = LocalClipboardManager.current
    val cleanLan = state.localLanAddress.trim()
    val serviceAddress = if (cleanLan.isNotEmpty()) "http://$cleanLan:9978" else "未连接局域网"
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (cleanLan.isEmpty()) onRefreshLanAddress()
        if (state.castDevices.isEmpty() && !state.castDiscovering) {
            onDiscoverCastDevices()
        }
    }

    LaunchedEffect(copiedNotice) {
        if (!copiedNotice) return@LaunchedEffect
        delay(2_000L)
        copiedNotice = false
    }

    TvPageEntrance(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(
                modifier = Modifier.weight(5f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "多端互联与推送",
                    style = IrisTypography.pageTitle.copy(
                        fontSize = 38.sp,
                        lineHeight = 44.sp,
                        letterSpacing = IrisTracking.title,
                    ),
                    color = palette.tx,
                )
                Text(
                    text = "手机或电脑浏览器访问局域网地址即可推送多仓订阅链接、网盘凭据或影片直链。",
                    style = IrisTypography.body.copy(fontSize = 15.5.sp, lineHeight = 24.sp),
                    color = palette.tx2,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(20.dp))
                        .padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvQrVisualBox(
                        payload = if (cleanLan.isNotEmpty()) serviceAddress else "",
                        size = 144.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("局域网推送服务", style = IrisTypography.caption.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = palette.tx3)
                        Text(
                            text = serviceAddress,
                            style = IrisTypography.modalTitle.tabularNums().copy(fontSize = 20.sp),
                            color = if (cleanLan.isNotEmpty()) palette.accent else palette.tx2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TvWorkspacePillButton(
                                text = "刷新地址",
                                onClick = onRefreshLanAddress,
                                icon = Icons.Rounded.Refresh,
                                fontSize = 13.5.sp,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                            )
                            if (cleanLan.isNotEmpty()) {
                                TvWorkspacePillButton(
                                    text = if (copiedNotice) "已复制" else "复制地址",
                                    onClick = {
                                        clipboard.setText(AnnotatedString(serviceAddress))
                                        copiedNotice = true
                                    },
                                    icon = Icons.Rounded.ContentCopy,
                                    primary = true,
                                    fontSize = 13.5.sp,
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(7f)
                    .fillMaxHeight()
                    .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "局域网在线终端 · ${state.castDevices.size}",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.tx,
                    )
                    TvWorkspacePillButton(
                        text = if (state.castDiscovering) "扫描中…" else "刷新设备",
                        onClick = onDiscoverCastDevices,
                        icon = Icons.Rounded.Refresh,
                        enabled = !state.castDiscovering,
                        fontSize = 14.sp,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
                HorizontalDivider(thickness = Dp.Hairline, color = palette.line)

                when {
                    state.castDiscovering && state.castDevices.isEmpty() -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
                                Text("正在搜索同一局域网下的 DLNA 终端…", color = palette.tx2, style = IrisTypography.body)
                            }
                        }
                    }
                    state.castError != null && state.castDevices.isEmpty() -> {
                        TvNoticeBox("设备扫描失败：${state.castError}")
                    }
                    state.castDevices.isEmpty() -> {
                        TvNoticeBox("暂未发现局域网在线 DLNA 设备，请确认设备处于同一 Wi-Fi 后点击「刷新设备」。")
                    }
                    else -> LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(state.castDevices, key = { it.udn ?: "${it.friendlyName}:${it.location}" }) { device ->
                            TvConnectDeviceRow(device)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvConnectDeviceRow(device: FfiDlnaDevice) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Wifi, null, Modifier.size(18.dp), tint = palette.ok)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = device.friendlyName.ifBlank { "DLNA 媒体终端" },
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${device.deviceType} · ${device.location}",
                    fontSize = 14.sp,
                    color = palette.tx3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "在线 · ${device.avTransportServiceId.ifBlank { "DLNA" }}",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ok,
            )
        }
        HorizontalDivider(thickness = Dp.Hairline, color = palette.line)
    }
}
