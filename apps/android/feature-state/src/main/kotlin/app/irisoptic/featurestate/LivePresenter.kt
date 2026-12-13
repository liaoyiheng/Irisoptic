package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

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
)

class LivePresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(LiveState())
    val state = mutable.asStateFlow()
    private val orderedPlatforms = listOf("bilibili", "huya", "douyu")
    private val supported = orderedPlatforms.toSet()
    private var browseJob: Job? = null
    private var roomJob: Job? = null
    private var qrJob: Job? = null
    private var browseGen = 0L
    private var qrGen = 0L
    private var roomGeneration = 0L
    private var danmakuGeneration: Long? = null
    private val fallbackStreams = ArrayDeque<JsonObject>()
    private var activeRoomDetail: JsonObject? = null

    init { playback.onLivePlaybackFailed = ::tryNextLiveStream }

    fun loadHome(autoplay: Boolean = true) {
        val gen = ++browseGen
        browseJob?.cancel()
        mutable.update {
            it.copy(platform = null, categories = emptyList(), rooms = if (it.platform == null) it.rooms else emptyList(),
                loadingRooms = true, loadingPlatforms = supported)
        }
        browseJob = runtime.launch {
            try {
                loadHomePlatforms(gen, autoplay)
            } finally {
                finishLoadingRooms(gen)
            }
        }
    }

    private suspend fun loadHomePlatforms(gen: Long, autoplay: Boolean) = coroutineScope {
        val merge = Mutex()
        val roomsByPlatform = mutableMapOf<String, List<JsonObject>>()
        var autoplayed = false
        launch {
            val platforms = runtime.request("live.platforms", onFailure = browseFailure(gen))
                ?.items("platforms")?.filter { it.text("id") in supported }
            if (gen == browseGen && platforms != null) mutable.update { it.copy(platforms = platforms) }
        }
        orderedPlatforms.forEach { platform ->
            launch {
                val rooms = runtime.request("live.recommended", obj("platform" to platform), browseFailure(gen))?.rooms()
                merge.withLock {
                    if (gen != browseGen) return@withLock
                    roomsByPlatform[platform] = rooms.orEmpty()
                    val merged = orderedPlatforms.flatMap { roomsByPlatform[it].orEmpty() }
                        .distinctBy { "${it.text("platform")}:${it.text("roomId")}" }
                    mutable.update {
                        val pending = it.loadingPlatforms - platform
                        it.copy(rooms = merged, loadingRooms = pending.isNotEmpty(), loadingPlatforms = pending)
                    }
                    if (autoplay && !autoplayed) {
                        autoplayed = autoplayRoom(merged)
                    }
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
        if (gen == browseGen) mutable.update { it.copy(loadingRooms = false, loadingPlatforms = emptySet()) }
    }

    fun browsePlatform(platform: String) {
        if (platform !in supported) return
        val gen = ++browseGen
        browseJob?.cancel()
        mutable.update {
            it.copy(platform = platform, rooms = emptyList(), categories = emptyList(), loadingRooms = true,
                loadingPlatforms = setOf(platform))
        }
        browseJob = runtime.launch {
            val params = obj("platform" to platform)
            coroutineScope {
                launch {
                    val response = runtime.request("live.categories", params, browseFailure(gen))
                    if (gen == browseGen && response != null) mutable.update { it.copy(categories = response.items("categories")) }
                }
                launch {
                    try {
                        val response = runtime.request("live.recommended", params, browseFailure(gen))
                        if (gen == browseGen) mutable.update {
                            it.copy(rooms = response?.rooms().orEmpty(), loadingRooms = false, loadingPlatforms = emptySet())
                        }
                    } finally {
                        finishLoadingRooms(gen)
                    }
                }
            }
        }
    }

    fun browseCategory(categoryId: String, page: Int = 1) {
        val platform = state.value.platform ?: return
        val gen = ++browseGen
        browseJob?.cancel()
        mutable.update { it.copy(loadingRooms = true, loadingPlatforms = setOf(platform)) }
        browseJob = runtime.launch {
            try {
                runtime.request("live.category_rooms", obj("platform" to platform, "categoryId" to categoryId, "page" to page), browseFailure(gen))?.let { response ->
                    if (gen == browseGen) mutable.update { it.copy(rooms = response.rooms()) }
                }
            } finally {
                finishLoadingRooms(gen)
            }
        }
    }

    fun enterRoom(room: JsonObject, qualityId: String? = null) {
        val normalized = room.withRoomKey()
        val platform = normalized.text("platform")
        if (platform !in supported) return
        val id = ++roomGeneration
        val previous = danmakuGeneration
        danmakuGeneration = null
        fallbackStreams.clear()
        activeRoomDetail = null
        roomJob?.cancel()
        playback.stopScene(PlaybackScene.LIVE)
        mutable.update { it.copy(room = normalized, danmaku = emptyList(), error = null, connecting = true) }
        roomJob = runtime.launch {
            val response = withContext(NonCancellable) {
                stopNativeRoom(previous)
                if (id != roomGeneration) return@withContext null
                val entered = runtime.request("live.enter_room", obj("platform" to platform, "roomId" to normalized.text("roomId", normalized.text("id")), "qualityId" to qualityId)) { error ->
                    if (id == roomGeneration) mutable.update { it.copy(error = error, connecting = false) }
                }
                if (entered != null && id != roomGeneration) {
                    stopNativeRoom(entered.number("danmakuGeneration"))
                    null
                } else entered
            } ?: return@launch
            val generation = response.number("danmakuGeneration")
            danmakuGeneration = generation
            val detail = response.child("room").takeIf { it.isNotEmpty() }?.let { value ->
                JsonObject(normalized + value.child("room") + value).withRoomKey()
            } ?: normalized
            val request = response.child("playRequest")
            fallbackStreams.clear()
            fallbackStreams.addAll(response.items("fallbackPlayRequests"))
            activeRoomDetail = detail
            mutable.update { it.copy(room = detail, connecting = false, error = if (request.isEmpty()) CoreError("ROOM_OFFLINE", "房间暂无可播画面", true) else null) }
            if (request.isNotEmpty()) playback.playExternal(PlaybackScene.LIVE, detail, request)
        }
    }

    private fun tryNextLiveStream(): Boolean {
        val next = fallbackStreams.removeFirstOrNull() ?: return false
        val detail = activeRoomDetail ?: state.value.room ?: return false
        runCatching { android.util.Log.i("IrisLive", "Switching to fallback live stream (${fallbackStreams.size} remaining)") }
        playback.playExternal(PlaybackScene.LIVE, detail, next)
        return true
    }

    fun stopRoom() {
        roomGeneration++
        browseGen++
        browseJob?.cancel()
        roomJob?.cancel()
        fallbackStreams.clear()
        activeRoomDetail = null
        val old = danmakuGeneration
        danmakuGeneration = null
        mutable.update {
            it.copy(room = null, danmaku = emptyList(), connecting = false, loadingRooms = false, loadingPlatforms = emptySet())
        }
        playback.stopScene(PlaybackScene.LIVE)
        runtime.launch { stopNativeRoom(old) }
    }

    private fun JsonObject.rooms() = items("rooms").map { it.withRoomKey() }.filter { it.text("platform") in supported }

    private fun JsonObject.withRoomKey(): JsonObject {
        val key = child("key")
        return with("platform" to text("platform", key.text("platform")), "roomId" to text("roomId", key.text("roomId")))
    }

    private suspend fun stopNativeRoom(generation: Long?) {
        if (generation != null) runtime.request("live.stop_room", obj("generation" to generation))
    }

    internal fun acceptDanmaku(event: JsonObject) {
        if (event.number("generation") == danmakuGeneration) mutable.update { it.copy(danmaku = (it.danmaku + event.items("items")).takeLast(80)) }
    }

    fun loadAccounts() = refreshAccounts(runtime.onError)

    internal fun refreshAccounts(onFailure: (CoreError) -> Unit = {}) = runtime.launch {
        runtime.request("live.accounts", onFailure = onFailure)?.let { response ->
            mutable.update { it.copy(accounts = response.items("accounts")) }
        }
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
                loadAccounts()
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
        loadAccounts()
        runtime.toast("已退出直播账号", "info")
    }
}
