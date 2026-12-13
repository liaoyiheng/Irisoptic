package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.serialization.json.JsonObject
import java.util.Calendar

private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
internal fun TvDramaAnimeScreen(
    model: IrisAppViewModel,
    section: IrisSection,
    detail: (JsonObject) -> Unit,
    findSource: (String) -> Unit,
    openDiscover: (String) -> Unit,
    resume: (JsonObject) -> Unit,
    openSettings: () -> Unit,
) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val drama = section == IrisSection.DRAMA
    val records = if (drama) library.dramaContinue else library.animeContinue

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = if (drama) maxHeight * 0.77f else 336.dp.coerceAtMost(maxHeight * 0.82f)
        TvColumn(Modifier.fillMaxSize()) {
            if (drama) {
                if (state.tmdbKeyMissing) {
                    TvTmdbOnboarding(openSettings, { findSource("") })
                } else {
                    val dramaPending = state.drama.isEmpty() && state.loadingDrama
                    if (dramaPending) TvHeroSkeleton(heroHeight, 112.dp, 38.dp)
                    else TvCatalogHero(state.drama, heroHeight, model.library, library, false, records, detail, findSource, resume, openDiscover)
                    if (records.isNotEmpty()) TvContinueRail("继续观看", "按片源站点独立记录进度", records, "drama-cw", resume)
                    TvDramaShelves(state.drama, dramaPending, detail, openDiscover)
                }
            } else {
                TvAnimeHome(model.catalog, state, library, model.library, heroHeight, records, detail, findSource, openDiscover, resume)
            }
        }
    }
}

@Composable
private fun TvTmdbOnboarding(openSettings: () -> Unit, openSearch: () -> Unit) {
    val tokens = IrisTheme.tokens
    val setHandle = rememberTvFocusHandle("onboard-tmdb")
    val searchHandle = rememberTvFocusHandle("onboard-search")
    LiquidGlassSurface(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 116.dp), RoundedCornerShape(28.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("配置 TMDB 资料库", color = tokens.textPrimary, fontSize = 32.sp, fontWeight = FontWeight.Medium)
            Text("追剧片单、演职人员与分类筛选需使用你自备的 TMDB API Key（支持独立配置 API 与图片加速地址）。", color = tokens.textSecondary, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LiquidGlassButton("前往配置 TMDB Key", openSettings, setHandle.modifier, style = LiquidGlassButtonStyle.Primary,
                    leadingIcon = { Icon(IrisIcons.Settings, null, Modifier.size(18.dp)) })
                LiquidGlassButton("直接通用片源搜索", openSearch, searchHandle.modifier,
                    leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(18.dp)) })
            }
        }
    }
}

@Composable
private fun TvDramaShelves(drama: List<JsonObject>, loading: Boolean, detail: (JsonObject) -> Unit, openDiscover: (String) -> Unit) {
    val topItems = remember(drama) { drama.sortedByDescending { it.tvRatingDouble() }.take(12) }
    val onAirItems = remember(drama) { drama.drop(2).ifEmpty { drama }.take(8) }
    val reviewItems = remember(drama) { drama.sortedByDescending { it.tvRatingDouble() }.drop(2).ifEmpty { drama } }

    TvShelfHead("本周热门 TOP 榜") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("tv" to "剧集片库", "movie" to "电影片库", "doc" to "纪录片", "variety" to "综艺").forEach { (preset, label) ->
                val h = rememberTvFocusHandle("drama-q-$preset")
                LiquidGlassButton(label, { openDiscover(preset) }, h.modifier, compact = true)
            }
        }
    }
    if (loading) TvPosterRailSkeleton(160.dp)
    else TvCatalogRows(topItems, detail, "drama-top", ranked = true, horizontalPadding = 56.dp)

    TvShelfHead("正在热播与院线新片", "TMDB On The Air · Now Playing（16:9 剧照流）")
    if (loading) TvWideGridSkeleton(4, modifier = Modifier.padding(horizontal = 56.dp))
    else TvWideWorkRail(onAirItems, "drama-onair", isAnime = false, detail = detail)

    TvShelfHead("口碑高分推荐", "高分精选 · 含缺资料容错")
    if (loading) TvPosterRailSkeleton(160.dp)
    else TvCatalogRows(reviewItems, detail, "drama-reviews", ranked = false, horizontalPadding = 56.dp)
}

