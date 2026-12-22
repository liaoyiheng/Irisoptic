package app.irisoptic.uimobile.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass

internal val LibraryTrashIcon: ImageVector by lazy {
    val ink = SolidColor(Color.White)
    ImageVector.Builder(
        name = "LibraryIcons.Trash",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        listOf(
            "M4 7h16",
            "M9.5 4h5a1 1 0 0 1 1 1v2h-7V5a1 1 0 0 1 1-1Z",
            "M6.5 7l1 12a2 2 0 0 0 2 1.8h5a2 2 0 0 0 2-1.8l1-12",
            "M10 11v5M14 11v5",
        ).forEach { path ->
            addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = ink,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

/**
 * Action bar for the Library tab below the shared root top bar:
 * local document picker at the root, back action and count in a section.
 */
@Composable
internal fun LibraryHeader(
    section: LibrarySection,
    count: Int,
    onBack: () -> Unit,
    onPickLocalVideo: () -> Unit,
    modifier: Modifier = Modifier,
    onClearHistory: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val isRoot = section == LibrarySection.All
    val isCompact = IrisLiquidTheme.windowSizeClass == LiquidWindowSizeClass.Compact

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.pageMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isRoot) {
            if (!isCompact) {
                Text(
                    text = "资料库",
                    fontSize = metrics.pageTitleSize,
                    color = colors.fg,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            LibraryLocalVideoPill(onPickLocalVideo)
            return@Row
        }
        LibraryBackPill(onBack)
        Text(
            text = section.label,
            fontSize = (metrics.viewportWidthDp.value * 0.032f).coerceIn(21f, 30f).sp,
            color = colors.fg,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(text = "$count 项", color = colors.muted, fontSize = 13.5.sp, maxLines = 1)
        if (section == LibrarySection.History && onClearHistory != null) {
            LibraryClearHistoryPill(onClearHistory)
        }
    }
}

@Composable
private fun LibraryLocalVideoPill(onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassPill(
        modifier = Modifier
            .defaultMinSize(minHeight = 38.dp)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(LiquidIcons.Film, contentDescription = null, tint = colors.fg, modifier = Modifier.size(16.dp))
            Text("打开本地视频", color = colors.fg, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun LibraryBackPill(onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.hairline, CircleShape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(LiquidIcons.Back, contentDescription = "返回资料库", tint = colors.fg, modifier = Modifier.size(16.dp))
        Text("资料库", color = colors.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun LibraryClearHistoryPill(onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.hairline, CircleShape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("清空历史", color = colors.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Section header with icon, title, live count badge, and optional trailing action button.
 */
@Composable
internal fun LibrarySectionHeader(
    icon: ImageVector,
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionDestructive: Boolean = false,
    onAction: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.pageMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                color = colors.fg,
                fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold,
            )
            if (count > 0) {
                Text(
                    text = count.toString(),
                    color = colors.muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(colors.grouped)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            val actionColor = if (actionDestructive) Color(0xFFFF453A) else colors.accent
            Text(
                text = actionLabel,
                color = actionColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * Inline liquid filter input displayed when a section reaches [LibrarySearchThreshold] items.
 */
@Composable
internal fun LibraryInlineSearchField(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    LiquidSearchField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = placeholder,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.pageMargin),
    )
}

/**
 * Secondary confirmation dialog for clearing watch history backed by Wave 2A [LiquidConfirmDialog].
 */
@Composable
internal fun LibraryClearHistoryDialog(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    LiquidConfirmDialog(
        visible = true,
        title = "清空观看历史？",
        message = "清空后将无法从本机保存的位置续播。",
        confirmLabel = "清空历史",
        dismissLabel = "取消",
        isDestructive = true,
        onConfirm = onConfirm,
        onDismiss = onCancel,
    )
}

/**
 * Floating Liquid Glass undo bar shown after removing one or more watch-history entries.
 */
@Composable
internal fun LibraryUndoBar(
    latestTitle: String,
    pendingCount: Int,
    onUndo: () -> Unit,

    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val label = "已移除（可撤销 $pendingCount 条）"
    LiquidGlassSurface(
        shape = CircleShape,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.accentSoft)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onUndo)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "撤销",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

        }
    }
}

@Composable
internal fun LibraryResumeProgressBanner() {
    LiquidGlassSurface(shape = RoundedCornerShape(16.dp), isSheet = true, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "正在解析历史片源…",
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            color = IrisLiquidTheme.colors.fg,
            fontSize = 13.5.sp,
        )
    }
}

@Composable
internal fun LibraryGroups(model: LibraryUiModel, onSelect: (LibrarySection) -> Unit) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = IrisLiquidTheme.metrics.pageMargin)
            .clip(shape)
            .background(colors.grouped, shape)
            .border(1.dp, colors.hairline, shape),
    ) {
        libraryGroups.forEachIndexed { index, section ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp)
                        .height(0.5.dp)
                        .background(colors.hairline),
                )
            }
            val icon = when (section) {
                LibrarySection.History -> LiquidIcons.History
                LibrarySection.Works -> LiquidIcons.Heart
                LibrarySection.Versions -> LiquidIcons.Collection
                LibrarySection.Live -> LiquidIcons.Live
                else -> LiquidIcons.Iptv
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .tactilePress(role = Role.Button, onClick = { onSelect(section) })
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, null, tint = colors.accent, modifier = Modifier.size(21.dp))
                Text(section.label, color = colors.fg, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text(model.count(section).toString(), color = colors.muted, fontSize = 14.sp)
                Icon(LiquidIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}
