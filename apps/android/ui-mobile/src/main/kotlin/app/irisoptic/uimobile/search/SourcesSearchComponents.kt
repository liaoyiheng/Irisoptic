package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

private const val DefaultVisibleSiteItems = 6
private const val DefaultVisibleSiteItemsWide = 4

internal fun sitePreviewLimit(columns: Int, full: Boolean, expanded: Boolean = false) = when {
    full || expanded -> Int.MAX_VALUE
    columns > 1 -> DefaultVisibleSiteItemsWide
    else -> DefaultVisibleSiteItems
}
private const val MaxVisibleLineChips = 3

@Composable
internal fun SourceSiteCard(
    group: SourceSiteGroupUi,
    expanded: Boolean,
    weakExpanded: Boolean,
    full: Boolean,
    onToggleExpand: () -> Unit,
    onToggleWeakExpand: () -> Unit,
    onRetry: () -> Unit,
    onSelectItem: (SourceHitItemUi) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.grouped).border(1.dp, colors.hairline, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SourceSiteCardHeader(group)
        if (group.status == SiteSearchStatus.Hits) {
            SourceSiteHitsList(
                items = group.items,
                weakItems = group.weakItems,
                expanded = expanded,
                weakExpanded = weakExpanded,
                full = full,
                onToggleExpand = onToggleExpand,
                onToggleWeakExpand = onToggleWeakExpand,
                onSelectItem = onSelectItem,
            )
        } else SiteStatus(group, onRetry)
    }
}

@Composable
private fun SiteStatus(group: SourceSiteGroupUi, onRetry: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val error = group.errorSummary.ifBlank { "连接超时或搜索失败" }
    when (group.status) {
        SiteSearchStatus.Pending -> {
            SourcePendingSkeleton()
            Text(text = "正在查找版本…", color = colors.muted, fontSize = 13.sp)
        }
        SiteSearchStatus.Failed -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = error,
                    color = colors.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                RetryPillButton(onClick = onRetry)
            }
        }
        SiteSearchStatus.Empty -> Text(text = "无匹配版本", color = colors.muted, fontSize = 13.5.sp)
        SiteSearchStatus.Hits -> Unit
    }
}

@Composable
private fun SourceSiteCardHeader(group: SourceSiteGroupUi) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = group.siteName,
            color = colors.fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (group.status == SiteSearchStatus.Hits && group.totalItemCount > 0) {
            Text(
                text = "${group.totalItemCount} 个版本",
                color = colors.muted,
                fontSize = 12.5.sp,
            )
        }
    }
}

@Composable
private fun SourceSiteHitsList(
    items: List<SourceHitItemUi>,
    weakItems: List<SourceHitItemUi>,
    expanded: Boolean,
    weakExpanded: Boolean,
    full: Boolean,
    onToggleExpand: () -> Unit,
    onToggleWeakExpand: () -> Unit,
    onSelectItem: (SourceHitItemUi) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val contentWidth = (IrisLiquidTheme.metrics.viewportWidthDp - LocalSidebarContentInsetDp.current)
        .value.coerceAtLeast(0f)
    val columns = sourceColumns(contentWidth)
    val limit = sitePreviewLimit(columns, full)
    HitRows(items.take(sitePreviewLimit(columns, full, expanded)), full, onSelectItem)
    if (items.size > limit) {
        val extraCount = items.size - limit
        SourceExpandFooterRow(
            label = if (expanded) "收起其余条目" else "展开其余 $extraCount 条",
            accent = true,
            onClick = onToggleExpand,
        )
    }
    if (weakItems.isNotEmpty()) {
        if (items.isEmpty()) {
            Text(text = "仅找到弱相关结果", color = colors.muted, fontSize = 13.sp)
        }
        if (items.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(colors.hairline))
        }
        SourceExpandFooterRow(
            label = if (weakExpanded) "收起弱相关结果 (${weakItems.size})" else "展开弱相关结果 (${weakItems.size})",
            accent = false,
            onClick = onToggleWeakExpand,
        )
        if (weakExpanded) {
            HitRows(weakItems, full, onSelectItem)
        }
    }
}

@Composable
private fun HitRows(items: List<SourceHitItemUi>, full: Boolean, onSelect: (SourceHitItemUi) -> Unit) {
    val contentWidth = (IrisLiquidTheme.metrics.viewportWidthDp - LocalSidebarContentInsetDp.current)
    val columns = if (full && contentWidth >= 720.dp) 2 else 1
    for (index in items.indices step columns) {
        if (index > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(IrisLiquidTheme.colors.hairline))
        FixedCellRow(items.subList(index, minOf(index + columns, items.size)), columns) { hit ->
            SourceHitRow(item = hit, onClick = { onSelect(hit) })
        }
    }
}

@Composable
internal fun <T> FixedCellRow(entries: List<T>, columns: Int, cell: @Composable (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        entries.forEach { entry -> Box(Modifier.weight(1f)) { cell(entry) } }
        repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
    }
}

internal fun sourceColumns(width: Float) = if (width < 720f) 1 else (width / 364f).toInt().coerceAtLeast(2)

@Composable
internal fun SourceExpandFooterRow(
    label: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 38.dp)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (accent) colors.accent else colors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceHitRow(
    item: SourceHitItemUi,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors

    val metaLine = remember(item.remarks, item.year, item.typeName) {
        listOf(item.remarks, item.year, item.typeName).filter(String::isNotBlank).joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (item.canOpenDetail) Modifier.tactilePress(
                scale = TactilePressScale.Row, role = Role.Button, onClick = onClick,
            ) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        HitPoster(item)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = item.title,
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (metaLine.isNotBlank()) {
                Text(text = metaLine, color = colors.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HitLines(item)
        }
        if (item.canOpenDetail) Icon(LiquidIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun HitPoster(item: SourceHitItemUi) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { 35.dp.roundToPx() }
    val heightPx = with(density) { 52.5.dp.roundToPx() }
    var coverFailed by remember(item.posterUrl) { mutableStateOf(false) }
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.size(35.dp, 52.5.dp).clip(shape).border(0.5.dp, colors.hairline, shape)) {
        PosterArtFallback(seed = item.id, title = item.title, showTitle = false, modifier = Modifier.fillMaxSize())
        if (!item.posterUrl.isNullOrBlank() && !coverFailed) {
            val request = remember(context, item.posterUrl, widthPx, heightPx) {
                buildIrisImageRequest(context, item.posterUrl, IrisImageUsage.SmallThumb, widthPx, targetHeightPx = heightPx)
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { coverFailed = true },
                modifier = Modifier.fillMaxSize(),
            )

        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HitLines(item: SourceHitItemUi) {
    if (item.lines.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item.lines.take(MaxVisibleLineChips).forEach { LineChip(label = it.label) }
            if (item.lines.size > MaxVisibleLineChips) {
                LineChip(label = "+${item.lines.size - MaxVisibleLineChips} 条线路", isMore = true)
            }
        }
    }
}

@Composable
internal fun LineChip(label: String, isMore: Boolean = false) {
    val colors = IrisLiquidTheme.colors
    val bg = if (isMore) colors.accentSoft else colors.ctrlBg
    val border = if (isMore) colors.accent.copy(alpha = 0.26f) else colors.ctrlBorder
    val fg = if (isMore) colors.accent else colors.muted
    Text(
        text = label,
        color = fg,
        fontSize = 11.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(0.5.dp, border, CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}
