package app.irisoptic.uimobile.version

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.components.controls.LiquidFilterChip
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage
import kotlin.math.min

private const val MAX_INLINE_SEGMENT_LINES = 4
private const val COLLAPSED_LINE_CHIPS = 8

@Composable
internal fun VersionBackgroundStage(
    posterUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurModifier = if (supportsNativeBlur) {
        Modifier
            .graphicsLayer { scaleX = 1.07f; scaleY = 1.07f }
            .blur(14.dp)
    } else {
        Modifier
            .graphicsLayer { scaleX = 1.07f; scaleY = 1.07f }
            .alpha(0.24f)
    }

    Box(modifier = modifier.fillMaxSize().background(Color(0xFF15151A))) {
        PosterArtFallback(
            seed = "version-stage:$title",
            title = "",
            showTitle = false,
            modifier = Modifier.fillMaxSize(),
        )
        if (!posterUrl.isNullOrBlank()) {
            val request = remember(posterUrl, context) {
                buildIrisImageRequest(context, posterUrl, IrisImageUsage.HeroPortrait)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier),
            )
        }
        if (!supportsNativeBlur) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            0f to Color(0x66121520),
                            0.55f to Color(0xAA0B0C11),
                            1f to Color(0xE606070A),
                        ),
                    ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val endX = size.width * 0.268f
                    drawRect(
                        brush = Brush.linearGradient(
                            0.04f to Color(if (supportsNativeBlur) 0x55000000 else 0x88000000),
                            0.82f to Color(if (supportsNativeBlur) 0xBB000000 else 0xDE000000),
                            start = Offset.Zero,
                            end = Offset(endX, size.height),
                        ),
                    )
                },
        )
    }
}

@Composable
internal fun VersionHeaderSection(
    detail: VersionDetailUi,
    onToggleFavorite: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VersionHeaderPoster(posterUrl = detail.posterUrl, title = detail.title)
        VersionHeaderMeta(detail = detail, modifier = Modifier.weight(1f))
        VersionHeaderActions(
            showFavorite = detail.favoritePayload != null,
            isFavorited = detail.isFavorited,
            onToggleFavorite = onToggleFavorite,
            onClose = onClose,
        )
    }
}

