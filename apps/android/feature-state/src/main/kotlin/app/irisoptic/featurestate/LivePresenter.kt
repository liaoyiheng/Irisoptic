package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class LiveState(
    val platforms: List<JsonObject> = emptyList(),
    val platform: String? = null,
    val categories: List<JsonObject> = emptyList(),
    val rooms: List<JsonObject> = emptyList(),
    val room: JsonObject? = null,
    val danmaku: List<JsonObject> = emptyList(),
    val error: CoreError? = null,
    val connecting: Boolean = false,
    val loadingRooms: Boolean = false,
    val startingQr: Boolean = false,
    val accounts: List<JsonObject> = emptyList(),
    val qr: JsonObject? = null,
    val loadingPlatforms: Set<String> = emptySet(),
    val superChats: List<JsonObject> = emptyList(),
    val currentLineIndex: Int = 0,
    val isReplay: Boolean = false,
    val popularityKind: String = "unknown",
    val popularityLabel: String? = null,
    val followedAnchors: List<JsonObject> = emptyList(),
    val loadingMore: Boolean = false,
) {
    val isCurrentAnchorFollowed: Boolean get() = room?.let { active ->
        followedAnchors.any { it.text("platform") == active.text("platform") && it.text("roomId") == active.text("roomId") }
    } ?: false
}

class LivePresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(LiveState())
    val state = mutable.asStateFlow()
    private val orderedPlatforms = listOf("bilibili", "huya", "douyu")
    private val supported = orderedPlatforms.toSet()
    private var platformsJob: Job? = null
    private var accountsJob: Job? = null
    private var accountFailures = mutableSetOf<(CoreError) -> Unit>()
    private var browseKey: RoomBrowse? = null
    private var batchJob: Job? = null
    private val messages = ArrayDeque<JsonObject>()
    private val highlights = ArrayDeque<JsonObject>()
    private var browseJob: Job? = null
    private var roomJob: Job? = null
    private var qrJob: Job? = null
    private var browseGen = 0L
    private var qrGen = 0L
    private var roomGeneration = 0L
    private var activeDanmakuGeneration: Long? = null
    private var nativeRoomGeneration: Long? = null
    private var currentQualityId: String? = null
    private val roomTransition = Mutex()
    private val following = LibraryCollection(runtime, IrisCoreGateway::followedAnchors) { anchors ->
        mutable.update { it.copy(followedAnchors = anchors) }
    }
    private val fallbackStreams = ArrayDeque<JsonObject>()
    private var activeRoomDetail: JsonObject? = null

    init { playback.onLivePlaybackFailed = ::tryNextLiveStream }

    fun loadPlatforms(): Job {
        platformsJob?.takeIf { it.isActive }?.let { return it }
        return runtime.launch {
            val platforms = runtime.request("live.platforms")?.items("platforms") ?: return@launch
            mutable.update { it.copy(platforms = platforms.filter { item -> item.text("id") in supported }) }
        }.also { platformsJob = it }
    }

    fun loadHome(autoplay: Boolean = true, page: Int = 1, append: Boolean = false) {
        browse(RoomBrowse(null, page, append, home = true, autoplay = autoplay))
    }

    fun browsePlatform(platform: String) {
        browse(RoomBrowse(platform, 1, append = false, loadCategories = true))
    }

    fun browseCategory(categoryId: String, page: Int = 1, append: Boolean = false) {
        val platform = state.value.platform ?: return
        browse(RoomBrowse(platform, page, append, categoryId))
    }

    fun loadRecommended(platform: String? = null, page: Int = 1, append: Boolean = false) {
        browse(RoomBrowse(platform, page, append))
    }

    private fun browse(key: RoomBrowse) {
        val platform = key.platform
        if (key.page < 1 || (platform != null && platform !in supported)) return
        if (browseKey == key && browseJob?.isActive == true) return
        browseKey = key
        val gen = ++browseGen
        browseJob?.cancel()
        val samePlatform = state.value.platform == platform
        val previous = if (samePlatform && key.append) state.value.rooms else emptyList()
        mutable.update {
            it.copy(platform = platform, loadingRooms = true, loadingMore = key.append,
                rooms = if (samePlatform && !key.loadCategories) it.rooms else emptyList(),
                categories = if (samePlatform && !key.loadCategories && platform != null) it.categories else emptyList(),
                loadingPlatforms = if (platform == null) supported else setOf(platform))
        }
        browseJob = runtime.launch {
            try {
                if (key.home) loadHomePlatforms(gen, key, previous)
                else loadRoomPage(gen, key, previous)
            } finally {
                finishLoadingRooms(gen)
            }
        }
    }

    private suspend fun loadRoomPage(gen: Long, key: RoomBrowse, previous: List<JsonObject>) = coroutineScope {
        val platform = key.platform
        if (key.loadCategories) launch {
            val response = runtime.request("live.categories", obj("platform" to platform), browseFailure(gen))
            if (gen == browseGen && response != null) mutable.update { it.copy(categories = response.items("categories")) }
        }
        val response = if (key.categoryId != null) {
            val params = obj("platform" to platform, "categoryId" to key.categoryId, "page" to key.page)
            runtime.request("live.category_rooms", params, browseFailure(gen))
        } else {
            recommended(gen, platform, key.page)
        }
        if (gen == browseGen && response != null) {
            val rooms = response.rooms()
            mutable.update { it.copy(rooms = if (key.append) previous.appendRooms(rooms) else rooms) }
        }
        finishLoadingRooms(gen)
    }

    private suspend fun recommended(gen: Long, platform: String?, page: Int): JsonObject? =
        when (val result = runtime.gateway.liveRecommended(platform, page)) {
            is CoreCallResult.Success -> result.data.asObject()
            is CoreCallResult.Failure -> {
                browseFailure(gen)(result.error)
                null
            }
        }

    private suspend fun loadHomePlatforms(gen: Long, key: RoomBrowse, previous: List<JsonObject>) = coroutineScope {
        val merge = Mutex()
        val roomsByPlatform = mutableMapOf<String, List<JsonObject>>()
        var autoplayed = false
        if (!key.append) loadPlatforms()
        orderedPlatforms.forEach { platform ->
            launch {
                val rooms = recommended(gen, platform, key.page)?.rooms()
                merge.withLock {
                    if (gen != browseGen) return@withLock
                    roomsByPlatform[platform] = rooms.orEmpty()
                    val merged = previous.appendRooms(orderedPlatforms.flatMap { roomsByPlatform[it].orEmpty() })
                    mutable.update {
                        val pending = it.loadingPlatforms - platform
                        it.copy(rooms = merged, loadingRooms = pending.isNotEmpty(), loadingPlatforms = pending)
                    }
                    if (key.autoplay && !key.append && !autoplayed) autoplayed = autoplayRoom(merged)
                }
            }
        }
    }

    private fun autoplayRoom(rooms: List<JsonObject>): Boolean {
        if (playback.state.value.scene == PlaybackScene.LIVE || state.value.connecting) return false
        val room = rooms.firstOrNull { it.bool("canAutoPlay", it.bool("isLive", true)) } ?: return false
        enterRoom(room)
        return true
    }

    private fun browseFailure(gen: Long): (CoreError) -> Unit = { error ->
        if (gen == browseGen) runtime.onError(error)
    }

    private fun finishLoadingRooms(gen: Long) {
        if (gen == browseGen) mutable.update { it.copy(loadingRooms = false, loadingMore = false, loadingPlatforms = emptySet()) }
    }

    fun enterRoom(room: JsonObject, qualityId: String? = null) {
        connectRoom(room.withRoomKey(), qualityId, lineIndex = 0)
    }

    fun switchLine(lineIndex: Int) {
        val active = state.value.room ?: return
        if (lineIndex < 0) return
        connectRoom(active, currentQualityId, lineIndex)
    }

    private fun connectRoom(room: JsonObject, qualityId: String?, lineIndex: Int) {
        val platform = room.text("platform")
        if (platform !in supported) return
        val id = ++roomGeneration
        val roomId = room.text("roomId").ifBlank { room.text("id") }
        currentQualityId = qualityId
        clearDanmaku()
        fallbackStreams.clear()
        activeRoomDetail = null
        roomJob?.cancel()
        playback.stopScene(PlaybackScene.LIVE)
        mutable.update {
            it.copy(room = room, danmaku = emptyList(), superChats = emptyList(), error = null, connecting = true,
                currentLineIndex = 0, isReplay = room.bool("isReplay"), popularityKind = room.text("popularityKind", "unknown"),
                popularityLabel = room.text("popularityLabel").ifBlank { null })
        }
        roomJob = runtime.launch {
            roomTransition.withLock {
                withContext(NonCancellable) {
                    stopNativeRoom()
                    if (id != roomGeneration) return@withContext
                    when (val result = runtime.gateway.enterLiveRoom(platform, roomId, qualityId, lineIndex)) {
                        is CoreCallResult.Success -> {
                            val response = result.data.asObject()
                            nativeRoomGeneration = response.generation("danmakuGeneration")
                            if (id == roomGeneration) acceptRoom(room, response, lineIndex) else stopNativeRoom()
                        }
                        is CoreCallResult.Failure -> if (id == roomGeneration) {
                            mutable.update { it.copy(error = result.error, connecting = false) }
                        }
                    }
                }
            }
        }
    }

    private fun acceptRoom(room: JsonObject, response: JsonObject, lineIndex: Int) {
        val detail = response.child("room")
        val summary = detail.child("room").ifEmpty { detail }.ifEmpty { room }
        val flattened = JsonObject(room + summary + detail).withRoomKey()
        val request = response.child("playRequest")
        activeDanmakuGeneration = nativeRoomGeneration
        fallbackStreams.addAll(response.items("fallbackPlayRequests"))
        activeRoomDetail = flattened
        mutable.update {
            it.copy(room = flattened, connecting = false,
                currentLineIndex = response.number("lineIndex", lineIndex.toLong()).toInt(),
                isReplay = summary.bool("isReplay"), popularityKind = summary.text("popularityKind", "unknown"),
                popularityLabel = summary.text("popularityLabel").ifBlank { null },
                error = if (request.isEmpty()) CoreError("ROOM_OFFLINE", "房间暂无可播画面", true) else null)
        }
        if (request.isNotEmpty()) playback.playExternal(PlaybackScene.LIVE, flattened, request)
    }

    private fun tryNextLiveStream(): Boolean {
        val next = fallbackStreams.removeFirstOrNull() ?: return false
        val detail = activeRoomDetail ?: state.value.room ?: return false
        runCatching { android.util.Log.i("IrisLive", "Switching to fallback live stream (${fallbackStreams.size} remaining)") }
        playback.playExternal(PlaybackScene.LIVE, detail, next)
        return true
    }

    fun stopRoom() {
        val stopped = ++roomGeneration
        browseGen++
        browseJob?.cancel()
        roomJob?.cancel()
        fallbackStreams.clear()
        activeRoomDetail = null
        clearDanmaku()
        currentQualityId = null
        mutable.update {
            it.copy(room = null, danmaku = emptyList(), superChats = emptyList(), currentLineIndex = 0,
                isReplay = false, popularityKind = "unknown", popularityLabel = null,
                connecting = false, loadingRooms = false, loadingMore = false, loadingPlatforms = emptySet())
        }
        playback.stopScene(PlaybackScene.LIVE)
        runtime.launch { roomTransition.withLock { if (stopped == roomGeneration) stopNativeRoom() } }
    }

    private fun JsonObject.rooms() = items("rooms").map { it.withRoomKey() }.filter { it.text("platform") in supported }

    private fun JsonObject.withRoomKey(): JsonObject {
        val key = child("key")
        return with("platform" to text("platform", key.text("platform")), "roomId" to text("roomId", key.text("roomId")))
    }

    private suspend fun stopNativeRoom() {
        val generation = nativeRoomGeneration ?: return
        nativeRoomGeneration = null
        runtime.request("live.stop_room", obj("generation" to generation))
    }

    private fun JsonObject.generation(key: String): Long? = (field(key) as? JsonPrimitive)?.longOrNull

    internal fun acceptDanmaku(event: JsonObject) {
        val active = activeDanmakuGeneration ?: return
        if (event.generation("generation") != active) return
        val chats = event.items("superChats")
        messages.enqueue(event.items("items"))
        highlights.enqueue(chats)
        if (batchJob?.isActive == true || (messages.isEmpty() && highlights.isEmpty())) return
        batchJob = runtime.launch {
            delay(100)
            if (active == activeDanmakuGeneration) {
                batchJob = null
                flushDanmaku()
            }
        }
        // Show a leading paid message immediately, then coalesce the rest of this window.
        if (chats.isNotEmpty()) flushDanmaku()
    }

    private fun ArrayDeque<JsonObject>.enqueue(items: List<JsonObject>) {
        for (item in items.takeLast(80)) {
            if (size == 80) removeFirst()
            addLast(item)
        }
    }

    private fun clearDanmaku() {
        activeDanmakuGeneration = null
        batchJob?.cancel()
        batchJob = null
        messages.clear()
        highlights.clear()
    }

    private fun flushDanmaku() {
        if (messages.isEmpty() && highlights.isEmpty()) return
        val items = messages.toList()
        val chats = highlights.toList()
        messages.clear()
        highlights.clear()
        mutable.update {
            it.copy(danmaku = (it.danmaku + items).takeLast(80),
                superChats = (it.superChats + chats).takeLast(80))
        }
    }

    fun syncFollowedAnchors(force: Boolean = false) = following.refresh(reportFailure = false, force = force)

    fun refreshFollowedAnchors() {
        following.refresh()
    }

    fun followAnchor(platform: String, roomId: String, anchorName: String, avatar: String? = null, title: String? = null) {
        following.mutate { this.followAnchor(platform, roomId, anchorName, avatar, title) }
    }

    fun unfollowAnchor(platform: String, roomId: String) {
        following.mutate { this.unfollowAnchor(platform, roomId) }
    }

    fun loadAccounts() = refreshAccounts(runtime.onError)

    internal fun refreshAccounts(onFailure: (CoreError) -> Unit = {}): Job {
        accountsJob?.takeIf { it.isActive }?.let {
            accountFailures += onFailure
            return it
        }
        val listeners = mutableSetOf(onFailure)
        accountFailures = listeners
        return runtime.launch {
            try {
                val response = runtime.request("live.accounts", onFailure = { error ->
                    if (accountFailures === listeners) listeners.toList().forEach { it(error) }
                }) ?: return@launch
                currentCoroutineContext().ensureActive()
                mutable.update { it.copy(accounts = response.items("accounts")) }
            } finally {
                listeners.clear()
            }
        }.also { accountsJob = it }
    }

    private fun reloadAccounts() {
        accountsJob?.cancel()
        loadAccounts()
    }

    fun startQrLogin() {
        if (qrJob?.isActive == true) return
        val gen = ++qrGen
        mutable.update { it.copy(startingQr = true) }
        qrJob = runtime.launch {
            try {
                val qr = runtime.request("live.start_qr_login", obj("platform" to "bilibili")) ?: return@launch
                if (gen != qrGen) return@launch
                val ready = qr.text("url", qr.text("qrUrl")).isNotBlank()
                val snapshot = if (ready) qr.with("state" to "waitingScan") else qr
                mutable.update { it.copy(qr = snapshot, startingQr = false) }
            } finally {
                if (gen == qrGen) mutable.update { it.copy(startingQr = false) }
            }
        }
    }
    fun pollQrLogin() {
        val qr = state.value.qr ?: return
        if (qrJob?.isActive == true) return
        val gen = qrGen
        qrJob = runtime.launch {
            val response = runtime.request(
                "live.poll_qr_login",
                obj("platform" to "bilibili", "sessionId" to qr["sessionId"]),
                onFailure = { error ->
                    if (gen == qrGen) {
                        mutable.update { it.copy(qr = it.qr?.with("state" to "failed")) }
                        runtime.onError(error)
                    }
                },
            ) ?: return@launch
            if (gen != qrGen) return@launch
            val status = response.text("state")
            val success = status in setOf("authorized", "success", "succeeded", "confirmed", "authenticated")
            mutable.update { it.copy(qr = if (success) null else qr.with("state" to response["state"])) }
            if (success) {
                reloadAccounts()
                runtime.toast("哔哩哔哩账号已登录", "success")
            }
        }
    }
    fun cancelQrLogin() {
        val qr = state.value.qr
        qrGen++
        qrJob?.cancel()
        mutable.update { it.copy(qr = null, startingQr = false) }
        if (qr != null) runtime.launch { runtime.request("live.cancel_qr_login", obj("platform" to "bilibili", "sessionId" to qr["sessionId"])) }
    }
    fun clearAccount(platform: String) = runtime.launch {
        if (platform !in supported) return@launch
        runtime.request("live.clear_account", obj("platform" to platform)) ?: return@launch
        reloadAccounts()
        runtime.toast("已退出直播账号", "info")
    }
}
