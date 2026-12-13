package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.serialization.json.JsonObject

private data class LivePlatformSpec(val id: String, val shortName: String, val fullName: String, val mark: String)
private data class LiveHomeSection(val plat: LivePlatformSpec, val totalCount: Int, val rows: List<List<JsonObject>>)

private val supportedLivePlatforms = listOf(
    LivePlatformSpec("bilibili", "B站", "哔哩哔哩直播", "B"),
    LivePlatformSpec("douyu", "斗鱼", "斗鱼直播", "斗"),
    LivePlatformSpec("huya", "虎牙", "虎牙直播", "虎"),
)

internal fun JsonObject.isMobileLiveRoom() = supportedLivePlatforms.any { it.id == text("platform") }
private fun JsonObject.liveRoomKey() = "${text("platform")}:${text("roomId").ifBlank { mobileKey() }}"

@Composable
internal fun MobileLiveScreen(
    model: IrisAppViewModel, roomVisible: Boolean, platformDirectory: Boolean,
    openRoom: () -> Unit, openPlatforms: () -> Unit, onExitRoom: () -> Unit,
) {
    val live by model.live.state.collectAsStateWithLifecycle()
    val rooms = remember(live.rooms) { live.rooms.filter { it.isMobileLiveRoom() }.distinctBy { it.liveRoomKey() } }
    val room = live.room?.takeIf { it.isMobileLiveRoom() }
    val ambient = LocalMobileAmbient.current
    val featured = room ?: rooms.firstOrNull()
    LaunchedEffect(ambient, featured) { ambient?.image = featured?.backdrop() }
    fun enter(entry: JsonObject) { model.live.enterRoom(entry); openRoom() }
    when {
        roomVisible -> LiveRoomScreen(model, live, room, rooms, ::enter, openPlatforms, onExitRoom)
        platformDirectory -> LivePlatformDirectoryScreen(model, live, rooms, ::enter)
        else -> LiveHomeScreen(model, live, rooms, featured, ::enter, openPlatforms)
    }
}

