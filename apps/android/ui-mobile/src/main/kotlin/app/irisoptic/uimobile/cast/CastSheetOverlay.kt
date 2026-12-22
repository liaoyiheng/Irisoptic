package app.irisoptic.uimobile.cast

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.player.LiquidLoadingRing
import app.irisoptic.uimobile.player.cinemaDrawer
import app.irisoptic.uimobile.player.cinemaTopInset
import kotlinx.serialization.json.JsonObject

/**
 * LAN casting modal sheet aligned with `public/mobile/cast.mjs`.
 * Supports drag-to-dismiss (> 80dp), device discovery/picker, and active remote control.
 */
@Composable
fun CastSheetOverlay(
    visible: Boolean,
    model: IrisAppViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val castState = model.castControls()
    val playbackState = model.castMedia()
    val drawer = cinemaDrawer()
    var dragOffsetPx by remember(drawer.docked) { mutableFloatStateOf(0f) }
    var connectingDeviceId by remember { mutableStateOf<String?>(null) }
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val entrance = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(entrance) { if (!reducedMotion) entrance.animateTo(1f, tween(220)) }
    val dismissThresholdPx = with(LocalDensity.current) { 80.dp.toPx() }

    LaunchedEffect(castState.remoteActive) {
        if (!castState.remoteActive) {
            connectingDeviceId = null
            model.cast.discover()
        }
    }

    LaunchedEffect(castState.remoteActive, castState.error) {
        if (castState.remoteActive || castState.error != null) connectingDeviceId = null
    }

    BackHandler(enabled = visible, onBack = onDismiss)

    CastSheetContainer(
        entranceValue = entrance.value,
        docked = drawer.docked,
        alignment = drawer.alignment,
        drawerShape = drawer.shape,
        drawerFrame = drawer.frame,
        dragOffsetPx = dragOffsetPx,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        CastSheetBody(
            model = model,
            docked = drawer.docked,
            castState = castState,
            playbackState = playbackState,
            connectingDeviceId = connectingDeviceId,
            onConnectDevice = { deviceId ->
                connectingDeviceId = deviceId
                model.cast.start(deviceId)
            },
            onDragDelta = { dy -> dragOffsetPx = (dragOffsetPx + dy).coerceAtLeast(0f) },
            onDragEnd = {
                if (dragOffsetPx > dismissThresholdPx) onDismiss() else dragOffsetPx = 0f
            },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun CastSheetContainer(
    entranceValue: Float,
    docked: Boolean,
    alignment: Alignment,
    drawerShape: androidx.compose.ui.graphics.Shape,
    drawerFrame: Modifier,
    dragOffsetPx: Float,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val panelShape = if (docked) RoundedCornerShape(28.dp) else drawerShape
    val wideWidth = minOf(416.dp, IrisLiquidTheme.metrics.viewportWidthDp * 0.45f)
    val panelFrame = if (docked) {
        Modifier.padding(top = 18.dp, bottom = 18.dp, end = 18.dp).width(wideWidth).heightIn(max = 660.dp)
    } else {
        drawerFrame
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = entranceValue }
            .background(Color.Black.copy(alpha = 0.52f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = alignment,
    ) {
        LiquidGlassSheet(
            adaptiveDarkOnLight = true,
            shape = panelShape,
            modifier = panelFrame
                .graphicsLayer {
                    if (docked) translationX = size.width * (1f - entranceValue)
                    else translationY = dragOffsetPx + size.height * 0.5f * (1f - entranceValue)
                }
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {},
            content = content,
        )
    }
}

@Composable
private fun CastSheetBody(
    model: IrisAppViewModel,
    docked: Boolean,
    castState: CastControls,
    playbackState: CastLocalMedia,
    connectingDeviceId: String?,
    onConnectDevice: (String) -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (docked) Modifier else Modifier.cinemaTopInset())
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CastSheetHeader(
            title = if (castState.remoteActive) "投屏遥控" else "局域网投屏",
            onDragDelta = onDragDelta,
            onDragEnd = onDragEnd,
            onClose = onDismiss,
        )

        castState.error?.let { err ->
            CastBanner(text = err, isError = true)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (castState.remoteActive) {
                CastRemoteControlView(
                    model = model,
                    castState = castState,
                    playbackState = playbackState,
                    onPlay = model.cast::play,
                    onPause = model.cast::pause,
                    onSeek = model.cast::seek,
                    onTransferBack = { model.cast.transferBack { onDismiss() } },
                    onEndCast = { model.cast.end { onDismiss() } },
                )
            } else {
                CastDevicePickerView(
                    castState = castState,
                    isScanning = castState.discovering,
                    connectingDeviceId = connectingDeviceId,
                    onRescan = { model.cast.discover() },
                    onSelectDevice = onConnectDevice,
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun CastSheetHeader(
    title: String,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit,
) {
    val docked = cinemaDrawer().docked
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(docked) {
                if (docked) return@pointerInput
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount -> onDragDelta(dragAmount) },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!docked) Box(
            modifier = Modifier
                .width(40.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.34f)),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LiquidIcons.Close, contentDescription = "关闭投屏面板", modifier = Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun CastDevicePickerView(
    castState: CastControls,
    isScanning: Boolean,
    connectingDeviceId: String?,
    onRescan: () -> Unit,
    onSelectDevice: (String) -> Unit,
) {
    if (!castState.canSend) {
        CastBanner(text = "当前环境未开启投屏发送能力。", isError = false)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isScanning) {
            LiquidLoadingRing(
                modifier = Modifier.size(14.dp),
                color = DarkLiquidColors.accent,
            )
        }
        Text(
            text = if (isScanning) "正在扫描同一局域网设备…" else "可用设备（${castState.devices.size}）",
            color = DarkLiquidColors.muted,
            style = MaterialTheme.typography.labelLarge,
        )
    }

    if (castState.devices.isEmpty() && !isScanning) {
        CastEmptyDeviceState()
    } else {
        castState.devices.forEach { device ->
            CastDeviceRow(
                device = device,
                connectingDeviceId = connectingDeviceId,
                onSelectDevice = onSelectDevice,
            )
        }
    }

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (isScanning) 0.06f else 0.11f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .tactilePress(
                scale = TactilePressScale.Pill,
                enabled = castState.canSend && !isScanning,
                onClick = onRescan,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            LiquidIcons.Refresh,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (isScanning) DarkLiquidColors.muted else Color.White,
        )
        Text(
            text = if (isScanning) "扫描中…" else "重新扫描",
            color = if (isScanning) DarkLiquidColors.muted else Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun CastEmptyDeviceState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "未发现可用投屏设备",
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "请确认电视或接收端与本机连接到同一局域网，然后点击重新扫描。",
            color = DarkLiquidColors.muted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun CastDeviceRow(
    device: JsonObject,
    connectingDeviceId: String?,
    onSelectDevice: (String) -> Unit,
) {
    val deviceId = device.text("id", device.text("deviceId"))
    val name = device.text("name", device.text("deviceName", "局域网设备"))
    val protocolOrIp = listOf(
        device.text("kindLabel", device.text("protocol")),
        device.text("ip"),
    ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    val reportsProgress = device.bool("reportsProgress", true)
    val isConnecting = connectingDeviceId != null && connectingDeviceId == deviceId

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .tactilePress(TactilePressScale.Row, enabled = deviceId.isNotBlank() && !isConnecting) {
                onSelectDevice(deviceId)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(DarkLiquidColors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LiquidIcons.Iptv, contentDescription = null, modifier = Modifier.size(20.dp), tint = DarkLiquidColors.accent)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = name,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOfNotNull(
                protocolOrIp.takeIf { it.isNotBlank() },
                if (reportsProgress) "可回报播放状态" else "不回报播放状态",
            ).joinToString(" · ")
            Text(
                text = if (isConnecting) "正在连接 $name…" else subtitle,
                color = if (isConnecting) DarkLiquidColors.accent else DarkLiquidColors.muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(7.dp).background(
            if (isConnecting || !reportsProgress) DarkLiquidColors.accent else Color(0xFF34C759), CircleShape,
        ))
    }
}

@Composable
internal fun CastBanner(text: String, isError: Boolean) {
    val bg = if (isError) Color(0x33FF453A) else Color.White.copy(alpha = 0.08f)
    val fg = if (isError) Color(0xFFFF8A80) else DarkLiquidColors.muted
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(text = text, color = fg, style = MaterialTheme.typography.labelMedium)
    }
}

internal fun JsonObject.castDeviceName(): String =
    text("deviceName", text("name", text("deviceId", "投屏设备")))
