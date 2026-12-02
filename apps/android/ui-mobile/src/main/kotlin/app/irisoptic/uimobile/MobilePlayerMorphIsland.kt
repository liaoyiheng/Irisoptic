package app.irisoptic.uimobile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisMorphIsland
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisRadiusTokens
import app.irisoptic.designsystem.IrisSlidingPill
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.CastResult
import app.irisoptic.featurestate.IrisUiState
import kotlin.math.abs
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiQualityOption

internal enum class MobileIslandPanel { Lines, Episodes, Quality, Speed, Settings, Cast }

@Composable
internal fun MobilePlayerMorphIsland(
    panel: MobileIslandPanel?,
    panelContent: @Composable (MobileIslandPanel) -> Unit,
    transport: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val expanded = panel != null
    val lastPanel = remember { mutableStateOf(panel) }
    SideEffect { if (panel != null) lastPanel.value = panel }
    val rounding by animateDpAsState(
        targetValue = if (expanded) IrisRadiusTokens.card.dp else IrisRadiusTokens.overlay.dp,
        animationSpec = IrisMotion.springMorph(reduced),
        label = "Island corners",
    )
    IrisMorphIsland(
        expanded = expanded,
        barContent = transport,
        drawerContent = {
            (panel ?: lastPanel.value)?.let { panelContent(it) }
        },
        drawerKey = panel,
        maxDrawerHeight = 320.dp,
        shape = RoundedCornerShape(rounding),
    )
}

@Composable
internal fun MobilePlayerCastDrawer(
    state: IrisUiState,
    localFile: Boolean,
    castActive: Boolean,
    onDiscover: () -> Unit,
    onSelect: (FfiDlnaDevice) -> Unit,
    onDisconnectCast: () -> Unit,
    onClose: () -> Unit,
    isSideDrawer: Boolean = false,
) {
    val palette = IrisTheme.palette
    val result = state.castResult
    val status = when {
        localFile -> "本地文件暂不支持 DLNA 投屏"
        state.castDiscovering -> "正在搜索局域网设备…"
        state.castSending -> "正在发送投屏请求…"
        state.castError != null -> "搜索失败：${state.castError}"
        result is CastResult.Success && castActive -> "正在推送至 ${result.deviceName}"
        result is CastResult.Failure -> "投屏失败：${result.message}"
        state.castDevices.isEmpty() -> "未发现 DLNA 设备，请确认处于同一局域网"
        else -> "局域网零转码直推当前影片流"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSideDrawer) Modifier.fillMaxHeight() else Modifier.heightIn(max = 320.dp))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Cast, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f)) {
                Text("AirPlay / DLNA 空间投屏", style = IrisTypography.sectionTitle, color = Color.White)
                Text(
                    text = status,
                    style = IrisTypography.caption,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (!localFile && !state.castDiscovering && !state.castSending) {
                PlayerTextButton(
                    label = if (state.castError != null) "重试" else "扫描",
                    onClick = onDiscover,
                    icon = Icons.Rounded.Refresh,
                )
            }
            MobileHudIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "收起投屏",
                tint = Color.White.copy(alpha = 0.8f),
                onClick = onClose,
                sizeDp = 32,
            )
        }

        if (result is CastResult.Success && castActive) {
            IrisCinemaButton(
                onClick = onDisconnectCast,
                variant = IrisCinemaButtonVariant.CinemaGlass,
                tvFocusRing = false,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("断开当前投屏", style = IrisTypography.caption.copy(color = Color(0xFFFF6961), fontWeight = FontWeight.Medium))
            }
        }

        if (!localFile && !state.castDiscovering) {
            state.castDevices.forEachIndexed { index, device ->
                val selected = result is CastResult.Success && castActive && result.deviceName == device.friendlyName
                IrisHairlineRow(
                    title = device.friendlyName.ifBlank { "DLNA 设备" },
                    subtitle = device.location,
                    trailing = {
                        Text(
                            text = if (selected) "播放中" else "推送",
                            style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium),
                            color = palette.accent,
                        )
                    },
                    onClick = { onSelect(device) },
                    enabled = !state.castSending,
                    showDivider = index < state.castDevices.lastIndex,
                    cinemaStyle = true,
                )
            }
        }
    }
}