@Composable
private fun LiveHomeScreen(
    model: IrisAppViewModel, live: LiveState, rooms: List<JsonObject>,
    featured: JsonObject?, enter: (JsonObject) -> Unit, openPlatforms: () -> Unit,
) {
    val tablet = LocalMobileTablet.current
    val cols = if (tablet) 3 else 2
    var filter by rememberSaveable { mutableStateOf("all") }
    val (visibleRooms, sections) = remember(rooms, filter, cols) {
        if (filter == "all") {
            val grouped = supportedLivePlatforms.mapNotNull { plat ->
                val list = rooms.filter { it.text("platform") == plat.id }
                if (list.isEmpty()) null else LiveHomeSection(plat, list.size, list.chunked(cols))
            }
            rooms to grouped
        } else {
            val plat = supportedLivePlatforms.first { it.id == filter }
            val filtered = rooms.filter { it.text("platform") == filter }
            val grouped = if (filtered.isEmpty()) emptyList() else listOf(LiveHomeSection(plat, filtered.size, filtered.chunked(cols)))
            filtered to grouped
        }
    }
    val sideRooms = remember(rooms, featured) { rooms.filter { it.liveRoomKey() != featured?.liveRoomKey() }.take(3) }
    val pending = supportedLivePlatforms.filter { plat ->
        (filter == "all" || filter == plat.id) && plat.id in live.loadingPlatforms && sections.none { it.plat == plat }
    }
    MobileList(
        refreshing = live.loadingRooms && visibleRooms.isNotEmpty(),
        onRefresh = { if (filter == "all") model.live.loadHome(autoplay = false) else model.live.browsePlatform(filter) },
    ) {
        item("live-top-bar", "chips") {
            LiveHomeFilterBar(
                filter = filter,
                onSelectAll = { filter = "all"; if (live.platform != null) model.live.loadHome(autoplay = false) },
                onSelectPlatform = { platId ->
                    filter = platId
                    if (live.platform != platId && platId !in live.loadingPlatforms && rooms.none { it.text("platform") == platId }) model.live.browsePlatform(platId)
                },
                openPlatforms = openPlatforms,
            )
        }
        if (live.loadingRooms && visibleRooms.isNotEmpty()) item("live-refreshing", "status") { IrisStatusBanner("正在刷新直播间…") }
        if (filter == "all" && featured != null && visibleRooms.isNotEmpty()) item("live-spotlight", "hero") { LiveHomeSpotlight(featured, sideRooms, tablet, enter) }
        when {
            visibleRooms.isEmpty() && (pending.isNotEmpty() || (filter == "all" && live.loadingRooms)) ->
                mobileLiveGridSkeletons(cols, spotlight = filter == "all")
            visibleRooms.isEmpty() && filter == "all" -> item("live-empty-all", "status") { IrisEmptyState("暂无直播房间") }
            visibleRooms.isEmpty() -> {
                val plat = supportedLivePlatforms.first { it.id == filter }
                item("live-head-filtered", "heading") {
                    IrisSectionHeader("${plat.fullName} (0)", actionLabel = "按子分区筛选 ›",
                        onAction = { model.live.browsePlatform(plat.id); openPlatforms() })
                }
                item("live-empty-filtered", "status") { IrisEmptyState("暂无${plat.shortName}直播房间") }
            }
            else -> sections.forEach { section ->
                val plat = section.plat
                val title = if (filter == "all") "${plat.fullName} · 热门直播" else "${plat.fullName} (${section.totalCount})"
                val action = if (filter == "all") "分区目录 ›" else "按子分区筛选 ›"
                item("live-head-${plat.id}", "heading") {
                    IrisSectionHeader(title, actionLabel = action, onAction = { model.live.browsePlatform(plat.id); openPlatforms() })
                }
                items(section.rows, key = { row -> "grid-$filter-${row.first().liveRoomKey()}" }) { row -> RoomGridRow(row, cols, enter) }
            }
        }
        if (filter == "all" && visibleRooms.isNotEmpty()) pending.forEach { plat ->
            item("live-head-${plat.id}", "heading") { IrisSectionHeader("${plat.fullName} · 热门直播") }
            item("skel-live-${plat.id}", "skeleton") { IrisSkeletonWideGridRow(cols) }
        }
    }
}

@Composable
private fun LiveHomeFilterBar(filter: String, onSelectAll: () -> Unit, onSelectPlatform: (String) -> Unit, openPlatforms: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton("全部推荐", onSelectAll, selected = filter == "all",
                style = if (filter == "all") LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
            supportedLivePlatforms.forEach { plat -> LivePlatformPill(plat, filter == plat.id) { onSelectPlatform(plat.id) } }
        }
        LiquidGlassButton("分区", openPlatforms, style = LiquidGlassButtonStyle.Accent,
            leadingIcon = { Icon(IrisIcons.Filter, null, Modifier.size(13.dp)) }, compact = true)
    }
}

@Composable
private fun LiveHomeSpotlight(featured: JsonObject, sideRooms: List<JsonObject>, tablet: Boolean, enter: (JsonObject) -> Unit) {
    if (tablet) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LiveSpotlightBanner(featured, Modifier.weight(1.38f)) { enter(featured) }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sideRooms.forEach { side -> CompactSpotlightRow(side, Modifier.weight(1f)) { enter(side) } }
            }
        }
    } else {
        LiveSpotlightBanner(featured, Modifier.fillMaxWidth()) { enter(featured) }
    }
}

