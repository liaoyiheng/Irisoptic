package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.components.controls.LiquidFilterChip
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private const val AllSitesOptionId = "__all_sites__"

@Composable
internal fun SourcesProgressBanner(
    searching: Boolean,
    buckets: SourceSearchBuckets,
    activeQuery: String,
    inset: Boolean = true,
) {
    if (!searching && buckets.totalSites == 0) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val targetFraction = when {
        buckets.totalSites > 0 -> buckets.completedSites.toFloat() / buckets.totalSites.toFloat()
        searching -> 0.15f
        else -> 0f
    }.coerceIn(0f, 1f)

    val statusText = when {
        buckets.totalSites == 0 && searching -> "正在启动「$activeQuery」并发搜源…"
        searching -> "已完成 ${buckets.completedSites} / ${buckets.totalSites} 站 · 已命中 ${buckets.totalHitItems} 条"
        else -> "共检索 ${buckets.totalSites} 站 · ${buckets.hits.size} 站命中 ${buckets.totalHitItems} 条"
    }
    val pendingSummary = remember(buckets.pending) {
        if (buckets.pending.isEmpty()) {
            ""
        } else {
            val head = buckets.pending.take(3).joinToString("、") { it.siteName }
            if (buckets.pending.size > 3) {
                "搜索中 (${buckets.pending.size})：$head 等"
            } else {
                "搜索中：$head"
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (inset) metrics.pageMargin else 0.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = statusText,
                color = colors.muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (searching) {
                Text(
                    text = "${(targetFraction * 100).toInt()}%",
                    color = colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        LiquidProgressBar(
            progress = targetFraction,
            modifier = Modifier.fillMaxWidth(),
        )
        if (searching && pendingSummary.isNotEmpty()) {
            Text(
                text = pendingSummary,
                color = colors.muted.copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SourcesSiteFilterBar(
    allBuckets: SourceSearchBuckets,
    selectedSiteKey: String?,
    onlyHits: Boolean,
    isWideScreen: Boolean,
    onToggleOnlyHits: () -> Unit,
    onSelectSite: (String?) -> Unit,
    inset: Boolean = true,
    selectedTier: Int? = null,
    onSelectTier: (Int?) -> Unit = {},
) {
    val metrics = IrisLiquidTheme.metrics

    val buckets = remember(allBuckets, selectedTier) { allBuckets.forTier(selectedTier) }
    val hitCounts = remember(allBuckets.hits, selectedTier) {
        allBuckets.tierHitCounts().filter { (tier, count) ->
            tier != UnclassifiedSourceTier || count > 0 || selectedTier == tier
        }
    }
    val selectedLabel = remember(buckets, selectedSiteKey) {
        selectedSiteKey?.let { key -> buckets.allSites.firstOrNull { it.siteKey == key }?.siteName } ?: "全部站点"
    }
    val dropdownItems = remember(buckets) { buildSitePickerOptions(buckets) }
    val quickLimit = if (isWideScreen) 6 else 4
    var showAll by remember { mutableStateOf(false) }
    val quickChips = remember(buckets.hits, selectedSiteKey, quickLimit, showAll) {
        buckets.hits.take(if (showAll) buckets.hits.size else quickLimit).map { site ->
            FilterChipItem(
                id = site.siteKey,
                label = site.siteName, countLabel = site.totalItemCount.toString(),
                selected = site.siteKey == selectedSiteKey,
            )
        }
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChipBar(
            contentPadding = if (inset) null else androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
            items = listOf(FilterChipItem("all", "全部", selected = selectedTier == null)) +
                hitCounts.map { (tier, count) ->
                    FilterChipItem(
                        tier.toString(), sourceTierLabel(tier), countLabel = count.toString(), selected = selectedTier == tier,
                    )
                },
            onSelect = { chip -> onSelectTier(chip.id.toIntOrNull().takeUnless { it == selectedTier }) },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (inset) metrics.pageMargin else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteSelector(selectedLabel, selectedSiteKey, dropdownItems, onSelectSite)
            LiquidFilterChip(
                label = "仅看命中", countLabel = buckets.hits.size.toString(),
                selected = onlyHits,
                onClick = onToggleOnlyHits,
            )
        }
        if (quickChips.isNotEmpty()) {
            FilterChipBar(
                contentPadding = if (inset) null else androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
                items = if (buckets.hits.size <= quickLimit) quickChips else quickChips + FilterChipItem(
                    "__more__", if (showAll) "收起" else "+ 其余 " + (buckets.hits.size - quickLimit),
                ),
                onSelect = { chip ->
                    if (chip.id == "__more__") showAll = !showAll else onSelectSite(if (selectedSiteKey == chip.id) null else chip.id)
                },
            )
        }
    }
}

@Composable
private fun SiteSelector(
    selectedLabel: String, selectedSiteKey: String?, dropdownItems: List<SitePickerOption>,
    onSelectSite: (String?) -> Unit,
) {
    var dropdownExpanded by remember { mutableStateOf(false) }
    Box {
        LiquidFilterChip(
            label = selectedLabel,
            selected = selectedSiteKey != null,
            hasDropdown = true,
            onClick = { dropdownExpanded = true },
        )
        if (dropdownExpanded) SitePicker(dropdownItems, selectedSiteKey, { dropdownExpanded = false }) {
            dropdownExpanded = false
            onSelectSite(it)
        }
    }
}

private enum class SitePickerBadgeKind { Hit, Failed, Muted }

private data class SitePickerOption(
    val id: String,
    val label: String,
    val badge: String,
    val kind: SitePickerBadgeKind,
)

private fun buildSitePickerOptions(buckets: SourceSearchBuckets): List<SitePickerOption> {
    val allOption = SitePickerOption(
        id = AllSitesOptionId,
        label = "全部站点",
        badge = buckets.totalHitItems.toString(),
        kind = if (buckets.totalHitItems > 0) SitePickerBadgeKind.Hit else SitePickerBadgeKind.Muted,
    )
    val siteOptions = buckets.allSites.map { site ->
        val (badge, kind) = when (site.status) {
            SiteSearchStatus.Hits -> "${site.totalItemCount}" to SitePickerBadgeKind.Hit
            SiteSearchStatus.Pending -> "搜索中" to SitePickerBadgeKind.Muted
            SiteSearchStatus.Failed -> "异常" to SitePickerBadgeKind.Failed
            SiteSearchStatus.Empty -> "无匹配" to SitePickerBadgeKind.Muted
        }
        SitePickerOption(id = site.siteKey, label = "${sourceTierLabel(site.tier)} · ${site.siteName}", badge = badge, kind = kind)
    }
    return listOf(allOption) + siteOptions
}

@Composable
internal fun SourcesSearchInputRow(
    query: String,
    searching: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancelSearch: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.pageMargin, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "输入作品名并发搜源…",
            onSearch = onSubmit,
            modifier = Modifier.weight(1f),
        )
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minWidth = 64.dp, minHeight = 44.dp)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    role = Role.Button,
                    onClick = if (searching) onCancelSearch else onSubmit,
                ),
        ) {
            Text(
                text = if (searching) "取消" else "搜源",
                color = if (searching) colors.muted else colors.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
            )
        }
    }
}

@Composable
internal fun SourcesPackMissingState(
    title: String,
    description: String,
    onOpenSettings: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidEmptyState(
        title = title,
        description = description,
        icon = LiquidIcons.Collection,
        actionLabel = "前往源包设置",
        onAction = { onOpenSettings("pack") },
        modifier = modifier,
    )
}

@Composable
internal fun SourcesOnlyHitsEmptyCard(hasPending: Boolean, tier: Int? = null) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val msg = if (hasPending) {
        "正在等待站点返回命中结果…"
    } else if (tier != null) {
        "「${sourceTierLabel(tier)}」暂无站点，可选择其他分组。"
    } else {
        "暂无命中站点，可关闭「仅看命中」查看全部站点。"
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape),
    ) {
        Text(text = msg, color = colors.muted, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun SitePicker(
    items: List<SitePickerOption>, selected: String?, dismiss: () -> Unit, select: (String?) -> Unit,
) {
    val offset = IntOffset(0, with(LocalDensity.current) { 40.dp.roundToPx() })
    if (items.size <= 6) {
        val menuItems = remember(items) {
            items.map { LiquidDropdownItem(id = it.id, label = it.label, subtitle = it.badge) }
        }
        LiquidDropdownMenu(true, dismiss, menuItems, { select(it.id.takeUnless { id -> id == AllSitesOptionId }) },
            selectedId = selected ?: AllSitesOptionId, offset = offset)
        return
    }
    var term by remember { mutableStateOf("") }
    Popup(
        alignment = Alignment.TopStart, offset = offset,
        onDismissRequest = dismiss, properties = PopupProperties(focusable = true),
    ) {
        LiquidGlassSheet(
            modifier = Modifier.width(308.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LiquidSearchField(term, { term = it }, placeholder = "输入站点名快速定位…", onClear = { term = "" })
                SitePickerResults(items, term, selected, select)
            }
        }
    }
}

@Composable
private fun SitePickerResults(
    items: List<SitePickerOption>, term: String, selected: String?, select: (String?) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val matches = items.filter { it.label.contains(term.trim(), ignoreCase = true) }
    LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(matches.size) { index ->
            val item = matches[index]
            val key = item.id.takeUnless { it == AllSitesOptionId }
            val isSelected = selected == key
            SitePickerRow(item, isSelected) { select(key) }
        }
        if (matches.isEmpty()) item {
            Text(
                "没有匹配「${term.trim()}」的站点",
                color = colors.muted,
                fontSize = 13.5.sp,
                modifier = Modifier.fillMaxWidth().padding(14.dp),
            )
        }
    }
}

@Composable
private fun SitePickerRow(item: SitePickerOption, isSelected: Boolean, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val badgeBg = when (item.kind) {
        SitePickerBadgeKind.Hit -> colors.accentSoft
        SitePickerBadgeKind.Failed -> Color(0x29FF453A)
        SitePickerBadgeKind.Muted -> colors.ctrlBg
    }
    val badgeFg = when (item.kind) {
        SitePickerBadgeKind.Hit -> colors.accent
        SitePickerBadgeKind.Failed -> if (colors.darkTheme) Color(0xFFFF453A) else Color(0xFFD70015)
        SitePickerBadgeKind.Muted -> colors.muted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) colors.accentSoft.copy(alpha = 0.55f) else Color.Transparent)
            .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isSelected) {
            Icon(LiquidIcons.Check, null, tint = colors.accent, modifier = Modifier.size(15.dp))
        } else {
            Spacer(Modifier.size(15.dp))
        }
        Text(
            text = item.label,
            color = if (isSelected) colors.accent else colors.fg,
            fontSize = 14.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = item.badge,
            color = badgeFg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .clip(CircleShape)
                .background(badgeBg, CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
