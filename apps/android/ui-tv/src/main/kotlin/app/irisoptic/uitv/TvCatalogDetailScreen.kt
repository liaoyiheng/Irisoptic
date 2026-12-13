package app.irisoptic.uitv

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun TvCatalogDetail(
    model: IrisAppViewModel,
    open: (JsonObject) -> Unit,
    findSource: (String) -> Unit,
    isPersonPage: Boolean = false,
    key: JsonObject? = null,
) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val back = { backDispatcher?.onBackPressed() ?: Unit }

    TvColumn(Modifier.fillMaxSize()) {
        val matchesRoute = key == null || state.detailKey == key
        val routeState = if (matchesRoute) state else state.copy(
            detail = null,
            detailSeed = null,
            detailError = null,
            loadingDetail = true,
            loadingDetailSections = emptySet(),
        )
        val err = routeState.detailError
        if (routeState.detail == null && err != null && !routeState.loadingDetail) {
            IrisErrorRetryCard(
                message = err.message,
                retryLabel = if (key != null) "重试读取" else "返回上一页",
                onRetry = { if (key != null) model.catalog.openDetail(key, force = true) else back() },
                modifier = Modifier.padding(108.dp, 56.dp),
            )
            return@TvColumn
        }
        if (routeState.detail == null && routeState.detailSeed == null && !routeState.loadingDetail) return@TvColumn

        val detail = routeState.detail ?: obj()
        val seed = routeState.detailSeed ?: key ?: obj()
        val person = detail.child("person").takeIf(JsonObject::isNotEmpty)
            ?: seed.takeIf { isPersonPage || it.catalogKey().text("kind") in setOf("person", "character") }
        val resolvedItem = detail.child("item").takeIf(JsonObject::isNotEmpty) ?: person ?: seed
        val catalogKey = key?.takeIf(JsonObject::isNotEmpty) ?: resolvedItem.catalogKey()
        val knownFields = resolvedItem.filterValues { value -> value != JsonNull && (value !is JsonPrimitive || value.content.isNotBlank()) }
        val item = JsonObject(seed + knownFields).with("key" to catalogKey)
        val isPerson = isPersonPage || catalogKey.text("kind") in setOf("person", "character")
        val isBangumi = catalogKey.text("provider") == "bangumi"
        val favorite = library.catalogFavorites.any { it.catalogKey() == catalogKey }

        key(catalogKey.toString()) {
            if (isPerson) {
                TvPersonDetail(item, person ?: detail, detail, routeState, isBangumi, back, open)
            } else {
                TvWorkDetail(item, detail, routeState, isBangumi, favorite, findSource, { model.library.setCatalogFavorite(item, !favorite) }, back, open)
            }
            if (err != null && !routeState.loadingDetail) {
                IrisErrorRetryCard(
                    message = err.message,
                    retryLabel = "重试读取",
                    onRetry = { if (key != null) model.catalog.openDetail(key, force = true) else model.catalog.retryDetail() },
                    modifier = Modifier.padding(horizontal = 56.dp),
                )
            }
            detail.items("partialErrors").forEach { partialErr ->
                partialErr.child("error").text("message").takeIf(String::isNotBlank)?.let {
                    IrisStatusBanner(it, Modifier.padding(horizontal = 56.dp), IrisStatusTone.Warning)
                }
            }
        }
    }
}

