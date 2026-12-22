package app.irisoptic.uimobile.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val FavoriteStarGold = Color(0xFFFFC107)

@Composable
internal fun FeaturedChannelCard(
    channel: IptvChannelUi,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier
            .width((IrisLiquidTheme.metrics.viewportWidthDp * .38f).coerceIn(182.dp, 264.dp))
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FeaturedChannelArtwork(channel)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(channel.name, color = colors.fg, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = channel.currentProgramme?.title ?: "${channel.groupName} · ${channel.lineCount} 线路",
                color = colors.muted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            channel.currentProgramme?.timeRangeLabel?.takeIf { it.isNotBlank() }?.let { range ->
                Text(text = range, color = colors.muted.copy(alpha = 0.8f), fontSize = 11.5.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FeaturedChannelArtwork(channel: IptvChannelUi) {
    val mark = remember(channel.name, channel.groupName) { channelMarkGradient(channel.name, channel.groupName) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(mark.startColor, mark.endColor)))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .padding(10.dp),
    ) {
        ChannelLogoMark(
            name = channel.name,
            groupName = channel.groupName,
            logoUrl = channel.logoUrl,
            size = 88.dp,
            logoHeight = 54.dp,
            cornerRadius = 11.dp,
            modifier = Modifier.align(Alignment.Center),
        )
        LivePillBadge(modifier = Modifier.align(Alignment.TopStart))
        channel.qualityBadge?.let { badge ->
            QualityPillBadge(label = badge, onDarkSurface = true, modifier = Modifier.align(Alignment.TopEnd))
        }
        channel.progress?.let { pct ->
            LiquidProgressBar(
                progress = pct,
                trackColor = Color.White.copy(alpha = 0.24f),
                activeColor = Color(0xFFE83549),
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
internal fun IptvChannelGroupHeader(group: IptvGroupUi, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = group.name,
            color = colors.fg,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = "${group.channels.size} 台", color = colors.muted, fontSize = 12.sp)
    }
}

@Composable
internal fun IptvChannelGroupRow(
    channel: IptvChannelUi,
    position: ChannelRowPosition,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = position == ChannelRowPosition.First || position == ChannelRowPosition.Single
    val last = position == ChannelRowPosition.Last || position == ChannelRowPosition.Single
    val shape = remember(position) {
        val top = if (first) 20.dp else 0.dp
        val bottom = if (last) 20.dp else 0.dp
        RoundedCornerShape(top, top, bottom, bottom)
    }
    Column(modifier.fillMaxWidth().clip(shape).background(IrisLiquidTheme.colors.grouped)) {
        IptvChannelInsetRow(channel, isFavorite, onToggleFavorite, onClick)
        if (!last) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                    .height(1.dp).background(IrisLiquidTheme.colors.hairline),
            )
        }
    }
}

@Composable
private fun IptvChannelInsetRow(
    channel: IptvChannelUi,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val wide = guideRowColumns(IrisLiquidTheme.metrics.viewportWidthDp) == 4
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).tactilePress(TactilePressScale.Row, role = Role.Button, onClick = onClick)
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ChannelIdentity(channel, Modifier.weight(1f))
                if (wide) ProgrammeColumns(channel, 1.45f)
                Icon(LiquidIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.muted)
            }
            if (!wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProgrammeColumns(channel, 1f)
                }
            }
        }
        Icon(
            imageVector = LiquidIcons.Star,
            contentDescription = if (isFavorite) "取消收藏" else "收藏频道",
            tint = if (isFavorite) FavoriteStarGold else colors.muted.copy(alpha = .55f),
            modifier = Modifier.size(if (wide) 52.dp else 46.dp)
                .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onToggleFavorite)
                .padding(if (wide) 16.dp else 13.dp),
        )
    }
}

@Composable
private fun ChannelIdentity(channel: IptvChannelUi, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        ChannelLogoMark(channel.name, channel.groupName, channel.logoUrl, size = 57.dp, logoHeight = 43.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(channel.name, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(channel.groupName, channel.qualityBadge).joinToString(" · "),
                color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RowScope.ProgrammeColumns(channel: IptvChannelUi, nowWeight: Float) {
    val colors = IrisLiquidTheme.colors
    Column(Modifier.weight(nowWeight)) {
        val current = channel.currentProgramme
        if (current != null) {
            CurrentProgrammeInfo(current)
        } else {
            Text("节目排期", color = colors.muted, fontSize = 11.5.sp)
            Text("此时暂无排期", color = colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    channel.nextProgramme?.let { next ->
        Column(Modifier.weight(1f)) {
            Text("下一档 · " + next.startLabel, color = colors.muted, fontSize = 12.sp)
            Text(next.title, color = colors.fg, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun IptvInlineWarningBanner(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x26FF9F0A))
            .border(1.dp, Color(0x4DFF9F0A), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = message,
            color = colors.fg,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "重试",
            color = colors.accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onRetry)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun IptvGuideEmptyContent(
    hasSources: Boolean,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val inset = LocalSidebarContentInsetDp.current
    if (!hasSources) {
        LiquidEmptyState(
            title = "尚未配置电视订阅源",
            description = "在设置中添加 M3U 或网络电视订阅地址后，即可查看节目指南与直播频道。",
            icon = LiquidIcons.Iptv,
            actionLabel = "添加订阅源",
            onAction = onOpenSettings,
            modifier = Modifier.fillMaxSize().padding(start = inset, top = 72.dp),
        )
    } else {
        LiquidEmptyState(
            title = "当前来源暂无频道",
            description = "点击刷新同步最新频道清单，或在设置中切换其他订阅源。",
            icon = LiquidIcons.Refresh,
            actionLabel = "刷新订阅源",
            onAction = onRefresh,
            modifier = Modifier.fillMaxSize().padding(start = inset, top = 72.dp),
        )
    }
}

@Composable
internal fun IptvGuideLoadingSkeleton() {
    val metrics = IrisLiquidTheme.metrics
    val inset = LocalSidebarContentInsetDp.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(start = metrics.pageMargin + inset, end = metrics.pageMargin, top = 72.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LiquidSkeletonBox(modifier = Modifier.width(140.dp).height(34.dp))
        LiquidSkeletonBox(modifier = Modifier.fillMaxWidth().height(110.dp), shape = RoundedCornerShape(16.dp))
        LiquidSkeletonBox(modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(22.dp))
        repeat(5) {
            LiquidSkeletonBox(modifier = Modifier.fillMaxWidth().height(76.dp), shape = RoundedCornerShape(16.dp))
        }
    }
}

@Composable
private fun CurrentProgrammeInfo(current: IptvProgrammeUi) {
    val colors = IrisLiquidTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("正在播出 · " + current.timeRangeLabel, color = colors.muted, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(current.title, color = colors.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        current.progress?.let { LiquidProgressBar(progress = it) }
    }
}
