package app.irisoptic.uimobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisAppViewModel
import kotlinx.serialization.json.JsonObject
import java.util.Calendar
import java.util.TimeZone

private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private var mobileAnimeBrowseDirty = false

@Composable
internal fun MobileAnimeScreen(
    model: IrisAppViewModel,
    open: (JsonObject) -> Unit,
    resume: (JsonObject) -> Unit,
    find: (String) -> Unit,
    openDiscover: () -> Unit,
) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val deletion = LocalMobileHistoryRemoval.current
    val history by remember(library.animeContinue, deletion.pending) {
        derivedStateOf { library.animeContinue.filterNot { it.mobileKey() in deletion.pending } }
    }
    var weekMode by rememberSaveable { mutableStateOf(false) }
    val calendar = remember(state.calendar) { state.calendar.associateBy { it.number("weekday", it.number("id")).toInt() } }
    val weekDates = remember { animeWeekDates() }
    val activeIdx = (state.weekday - 1).coerceIn(0, 6)
    val scheduled = remember(calendar, state.weekday) {
        calendar[state.weekday]?.items("items").orEmpty()
            .distinctBy { it.mobileKey() }
            .sortedBy { it.text("airTime", it.text("airDate")) }
    }
    val topRanked = remember(state.anime) {
        state.anime.sortedWith(
            compareBy<JsonObject> { it.number("rank").let { r -> if (r <= 0L) Long.MAX_VALUE else r } }
                .thenByDescending { it.ratingDouble() },
        )
    }
    LaunchedEffect(Unit) {
        if (mobileAnimeBrowseDirty) {
            mobileAnimeBrowseDirty = false
            model.catalog.loadAnime()
        }
    }

    MobileList(
        refreshing = state.loadingAnime && scheduled.isNotEmpty(),
        onRefresh = {
            model.catalog.loadAnime(forceRefresh = true)
            model.library.refreshHistory()
        },
    ) {
        item("anime-toolbar", "toolbar") {
            AnimeToolbarRow(weekMode, onSelectMode = { weekMode = it }, openDiscover = openDiscover)
        }
        item("schedule-days", "cal-strip") {
            AnimeCalendarStrip(calendar, weekDates.first, weekDates.second, state.weekday, weekMode) { day ->
                model.catalog.chooseWeekday(day)
                weekMode = false
            }
        }
        val loadingSchedule = state.loadingCalendar || state.loadingAnime
        if (weekMode) {
            animeWeekOverview(calendar, weekDates.first, loadingSchedule, open)
        } else {
            animeDayTimeline(activeIdx, weekDates.first, scheduled, loadingSchedule, open, find)
        }
        if (history.isNotEmpty()) {
            item("anime-history-title", "heading") { IrisSectionHeader("追番继续观看") }
            item("anime-history", "history") { MobileContinueRail(history, resume, deletion.remove) }
        }
        val loadingRank = state.loadingAnimeBrowse || state.loadingAnime
        if (topRanked.isNotEmpty() || loadingRank) {
            item("anime-top-head", "heading") { IrisSectionHeader("Bangumi 当季高分榜 TOP", actionLabel = "全部筛选", onAction = openDiscover) }
            if (topRanked.isNotEmpty()) {
                item("anime-top-rail", "rail") { MobileCatalogRail(topRanked, ranked = true, showRating = true, open = open) }
            } else item("skel-anime-top", "skeleton") { IrisSkeletonPosterRow() }
        }
    }
}

@Composable
private fun AnimeToolbarRow(weekMode: Boolean, onSelectMode: (Boolean) -> Unit, openDiscover: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IrisSegmentedPills(
            items = listOf(false, true),
            selected = weekMode,
            onSelect = onSelectMode,
            label = { if (it) "周历总览" else "时刻表" },
            modifier = Modifier.width(196.dp),
        )
        LiquidGlassButton(
            "番剧筛选",
            openDiscover,
            style = LiquidGlassButtonStyle.Accent,
            leadingIcon = { Icon(IrisIcons.Filter, null, Modifier.size(13.dp)) },
            compact = true,
        )
    }
}

private fun LazyListScope.animeWeekOverview(calendar: Map<Int, JsonObject>, todayIdx: Int, loading: Boolean, open: (JsonObject) -> Unit) {
    if (loading && calendar.values.none { it.items("items").isNotEmpty() }) {
        item("skel-week-schedule", "skeleton") { IrisSkeletonCardRows(4, 74.dp) }
        return
    }
    (1..7).forEach { dayNum ->
        val dayItems = calendar[dayNum]?.items("items").orEmpty().distinctBy { it.mobileKey() }
        item("week-head-$dayNum", "heading") {
            IrisSectionHeader(
                "${weekdays[dayNum - 1]} · ${dayItems.size}部",
                subtitle = if (dayNum - 1 == todayIdx) "今日更新" else null,
            )
        }
        if (dayItems.isNotEmpty()) {
            item("week-rail-$dayNum", "rail") { MobileCatalogRail(dayItems, ranked = false, showRating = true, open = open) }
        } else if (loading) {
            item("skel-week-$dayNum", "skeleton") { IrisSkeletonCardRows(4, 74.dp) }
        } else {
            item("week-empty-$dayNum", "status") {
                Text("当日暂无放送", style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textMuted)
            }
        }
    }
}