@Composable
private fun LivePlatformDirectoryScreen(model: IrisAppViewModel, live: LiveState, rooms: List<JsonObject>, enter: (JsonObject) -> Unit) {
    val tablet = LocalMobileTablet.current
    val platId = live.platform?.takeIf { id -> supportedLivePlatforms.any { it.id == id } } ?: supportedLivePlatforms.first().id
    val plat = supportedLivePlatforms.first { it.id == platId }
    var selectedCat by rememberSaveable(platId) { mutableStateOf("") }
    LaunchedEffect(platId) { if (live.platform != platId) model.live.browsePlatform(platId) }
    val catCols = if (tablet) 6 else 4
    val roomCols = if (tablet) 3 else 2
    val (platRooms, roomRows) = remember(rooms, platId, roomCols) {
        val filtered = rooms.filter { it.text("platform") == platId }
        filtered to filtered.chunked(roomCols)
    }
    val categoryRows = remember(live.categories, catCols) {
        live.categories.distinctBy { it.text("id", it.text("categoryId")) }.chunked(catCols)
    }
    val selectedCatName = remember(live.categories, selectedCat) {
        live.categories.firstOrNull { it.text("id", it.text("categoryId")) == selectedCat }?.displayName().orEmpty()
    }
    MobileList(
        refreshing = live.loadingRooms && platRooms.isNotEmpty(),
        onRefresh = { if (selectedCat.isBlank()) model.live.browsePlatform(platId) else model.live.browseCategory(selectedCat) },
    ) {
        item("dir-platforms", "chips") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                supportedLivePlatforms.forEach { entry ->
                    LivePlatformPill(entry, entry.id == platId) { selectedCat = ""; model.live.browsePlatform(entry.id) }
                }
            }
        }
        if (live.loadingRooms && platRooms.isNotEmpty()) item("dir-refreshing", "status") { IrisStatusBanner("正在切换分区…") }
        if (categoryRows.isNotEmpty()) {
            items(categoryRows, key = { row -> "cat-$platId-${row.first().text("id", row.first().text("categoryId"))}" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { cat ->
                        val catId = cat.text("id", cat.text("categoryId"))
                        CategoryGridTile(cat, platId, selectedCat == catId, Modifier.weight(1f)) {
                            selectedCat = catId; model.live.browseCategory(catId)
                        }
                    }
                    repeat(catCols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else if (live.loadingRooms || live.platform != platId) {
            item("skel-dir-categories", "skeleton") { IrisSkeletonChipRow(catCols) }
        }
        item("dir-rooms-head", "heading") {
            IrisSectionHeader("${plat.fullName}${if (selectedCatName.isNotBlank()) " · $selectedCatName" else " 推荐房间"} (${platRooms.size})",
                actionLabel = if (selectedCat.isNotBlank()) "清除分区" else null,
                onAction = if (selectedCat.isNotBlank()) { { selectedCat = ""; model.live.browsePlatform(platId) } } else null)
        }
        when {
            (live.loadingRooms || live.platform != platId) && platRooms.isEmpty() -> item("skel-dir-rooms", "skeleton") { IrisSkeletonWideGridRow(roomCols) }
            platRooms.isEmpty() -> item("dir-empty", "status") { IrisEmptyState("当前分区暂无在线房间") }
            else -> items(roomRows, key = { row -> "dir-grid-${row.first().liveRoomKey()}" }) { row -> RoomGridRow(row, roomCols, enter) }
        }
    }
}

@Composable
private fun LiveRoomScreen(
    model: IrisAppViewModel, live: LiveState, room: JsonObject?, rooms: List<JsonObject>,
    enter: (JsonObject) -> Unit, openPlatforms: () -> Unit, onExitRoom: () -> Unit,
) {
    if (room == null) {
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            MobileLiveSpotlightSkeleton()
            MobileOrb(IrisIcons.Back, "返回直播广场", onExitRoom, Modifier.align(Alignment.TopStart), size = 40.dp)
        }
        return
    }
    val roomKey = room.mobileKey()
    val platId = room.text("platform")
    val plat = supportedLivePlatforms.firstOrNull { it.id == platId }
    val otherRooms = remember(rooms, roomKey, platId) {
        rooms.filter { it.mobileKey() != roomKey && it.text("platform") == platId }
            .ifEmpty { rooms.filter { it.mobileKey() != roomKey } }
    }
    val needsBiliLogin = platId == "bilibili" && live.accounts.none { it.text("platform") == "bilibili" }
    val localMessages = remember(roomKey) { mutableStateListOf<JsonObject>() }
    val allDanmaku = remember(live.danmaku, localMessages.size) { live.danmaku + localMessages }
    var chatInput by rememberSaveable(roomKey) { mutableStateOf("") }
    val sendChat = {
        val text = chatInput.trim()
        if (text.isNotEmpty()) {
            localMessages.add(obj("user" to "我", "badge" to "本机", "text" to text))
            chatInput = ""
        }
    }
    if (LocalMobileTablet.current) {
        LiveRoomTabletBody(model, live, room, plat, platId, otherRooms, needsBiliLogin, allDanmaku, chatInput, { chatInput = it }, sendChat, enter, openPlatforms, onExitRoom)
    } else {
        LiveRoomPhoneBody(model, live, room, plat, platId, otherRooms, needsBiliLogin, allDanmaku, chatInput, { chatInput = it }, sendChat, enter, openPlatforms, onExitRoom)
    }
}

@Composable
private fun LiveRoomTabletBody(
    model: IrisAppViewModel, live: LiveState, room: JsonObject, plat: LivePlatformSpec?, platId: String,
    otherRooms: List<JsonObject>, needsBiliLogin: Boolean, danmaku: List<JsonObject>,
    chatInput: String, onChatInputChange: (String) -> Unit, onSendChat: () -> Unit,
    enter: (JsonObject) -> Unit, openPlatforms: () -> Unit, onExitRoom: () -> Unit,
) {
    val roomRows = remember(otherRooms) { otherRooms.take(6).chunked(3) }
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) {
                MobilePlayerScreen(model, embedded = true, showEmbeddedBack = true, onExit = onExitRoom)
            }
            LiveRoomHeader(room, plat, platId, live.connecting, tablet = true, { model.live.enterRoom(room) }, openPlatforms) { model.playback.setFullscreen(true) }
            live.error?.let { IrisErrorRetryCard(it.message, "重试房间", { model.live.enterRoom(room) }) }
            if (needsBiliLogin) BiliQrLoginButton(live.startingQr, "扫码登录哔哩哔哩解锁高画质", model.live::startQrLogin)
            if (roomRows.isNotEmpty()) {
                IrisSectionHeader("同平台切换房间")
                roomRows.forEach { row -> RoomGridRow(row, 3, enter) }
            }
        }
        LiquidGlassSurface(Modifier.width(360.dp).fillMaxHeight(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
            LiveChatPanel(danmaku, chatInput, onChatInputChange, onSendChat, Modifier.fillMaxSize().padding(14.dp))
        }
    }
}

