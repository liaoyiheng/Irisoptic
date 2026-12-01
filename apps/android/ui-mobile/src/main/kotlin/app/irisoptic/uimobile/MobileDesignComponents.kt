package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisTheme
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun IrisApertureMark(
    size: Dp = 20.dp,
    tint: Color = IrisTheme.palette.accent,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(radius, radius)
        val stroke = radius * 0.14f
        drawCircle(color = tint, radius = radius - stroke, center = center, style = Stroke(width = stroke))
        drawCircle(color = tint, radius = radius * 0.34f, center = center, style = Stroke(width = stroke * 0.9f))
        for (i in 0 until 6) {
            val angle = Math.toRadians(i * 60.0 + 18.0)
            val start = Offset(
                x = center.x + (radius * 0.36f) * cos(angle).toFloat(),
                y = center.y + (radius * 0.36f) * sin(angle).toFloat(),
            )
            val end = Offset(
                x = center.x + (radius * 0.88f) * cos(angle + 0.42).toFloat(),
                y = center.y + (radius * 0.88f) * sin(angle + 0.42).toFloat(),
            )
            drawLine(color = tint, start = start, end = end, strokeWidth = stroke * 0.78f)
        }
    }
}

@Composable
fun MobileTopBar(
    currentSiteName: String,
    currentRepoName: String,
    siteHealthy: Boolean,
    onOpenSourceSheet: () -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.bg)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IrisApertureMark(size = 20.dp)
            Text(
                text = "Irisoptic",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = palette.tx,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Surface(
            modifier = Modifier
                .height(36.dp)
                .clickable(onClick = onOpenSourceSheet),
            shape = RoundedCornerShape(8.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line2),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (siteHealthy) palette.ok else palette.warn),
                )
                Text(
                    text = "$currentSiteName · $currentRepoName",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(140.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "切换源站",
                    tint = palette.tx2,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Surface(
            modifier = Modifier
                .size(36.dp)
                .clickable(onClick = onOpenSearch),
            shape = RoundedCornerShape(8.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line2),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = palette.tx,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
fun MobileProbeMeter(
    bars: Int,
    latencyMs: Int,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val activeColor = when {
        bars >= 4 -> palette.ok
        bars == 3 -> palette.accent
        else -> palette.err
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (i in 1..4) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height((4 + i * 2).dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (i <= bars) activeColor else palette.fill3),
                )
            }
        }
        Text(
            text = "${latencyMs}ms",
            fontSize = 11.sp,
            color = palette.tx3,
        )
    }
}

@Composable
fun MobileSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.bgSunk)
            .border(1.dp, palette.line, RoundedCornerShape(10.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) palette.bgElev else Color.Transparent)
                    .clickable { onSelect(idx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) palette.tx else palette.tx2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun MobileGroupCaption(
    text: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.tx3,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                fontSize = 12.sp,
                color = palette.tx3,
            )
        }
    }
}

@Composable
fun MobileGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = IrisTheme.palette
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun MobileGroupRow(
    title: String,
    subtitle: String? = null,
    valueText: String? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = palette.tx2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!valueText.isNullOrBlank()) {
                Text(
                    text = valueText,
                    fontSize = 13.sp,
                    color = palette.tx2,
                )
            }
            trailing?.invoke()
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = palette.line)
        }
    }
}

@Composable
fun MobileChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accentSoft else palette.bgElev,
        border = BorderStroke(1.dp, if (selected) palette.accentLine else palette.line),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) palette.accent else palette.tx2,
            maxLines = 1,
        )
    }
}

@Composable
fun MobilePosterArt(
    title: String,
    toneIndex: Int,
    badge: String? = null,
    progressFraction: Float? = null,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val baseColor = archivalToneColor(toneIndex)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(baseColor)
            .border(1.dp, palette.line, RoundedCornerShape(cornerRadius)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.bg.copy(alpha = 0.72f),
                        ),
                    ),
                ),
        )
        Text(
            text = title.take(2),
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            color = palette.tx.copy(alpha = 0.22f),
            modifier = Modifier.align(Alignment.Center),
        )
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.bgSunk.copy(alpha = 0.88f))
                    .border(1.dp, palette.line, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
            }
        }
        if (progressFraction != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.fill3),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .background(palette.accent),
                )
            }
        }
    }
}

fun archivalToneColor(toneIndex: Int): Color = when (Math.floorMod(toneIndex, 6)) {
    0 -> Color(0xFF14161D) // deep obsidian slate
    1 -> Color(0xFF121822) // cinema midnight blue
    2 -> Color(0xFF181820) // cool graphite matte
    3 -> Color(0xFF131B20) // arctic slate
    4 -> Color(0xFF1A1722) // muted indigo charcoal
    else -> Color(0xFF141A19) // dark teal charcoal
}