@Composable
private fun TvAnimeHome(
    presenter: CatalogPresenter,
    state: CatalogState,
    library: LibraryState,
    libraryPresenter: LibraryPresenter,
    heroHeight: Dp,
    records: List<JsonObject>,
    detail: (JsonObject) -> Unit,
    findSource: (String) -> Unit,
    openDiscover: (String) -> Unit,
    resume: (JsonObject) -> Unit,
) {
    var weekMode by rememberSaveable { mutableStateOf(false) }
    val calendarMap = remember(state.calendar) { state.calendar.associateBy { it.number("weekday", it.number("id")).toInt() } }
    val todayWeekday = remember { ((Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1 }
    val dayItems = remember(calendarMap, state.weekday) {
        calendarMap[state.weekday]?.items("items").orEmpty().sortedBy { it.text("airTime", it.text("airDate")) }
    }
    val calendarPending = state.loadingCalendar || state.loadingAnime
    val animePending = state.loadingAnimeBrowse || state.loadingAnime
    val heroPool = dayItems.ifEmpty { state.anime }
    if (heroPool.isEmpty() && (calendarPending || animePending)) TvHeroSkeleton(heroHeight, 96.dp, 18.dp)
    else TvCatalogHero(heroPool, heroHeight, libraryPresenter, library, isAnime = true, open = detail, find = findSource)

    Row(Modifier.fillMaxWidth().padding(horizontal = 56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        LiquidGlassSurface(shape = CircleShape, tier = LiquidGlassTier.GLASS) {
            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                weekdays.forEachIndexed { idx, label ->
                    val weekday = idx + 1
                    val cnt = calendarMap[weekday]?.items("items")?.size ?: 0
                    val isToday = weekday == todayWeekday
                    val selected = state.weekday == weekday && !weekMode
                    val handle = rememberTvFocusHandle("anime-day-$weekday", railId = "anime-weekdays")
                    val focused by handle.focus
                    TvFocusDwell(focused, selected, 80) { presenter.chooseWeekday(weekday); weekMode = false }
                    LiquidGlassButton(
                        "$label${if (isToday) "·今日" else ""}${if (cnt == 0 && calendarPending) "" else " $cnt"}",
                        { presenter.chooseWeekday(weekday); weekMode = false },
                        handle.modifier,
                        style = LiquidGlassButtonStyle.Ghost,
                        selected = selected,
                        compact = true,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val dayBtn = rememberTvFocusHandle("anime-mode-day")
            val weekBtn = rememberTvFocusHandle("anime-mode-week")
            val browseBtn = rememberTvFocusHandle("anime-open-browse")
            LiquidGlassButton("按日时刻表", { weekMode = false }, dayBtn.modifier, selected = !weekMode, compact = true)
            LiquidGlassButton("一周总览", { weekMode = true }, weekBtn.modifier, selected = weekMode, compact = true)
            LiquidGlassButton("全部番剧筛选", { openDiscover("anime") }, browseBtn.modifier,
                leadingIcon = { Icon(IrisIcons.Filter, null, Modifier.size(15.dp)) }, compact = true)
        }
    }

    if (!weekMode) {
        val dayLabel = weekdays[(state.weekday - 1).coerceIn(0, 6)]
        val dayPending = dayItems.isEmpty() && calendarPending
        TvShelfHead("${dayLabel}放送时刻表", if (dayPending) null else "Bangumi /calendar · 共 ${dayItems.size} 部动画更新（左右移动星期即时切换）")
        if (dayPending) TvWideGridSkeleton(4, modifier = Modifier.padding(horizontal = 56.dp))
        else TvWideWorkRail(dayItems, "anime-day-rail", isAnime = true, detail = detail)
    } else {
        Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (1..7).forEach { weekday ->
                TvAnimeWeekRow(weekdays[weekday - 1], weekday == todayWeekday, calendarMap[weekday]?.items("items").orEmpty(), calendarPending, weekday, detail)
            }
        }
    }
    if (records.isNotEmpty()) TvContinueRail("追番继续观看", "本地观看进度", records, "anime-cw", resume)
    val topAnime = remember(state.anime) {
        state.anime.sortedWith(compareBy<JsonObject> { it.number("rank").let { r -> if (r <= 0L) Long.MAX_VALUE else r } }
            .thenByDescending { it.tvRatingDouble() })
    }
    TvShelfHead("Bangumi 当季高分榜 TOP", "按站内 Rank 与评分排序")
    if (topAnime.isEmpty() && animePending) TvPosterRailSkeleton(160.dp)
    else TvCatalogRows(topAnime, detail, "anime-top", ranked = true, horizontalPadding = 56.dp)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvAnimeWeekRow(label: String, isToday: Boolean, items: List<JsonObject>, loading: Boolean, weekday: Int, detail: (JsonObject) -> Unit) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.GLASS, accentTint = if (isToday) accent.tint else null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(120.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("$label${if (isToday) " · 今日" else ""}", color = if (isToday) accent.fg else tokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (items.isNotEmpty() || !loading) Text("${items.size} 部放送", color = tokens.textMuted, fontSize = 12.sp)
            }
            if (items.isEmpty()) {
                if (loading) TvWideGridSkeleton(4, modifier = Modifier.weight(1f))
                else Text("当日暂无放送", color = tokens.textMuted, fontSize = 14.sp)
            } else {
                val railId = "week-$weekday"
                val listState = rememberLazyListState()
                LazyRow(Modifier.weight(1f).focusRestorer(), state = listState, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(items, key = { idx, item -> "$railId-$idx-${item.catalogId()}" }) { idx, item ->
                        val handle = rememberTvFocusHandle("wk-$weekday-$idx", item.tvBackdrop(), railId = railId)
                        val focused by handle.focus
                        TvCenterRail(listState, idx, focused)
                        val bg = if (focused) tokens.focusBg else tokens.cardBg
                        val titleInk = if (focused) tokens.focusInk else tokens.textPrimary
                        val subInk = if (focused) tokens.focusInk.copy(alpha = 0.72f) else tokens.textMuted
                        Row(
                            handle.modifier.tvHorizontalLock(idx, items.lastIndex).width(264.dp)
                                .graphicsLayer { val s = if (focused) 1.05f else 1f; scaleX = s; scaleY = s }
                                .clip(RoundedCornerShape(16.dp)).background(bg)
                                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { detail(item) }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IrisMediaPoster(item.text("posterUrl", item.text("imageUrl")), null, Modifier.size(72.dp, 52.dp), aspectRatio = 0f, cornerRadius = 10.dp, fallbackTitle = item.tvName())
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.tvName(), color = titleInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = listOfNotNull(item.text("airTime").ifBlank { null }, item.tvFormattedRating()?.let { "★ $it" }).joinToString(" · ")
                                if (sub.isNotBlank()) Text(sub, color = subInk, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvCatalogRows(items: List<JsonObject>, open: (JsonObject) -> Unit, group: String = "catalog", ranked: Boolean = false, horizontalPadding: Dp = 14.dp) {
    val entries = remember(items) { items.distinctBy { it.catalogId() } }
    val remembered = LocalTvFocus.current?.pending
    val offset = entries.indexOfFirst { group to it.catalogId() == remembered }.coerceAtLeast(0)
    val state = rememberLazyListState(offset)
    LazyRow(Modifier.focusRestorer(), state = state, contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(entries, key = { _, item -> item.catalogId().joinToString("/") }) { index, item ->
            var focused by remember { mutableStateOf(false) }
            TvCenterRail(state, index, focused)
            TvCatalogAction(item, open, group, if (ranked && index < 6) index + 1 else null, { focused = it }, Modifier.tvHorizontalLock(index, entries.lastIndex), railId = group)
        }
    }
}

@Composable
internal fun TvCatalogAction(
    item: JsonObject,
    open: (JsonObject) -> Unit,
    group: String = "catalog",
    rank: Int? = null,
    onFocus: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    railId: String? = null,
) {
    val metadata = item.text("creditRole", item.tvYearLabel().ifBlank { item.text("date") })
    val ratingStr = item.tvFormattedRating()
    val subtitle = listOfNotNull(
        metadata.takeIf(String::isNotBlank),
        item.text("category").takeIf(String::isNotBlank),
        ratingStr?.let { "★ $it" },
    ).joinToString(" · ")
    TvPosterCard(
        title = item.tvName(),
        subtitle = subtitle,
        imageUrl = item.text("posterUrl", item.text("imageUrl")).ifBlank { null },
        id = group to item.catalogId(),
        onClick = { open(item) },
        modifier = modifier,
        rank = rank,
        rating = item.tvRatingDouble().takeIf { it > 0.0 },
        badge = item.text("certification").ifBlank { null },
        railId = railId,
        onFocus = onFocus,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvContinueRail(title: String, subtitle: String, records: List<JsonObject>, railId: String, resume: (JsonObject) -> Unit) {
    val entries = remember(records) { records.distinctBy { it.mediaKey() } }
    val directory = LocalContext.current.filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY)
    TvShelfHead(title, subtitle)
    val rowState = rememberLazyListState()
    LazyRow(Modifier.focusRestorer(), state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(entries, key = { _, item -> item.mediaKey().toString() }) { index, item ->
            var focused by remember { mutableStateOf(false) }
            TvCenterRail(rowState, index, focused)
            val thumb = item.text("thumbRef").takeIf { it.matches(Regex("[0-9a-f]{64}\\.jpg")) }?.let(directory::resolve)?.takeIf { it.isFile }?.absolutePath
            val imageUrl = thumb ?: item.text("posterUrl", item.text("sourcePosterUrl", item.text("backdropUrl"))).ifBlank { null }
            val duration = item.number("durationMs")
            val pos = item.number("positionMs")
            val progress = if (duration > 0L) (pos.toFloat() / duration).coerceIn(0.04f, 1f) else null
            val sub = listOf(item.text("episodeName"), "${tvTime(pos)} / ${tvTime(duration)}", item.text("siteName", item.mediaKey().siteKey)).filter(String::isNotBlank).joinToString(" · ")
            TvWideCard(
                title = item.tvName(),
                subtitle = sub,
                imageUrl = imageUrl,
                id = railId to item.mediaKey(),
                onClick = { resume(item) },
                modifier = Modifier.tvHorizontalLock(index, entries.lastIndex),
                width = 316.dp,
                progress = progress,
                railId = railId,
                onFocus = { focused = it },
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvWideWorkRail(items: List<JsonObject>, railId: String, isAnime: Boolean, detail: (JsonObject) -> Unit) {
    val entries = remember(items) { items.distinctBy { it.catalogId() } }
    if (entries.isEmpty()) return
    val rowState = rememberLazyListState()
    LazyRow(Modifier.focusRestorer(), state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(entries, key = { _, item -> item.catalogId().joinToString("/") }) { index, item ->
            var focused by remember { mutableStateOf(false) }
            TvCenterRail(rowState, index, focused)
            val badgeTL = if (isAnime) item.text("airTime").replace(Regex("\\s*JST", RegexOption.IGNORE_CASE), "").ifBlank { null }
            else item.text("certification").ifBlank { item.text("category").ifBlank { null } }
            val badgeTR = if (isAnime) item.number("rank").takeIf { it > 0L }?.let { "Rank #$it" }
            else item.tvFormattedRating()?.let { "★ $it" }
            val subtitle = if (isAnime) {
                val aired = item.number("airedEpisodes")
                val total = item.number("totalEpisodes")
                val doing = fmtCount(item.child("collection").number("doing", item.number("doing")))
                listOfNotNull(if (aired > 0L) "更新至 第 $aired${if (total > 0L) " / $total" else ""} 话" else item.text("statusLabel").ifBlank { null },
                    doing.takeIf(String::isNotBlank)?.let { "${it}人在看" }).joinToString(" · ")
            } else {
                listOfNotNull(item.tvYearLabel().ifBlank { null }, item.tvStringArray("genreLabels").ifEmpty { item.tvStringArray("genres") }.take(3).joinToString(" / ").ifBlank { null }).joinToString(" · ")
            }
            TvWideCard(
                title = item.tvName(),
                subtitle = subtitle,
                imageUrl = item.tvBackdrop(),
                id = railId to item.catalogId(),
                onClick = { detail(item) },
                modifier = Modifier.tvHorizontalLock(index, entries.lastIndex),
                width = 316.dp,
                topLeftBadge = badgeTL,
                topRightBadge = badgeTR,
                railId = railId,
                onFocus = { focused = it },
            )
        }
    }
}

@Composable
internal fun TvShelfHead(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp, 18.dp).background(IrisTheme.accent.solid, CircleShape))
            Text(title, color = IrisTheme.tokens.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = IrisTheme.tokens.textMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.tvHorizontalLock(index: Int, lastIndex: Int): Modifier = focusProperties {
    if (index == 0) left = FocusRequester.Cancel
    if (index == lastIndex) right = FocusRequester.Cancel
}