@Composable
private fun TvPersonDetail(item: JsonObject, person: JsonObject, detail: JsonObject, state: CatalogState, isBangumi: Boolean, back: () -> Unit, open: (JsonObject) -> Unit) {
    val tokens = IrisTheme.tokens
    val backHandle = rememberTvFocusHandle("person-back")
    val avatar = person.text("imageUrl").ifBlank { item.text("imageUrl", item.text("posterUrl", detail.tvBackdrop().orEmpty())) }.ifBlank { null }
    val setAmbient = LocalTvAmbient.current
    LaunchedEffect(avatar) { setAmbient(avatar) }
    val works = (detail.items("appearances") + detail.items("subjects") + detail.items("related"))
        .map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }.distinctBy { it.catalogId() }

    Column(Modifier.fillMaxWidth().padding(top = 108.dp, start = 56.dp, end = 56.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.Bottom) {
            IrisMediaPoster(avatar, item.tvName(), Modifier.size(164.dp), aspectRatio = 1f, cornerRadius = 82.dp, fallbackTitle = item.tvName())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isBangumi) "BANGUMI PERSON / CV" else "TMDB PERSON PROFILE", color = tokens.accentFor(IrisTheme.realm).fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                Text(item.tvName(), color = tokens.textPrimary, fontSize = 42.sp, fontWeight = FontWeight.Medium)
                val sub = listOf(item.text("originalName", item.text("originalTitle")), detail.text("role", item.text("role")), detail.text("birthPlace", item.text("birthPlace")))
                    .filter(String::isNotBlank).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, color = tokens.textMuted, fontSize = 16.sp)
                val biography = person.text("biography").ifBlank { detail.text("overview", item.text("description")) }
                when {
                    biography.isNotBlank() -> Text(biography, color = tokens.textSecondary, fontSize = 15.sp, lineHeight = 24.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    state.loadingDetail -> IrisSkeletonLines(3)
                    state.detailError == null -> Text("暂无人物简介", color = tokens.textSecondary, fontSize = 15.sp)
                }
                LiquidGlassButton("返回原作品", back, backHandle.modifier, leadingIcon = { Icon(IrisIcons.Back, null, Modifier.size(17.dp)) })
            }
        }
        if (works.isNotEmpty()) {
            IrisSectionHeader("参演与关联作品", "${works.size} 部")
            TvPosterGrid(works, "person-works", open) {}
        } else if (state.loadingDetail || "subjects" in state.loadingDetailSections) {
            TvDetailPosterSkeleton("参演与关联作品", horizontalPadding = 0.dp)
        }
    }
    TvDetailPeopleRails(detail, state, open, personPage = true)
}