private fun LazyListScope.animeDayTimeline(
    activeIdx: Int,
    todayIdx: Int,
    scheduled: List<JsonObject>,
    loading: Boolean,
    open: (JsonObject) -> Unit,
    find: (String) -> Unit,
) {
    item("timeline-head", "heading") {
        IrisSectionHeader(
            "${weekdays[activeIdx]}${if (activeIdx == todayIdx) " · 今日更新" else ""}（${scheduled.size} 部）",
            subtitle = "按放送时刻排序",
        )
    }
    when {
        loading && scheduled.isEmpty() -> item("skel-day-schedule", "skeleton") { IrisSkeletonCardRows(4, 74.dp) }
        scheduled.isEmpty() -> item("schedule-empty", "status") { IrisEmptyState("当天暂无放送条目") }
        else -> itemsIndexed(scheduled, key = { _, it -> "tl-${it.mobileKey()}" }, contentType = { _, _ -> "timeline" }) { idx, item ->
            AnimeTimelineRow(item, isFirst = idx == 0, open = { open(item) }, find = { find(item.displayName()) })
        }
    }
}

@Composable
private fun AnimeCalendarStrip(
    days: Map<Int, JsonObject>,
    todayIdx: Int,
    dates: List<Int>,
    activeDay: Int,
    weekMode: Boolean,
    onSelectDay: (Int) -> Unit,
) {
    val motion = IrisTheme.motion
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            weekdays.forEachIndexed { index, label ->
                val dayNum = index + 1
                val isToday = index == todayIdx
                val isActive = !weekMode && dayNum == activeDay
                val count = (days[dayNum]?.items("items")?.size ?: 0).coerceAtMost(3)
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed && !motion.reduced) 0.90f else 1f, motion.springOrFast(), label = "cal cell")
                val bgColor = if (isActive) IrisTheme.accent.solid else Color.Transparent
                val lblColor = when {
                    isActive -> IrisTheme.tokens.accentInverseInk
                    isToday -> IrisTheme.accent.fg
                    else -> IrisTheme.tokens.textSecondary
                }
                val numColor = when {
                    isActive -> IrisTheme.tokens.accentInverseInk
                    isToday -> IrisTheme.accent.fg
                    else -> IrisTheme.tokens.textPrimary
                }
                val dotColor = if (isActive) IrisTheme.tokens.accentInverseInk.copy(alpha = 0.92f) else IrisTheme.accent.solid.copy(alpha = 0.72f)
                Column(
                    Modifier.weight(1f)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgColor, RoundedCornerShape(14.dp))
                        .clickable(interaction, indication = null) { onSelectDay(dayNum) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(if (isToday) "今日" else label, color = lblColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(dates[index].toString(), color = numColor, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Row(Modifier.height(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(count) { Box(Modifier.size(4.5.dp).background(dotColor, CircleShape)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeTimelineRow(item: JsonObject, isFirst: Boolean, open: () -> Unit, find: () -> Unit) {
    val airTime = item.text("airTime", item.text("airDate")).replace(" JST", "").ifBlank { "23:00" }
    val airedEp = item.number("airedEpisodes").takeIf { it > 0 }
    val ratingText = item.formattedRating()?.let { "★ $it" } ?: "暂无评分"
    val rankText = item.number("rank").takeIf { it > 0 }?.let { " · #$it" }.orEmpty()
    val studioText = item.text("studio").takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
    val statusText = item.text("statusLabel").ifBlank { item.text("airDate") }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(58.dp).fillMaxHeight()) {
            Text(
                airTime,
                Modifier.align(Alignment.TopStart).width(40.dp).padding(top = 14.dp),
                color = IrisTheme.accent.fg,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
            Box(
                Modifier.align(Alignment.TopEnd)
                    .padding(end = 9.dp, top = if (isFirst) 18.dp else 0.dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            0f to IrisTheme.accent.solid.copy(alpha = 0.55f),
                            0.75f to IrisTheme.accent.rim.copy(alpha = 0.45f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 13.dp, end = 1.dp).size(18.dp)
                    .background(IrisTheme.accent.tint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(10.dp).background(IrisTheme.accent.solid, CircleShape))
            }
        }
        Box(Modifier.weight(1f).padding(bottom = 12.dp)) {
            LiquidGlassSurface(Modifier.fillMaxWidth().clickable(onClick = open), RoundedCornerShape(18.dp), LiquidGlassTier.SLAB) {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(104.dp)) {
                        IrisMediaPoster(
                            model = item.backdrop() ?: item.poster(),
                            contentDescription = item.displayName(),
                            modifier = Modifier.fillMaxWidth(),
                            aspectRatio = 16f / 9f,
                            cornerRadius = 12.dp,
                            fallbackTitle = item.displayName().take(4),
                        )
                        if (airedEp != null) {
                            Box(
                                Modifier.align(Alignment.TopStart).padding(5.dp).clip(CircleShape)
                                    .background(Color(0xB809090C)).padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text("EP ${airedEp.toString().padStart(2, '0')}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.displayName(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = IrisTheme.tokens.textPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$ratingText$rankText$studioText", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                            color = IrisTheme.accent.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (statusText.isNotBlank()) {
                            Text(statusText, fontSize = 11.5.sp, color = IrisTheme.tokens.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    LiquidGlassButton("搜源", find, style = LiquidGlassButtonStyle.Accent, compact = true)
                }
            }
        }
    }
}

@Composable
internal fun MobileAnimeDiscoverScreen(model: IrisAppViewModel, open: (JsonObject) -> Unit) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val currentYear = remember { Calendar.getInstance(TimeZone.getTimeZone("Asia/Tokyo")).get(Calendar.YEAR) }
    var tag by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var season by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("rank") }
    var visibleLimit by rememberSaveable { mutableIntStateOf(15) }

    fun applyBrowse(nextTag: String = tag, nextYear: String = year, nextSeason: String = season, nextSort: String = sort) {
        visibleLimit = 15
        mobileAnimeBrowseDirty = true
        model.catalog.browseAnime(nextTag, nextYear.toIntOrNull(), nextSeason.ifBlank { null }, nextSort)
    }

    val tags = remember {
        listOf("" to "全部题材", "原创" to "原创", "日常" to "日常", "奇幻" to "奇幻", "恋爱" to "恋爱",
            "科幻" to "科幻", "悬疑" to "悬疑", "校园" to "校园", "音乐" to "音乐", "治愈" to "治愈")
    }
    val years = remember(currentYear) { listOf("" to "全部年份") + (currentYear downTo currentYear - 5).map { "$it" to "$it" } }
    val seasons = remember { listOf("" to "全部季度", "winter" to "冬季", "spring" to "春季", "summer" to "夏季", "autumn" to "秋季") }
    val sorts = remember { listOf("rank" to "排名", "score" to "评分", "date" to "最新") }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = mobileGridColumns(LocalMobileTablet.current, maxWidth.value)
        val items = remember(state.anime) { state.anime.distinctBy { it.mobileKey() } }
        val shown = items.take(visibleLimit)
        val loading = state.loadingAnimeBrowse || state.loadingAnime
        MobileList(refreshing = loading && shown.isNotEmpty(), onRefresh = { applyBrowse() }) {
            item("anime-disc-filters", "slab") {
                LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(tags, key = { it.first }) { (value, label) ->
                                LiquidGlassButton(label, { tag = value; applyBrowse(nextTag = value) }, selected = value == tag, compact = true)
                            }
                            item("a-reset") {
                                LiquidGlassButton("重置", {
                                    tag = ""; year = ""; season = ""; sort = "rank"
                                    applyBrowse(nextTag = "", nextYear = "", nextSeason = "", nextSort = "rank")
                                }, compact = true)
                            }
                        }
                        MobileFilterPillRow(years, year) { year = it; applyBrowse(nextYear = it) }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { "s-${it.first}" }) { (value, label) ->
                                LiquidGlassButton(label, { season = value; applyBrowse(nextSeason = value) }, selected = value == season, compact = true)
                            }
                            items(sorts, key = { "o-${it.first}" }) { (value, label) ->
                                LiquidGlassButton(label, { sort = value; applyBrowse(nextSort = value) }, selected = value == sort, compact = true)
                            }
                        }
                    }
                }
            }
            item("anime-disc-head", "heading") {
                IrisSectionHeader("匹配番剧（${items.size}）", subtitle = if (loading) "正在筛选加载…" else null)
            }
            if (loading && shown.isNotEmpty()) {
                item("anime-disc-loading-banner", "status") { IrisStatusBanner("正在更新筛选结果…") }
            }
            when {
                shown.isNotEmpty() -> mobilePosterRows(shown, columns, "anime-discover", open)
                loading -> mobilePosterSkeletonRows(columns, "anime-discover")
                else -> item("anime-disc-empty", "status") {
                    IrisEmptyState("当前组合暂无匹配番剧", description = "点击上方「重置」查看全部。")
                }
            }
            if (visibleLimit < items.size) {
                item("anime-disc-more", "actions") {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                        LiquidGlassButton("加载更多", { visibleLimit += 15 }, compact = true)
                    }
                }
            }
        }
    }
}

private fun animeWeekDates(): Pair<Int, List<Int>> {
    val date = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tokyo"))
    val today = (date.get(Calendar.DAY_OF_WEEK) + 5) % 7
    date.add(Calendar.DATE, -today)
    return today to List(7) { date.get(Calendar.DAY_OF_MONTH).also { date.add(Calendar.DATE, 1) } }
}
