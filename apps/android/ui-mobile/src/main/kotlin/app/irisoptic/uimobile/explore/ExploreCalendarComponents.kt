package app.irisoptic.uimobile.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.StatusKind
import app.irisoptic.designsystem.liquid.components.feedback.StatusView
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun ExploreAnimeCalendarContent(
    weekday: Int,
    items: List<ExploreCardItem>,
    status: StatusKind,
    errorMessage: String?,
    gridState: LazyGridState,
    onSelectWeekday: (Int) -> Unit,
    onCardClick: (ExploreCardItem) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val columns = resolveExploreGridColumns(IrisLiquidTheme.windowSizeClass)
    val today = remember { ExploreDate.today() }
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "放送日历 · 今日 ${today.formatFullDate()} ${today.weekdayLabel()}",
            color = colors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = metrics.pageMargin),
        )
        LiquidSegmentedControl(
            ExploreDate.WeekdayLabels, weekday - 1, { onSelectWeekday(it + 1) },
            Modifier.padding(horizontal = metrics.pageMargin).widthIn(max = 420.dp).fillMaxWidth(), compactLabels = true,
        )
        StatusView(
            kind = status,
            modifier = Modifier.weight(1f),
            loadingContent = { ExploreGridSkeleton(columns = columns, modifier = Modifier.fillMaxSize()) },
            emptyContent = {
                LiquidEmptyState(
                    title = "这天没有收录放送作品。",
                    description = "切换其他星期查看本周动画放送排期。",
                    icon = LiquidIcons.Calendar,
                    modifier = Modifier.fillMaxSize(),
                )
            },
            errorContent = {
                LiquidErrorState(
                    title = "放送日历加载失败",
                    description = errorMessage ?: "请检查网络后重试。",
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxSize(),
                )
            },
        ) {
            AnimeCalendarGrid(items, columns, gridState, onCardClick)
        }
    }
}