@Composable
private fun TvWorkDetail(
    item: JsonObject,
    detail: JsonObject,
    state: CatalogState,
    isBangumi: Boolean,
    favorite: Boolean,
    findSource: (String) -> Unit,
    toggleFavorite: () -> Unit,
    back: () -> Unit,
    open: (JsonObject) -> Unit,
) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val title = item.tvName()
    val artwork = detail.tvBackdrop() ?: item.tvBackdrop()
    val posterUrl = item.text("posterUrl").ifBlank { item.text("imageUrl", artwork.orEmpty()) }
    val originalTitle = item.text("originalTitle", item.text("originalName"))
    val stills = remember(detail, artwork) { detail.buildStillEntries(artwork) }
    var lightboxIdx by remember { mutableIntStateOf(-1) }
    val posterHandle = rememberTvFocusHandle("detail-poster", artwork)
    val posterFocused by posterHandle.focus

    val setAmbient = LocalTvAmbient.current
    LaunchedEffect(artwork) { setAmbient(artwork) }

    Column(Modifier.fillMaxWidth().padding(top = 108.dp, start = 56.dp, end = 56.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.Bottom) {
            Box(
                posterHandle.modifier.width(236.dp)
                    .graphicsLayer { val s = if (posterFocused) 1.045f else 1f; scaleX = s; scaleY = s }
                    .then(if (posterFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(18.dp)) else Modifier)
                    .clickable(remember { MutableInteractionSource() }, null, enabled = posterUrl.isNotBlank() || stills.isNotEmpty(), role = Role.Button) { lightboxIdx = 0 },
            ) {
                IrisMediaPoster(posterUrl.ifBlank { null }, title, Modifier.fillMaxWidth(), aspectRatio = 2f / 3f, cornerRadius = 18.dp, fallbackTitle = title)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isBangumi) "BANGUMI 元数据档案 · 不含播放源" else "TMDB 元数据档案 · 不含播放源",
                    color = accent.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                Text(title, color = tokens.textPrimary, fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                originalTitle.takeIf { it.isNotBlank() && it != title }?.let { Text(it, color = tokens.textMuted, fontSize = 16.sp) }
                val meta = listOfNotNull(
                    item.tvFormattedRating()?.let { "★ $it" },
                    fmtCount(item.number("voteCount")).takeIf(String::isNotBlank)?.let { "(${it}人评)" },
                    detail.number("rank", item.number("rank")).takeIf { it > 0L }?.let { "Rank #$it" },
                    item.text("certification").ifBlank { null },
                    detail.text("airDate", item.text("airDate")).take(4).ifBlank { item.tvYearLabel() }.ifBlank { null },
                    item.text("statusLabel").ifBlank { null },
                ).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = accent.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                detail.text("tagline", item.text("tagline")).takeIf(String::isNotBlank)?.let { Text("「$it」", color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                val overview = detail.text("overview").ifBlank { item.text("overview", item.text("description")) }
                when {
                    overview.isNotBlank() -> Text(overview, color = tokens.textSecondary, fontSize = 15.sp, lineHeight = 24.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    state.loadingDetail -> IrisSkeletonLines(3)
                    state.detailError == null -> Text("该作品暂无官方中文简介，仍可收藏作品或带作品名称前往全站搜索片源观看。",
                        color = tokens.textSecondary, fontSize = 15.sp, lineHeight = 24.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                val genres = detail.tvStringArray("genres").ifEmpty { item.tvStringArray("genreLabels") }.take(6)
                if (genres.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    genres.forEach { g ->
                        Box(Modifier.clip(CircleShape).background(tokens.infoBg).padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Text(g, color = tokens.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
                TvWorkActionRow(title, originalTitle, favorite, findSource, toggleFavorite, back)
            }
        }
        if (!state.loadingDetail) TvDetailFactsGrid(item, detail, isBangumi)
        else if (isBangumi) IrisSkeletonLines(3)
    }

    if (stills.isNotEmpty()) TvDetailStillsRail(stills) { lightboxIdx = it }
    else if (isBangumi && state.loadingDetail) TvWideGridSkeleton(4)
    val episodes = detail.items("episodes").filter { it.number("epType", -1) in 0L..1L }
    if (episodes.isNotEmpty()) TvDetailChaptersRail(episodes, title, findSource)
    else if (isBangumi && (state.loadingDetail || "episodes" in state.loadingDetailSections)) TvDetailChaptersSkeleton()
    TvDetailPeopleRails(detail, state, open)
    val related = (detail.items("relatedSubjects") + detail.items("related") + detail.items("recommendations") + detail.items("similar") + detail.items("collections"))
        .map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }.filter { it.catalogKey().text("id").isNotBlank() }
    if (related.isNotEmpty()) {
        TvShelfHead("相似与关联推荐")
        TvCatalogRows(related, open, "detail-related", horizontalPadding = 56.dp)
    } else if (state.loadingDetail || "related" in state.loadingDetailSections) {
        TvDetailPosterSkeleton("关联推荐")
    }
    if (lightboxIdx >= 0) {
        val urls = stills.map { it.imageUrl }.ifEmpty { listOfNotNull(posterUrl.ifBlank { null }) }
        val trailerSet = stills.mapIndexedNotNull { i, s -> if (s.isTrailer) i else null }.toSet()
        if (urls.isNotEmpty()) TvImageLightbox(urls, lightboxIdx.coerceIn(urls.indices), title, { lightboxIdx = -1 }, trailerSet) { findSource(title) }
    }
}

@Composable
private fun TvWorkActionRow(
    title: String,
    originalTitle: String,
    favorite: Boolean,
    findSource: (String) -> Unit,
    toggleFavorite: () -> Unit,
    back: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val srcH = rememberTvFocusHandle("detail-find-source")
        val favH = rememberTvFocusHandle("detail-fav")
        val backH = rememberTvFocusHandle("detail-back")
        LiquidGlassButton("全站搜索片源", { findSource(title) }, srcH.modifier, style = LiquidGlassButtonStyle.Primary,
            leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(17.dp)) })
        originalTitle.takeIf { it.isNotBlank() && it != title }?.let { orig ->
            val origH = rememberTvFocusHandle("detail-search-orig")
            LiquidGlassButton("按原名搜源", { findSource(orig) }, origH.modifier)
        }
        LiquidGlassButton(if (favorite) "已收藏作品" else "收藏作品", toggleFavorite, favH.modifier, selected = favorite,
            leadingIcon = { Icon(if (favorite) IrisIcons.HeartFilled else IrisIcons.Heart, null, Modifier.size(17.dp)) })
        LiquidGlassButton("返回", back, backH.modifier, leadingIcon = { Icon(IrisIcons.Back, null, Modifier.size(17.dp)) })
    }
}

@Composable
private fun TvDetailFactsGrid(item: JsonObject, detail: JsonObject, isBangumi: Boolean) {
    val ratings = detail.child("ratingCounts")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (isBangumi) {
            if (ratings.isNotEmpty()) {
                val counts = (10 downTo 1).map { it to ratings.number(it.toString()) }
                val maxCnt = counts.maxOf { it.second }.coerceAtLeast(1L)
                LiquidGlassSurface(Modifier.weight(1f), RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Bangumi 评分分布", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        counts.forEach { (score, cnt) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("$score", Modifier.width(24.dp), color = IrisTheme.tokens.textMuted, fontSize = 12.sp)
                                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(IrisTheme.tokens.infoBg)) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth((cnt.toFloat() / maxCnt).coerceIn(0f, 1f)).clip(CircleShape).background(IrisTheme.accent.solid))
                                }
                                Text("$cnt", Modifier.width(44.dp), color = IrisTheme.tokens.textMuted, fontSize = 12.sp, textAlign = TextAlign.End)
                            }
                        }
                    }
                }
            }
            val col = detail.child("collection")
            val kv = buildList {
                if (col.isNotEmpty()) {
                    add("在看 / 看过 / 想看" to "${col.number("doing")} / ${col.number("collect")} / ${col.number("wish")}")
                    add("搁置 / 抛弃" to "${col.number("on_hold", col.number("onHold"))} / ${col.number("dropped")}")
                }
                detail.items("infobox").take(5).forEach { add(it.text("key") to it.text("value")) }
                if (isEmpty()) {
                    add("制作公司" to detail.text("studio", item.text("studio")).ifBlank { "—" })
                    add("放送日期" to detail.text("airDate", item.text("airDate")).ifBlank { "—" })
                    add("Bangumi 排名" to (detail.number("rank", item.number("rank")).takeIf { it > 0L }?.let { "#$it" } ?: "—"))
                }
            }
            TvKvSlab(Modifier.weight(1f), "收藏统计与制作档案（Infobox）", kv)
        } else {
            val directors = detail.items("credits").filter { it.text("role").contains("Director", true) || it.text("role").contains("导演") }
                .map { it.child("person").text("name") }.filter(String::isNotBlank).distinct().joinToString(" / ").ifBlank { "—" }
            val networks = detail.tvStringArray("networks").joinToString(" / ").ifBlank { "—" }
            val release = detail.text("airDate", item.text("airDate")).ifBlank { item.tvYearLabel().ifBlank { "—" } }
            val seasons = detail.items("seasons")
            val runtime = detail.number("runtimeMs").takeIf { it > 0L }?.let { "${it / 60_000} 分钟" } ?: "—"
            TvKvSlab(Modifier.weight(1f), "TMDB 演职与发行", listOf("导演" to directors, "播出网络 / 出品" to networks, "语言" to detail.text("language", "—")))
            TvKvSlab(Modifier.weight(1f), "TMDB 影片档案", listOf("首播 / 上映" to release, "分级" to item.text("certification").ifBlank { "未分级" },
                (if (seasons.isNotEmpty()) "分季规模" else "片长") to (if (seasons.isNotEmpty()) "共 ${seasons.size} 季" else runtime)))
        }
    }
}

