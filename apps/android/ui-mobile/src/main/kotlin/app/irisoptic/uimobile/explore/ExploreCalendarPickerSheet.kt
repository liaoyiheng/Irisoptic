package app.irisoptic.uimobile.explore

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun ExploreCalendarPickerSheet(
    selectedDate: ExploreDate,
    period: ExploreCalendarPeriod,
    markedIsoDates: Set<String>,
    onSelectDate: (ExploreDate) -> Unit,
    onResetToToday: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val months = period == ExploreCalendarPeriod.Month
    val step = if (months) 12 else 1
    var visibleMonth by remember(selectedDate) { mutableStateOf(selectedDate.firstDayOfMonth()) }
    val cells = remember(visibleMonth.year, visibleMonth.month) {
        ExploreDate.monthGridCells(visibleMonth.year, visibleMonth.month)
    }
    val today = remember { ExploreDate.today() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSheet(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .width(320.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CalendarPickerHeader(
                    months = months,
                    monthTitle = if (months) visibleMonth.year.toString() + "年" else visibleMonth.formatMonthTitle(),
                    onPrevMonth = { visibleMonth = visibleMonth.shiftMonths(-step) },
                    onNextMonth = { visibleMonth = visibleMonth.shiftMonths(step) },
                )
                if (months) MonthGrid(visibleMonth.year, selectedDate, onSelectDate)
                else CalendarPickerGrid(cells, selectedDate, today, markedIsoDates, onSelectDate)
                CalendarTodayButton(today, onResetToToday)
            }
        }
    }
}

@Composable
private fun CalendarPickerHeader(
    months: Boolean,
    monthTitle: String,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiquidGlassCircle(
            modifier = Modifier
                .size(36.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onPrevMonth)
                .semantics { contentDescription = if (months) "上一年" else "上一月" },
        ) {
            Icon(
                imageVector = LiquidIcons.Back,
                contentDescription = null,
                tint = colors.fg,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(16.dp),
            )
        }
        Text(
            text = monthTitle,
            color = colors.fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        LiquidGlassCircle(
            modifier = Modifier
                .size(36.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onNextMonth)
                .semantics { contentDescription = if (months) "下一年" else "下一月" },
        ) {
            Icon(
                imageVector = LiquidIcons.ChevronRight,
                contentDescription = null,
                tint = colors.fg,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(16.dp),
            )
        }
    }
}

@Composable
private fun CalendarPickerGrid(
    cells: List<ExploreDate?>,
    selectedDate: ExploreDate,
    today: ExploreDate,
    markedIsoDates: Set<String>,
    onSelectDate: (ExploreDate) -> Unit,
) {
    CalendarWeekdayLabels()
    val rows = remember(cells) { cells.chunked(7) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (col in 0 until 7) {
                    val cellDate = row.getOrNull(col)
                    if (cellDate == null) {
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        CalendarDayCell(
                            day = cellDate.day,
                            isSelected = cellDate == selectedDate,
                            isToday = cellDate == today,
                            isMarked = cellDate.isoString() in markedIsoDates,
                            onClick = { onSelectDate(cellDate) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    day: Int,
    isSelected: Boolean,
    isToday: Boolean,
    isMarked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val bgColor = when {
        isSelected -> colors.accent
        isToday -> colors.accentSoft
        else -> Color.Transparent
    }
    val textColor = when {
        isSelected -> Color.White
        isToday -> colors.accent
        else -> colors.fg
    }
    val dotColor = if (isSelected) Color.White else colors.accent

    Column(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(bgColor, shape)
            .then(
                if (isToday && !isSelected) {
                    Modifier.border(1.dp, colors.accent.copy(alpha = 0.45f), shape)
                } else {
                    Modifier
                },
            )
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = day.toString(),
            color = textColor,
            fontSize = 13.5.sp,
            fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (isMarked) dotColor else Color.Transparent),
        )
    }
}

@Composable
private fun CalendarWeekdayLabels() {
    val colors = IrisLiquidTheme.colors
    Row(modifier = Modifier.fillMaxWidth()) {
        ExploreDate.WeekdayShortLabels.forEach { label ->
            Text(
                text = label,
                color = colors.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CalendarTodayButton(today: ExploreDate, onResetToToday: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minWidth = 144.dp, minHeight = metrics.minTouchTarget)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    role = Role.Button,
                    onClick = onResetToToday,
                ),
        ) {
            Text(
                text = "回到今日 (${today.formatDayTitle()})",
                color = colors.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun MonthGrid(year: Int, selected: ExploreDate, onSelect: (ExploreDate) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(4) { row -> MonthRow(year, row, selected, onSelect) }
    }
}

@Composable
private fun MonthRow(year: Int, row: Int, selected: ExploreDate, onSelect: (ExploreDate) -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { col ->
            val month = row * 3 + col + 1
            val active = selected.year == year && selected.month == month
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(if (active) colors.accent else colors.ctrlBg, CircleShape)
                    .tactilePress(role = Role.Button, onClick = { onSelect(ExploreDate(year, month, 1)) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$month 月",
                    color = if (active) Color.White else colors.fg,
                    fontSize = 13.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
