package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage
import java.util.Locale

private val SuperChatFallbackAccent = Color(0xFFE11D48)

@Composable
internal fun SuperChatTab(superChats: List<LiveSuperChatUi>) {
    if (superChats.isEmpty()) {
        LiquidEmptyState(
            title = "暂无醒目留言",
            description = "直播间收到醒目留言（SC）时，将在此置顶展示倒计时与内容。",
            icon = LiquidIcons.Sparkles,
            useCardContainer = false,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items = superChats, key = { it.id }, contentType = { "live_super_chat" }) { sc ->
            SuperChatRow(sc)
        }
    }
}

@Composable
internal fun AnchorProfileTab(
    room: LiveRoomUi,
    isFollowed: Boolean,
    needsBiliLogin: Boolean,
    startingQr: Boolean,
    onToggleFollow: () -> Unit,
    onStartBiliLogin: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.grouped.copy(alpha = 0.8f))
                .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiveAnchorAvatar(
                avatarUrl = room.avatarUrl,
                anchorName = room.anchorName,
                fallbackMark = room.platformSpec.mark,
                sizeDp = 52,
            )
            AnchorIdentity(room, Modifier.weight(1f))
            LiquidGlassPill(
                modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onToggleFollow),
            ) {
                Text(
                    text = if (isFollowed) "已关注" else "关注",
                    color = if (isFollowed) colors.muted else colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        if (room.description.isNotBlank()) {
            Text(
                text = room.description,
                color = colors.muted,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.grouped.copy(alpha = 0.6f)).padding(12.dp),
            )
        }

        if (needsBiliLogin) {
            LiquidGlassPill(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .tactilePress(scale = TactilePressScale.Pill, enabled = !startingQr, role = Role.Button, onClick = onStartBiliLogin),
            ) {
                Text(
                    text = if (startingQr) "正在获取二维码…" else "扫码登录哔哩哔哩解锁高画质",
                    color = LivePlatforms.Bilibili.brandColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

@Composable
internal fun SwitchRoomTab(candidates: List<LiveRoomUi>, onSwitchRoom: (LiveRoomUi) -> Unit) {
    if (candidates.isEmpty()) {
        LiquidEmptyState(
            title = "暂无可切换直播间",
            description = "返回直播广场刷新更多在播房间。",
            icon = LiquidIcons.Live,
            useCardContainer = false,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val listState = rememberLazyListState()
    LazyListPrefetchAheadEffect(
        listState, candidates.size,
        resolveUrl = { candidates.getOrNull(it)?.coverUrl },
        usage = IrisImageUsage.LiveCover,
        targetWidthPx = 1080,
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items = candidates, key = { "switch-${it.key}" }, contentType = { "live_switch_room" }) { item ->
            SwitchRoomRow(item, onSwitchRoom)
        }
    }
}

@Composable
private fun SuperChatRow(sc: LiveSuperChatUi) {
    val colors = IrisLiquidTheme.colors
    val accent = sc.backgroundColor ?: SuperChatFallbackAccent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SuperChatAvatar(sc, accent, 28.dp)
            Text(
                text = sc.user,
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val priceLabel = sc.priceCny?.let { String.format(Locale.US, "¥%.0f", it) } ?: "SC"
            Text(
                text = "$priceLabel · ${sc.durationSecs}s",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(accent).padding(7.dp, 2.dp),
            )
        }
        Text(sc.message, color = colors.fg, fontSize = 13.5.sp, lineHeight = 19.sp)
        if (!sc.messageJpn.isNullOrBlank()) {
            Text(sc.messageJpn, color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun AnchorIdentity(room: LiveRoomUi, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(room.anchorName.ifBlank { "未知主播" }, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = room.platformSpec.label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(room.platformSpec.brandColor).padding(6.dp, 2.dp),
            )
            if (room.categoryName.isNotBlank()) Text(room.categoryName, color = colors.muted, fontSize = 12.sp)
        }
        Text("房间号 ${room.roomId} · ${room.metricText}", color = colors.muted, fontSize = 12.sp)
    }
}

@Composable
internal fun SwitchRoomRow(item: LiveRoomUi, onSwitchRoom: (LiveRoomUi) -> Unit) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val cover = remember(item.coverUrl, context) {
        item.coverUrl?.takeIf(String::isNotBlank)?.let { buildIrisImageRequest(context, it, IrisImageUsage.LiveCover) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.grouped.copy(alpha = 0.78f))
            .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button) { onSwitchRoom(item) }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.width(116.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF14161D)),
        ) {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                text = item.platformSpec.shortLabel,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(item.platformSpec.brandColor)
                    .padding(5.dp, 1.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, color = colors.fg, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = listOf(item.anchorName, item.metricText).filter { it.isNotBlank() }.joinToString(" · "),
                color = colors.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