@Composable
private fun TvKvSlab(modifier: Modifier, title: String, rows: List<Pair<String, String>>) {
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(modifier, RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = tokens.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(k, color = tokens.textMuted, fontSize = 14.sp)
                    Text(v, Modifier.padding(start = 16.dp), color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvDetailStillsRail(stills: List<TvStillEntry>, onOpen: (Int) -> Unit) {
    TvShelfHead("剧照与预告片", "官方剧照与先导预告元数据")
    val rowState = rememberLazyListState()
    LazyRow(Modifier.focusRestorer(), state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(stills, key = { idx, st -> "$idx-${st.imageUrl}-${st.isTrailer}" }) { idx, st ->
            var focused by remember { mutableStateOf(false) }
            TvCenterRail(rowState, idx, focused)
            TvWideCard(
                title = st.caption.ifBlank { if (st.isTrailer) "先导预告片" else "剧照 ${idx + 1}" },
                subtitle = if (st.isTrailer) "▶ 预告片" else "官方剧照",
                imageUrl = st.imageUrl,
                id = "still" to "$idx-${st.imageUrl}",
                onClick = { onOpen(idx) },
                modifier = Modifier.tvHorizontalLock(idx, stills.lastIndex),
                width = 304.dp,
                topLeftBadge = if (st.isTrailer) "▶ 预告片" else "剧照",
                topRightBadge = "按确认放大",
                railId = "detail-stills",
                onFocus = { focused = it },
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvDetailChaptersRail(episodes: List<JsonObject>, workTitle: String, findSource: (String) -> Unit) {
    var epType by rememberSaveable { mutableIntStateOf(if (episodes.any { it.number("epType") == 0L }) 0 else 1) }
    val hasSp = episodes.any { it.number("epType") == 1L }
    val visible = episodes.filter { it.number("epType") == epType.toLong() }
    TvShelfHead("放送章节（Bangumi Episodes）", if (hasSp) null else "点击章节将带作品名进入片源搜索页") {
        if (hasSp) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "本篇 EP", 1 to "特别篇 SP").forEach { (type, label) ->
                val h = rememberTvFocusHandle("detail-eptab-$type")
                LiquidGlassButton(label, { epType = type }, h.modifier, selected = epType == type, compact = true)
            }
        }
    }
    val rowState = rememberLazyListState()
    LazyRow(Modifier.focusRestorer(), state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(visible, key = { idx, ep -> "ch-$epType-$idx-${ep.text("id")}" }) { idx, ep ->
            val handle = rememberTvFocusHandle("detail-ch-$epType-$idx", railId = "detail-chapters")
            val focused by handle.focus
            TvCenterRail(rowState, idx, focused)
            val tokens = IrisTheme.tokens
            val num = ep.text("ep", ep.text("sort"))
            val head = listOfNotNull(if (epType == 1) "SP$num" else "EP ${num.padStart(2, '0')}", ep.text("airDate").takeIf(String::isNotBlank), ep.text("duration").takeIf(String::isNotBlank)).joinToString(" · ")
            LiquidGlassSurface(
                handle.modifier.tvHorizontalLock(idx, visible.lastIndex).width(248.dp)
                    .graphicsLayer { val s = if (focused) 1.05f else 1f; scaleX = s; scaleY = s }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { findSource(workTitle) },
                RoundedCornerShape(18.dp), LiquidGlassTier.GLASS, focused = focused,
            ) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(head, color = if (focused) tokens.focusInk else tokens.accentFor(IrisTheme.realm).fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(ep.text("nameCn").ifBlank { ep.text("name") }.ifBlank { "第 $num 话" }, color = if (focused) tokens.focusInk else tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvDetailPeopleRails(detail: JsonObject, state: CatalogState, open: (JsonObject) -> Unit, personPage: Boolean = false) {
    val groups = if (personPage) listOf("counterparts" to "关联人物")
        else listOf("characters" to "角色与声优", "persons" to "声优与人员", "credits" to "演职人员")
    val pending = groups.any { (field, _) -> field in state.loadingDetailSections }
    if (groups.all { (field, _) -> detail.items(field).isEmpty() } && (state.loadingDetail || pending)) {
        TvDetailAvatarSkeleton(if (personPage) "关联人物" else "演职人员与角色")
        return
    }
    groups.forEach { (field, title) ->
        key(field) { TvDetailPeopleRail(detail, field, title, field in state.loadingDetailSections, open) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvDetailPeopleRail(detail: JsonObject, field: String, title: String, loading: Boolean, open: (JsonObject) -> Unit) {
    val entries = detail.items(field).mapNotNull { entry ->
        val nested = listOf("person", "character", "item").firstNotNullOfOrNull { entry.child(it).takeIf(JsonObject::isNotEmpty) } ?: entry
        val id = nested.catalogKey().text("id")
        if (id.isBlank()) null else nested to listOf(entry.text("character"), entry.text("role", entry.text("relation"))).filter(String::isNotBlank).joinToString(" · ")
    }.distinctBy { it.first.catalogId() }
    if (entries.isEmpty()) {
        if (loading) TvDetailAvatarSkeleton(title)
        return
    }
    TvShelfHead(title, "点击肖像进入人物详情与参演作品")
    val rowState = rememberLazyListState()
    LazyRow(Modifier.focusRestorer(), state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(entries, key = { _, (person, _) -> person.catalogId().joinToString("/") }) { idx, (person, role) ->
            val handle = rememberTvFocusHandle(field to person.catalogId(), person.tvBackdrop(), railId = "detail-$field")
            val focused by handle.focus
            TvCenterRail(rowState, idx, focused)
            val tokens = IrisTheme.tokens
            Column(
                handle.modifier.tvHorizontalLock(idx, entries.lastIndex).width(156.dp)
                    .graphicsLayer { val s = if (focused) 1.07f else 1f; scaleX = s; scaleY = s }
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (focused) tokens.focusBg else Color.Transparent)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { open(person.with("role" to role.ifBlank { person.text("role") })) }
                    .padding(horizontal = 10.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IrisMediaPoster(person.text("imageUrl", person.text("posterUrl")).ifBlank { null }, person.tvName(), Modifier.size(84.dp), aspectRatio = 1f, cornerRadius = 42.dp, fallbackTitle = person.tvName())
                Text(person.tvName(), color = if (focused) tokens.focusInk else tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (role.isNotBlank()) Text(role, color = if (focused) tokens.focusInk else tokens.textMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