@Composable
private fun VersionHeaderPoster(posterUrl: String?, title: String) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val widthPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val posterShape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .width(48.dp)
            .aspectRatio(2f / 3f)
            .clip(posterShape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, posterShape),
    ) {
        PosterArtFallback(
            seed = "ver-thumb:$title",
            title = title,
            showTitle = posterUrl.isNullOrBlank(),
            modifier = Modifier.fillMaxSize(),
        )
        if (!posterUrl.isNullOrBlank()) {
            val request = remember(posterUrl, context, widthPx) {
                buildIrisImageRequest(context, posterUrl, IrisImageUsage.SmallThumb, widthPx)
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun VersionHeaderMeta(detail: VersionDetailUi, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    val titleSize = (IrisLiquidTheme.metrics.viewportWidthDp.value * 0.044f).coerceIn(18.7f, 26.4f)
    val remarksText = detail.remarks.ifBlank { detail.remarkTags.joinToString(" · ") }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = detail.siteName,
                color = colors.muted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detail.panBadge.isNullOrBlank()) {
                Text(
                    text = detail.panBadge,
                    color = colors.muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier
                        .border(1.dp, colors.muted.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            text = detail.title,
            color = colors.fg,
            fontSize = titleSize.sp,
            lineHeight = (titleSize * 1.22f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (remarksText.isNotBlank()) {
            Text(
                text = remarksText,
                color = colors.muted,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VersionHeaderActions(
    showFavorite: Boolean,
    isFavorited: Boolean,
    onToggleFavorite: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showFavorite) {
            VersionCircleAction(
                icon = if (isFavorited) LiquidIcons.Check else LiquidIcons.Plus,
                tint = if (isFavorited) colors.accent else colors.fg,
                description = if (isFavorited) "取消收藏片源" else "收藏片源",
                size = 44.dp,
                iconSize = 20.dp,
                onClick = onToggleFavorite,
            )
        }
        VersionCircleAction(
            icon = LiquidIcons.Close,
            tint = colors.fg,
            description = "关闭",
            size = 40.dp,
            iconSize = 20.dp,
            onClick = onClose,
        )
    }
}

@Composable
private fun VersionCircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    description: String,
    size: Dp = 40.dp,
    iconSize: Dp = 18.dp,
    onClick: () -> Unit,
) {
    LiquidGlassCircle(
        modifier = Modifier
            .size(size)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
internal fun VersionLineSelector(
    lines: List<VersionLineUi>,
    selectedIndex: Int,
    onSelectLine: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty()) return
    val colors = IrisLiquidTheme.colors
    val safeIndex = selectedIndex.coerceIn(0, lines.lastIndex)

    if (lines.size <= MAX_INLINE_SEGMENT_LINES) {
        LiquidSegmentedControl(
            items = lines.map { it.name },
            selectedIndex = safeIndex,
            onSelect = onSelectLine,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var expanded by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "线路 · 共 ${lines.size} 条",
                color = colors.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box {
                LiquidFilterChip(
                    label = "切换线路",
                    selected = false,
                    hasDropdown = true,
                    onClick = { expanded = true },
                )
                LiquidDropdownMenu(
                    offset = IntOffset(0, with(LocalDensity.current) { 40.dp.roundToPx() }),
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    selectedId = safeIndex.toString(),
                    items = lines.mapIndexed { i, line ->
                        LiquidDropdownItem(i.toString(), "${line.name} · ${line.episodes.size} 项")
                    },
                    onSelect = { expanded = false; onSelectLine(it.id.toInt()) },
                )
            }
        }
        LineChips(lines, safeIndex, onSelectLine)
    }
}

internal fun visibleLineIndices(count: Int, selected: Int): List<Int> {
    val visible = (0 until minOf(count, COLLAPSED_LINE_CHIPS)).toMutableList()
    if (selected in COLLAPSED_LINE_CHIPS until count) visible[visible.lastIndex] = selected
    return visible
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineChips(lines: List<VersionLineUi>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = IrisLiquidTheme.colors
    var chipsExpanded by remember(lines.size) { mutableStateOf(false) }
    val shownIndices = if (chipsExpanded) lines.indices.toList() else visibleLineIndices(lines.size, selected)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shownIndices.forEach { index ->
            val line = lines[index]
            LiquidFilterChip(
                label = line.name, selected = selected == index, onClick = { onSelect(index) },
                countLabel = line.episodes.size.takeIf { it > 0 }?.toString(),
            )
        }
        if (lines.size > COLLAPSED_LINE_CHIPS) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accentSoft, CircleShape)
                    .border(1.dp, colors.accent.copy(alpha = 0.28f), CircleShape)
                    .tactilePress(
                        scale = TactilePressScale.Pill,
                        role = Role.Button,
                        onClick = { chipsExpanded = !chipsExpanded },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (chipsExpanded) "收起" else "展开全部 ${lines.size} 条",
                    color = colors.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun VersionSheetDragHandle(
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .tactilePress(haptic = false, role = Role.Button, onClick = onToggleExpand)
            .semantics { contentDescription = if (isExpanded) "收起片源面板" else "展开片源面板" }
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        onDragDelta(dragAmount)
                    },
                    onDragCancel = { onDragEnd(0f) },
                    onDragEnd = { onDragEnd(tracker.calculateVelocity().y) },
                )
            }
            .padding(top = 10.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(5.dp)
                .clip(CircleShape)
                .background(colors.muted.copy(alpha = 0.45f)),
        )
    }
}

internal fun resolveCompactSheetDrag(
    dragOffsetPx: Float,
    velocityY: Float,
    panelHeightPx: Float,
    density: Density,
    onExpand: () -> Unit,
    onClose: () -> Unit,
): Float {
    val closeThresholdPx = min(
        with(density) { 140.dp.toPx() },
        (panelHeightPx * 0.28f).coerceAtLeast(with(density) { 96.dp.toPx() }),
    )
    val quickDistancePx = with(density) { 36.dp.toPx() }
    val expandThresholdPx = -with(density) { 48.dp.toPx() }
    when {
        dragOffsetPx > closeThresholdPx || (dragOffsetPx > quickDistancePx && velocityY > 1100f) -> onClose()
        dragOffsetPx < expandThresholdPx -> onExpand()
    }
    return 0f
}
