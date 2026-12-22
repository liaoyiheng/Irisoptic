package app.irisoptic.uimobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private const val SegmentMaxCount: Int = 6

@Composable
internal fun EpisodeSelectors(
    groups: List<DetailEpisodeGroup>,
    ranges: List<EpisodeRangeOption>,
    safeGroupIndex: Int,
    safeRangeIndex: Int,
    isAnime: Boolean,
    onSelectGroup: (Int) -> Unit,
    onSelectRange: (Int) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    var showGroupSheet by remember { mutableStateOf(false) }
    var showRangeSheet by remember { mutableStateOf(false) }
    if (groups.size > 1) {
        AdaptiveEpisodeSelector(
            labels = remember(groups) { groups.map { it.label } },
            selectedIndex = safeGroupIndex,
            prevLabel = if (isAnime) "上一组" else "上一季",
            nextLabel = if (isAnime) "下一组" else "下一季",
            onSelect = onSelectGroup,
            onOpenSheet = { showGroupSheet = true },
            modifier = Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )
    }

    if (ranges.size > 1) {
        AdaptiveEpisodeSelector(
            labels = remember(ranges) { ranges.map { it.segmentLabel } },
            selectedIndex = safeRangeIndex,
            prevLabel = "上一区间",
            nextLabel = "下一区间",
            onSelect = onSelectRange,
            onOpenSheet = { showRangeSheet = true },
            modifier = Modifier.fillMaxWidth().padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )
    }

    if (showGroupSheet) {
        EpisodeSelectionSheet(
            title = if (isAnime) "选择章节类型" else "选择季数",
            options = groups.map { group ->
                val count = group.episodeCount ?: group.entries.size
                val date = group.airDate?.take(4)?.let { " · $it" }.orEmpty()
                "${group.label} · $count 集$date"
            },
            selectedIndex = safeGroupIndex,
            onSelect = { idx ->
                onSelectGroup(idx)
                showGroupSheet = false
            },
            onDismiss = { showGroupSheet = false },
        )
    }

    if (showRangeSheet) {
        EpisodeSelectionSheet(
            title = "选择分集区间",
            options = ranges.map { it.sheetLabel },
            selectedIndex = safeRangeIndex,
            onSelect = { idx ->
                onSelectRange(idx)
                showRangeSheet = false
            },
            onDismiss = { showRangeSheet = false },
        )
    }
}

@Composable
private fun AdaptiveEpisodeSelector(
    labels: List<String>,
    selectedIndex: Int,
    prevLabel: String,
    nextLabel: String,
    onSelect: (Int) -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    if (labels.size <= SegmentMaxCount) {
        LiquidSegmentedControl(
            items = labels,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = modifier,
        )
        return
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidGlassCircle(
            modifier = Modifier
                .size(42.dp)
                .tactilePress(
                    scale = TactilePressScale.Icon,
                    enabled = selectedIndex > 0,
                    role = Role.Button,
                    onClick = { if (selectedIndex > 0) onSelect(selectedIndex - 1) },
                ),
        ) {
            Icon(
                imageVector = LiquidIcons.Back,
                contentDescription = prevLabel,
                tint = if (selectedIndex > 0) colors.fg else colors.muted.copy(alpha = 0.4f),
                modifier = Modifier.align(Alignment.Center).size(18.dp),
            )
        }

        EpisodeSelectorPill(labels[selectedIndex], onOpenSheet, Modifier.weight(1f))

        LiquidGlassCircle(
            modifier = Modifier
                .size(42.dp)
                .tactilePress(
                    scale = TactilePressScale.Icon,
                    enabled = selectedIndex < labels.lastIndex,
                    role = Role.Button,
                    onClick = { if (selectedIndex < labels.lastIndex) onSelect(selectedIndex + 1) },
                ),
        ) {
            Icon(
                imageVector = LiquidIcons.ChevronRight,
                contentDescription = nextLabel,
                tint = if (selectedIndex < labels.lastIndex) colors.fg else colors.muted.copy(alpha = 0.4f),
                modifier = Modifier.align(Alignment.Center).size(18.dp),
            )
        }
    }
}

@Composable
private fun EpisodeSelectionSheet(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            LiquidGlassSheet(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .clickable(enabled = false, onClick = {}),
            ) {
                EpisodeOptions(title, options, selectedIndex, onSelect, onDismiss)
            }
        }
    }
}

@Composable
private fun EpisodeSelectorPill(label: String, onOpenSheet: () -> Unit, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassPill(
        modifier = modifier
            .height(42.dp)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onOpenSheet),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                color = colors.fg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = LiquidIcons.ChevronDown,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun EpisodeOptions(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, color = colors.fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            LiquidGlassCircle(
                modifier = Modifier
                    .size(34.dp)
                    .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onDismiss),
            ) {
                Icon(LiquidIcons.Close, "关闭", tint = colors.fg, modifier = Modifier.align(Alignment.Center).size(16.dp))
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(options, key = { i, label -> "$i-$label" }, contentType = { _, _ -> "option" }) { index, label ->
                EpisodeOption(label, index == selectedIndex) { onSelect(index) }
            }
        }
    }
}

@Composable
private fun EpisodeOption(label: String, isSelected: Boolean, onSelect: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isSelected) colors.accentSoft else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = if (isSelected) colors.accent else colors.fg,
            fontSize = 14.5.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (isSelected) {
            Icon(LiquidIcons.Check, null, tint = colors.accent, modifier = Modifier.size(16.dp))
        }
    }
}