@Composable
internal fun MobilePlayerQualitySheet(
    qualityOptions: List<FfiQualityOption>,
    activeQualityIndex: Int,
    activeQualityLabel: String,
    onSelectQuality: (FfiQualityOption) -> Unit,
    onClose: () -> Unit,
    isSideDrawer: Boolean = false,
) {
    val palette = IrisTheme.palette
    val resolvedIndex = if (activeQualityIndex in qualityOptions.indices) {
        activeQualityIndex
    } else {
        qualityOptions.indexOfFirst {
            activeQualityLabel.isNotBlank() &&
                (it.label == activeQualityLabel || it.quality == activeQualityLabel)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSideDrawer) Modifier.fillMaxHeight() else Modifier.heightIn(max = 320.dp))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.HighQuality, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text("清晰度", style = IrisTypography.sectionTitle, color = Color.White, modifier = Modifier.weight(1f))
            MobileHudIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "收起清晰度",
                tint = Color.White.copy(alpha = 0.8f),
                onClick = onClose,
                sizeDp = 32,
            )
        }
        if (qualityOptions.isEmpty()) {
            Text("暂无可选清晰度", style = IrisTypography.caption, color = Color.White.copy(alpha = 0.65f))
        } else {
            qualityOptions.forEachIndexed { index, option ->
                val selected = index == resolvedIndex
                val title = option.label.ifBlank { option.quality }.ifBlank { "默认" }
                IrisHairlineRow(
                    title = title,
                    subtitle = option.format?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) },
                    trailing = if (selected) {
                        {
                            Text(
                                text = "当前",
                                style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                    } else null,
                    onClick = { onSelectQuality(option) },
                    showDivider = index < qualityOptions.lastIndex,
                    cinemaStyle = true,
                )
            }
        }
    }
}

@Composable
internal fun MobilePlayerSpeedSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onClose: () -> Unit,
    isSideDrawer: Boolean = false,
) {
    val palette = IrisTheme.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSideDrawer) Modifier.fillMaxHeight() else Modifier.heightIn(max = 320.dp))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Speed, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text("播放倍速", style = IrisTypography.sectionTitle, color = Color.White, modifier = Modifier.weight(1f))
            MobileHudIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "收起倍速",
                tint = Color.White.copy(alpha = 0.8f),
                onClick = onClose,
                sizeDp = 36,
            )
        }
        SPEED_OPTIONS.forEachIndexed { index, speed ->
            val selected = abs(currentSpeed - speed) < 0.05f
            IrisHairlineRow(
                title = formatSpeedLabel(speed),
                subtitle = if (speed == 1.0f) "正常速度" else null,
                trailing = if (selected) {
                    {
                        Text(
                            text = "当前",
                            style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                    }
                } else null,
                onClick = { onSelectSpeed(speed) },
                showDivider = index < SPEED_OPTIONS.lastIndex,
                cinemaStyle = true,
            )
        }
    }
}

@Composable
internal fun <T> MobilePlayerPillGroup(items: List<T>, selectedIndex: Int, label: (T) -> String, onSelect: (T) -> Unit) {
    IrisSlidingPill(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = { onSelect(items[it]) },
        modifier = Modifier.horizontalScroll(rememberScrollState()).background(Color.White.copy(alpha = .1f), CircleShape).padding(4.dp),
        pillColor = Color.White,
        selectedColor = Color.Black,
        unselectedColor = Color.White.copy(alpha = .78f),
    ) { item, selected ->
        Text(label(item), color = if (selected) Color.Black else Color.White.copy(alpha = .78f), fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PlayerTextButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(interactions).then(modifier).clip(CircleShape)
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .heightIn(min = 32.dp).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (selected) Color.Black else Color.White
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), color)
        Text(
            text = label,
            color = color,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            style = app.irisoptic.designsystem.TabularNums,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