@Composable
private fun LiveRoomPhoneBody(
    model: IrisAppViewModel, live: LiveState, room: JsonObject, plat: LivePlatformSpec?, platId: String,
    otherRooms: List<JsonObject>, needsBiliLogin: Boolean, danmaku: List<JsonObject>,
    chatInput: String, onChatInputChange: (String) -> Unit, onSendChat: () -> Unit,
    enter: (JsonObject) -> Unit, openPlatforms: () -> Unit, onExitRoom: () -> Unit,
) {
    var subTab by rememberSaveable { mutableStateOf("chat") }
    val roomRows = remember(otherRooms) { otherRooms.chunked(2) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth()) { MobilePlayerScreen(model, embedded = true, showEmbeddedBack = true, onExit = onExitRoom) }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveRoomHeader(room, plat, platId, live.connecting, tablet = false, { model.live.enterRoom(room) }, openPlatforms) {}
            if (needsBiliLogin) BiliQrLoginButton(live.startingQr, "扫码登录哔哩哔哩", model.live::startQrLogin)
            live.error?.let { IrisErrorRetryCard(it.message, "重试房间", { model.live.enterRoom(room) }) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidGlassButton("实时弹幕", { subTab = "chat" }, selected = subTab == "chat",
                    style = if (subTab == "chat") LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
                LiquidGlassButton("原位换房 (${otherRooms.size})", { subTab = "rooms" }, selected = subTab == "rooms",
                    style = if (subTab == "rooms") LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
                LiquidGlassButton("刷新", { model.live.enterRoom(room) }, leadingIcon = { Icon(IrisIcons.Refresh, null, Modifier.size(13.dp)) }, compact = true)
            }
            if (subTab == "chat") {
                LiveChatPanel(danmaku, chatInput, onChatInputChange, onSendChat, Modifier.weight(1f).fillMaxWidth())
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (roomRows.isEmpty()) item("no-other") { IrisEmptyState("当前平台暂无其他直播") }
                    items(roomRows, key = { row -> "switch-${row.first().mobileKey()}" }) { row -> RoomGridRow(row, 2, enter) }
                }
            }
        }
    }
}