@Composable
private fun AnimeCalendarGrid(
    items: List<ExploreCardItem>,
    columns: Int,
    gridState: LazyGridState,
    onCardClick: (ExploreCardItem) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = metrics.pageMargin,
            end = metrics.pageMargin,
            top = 4.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(items = items, key = { it.id }, contentType = { "poster" }) { item ->
            PosterCard(
                item = item.card,
                onClick = { onCardClick(item) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun ExploreTmdbCalendarContent(
    kind: String,
    period: ExploreCalendarPeriod,
    anchorDate: ExploreDate,
    market: String,
    groups: List<ExploreDateGroup>,
    status: StatusKind,
    errorMessage: String?,
    gridState: LazyGridState,
    onPeriodChange: (ExploreCalendarPeriod) -> Unit,
    onStepDate: (Int) -> Unit,
    onOpenDatePicker: () -> Unit,
    onSelectMarket: (String) -> Unit,
    onResetToToday: () -> Unit,
    onCardClick: (ExploreCardItem) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val columns = resolveExploreGridColumns(IrisLiquidTheme.windowSizeClass)
    val periodLabels = remember { ExploreCalendarPeriod.entries.map { it.label } }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TmdbCalendarControlStrip(
            market = market.takeIf { kind == "movie" }, onSelectMarket = onSelectMarket,
            period = period,
            periodLabels = periodLabels,
            anchorDate = anchorDate,
            onPeriodChange = onPeriodChange,
            onStepDate = onStepDate,
            onOpenDatePicker = onOpenDatePicker,
        )
        TmdbCalendarGroupList(
            period = period,
            groups = groups,
            columns = columns,
            status = status,
            errorMessage = errorMessage,
            gridState = gridState,
            onResetToToday = onResetToToday,
            onCardClick = onCardClick,
            onRetry = onRetry,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TmdbCalendarGroupList(
    period: ExploreCalendarPeriod,
    groups: List<ExploreDateGroup>,
    columns: Int,
    status: StatusKind,
    errorMessage: String?,
    gridState: LazyGridState,
    onResetToToday: () -> Unit,
    onCardClick: (ExploreCardItem) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics

    StatusView(
        kind = status,
        modifier = modifier,
        loadingContent = { ExploreGridSkeleton(columns = columns, modifier = Modifier.fillMaxSize()) },
        emptyContent = {
            val emptyText = if (period == ExploreCalendarPeriod.Day) "这一天没有收录作品。" else "这个月没有收录作品。"
            LiquidEmptyState(
                title = emptyText,
                description = "可以切换其他日期或回到今日查看最新排期。",
                icon = LiquidIcons.Calendar,
                actionLabel = "回到今日",
                onAction = onResetToToday,
                modifier = Modifier.fillMaxSize(),
            )
        },
        errorContent = {
            LiquidErrorState(
                title = "日历加载失败",
                description = errorMessage ?: "请检查网络或 TMDB 配置后重试。",
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize(),
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = metrics.pageMargin,
                end = metrics.pageMargin,
                top = 4.dp,
                bottom = 32.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            groups.forEach { group ->
                item(key = "date_header_${group.date}", contentType = "date", span = { GridItemSpan(maxLineSpan) }) {
                    CalendarDateGroupHeader(dateIso = group.date, fallbackTitle = group.displayTitle)
                }
                items(items = group.items, key = { "${group.date}_${it.id}" }, contentType = { "calendar-card" }) { item ->
                    CalendarResultCard(item = item, onClick = { onCardClick(item) })
                }
            }
        }
    }
}

@Composable
private fun TmdbCalendarControlStrip(
    market: String?, onSelectMarket: (String) -> Unit,
    period: ExploreCalendarPeriod,
    periodLabels: List<String>,
    anchorDate: ExploreDate,
    onPeriodChange: (ExploreCalendarPeriod) -> Unit,
    onStepDate: (Int) -> Unit,
    onOpenDatePicker: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val dateLabel = if (period == ExploreCalendarPeriod.Month) anchorDate.formatMonthTitle() else anchorDate.formatDayTitle()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = metrics.pageMargin),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (periodLabels.size > 1) {
            LiquidSegmentedControl(
                items = periodLabels,
                selectedIndex = period.ordinal,
                onSelect = { onPeriodChange(ExploreCalendarPeriod.entries[it]) },
                modifier = Modifier.width(124.dp),
                compactLabels = true,
            )
        }
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .height(44.dp)
                .clip(CircleShape)
                .background(colors.grouped, CircleShape)
                .border(1.dp, colors.ctrlBorder, CircleShape)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DateArrow(false) { onStepDate(-1) }
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(CircleShape)
                    .tactilePress(role = Role.Button, onClick = onOpenDatePicker)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(dateLabel, color = colors.fg, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Icon(LiquidIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(13.dp), tint = colors.muted)
            }
            DateArrow(true) { onStepDate(1) }
        }
        if (market != null) Facet("市场", market, ExploreCatalogOptions.MovieMarkets, "main", select = onSelectMarket)
    }
}

@Composable
private fun DateArrow(next: Boolean, click: () -> Unit) {
    Icon(
        if (next) LiquidIcons.ChevronRight else LiquidIcons.Back, if (next) "下一期" else "上一期",
        Modifier.size(40.dp).clip(CircleShape).tactilePress(role = Role.Button, onClick = click).padding(11.dp),
        tint = IrisLiquidTheme.colors.fg,
    )
}

@Composable
private fun CalendarDateGroupHeader(
    dateIso: String,
    fallbackTitle: String,
) {
    val colors = IrisLiquidTheme.colors
    val parsed = remember(dateIso) { ExploreDate.parseIso(dateIso) }
    val weekdayLabel = parsed?.weekdayLabel() ?: fallbackTitle.substringAfter("·", "").trim()
    val dateLabel = parsed?.formatFullDate() ?: fallbackTitle.substringBefore("·").trim()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (weekdayLabel.isNotBlank()) {
            Text(
                text = weekdayLabel,
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accentSoft, CircleShape)
                    .border(1.dp, colors.hairline, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Text(
            text = dateLabel,
            color = colors.fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarResultCard(
    item: ExploreCardItem,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val badgeShape = RoundedCornerShape(6.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PosterCard(
            item = item.card,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
        )
        if (item.badges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item.badges.forEach { badge ->
                    val featured = badge in ExploreCatalogOptions.FeaturedCalendarBadges
                    Text(
                        text = badge,
                        color = if (featured) colors.accent else colors.muted,
                        fontSize = 11.sp,
                        fontWeight = if (featured) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(badgeShape)
                            .background(if (featured) colors.accentSoft else colors.grouped, badgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
