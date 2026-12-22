package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun SourcePendingSkeleton() {
    ProvideLiquidSkeletonPhase {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidSkeletonBox(
                modifier = Modifier.size(width = 36.dp, height = 54.dp),
                shape = RoundedCornerShape(8.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LiquidSkeletonBox(
                    modifier = Modifier.fillMaxWidth(0.65f).height(10.dp),
                    shape = RoundedCornerShape(8.dp),
                )
                LiquidSkeletonBox(
                    modifier = Modifier.fillMaxWidth(0.40f).height(10.dp),
                    shape = RoundedCornerShape(8.dp),
                )
            }
        }
    }
}

@Composable
internal fun SourcePendingSummaryCard(pending: List<SourceSiteGroupUi>) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(18.dp)
    val note = remember(pending) { formatPendingSitesNote(pending) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "正在等待 ${pending.size} 个站点返回…",
                color = colors.fg,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(text = "搜索中", color = colors.muted, fontSize = 12.5.sp)
        }
        SourcePendingSkeleton()
        if (note.isNotEmpty()) {
            Text(text = note, color = colors.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun SourceFailedSitesCard(
    failed: List<SourceSiteGroupUi>,
    onRetrySite: (String) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(16.dp)
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 32.dp)
                .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = { expanded = !expanded }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (expanded) "收起异常站点 · ${failed.size}" else "${failed.size} 个站点连接异常 · 展开重试",
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                imageVector = if (expanded) LiquidIcons.ChevronDown else LiquidIcons.ChevronRight,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(16.dp),
            )
        }
        if (expanded) {
            FailedRows(failed, onRetrySite)
        }
    }
}

@Composable
private fun FailedRows(failed: List<SourceSiteGroupUi>, onRetrySite: (String) -> Unit) {
    val colors = IrisLiquidTheme.colors
    failed.forEach { site ->
        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(colors.hairline))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    site.siteName,
                    color = colors.fg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = site.errorSummary.ifBlank { "连接超时或搜索失败" },
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RetryPillButton(onClick = { onRetrySite(site.siteKey) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceEmptySitesSection(
    emptySites: List<SourceSiteGroupUi>,
    allEmpty: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (allEmpty) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.grouped)
                    .border(1.dp, colors.hairline, shape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("所有已启用站点均未找到匹配版本", color = colors.fg, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                Text("可尝试搜索作品原名，或在站点管理中启用更多片源站点。", color = colors.muted, fontSize = 13.sp)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.grouped.copy(alpha = 0.62f))
                .border(1.dp, colors.hairline, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 32.dp)
                    .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (allEmpty) "共 ${emptySites.size} 个站点无匹配结果" else "其余 ${emptySites.size} 个站点无匹配结果",
                    color = colors.muted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = if (expanded) LiquidIcons.ChevronDown else LiquidIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (expanded) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    emptySites.forEach { LineChip(label = it.siteName) }
                }
            }
        }
    }
}

@Composable
internal fun RetryPillButton(onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassPill(
        modifier = Modifier
            .defaultMinSize(minHeight = 34.dp)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(LiquidIcons.Refresh, null, tint = colors.accent, modifier = Modifier.size(13.dp))
            Text("重试", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