@Composable
private fun LiveRoomHeader(
    room: JsonObject, plat: LivePlatformSpec?, platId: String, connecting: Boolean, tablet: Boolean,
    onRefresh: () -> Unit, openPlatforms: () -> Unit, onFullscreen: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tablet) 10.dp else 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(room.displayName(), style = if (tablet) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = if (tablet) "主播 ${room.text("anchorName")} · ${plat?.fullName ?: platId}" else "${room.text("anchorName")} · ${plat?.shortName ?: platId}"
            Text(subtitle, color = IrisTheme.accent.fg, style = if (tablet) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelMedium)
        }
        if (tablet) {
            LiquidGlassButton("刷新", onRefresh, leadingIcon = { Icon(IrisIcons.Refresh, null, Modifier.size(14.dp)) }, compact = true)
            LiquidGlassButton("分区", openPlatforms, compact = true)
            LiquidGlassButton("全屏", onFullscreen, style = LiquidGlassButtonStyle.Accent, compact = true)
        } else {
            Text(if (connecting) "连接中" else "直播中", color = IrisTheme.tokens.success, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(IrisTheme.tokens.successBg).padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}

@Composable
private fun BiliQrLoginButton(startingQr: Boolean, idleLabel: String, onClick: () -> Unit) {
    LiquidGlassButton(if (startingQr) "获取二维码中…" else idleLabel, onClick, enabled = !startingQr, compact = true)
}

@Composable
private fun LiveChatPanel(messages: List<JsonObject>, input: String, onInputChange: (String) -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = IrisTheme.tokens
    val stableIds = remember { java.util.IdentityHashMap<JsonObject, String>() }
    var seq by remember { mutableLongStateOf(0L) }
    val msgKeys = remember(messages) {
        val active = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<JsonObject, Boolean>()).apply { addAll(messages) }
        stableIds.keys.retainAll(active)
        val seen = HashSet<String>(messages.size)
        messages.mapIndexed { index, msg ->
            val rawId = msg.text("id").takeIf(String::isNotBlank)?.let { "dm-$it" }
                ?: stableIds.getOrPut(msg) { "dm-${seq++}" }
            if (seen.add(rawId)) rawId else "$rawId-$index"
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("实时弹幕互动", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("${messages.size} 条", color = tokens.textMuted, style = MaterialTheme.typography.labelSmall)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (messages.isEmpty()) item("chat-empty") {
                Text("弹幕连接中，发送一条消息试试…", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp))
            }
            itemsIndexed(messages, key = { index, _ -> msgKeys[index] }, contentType = { _, _ -> "danmaku" }) { _, msg ->
                val user = msg.text("user", msg.text("nickname", "观众"))
                val badge = msg.text("badge")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(tokens.infoBg).padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (badge.isNotBlank()) Text(badge, color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(IrisTheme.accent.tint).padding(horizontal = 5.dp, vertical = 1.dp))
                    Text("$user: ${msg.text("text")}", color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IrisCapsuleInput(input, onInputChange, Modifier.weight(1f), placeholder = "发一条实时弹幕试试…", onSubmit = onSend)
            LiquidGlassButton("发送", onSend, enabled = input.isNotBlank(), style = LiquidGlassButtonStyle.Accent, compact = true)
        }
    }
}

@Composable
private fun LivePlatformPill(plat: LivePlatformSpec, selected: Boolean, onClick: () -> Unit) {
    val badgeColor = IrisTheme.tokens.platformColor(plat.id)
    LiquidGlassButton(plat.shortName, onClick, selected = selected,
        style = if (selected) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary,
        leadingIcon = {
            Box(Modifier.size(16.dp).clip(CircleShape).background(badgeColor), contentAlignment = Alignment.Center) {
                Text(plat.mark, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold)
            }
        }, compact = true)
}

@Composable
private fun LiveSpotlightBanner(room: JsonObject, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val platId = room.text("platform")
    val platName = supportedLivePlatforms.firstOrNull { it.id == platId }?.shortName ?: platId
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(22.dp)).background(Color(0xFF101218)).clickable(onClick = onClick)) {
        MobileArtwork(room.backdrop(), room.displayName(), Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x5206070A), .42f to Color.Transparent, 1f to Color(0xE006070A))))
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.clip(CircleShape).background(Color(0x9906070A)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(6.dp).background(IrisTheme.tokens.error, CircleShape))
                Text("正在热播 · $platName", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            val viewers = room.text("viewerCount", room.text("online")).ifBlank { "直播中" }
            Text(viewers, color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clip(CircleShape).background(Color(0x9906070A)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(room.displayName(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("主播：${room.text("anchorName", platName)}", color = Color.White.copy(alpha = 0.84f), style = MaterialTheme.typography.bodySmall)
                Text("点击进入直播间 →", color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CompactSpotlightRow(room: JsonObject, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val platId = room.text("platform")
    val platName = supportedLivePlatforms.firstOrNull { it.id == platId }?.shortName ?: platId
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(IrisTheme.tokens.infoBg).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(108.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF14161D))) {
            MobileArtwork(room.backdrop(), room.displayName(), Modifier.matchParentSize())
            Text(platName, color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(5.dp))
                    .background(IrisTheme.tokens.platformColor(platId)).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(room.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(room.text("anchorName"), room.text("viewerCount", room.text("online"))).filter(String::isNotBlank).joinToString(" · "),
                color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RoomGridRow(row: List<JsonObject>, cols: Int, enter: (JsonObject) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { entry -> LiveRoomTile(entry, Modifier.weight(1f)) { enter(entry) } }
        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun LiveRoomTile(room: JsonObject, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val platId = room.text("platform")
    val platName = supportedLivePlatforms.firstOrNull { it.id == platId }?.shortName ?: platId
    val viewers = room.text("viewerCount", room.text("online")).ifBlank { "直播中" }
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF14161D))) {
            MobileArtwork(room.backdrop(), room.displayName(), Modifier.matchParentSize())
            Text(platName, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(IrisTheme.tokens.platformColor(platId)).padding(horizontal = 6.dp, vertical = 2.dp))
            Text(viewers, color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xA606070A)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Text(room.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOf(room.text("anchorName", platName), room.text("categoryName")).filter(String::isNotBlank).joinToString(" · "),
            color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CategoryGridTile(cat: JsonObject, platId: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val shape = RoundedCornerShape(16.dp)
    val bg = if (selected) IrisTheme.accent.tint else tokens.infoBg
    val borderColor = if (selected) IrisTheme.accent.solid else Color(0xFF80808C).copy(alpha = 0.14f)
    val cover = cat.text("cover", cat.text("pic", cat.text("iconUrl"))).ifBlank { null }
    val name = cat.displayName()
    Column(modifier.clip(shape).background(bg, shape).border(1.dp, borderColor, shape).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tokens.platformColor(platId)), contentAlignment = Alignment.Center) {
            if (cover != null) MobileArtwork(cover, name, Modifier.matchParentSize())
            else Text(name.take(2), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
        }
        Text(name, color = tokens.textPrimary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
