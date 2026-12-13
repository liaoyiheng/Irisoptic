package app.irisoptic.uitv

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.serialization.json.JsonObject

internal val tvLivePlatforms = mapOf("bilibili" to "哔哩哔哩", "huya" to "虎牙", "douyu" to "斗鱼")

private fun platformMark(id: String) = when (id) { "bilibili" -> "B"; "huya" -> "虎"; "douyu" -> "斗"; else -> "直" }
private fun JsonObject.roomCover() = text("coverUrl", text("cover", text("screenshot")))
private fun JsonObject.roomViewers() = text("popularityLabel", text("viewerCount", text("online"))).ifBlank { "直播中" }
private fun JsonObject.roomCategory() = text("categoryName", text("areaName", "热门直播"))

internal fun formatInlineTelemetry(playback: PlaybackState): String {
    val s = playback.engine.stats
    val res = if (s.videoWidth != null && s.videoHeight != null) "${s.videoWidth}×${s.videoHeight}" else null
    val spd = s.downloadBytesPerSec?.let { if (it >= 1_048_576) "%.1f MB/s".format(it / 1_048_576.0) else "%.0f KB/s".format(it / 1024.0) }
    return listOfNotNull(playback.engine.engineKind.tvLabel(), res, playback.target.text("lineName").ifBlank { null }, spd)
        .joinToString(" · ").ifBlank { "正在连接直播流…" }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvLiveScreen(model: IrisAppViewModel, openPlatforms: () -> Unit) {
    val state by model.live.state.collectAsStateWithLifecycle()
    val playback by model.playback.state.collectAsStateWithLifecycle()
    val rooms = remember(state.rooms) { state.rooms.filter { it.roomKey().first in tvLivePlatforms }.distinctBy { it.roomKey() } }
    val main = state.room?.takeIf { it.roomKey().first in tvLivePlatforms } ?: rooms.firstOrNull()
    val otherRooms = remember(rooms, main) { rooms.filter { it.roomKey() != main?.roomKey() } }
    val shelves = remember(rooms) {
        tvLivePlatforms.mapNotNull { (id, label) ->
            val list = rooms.filter { it.roomKey().first == id }
            if (list.isEmpty()) null else Triple(id, label, list)
        }
    }
    var showQuality by remember { mutableStateOf(false) }

    TvColumn(Modifier.fillMaxSize().padding(top = 96.dp, start = 48.dp, end = 48.dp, bottom = 24.dp)) {
        TvLiveTheater(model, state, playback, main, otherRooms)
        TvLiveStatusBar(model, state, playback, main) { showQuality = true }
        TvLivePlatformBar(openPlatforms) { id -> model.live.browsePlatform(id); openPlatforms() }

        when {
            shelves.isEmpty() && (state.loadingRooms || state.connecting) -> TvWideGridSkeleton(4, rows = 2)
            shelves.isEmpty() -> IrisEmptyState("暂无可播放直播房间")
            else -> TvLivePlatformShelves(shelves, state, playback, model, openPlatforms)
        }
    }
    if (showQuality && main != null) {
        val opts = main.items("qualities")
        val initialQ: Any = opts.firstOrNull()?.let { "live-q" to it.text("id", it.text("qualityId")) } ?: "live-q-empty"
        TvDrawer("清晰度与线路", { showQuality = false }, initial = initialQ) {
            if (opts.isEmpty()) TvAction("当前房间暂无可选清晰度", id = "live-q-empty") { showQuality = false }
            opts.forEach { q ->
                val qid = q.text("id", q.text("qualityId"))
                TvAction(q.tvName(), Modifier.fillMaxWidth(), id = "live-q" to qid, enabled = qid.isNotBlank()) {
                    model.live.enterRoom(main, qid)
                    showQuality = false
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvLivePlatformShelves(
    shelves: List<Triple<String, String, List<JsonObject>>>, state: LiveState, playback: PlaybackState,
    model: IrisAppViewModel, openPlatforms: () -> Unit,
) {
    shelves.forEach { (id, label, rooms) ->
        key(id) {
            IrisSectionHeader("$label · 热门直播", actionLabel = "进入分区筛选", realm = IrisRealm.LIVE,
                onAction = { model.live.browsePlatform(id); openPlatforms() })
            val row = rememberLazyListState()
            LazyRow(
                Modifier.fillMaxWidth().focusRestorer()
                    .focusProperties { exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                state = row, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(rooms, key = { _, room -> room.roomKey().second }) { index, room ->
                    var focused by remember { mutableStateOf(false) }
                    TvCenterRail(row, index, focused)
                    TvLiveShelfCard(room, "shelf-$id" to room.roomKey(), Modifier.width(268.dp), railId = "live-$id", onFocus = { focused = it }) {
                        if (room.roomKey() == state.room?.roomKey() && playback.scene == PlaybackScene.LIVE) model.playback.setFullscreen(true)
                        else model.live.enterRoom(room)
                    }
                }
            }
        }
    }
    tvLivePlatforms.forEach { (id, label) ->
        if (id in state.loadingPlatforms && shelves.none { it.first == id }) key("pending-$id") {
            IrisSectionHeader("$label · 热门直播", realm = IrisRealm.LIVE)
            TvWideGridSkeleton(5)
        }
    }
}

@Composable
private fun TvLiveTheater(model: IrisAppViewModel, state: LiveState, playback: PlaybackState, room: JsonObject?, others: List<JsonObject>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stageHeight = (((maxWidth - 32.dp) * 0.564f) * 9f / 16f).coerceAtLeast(180.dp)
        Row(Modifier.fillMaxWidth().height(stageHeight), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvLiveSideColumn(others.take(2), "left", Modifier.weight(0.218f).fillMaxHeight(), model.live)
            TvLiveStageWindow(model, state, playback, room, Modifier.weight(0.564f).fillMaxHeight())
            TvLiveSideColumn(others.drop(2).take(2), "right", Modifier.weight(0.218f).fillMaxHeight(), model.live)
        }
    }
}

@Composable
private fun TvLiveSideColumn(rooms: List<JsonObject>, rail: String, modifier: Modifier, live: LivePresenter) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rooms.forEach { room ->
            key(room.roomKey()) { TvLiveSideCard(room, rail, Modifier.weight(1f)) { live.enterRoom(room) } }
        }
        repeat((2 - rooms.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun TvLiveSideCard(room: JsonObject, rail: String, modifier: Modifier, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle(rail to room.roomKey(), room.tvBackdrop())
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val motion = IrisTheme.motion
    val lift by animateFloatAsState(if (focused && !motion.reduced) 1f else 0f, motion.springOrFast(), label = "side lift")
    val platId = room.roomKey().first
    val shape = RoundedCornerShape(14.dp)
    val rim = remember { Brush.linearGradient(listOf(Color.White, Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.72f))) }
    Column(
        modifier.then(handle.modifier).graphicsLayer {
            val p = lift
            scaleX = 1f + 0.055f * p; scaleY = scaleX; translationY = -3.dp.toPx() * p
        }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(shape).background(Color(0xFF141519))
            .then(if (focused) Modifier.border(1.5.dp, rim, shape) else Modifier)) {
            IrisMediaPoster(room.roomCover(), room.tvName(), Modifier.matchParentSize(), aspectRatio = 0f, cornerRadius = 14.dp, fallbackTitle = room.tvName())
            TvMicroBadge(tvLivePlatforms[platId].orEmpty(), Modifier.align(Alignment.TopStart).padding(6.dp), tokens.platformColor(platId).copy(alpha = 0.88f))
            TvMicroBadge(room.roomViewers(), Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(room.tvName(), color = if (focused) IrisTheme.accent.fg else tokens.textPrimary,
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${room.text("anchorName")} · ${room.roomCategory()}", color = tokens.textMuted,
            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TvLiveStageWindow(model: IrisAppViewModel, state: LiveState, playback: PlaybackState, room: JsonObject?, modifier: Modifier) {
    val handle = rememberTvFocusHandle("live-stage-box", room?.tvBackdrop())
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val reduced = IrisTheme.motion.reduced
    val shape = RoundedCornerShape(22.dp)
    val rim = remember { Brush.linearGradient(listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.24f))) }
    val platId = room?.roomKey()?.first.orEmpty()
    val platName = tvLivePlatforms[platId].orEmpty()
    Box(
        modifier.then(handle.modifier).graphicsLayer {
            val s = if (focused && !reduced) 1.016f else 1f
            scaleX = s; scaleY = s
        }.clip(shape).background(Color(0xFF050507))
            .then(if (focused) Modifier.border(2.dp, rim, shape) else Modifier)
            .clickable(remember { MutableInteractionSource() }, null, enabled = room != null || playback.scene == PlaybackScene.LIVE, role = Role.Button) {
                if (playback.scene == PlaybackScene.LIVE) model.playback.setFullscreen(true)
                else if (room != null) model.live.enterRoom(room)
            },
    ) {
        if (playback.scene == PlaybackScene.LIVE) TvInlinePlayer(model, Modifier.matchParentSize())
        else if (room != null) IrisMediaPoster(room.roomCover(), room.tvName(), Modifier.matchParentSize(), aspectRatio = 0f, cornerRadius = 22.dp, fallbackTitle = room.tvName())
        else if (state.loadingRooms || state.connecting) IrisSkeletonBox(Modifier.matchParentSize(), 22.dp)
        else Text("暂无可播放直播", Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.72f))

        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.clip(CircleShape).background(Color(0xAD08080C)).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                TvLiveIndicator()
                Text(if (room != null) "$platName · ${room.roomCategory()}" else "直播预览", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            if (room != null) TvMicroBadge(room.roomViewers())
        }
        state.error?.let { err ->
            LiquidGlassSurface(Modifier.align(Alignment.Center).padding(20.dp), tier = LiquidGlassTier.SLAB, forceDark = true) {
                Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("房间播放中断", color = tokens.error, fontWeight = FontWeight.SemiBold)
                    Text(err.message, color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (room != null) {
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xC8060609))))
                    .padding(start = 18.dp, end = 64.dp, top = 26.dp, bottom = 13.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(room.tvName(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("主播：${room.text("anchorName", platName)} · 实时弹幕已连入", color = Color.White.copy(alpha = 0.74f), style = MaterialTheme.typography.bodySmall)
                }
                Text("按确认进入直播间", color = Color.White.copy(alpha = 0.76f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun TvLiveStatusBar(model: IrisAppViewModel, state: LiveState, playback: PlaybackState, room: JsonObject?, openQuality: () -> Unit) {
    val platId = room?.roomKey()?.first.orEmpty()
    val platColor = if (platId.isNotBlank()) IrisTheme.tokens.platformColor(platId) else IrisTheme.accent.solid
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (room != null) {
                Text("${tvLivePlatforms[platId].orEmpty()} · ${room.roomCategory()}", color = Color.White,
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(platColor.copy(alpha = 0.85f)).padding(horizontal = 12.dp, vertical = 5.dp))
            }
            Text(if (state.connecting) "正在连接直播间…" else formatInlineTelemetry(playback),
                color = IrisTheme.accent.fg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvAction("进入直播间", id = "live-enter-room", selected = true, enabled = room != null) {
                if (playback.scene == PlaybackScene.LIVE) model.playback.setFullscreen(true)
                else if (room != null) model.live.enterRoom(room)
            }
            if (state.error != null && room != null) {
                TvAction("重试", id = "live-retry") { model.live.enterRoom(room) }
            }
            if (platId == "bilibili" && (state.error != null || state.accounts.none { it.text("platform") == "bilibili" })) {
                TvAction(
                    if (state.startingQr) "获取二维码…" else "B站扫码登录",
                    id = "bili-login",
                    enabled = !state.startingQr,
                    onClick = model.live::startQrLogin,
                )
            }
            TvAction("清晰度", id = "live-quality", enabled = room != null, onClick = openQuality)
        }
    }
}

@Composable
private fun TvLivePlatformBar(openAll: () -> Unit, openPlatform: (String) -> Unit) {
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), tier = LiquidGlassTier.SLAB) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvAction("分区筛选", id = "live-all-plats", onClick = openAll)
            Box(Modifier.width(1.dp).height(22.dp).background(tokens.borderDefault))
            tvLivePlatforms.forEach { (id, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(tokens.platformColor(id)), contentAlignment = Alignment.Center) {
                        Text(platformMark(id), color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold)
                    }
                    TvAction(label, id = "plat-jump" to id) { openPlatform(id) }
                }
            }
        }
    }
}

@Composable
private fun TvLiveShelfCard(room: JsonObject, id: Any, modifier: Modifier, railId: String? = null, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle(id, room.tvBackdrop(), onFocus, railId = railId)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val lift by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1f else 0f, IrisTheme.motion.springOrFast(), label = "shelf lift")
    val shape = RoundedCornerShape(16.dp)
    val rim = remember { Brush.linearGradient(listOf(Color.White, Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.76f))) }
    val platId = room.roomKey().first
    val linesCount = room.items("qualities").size
    Column(
        modifier.then(handle.modifier).graphicsLayer {
            val p = lift; scaleX = 1f + 0.075f * p; scaleY = scaleX; translationY = -6.dp.toPx() * p
        }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(Color(0xFF141519))
            .then(if (focused) Modifier.border(1.5.dp, rim, shape) else Modifier)) {
            IrisMediaPoster(room.roomCover(), room.tvName(), Modifier.matchParentSize(), aspectRatio = 0f, cornerRadius = 16.dp, fallbackTitle = room.tvName())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xBA060609))))
            TvMicroBadge(room.roomCategory(), Modifier.align(Alignment.TopStart).padding(8.dp))
            TvMicroBadge(room.roomViewers(), Modifier.align(Alignment.TopEnd).padding(8.dp))
            Text("主播：${room.text("anchorName")}", color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(room.tvName(), color = if (focused) IrisTheme.accent.fg else tokens.textPrimary,
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${tvLivePlatforms[platId].orEmpty()}${if (linesCount > 0) " · $linesCount 条清晰度" else ""}",
            color = tokens.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TvLivePlatformScreen(model: IrisAppViewModel) {
    val state by model.live.state.collectAsStateWithLifecycle()
    val activePlat = state.platform?.takeIf { it in tvLivePlatforms } ?: "bilibili"
    var selectedCat by rememberSaveable(activePlat) { mutableStateOf("") }
    LaunchedEffect(Unit) { if (state.platform !in tvLivePlatforms) model.live.browsePlatform(activePlat) }
    val rooms = remember(state.rooms, activePlat) {
        state.rooms.filter { it.roomKey().first == activePlat }.distinctBy { it.roomKey() }
    }
    val categoryRows = remember(state.categories) {
        state.categories.distinctBy { it.text("id", it.text("categoryId")) }.chunked(5)
    }
    val roomRows = remember(rooms) { rooms.chunked(3) }
    val listState = rememberLazyListState()
    val scope = LocalTvFocus.current
    val reduced = IrisTheme.motion.reduced
    LaunchedEffect(scope?.scrollToTopRequest) {
        if ((scope?.scrollToTopRequest ?: 0) > 0) {
            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item("header") {
            TvLivePlatformHeader(activePlat, selectedCat) { selectedCat = ""; model.live.browsePlatform(activePlat) }
        }
        item("plat-tabs") {
            TvLivePlatformTabs(activePlat) { id -> selectedCat = ""; model.live.browsePlatform(id) }
        }
        if (categoryRows.isNotEmpty()) {
            item("cat-head") { IrisSectionHeader("${tvLivePlatforms[activePlat].orEmpty()} 分区目录", realm = IrisRealm.LIVE) }
            items(categoryRows, key = { row -> "cat-${row.first().text("id", row.first().text("categoryId"))}" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { cat ->
                        val cid = cat.text("id", cat.text("categoryId"))
                        TvCategoryTile(cat, activePlat, selectedCat == cid, Modifier.weight(1f)) {
                            selectedCat = cid
                            model.live.browseCategory(cid)
                        }
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item("rooms-head") {
            IrisSectionHeader("${tvLivePlatforms[activePlat].orEmpty()} 推荐与筛选房间（16:9 实况）", subtitle = "点击任意房间进入全屏直播间与实时弹幕", realm = IrisRealm.LIVE)
        }
        if (state.loadingRooms && rooms.isNotEmpty()) {
            item("rooms-refreshing") { IrisStatusBanner("正在刷新直播间列表…") }
        }
        if (rooms.isEmpty()) {
            item("rooms-empty") {
                if (state.loadingRooms || state.platform !in tvLivePlatforms) {
                    TvWideGridSkeleton(3, rows = 2)
                } else {
                    IrisEmptyState("当前分区暂无在线房间")
                }
            }
        } else {
            items(roomRows, key = { row -> "lp-grid-${row.first().roomKey()}" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { room ->
                        TvLiveShelfCard(room, "lp-room" to room.roomKey(), Modifier.weight(1f)) {
                            model.enterTvLiveRoom(room)
                            model.playback.setFullscreen(true)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TvLivePlatformHeader(activePlat: String, selectedCat: String, onClear: () -> Unit) {
    val tokens = IrisTheme.tokens
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("PLATFORM & CATEGORY DIRECTORY · 独立选平台与分区", color = tokens.textMuted, style = MaterialTheme.typography.labelSmall)
            Text("${tvLivePlatforms[activePlat].orEmpty()} · 全部频道分区", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        if (selectedCat.isNotBlank()) {
            TvAction("清除分区筛选", id = "lp-clear-cat", onClick = onClear)
        }
    }
}

@Composable
private fun TvLivePlatformTabs(activePlat: String, onSelect: (String) -> Unit) {
    val tokens = IrisTheme.tokens
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LiquidGlassSurface(shape = CircleShape, tier = LiquidGlassTier.GLASS) {
            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tvLivePlatforms.forEach { (id, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(18.dp).clip(CircleShape).background(tokens.platformColor(id)), contentAlignment = Alignment.Center) {
                            Text(platformMark(id), color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold)
                        }
                        TvAction(label, id = "lp-plat" to id, selected = id == activePlat) { onSelect(id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvCategoryTile(cat: JsonObject, platId: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cid = cat.text("id", cat.text("categoryId"))
    val name = cat.tvName()
    val cover = cat.text("cover", cat.text("pic", cat.text("iconUrl"))).ifBlank { null }
    val handle = rememberTvFocusHandle("lp-cat" to cid)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val shape = RoundedCornerShape(16.dp)
    val bg = when {
        focused -> tokens.focusBg
        selected -> IrisTheme.accent.tint
        else -> tokens.cardBg
    }
    Column(
        modifier.then(handle.modifier).clip(shape).background(bg, shape)
            .border(if (selected && !focused) 1.5.dp else 1.dp, if (selected && !focused) IrisTheme.accent.solid else tokens.borderSubtle, shape)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tokens.platformColor(platId)), contentAlignment = Alignment.Center) {
            if (cover != null) IrisMediaPoster(cover, name, Modifier.matchParentSize(), aspectRatio = 0f, cornerRadius = 12.dp, fallbackTitle = name)
            else Text(name.take(2), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
        }
        Text(name, color = if (focused) tokens.focusInk else tokens.textPrimary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TvMicroBadge(text: String, modifier: Modifier = Modifier, bg: Color = Color(0xAD08080C)) {
    Text(text, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium,
        modifier = modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
private fun TvLiveIndicator() {
    val reduced = IrisTheme.motion.reduced
    val opacity = if (reduced) remember { mutableFloatStateOf(1f) } else tvLivePulse()
    Box(Modifier.size(8.dp).graphicsLayer { alpha = opacity.value }.background(Color(0xFFF04A36), CircleShape))
}

@Composable
private fun tvLivePulse(): State<Float> {
    val pulse = rememberInfiniteTransition(label = "live indicator")
    return pulse.animateFloat(.48f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "live opacity")
}
