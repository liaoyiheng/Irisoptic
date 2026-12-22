package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisIcons
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface

private val LiveLineIndices = listOf(0, 1, 2)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LiveRoomHudTopBar(
    room: LiveRoomUi,
    fullscreen: Boolean,
    isFollowed: Boolean,
    onBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onRefresh: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPicker: () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xAD000000), Color.Transparent)))
            .statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudIconCircle(icon = LiquidIcons.Back, contentDescription = "返回", onClick = onBack)
        Box(Modifier.weight(1f)) {
            RoomHudTitle(room)
        }
        HudIconCircle(icon = LiquidIcons.Refresh, contentDescription = "刷新直播流", onClick = onRefresh)
        HudIconCircle(icon = LiquidIcons.Layers, contentDescription = "换房", onClick = onOpenPicker)
        HudIconCircle(
            icon = if (fullscreen) IrisIcons.ExitFullscreen else IrisIcons.Fullscreen,
            contentDescription = if (fullscreen) "退出全屏" else "全屏",
            onClick = onToggleFullscreen,
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LiveRoomHudBottomBar(
    room: LiveRoomUi,
    isPlaying: Boolean,
    muted: Boolean,
    danmakuEnabled: Boolean,
    selectedQualityId: String?,
    currentLineIndex: Int,
    qualityMenuOpen: Boolean,
    lineMenuOpen: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onToggleQualityMenu: () -> Unit,
    onToggleLineMenu: () -> Unit,
    onSelectQuality: (LiveQualityUi) -> Unit,
    onSelectLine: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isFollowed: Boolean = false,
    onToggleFollow: () -> Unit = {},
) {
    val stageMeta = listOf(room.platformSpec.shortLabel, room.categoryName)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DarkFrostedHudSurface(shape = RoundedCornerShape(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiveStatusPill(isReplay = room.isReplayCarousel)
                if (stageMeta.isNotBlank()) {
                    Text(
                        text = stageMeta,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                LiveQualityMenu(room, selectedQualityId, qualityMenuOpen, onToggleQualityMenu, onSelectQuality)
                LiveLineMenu(currentLineIndex, lineMenuOpen, onToggleLineMenu, onSelectLine)
                HudMiniButton(
                    icon = IrisIcons.Danmaku,
                    contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                    tint = if (danmakuEnabled) Color(0xFFA5DCFF) else Color.White,
                    onClick = onToggleDanmaku,
                )
                HudMiniButton(
                    icon = if (isFollowed) LiquidIcons.Check else LiquidIcons.Plus,
                    contentDescription = if (isFollowed) "取消关注主播" else "关注主播",
                    tint = if (isFollowed) Color(0xFFA5DCFF) else Color.White,
                    onClick = onToggleFollow,
                )
            }
        }
    }
}

@Composable
private fun HudIconCircle(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    DarkFrostedHudSurface(
        shape = CircleShape,
        modifier = Modifier.size(38.dp).tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick),
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.align(Alignment.Center).size(18.dp))
    }
}

@Composable
private fun HudMiniButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.size(34.dp).clip(CircleShape).tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun HudTextPill(label: String, highlighted: Boolean, onClick: () -> Unit) {
    val bg = if (highlighted) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.14f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(bg)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun RoomHudTitle(room: LiveRoomUi) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiveStatusPill(isReplay = room.isReplayCarousel)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(
                room.anchorName.ifBlank { room.platformSpec.label },
                room.platformSpec.shortLabel,
                room.metricText,
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(meta, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LiveLineMenu(currentLineIndex: Int, lineMenuOpen: Boolean, onToggleLineMenu: () -> Unit, onSelectLine: (Int) -> Unit) {
    val lineItems = remember {
        LiveLineIndices.map { idx -> LiquidDropdownItem(id = idx.toString(), label = "线路 ${idx + 1}") }
    }
    Box {
        HudTextPill(
            label = "线路 ${currentLineIndex + 1}",
            highlighted = lineMenuOpen,
            onClick = onToggleLineMenu,
        )
        LiquidDropdownMenu(
            expanded = lineMenuOpen,
            onDismissRequest = onToggleLineMenu,
            items = lineItems,
            selectedId = currentLineIndex.toString(),
            offset = IntOffset(0, -180),
            onSelect = { item -> item.id.toIntOrNull()?.let(onSelectLine) },
        )
    }
}

@Composable
private fun LiveQualityMenu(
    room: LiveRoomUi, selectedQualityId: String?, qualityMenuOpen: Boolean,
    onToggleQualityMenu: () -> Unit, onSelectQuality: (LiveQualityUi) -> Unit,
) {
    if (room.qualities.isEmpty()) return
    val activeQualityLabel = remember(room.qualities, selectedQualityId) {
        room.qualities.firstOrNull { it.id == selectedQualityId }?.label
            ?: room.qualities.firstOrNull()?.label
            ?: "自动画质"
    }
    val qualityItems = remember(room.qualities) {
        room.qualities.map { q ->
            LiquidDropdownItem(
                id = q.id,
                label = if (q.requiresAuth) "${q.label} · 需登录" else q.label,
            )
        }
    }
    val resolvedSelectedQualityId = selectedQualityId ?: room.qualities.firstOrNull()?.id
    Box {
        HudTextPill(
            label = activeQualityLabel,
            highlighted = qualityMenuOpen,
            onClick = onToggleQualityMenu,
        )
        LiquidDropdownMenu(
            expanded = qualityMenuOpen,
            onDismissRequest = onToggleQualityMenu,
            items = qualityItems,
            selectedId = resolvedSelectedQualityId,
            offset = IntOffset(0, -220),
            onSelect = { item ->
                room.qualities.firstOrNull { it.id == item.id }?.let(onSelectQuality)
            },
        )
    }
}
