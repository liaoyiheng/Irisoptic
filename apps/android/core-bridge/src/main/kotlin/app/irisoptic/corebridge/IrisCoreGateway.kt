package app.irisoptic.corebridge

import app.irisoptic.platform.SecureStorePort
import uniffi.iris_ffi.FfiException
import uniffi.iris_ffi.FfiIrisCore
import uniffi.iris_ffi.FfiSecureStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

interface IrisCoreGateway : AutoCloseable {
    suspend fun callJson(method: String, paramsJson: String = "{}"): CoreCallResult
    fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long
    fun cancelRequest(requestId: Long)
    fun subscribeEvents(onEvent: (String) -> Unit): Long
    fun unsubscribeEvents(subId: Long)
    suspend fun removeWatchHistory(configId: String, siteKey: String, itemId: String): CoreCallResult =
        callJson("library.remove_watch_history", obj("mediaKey" to obj(
            "config_id" to configId, "site_key" to siteKey, "item_id" to itemId,
        )).toString())
    suspend fun clearWatchHistory(): CoreCallResult = callJson("library.clear_watch_history")
    override fun close()

    fun interface Opener {
        fun open(databasePath: String, cacheDirPath: String, secureStore: SecureStorePort): IrisCoreGateway
    }
}

data class CoreError(
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val sharePasswordRequirement: JsonObject? = null,
)

sealed interface CoreCallResult {
    data class Success(val data: JsonElement) : CoreCallResult
    data class Failure(val error: CoreError) : CoreCallResult

    companion object {
        fun parse(envelope: String): CoreCallResult = try {
            val value = Json.parseToJsonElement(envelope).asObject()
            if (value.bool("ok")) Success(value["data"] ?: JsonNull)
            else Failure(value.child("error").let {
                CoreError(it.text("code", "BRIDGE_ERROR"), it.text("message", "核心调用失败"), it.bool("retryable"),
                    it.field("sharePasswordRequirement") as? JsonObject)
            })
        } catch (_: IllegalArgumentException) {
            Failure(CoreError("INVALID_RESPONSE", "核心返回了无效的响应"))
        }
    }
}

fun obj(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(fields.associate { (key, value) -> key to jsonValue(value) })
private fun jsonValue(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is String -> JsonPrimitive(value)
    is Iterable<*> -> JsonArray(value.map(::jsonValue))
    else -> error("Unsupported JSON value: ${value::class.simpleName}")
}
fun JsonElement?.asObject(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
private val uppercaseJsonField = Regex("[A-Z]")
fun JsonObject.field(key: String): JsonElement? = this[key] ?: this[key.replace(uppercaseJsonField) { "_${it.value.lowercase()}" }]
fun JsonObject.child(key: String): JsonObject = field(key).asObject()
fun JsonObject.text(key: String, default: String = ""): String = (field(key) as? JsonPrimitive)?.contentOrNull ?: default
fun JsonObject.number(key: String, default: Long = 0): Long = (field(key) as? JsonPrimitive)?.longOrNull ?: default
fun JsonObject.bool(key: String, default: Boolean = false): Boolean = (field(key) as? JsonPrimitive)?.booleanOrNull ?: default
fun JsonObject.items(key: String): List<JsonObject> = (field(key) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
fun JsonObject.with(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(this + obj(*fields))

object NativeIrisCoreGatewayFactory : IrisCoreGateway.Opener {
    override fun open(databasePath: String, cacheDirPath: String, secureStore: SecureStorePort): IrisCoreGateway =
        create(databasePath, cacheDirPath, secureStore)

    fun create(databasePath: String, cacheDirPath: String, secureStore: SecureStorePort, preview: Boolean = false): IrisCoreGateway {
        if (preview) return PreviewIrisCoreGateway()
        return try {
            val bridgeStore = object : FfiSecureStore {
                override fun get(scope: String, key: String): String? = secureStore.get(scope, key)
                override fun set(scope: String, key: String, value: String) = secureStore.set(scope, key, value)
                override fun delete(scope: String, key: String) = secureStore.delete(scope, key)
                override fun listKeys(scope: String): List<String> = secureStore.listKeys(scope)
            }
            val core = FfiIrisCore.open(databasePath, cacheDirPath, bridgeStore)
            NativeGateway(core, core::close)
        } catch (_: FfiException) {
            UnavailableGateway("应用核心初始化失败，请重启应用重试")
        } catch (_: LinkageError) {
            UnavailableGateway("无法加载应用核心组件，请重新安装匹配当前设备的版本")
        } catch (_: RuntimeException) {
            UnavailableGateway("应用核心初始化失败，请重启应用重试")
        }
    }
}

private class UnavailableGateway(message: String) : IrisCoreGateway {
    private val failure = CoreError("CORE_UNAVAILABLE", message)
    override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = if (method == "core.status") {
        CoreCallResult.Success(obj("coreReady" to false, "error" to obj("code" to failure.code, "message" to failure.message)))
    } else CoreCallResult.Failure(failure)
    override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
        onEvent(obj("kind" to "search_finished", "requestId" to 0, "outcome" to "failed", "error" to obj("message" to failure.message)).toString())
        return 0
    }
    override fun cancelRequest(requestId: Long) = Unit
    override fun subscribeEvents(onEvent: (String) -> Unit) = 0L
    override fun unsubscribeEvents(subId: Long) = Unit
    override fun close() = Unit
}

/** Process-local offline fixtures for the explicitly selected preview host. */
class PreviewIrisCoreGateway(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : IrisCoreGateway {
    private val ids = AtomicLong()
    private val subscriptions = ConcurrentHashMap<Long, (String) -> Unit>()
    private val searches = ConcurrentHashMap<Long, (String) -> Unit>()
    private val settings = mutableMapOf<String, String>()
    private var torrentCacheLimit = 2L * 1024 * 1024 * 1024
    private var torrentCacheUsage = 0L
    private val history = linkedMapOf<JsonObject, JsonObject>()
    private val catalogFavorites = linkedMapOf<JsonObject, JsonObject>()
    private val sourceFavorites = linkedMapOf<JsonObject, JsonObject>()
    private val searchHistory = linkedSetOf<String>()
    private var tmdb = obj("apiBase" to "https://api.themoviedb.org", "imageBase" to "https://image.tmdb.org", "configured" to false)
    private var bangumi = obj("apiBase" to "https://api.bgm.tv", "hasToken" to false)
    private var packVersion = 0
    private var previousPackVersion: Int? = null
    private val pack get() = packVersion > 0
    private val disabledSites = mutableSetOf<String>()
    private val drama = entry("tmdb", "tv", "7", "样本剧")
    private val anime = entry("bangumi", "subject", "8", "样本动画")
    private val mediaKey = obj("config_id" to "fixture", "site_key" to "sample", "item_id" to "series-7")
    private val platforms = listOf("bilibili" to "哔哩哔哩", "huya" to "虎牙", "douyu" to "斗鱼")
    private val mappings = mutableMapOf<Pair<String, String>, JsonObject>()
    private val panAccounts = mutableSetOf<String>()
    private val authRequests = mutableMapOf<Long, String>()
    private var liveAccount = false
    private val sources = linkedMapOf("demo-1" to source("demo-1", "示范电视源", "https://preview.invalid/a.m3u"),
        "demo-2" to source("demo-2", "备用电视源", "https://preview.invalid/b.m3u"))
    private var lastChannel: JsonObject? = null
    private val pendingChannels = mutableMapOf<Long, JsonObject>()
    private var cast = obj("active" to false)
    private var requestId = 0L
    private var phase = "idle"
    private var active = obj()
    private var confirmedEpisode: String? = null
    private var playbackError: String? = null

    override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = synchronized(this) {
        val params = try { Json.parseToJsonElement(paramsJson).asObject() } catch (_: IllegalArgumentException) {
            return@synchronized fail("INVALID_INPUT", "无效的请求参数")
        }
        when (method.substringBefore('.')) {
            "core", "settings", "backup", "torrent" -> settingsCall(method, params)
            "catalog" -> catalogCall(method.substringAfter('.'), params)
            "source_pack", "pan" -> sourceCall(method, params)
            "library" -> libraryCall(method.substringAfter('.'), params)
            "live", "iptv", "cast", "lan" -> viewingCall(method, params)
            "playback" -> playbackCall(method.substringAfter('.'), params)
            else -> fail("UNKNOWN_METHOD", "未知核心操作")
        }
    }
    private fun settingsCall(method: String, p: JsonObject): CoreCallResult {
        return when (method) {
        "core.status" -> ok("coreReady" to true, "preview" to true, "dbMode" to "memory", "appVersion" to "0.1.0",
            "activePackInstalled" to pack, "tmdbConfigured" to tmdb.bool("configured"), "autoNextEnabled" to autoNext(),
            "darkTheme" to (settings["dark_theme"]?.toBooleanStrictOrNull() ?: true), "platforms" to platforms.map { it.first })
        "settings.get" -> ok("key" to p.text("key"), "value" to settings[p.text("key")])
        "settings.set" -> { settings[p.text("key")] = p.text("value"); ok("saved" to true) }
        "settings.delete" -> { settings.remove(p.text("key")); ok("deleted" to true) }
        "settings.get_auto_next" -> ok("enabled" to autoNext())
        "settings.set_auto_next" -> { settings["vod_auto_next_enabled"] = p.bool("enabled").toString(); ok("enabled" to autoNext()) }
        "torrent.get_cache_status" -> torrentCacheStatus()
        "torrent.set_cache_limit" -> {
            val limit = p.number("limitBytes")
            if (limit !in setOf(1_073_741_824L, 2_147_483_648L, 4_294_967_296L)) return fail("INVALID_INPUT", "无效的磁力缓存上限")
            torrentCacheLimit = limit
            torrentCacheStatus()
        }
        "torrent.clear_cache" -> ok("clearedBytes" to torrentCacheUsage, "usageBytes" to 0L)
            .also { torrentCacheUsage = 0L }
        "backup.export" -> ok("version" to 1, "settings" to obj(*settings.filterKeys { it in BACKUP_KEYS }.map { it.key to it.value }.toTypedArray()),
            "watchHistory" to history.values, "catalogFavorites" to catalogFavorites.values, "sourceFavorites" to sourceFavorites.values)
        "backup.restore" -> {
            val payload = p.child("payload")
            if (payload.number("version") != 1L) return fail("INVALID_INPUT", "备份版本不受支持")
            val overwrite = p.bool("overwriteExisting")
            payload.child("settings").forEach { (key, value) -> if (key in BACKUP_KEYS && (overwrite || key !in settings)) settings[key] = (value as? JsonPrimitive)?.contentOrNull.orEmpty() }
            listOf(Triple("watchHistory", "mediaKey", history), Triple("catalogFavorites", "key", catalogFavorites),
                Triple("sourceFavorites", "mediaKey", sourceFavorites)).forEach { (field, key, collection) ->
                payload.items(field).forEach { item -> if (overwrite || item.child(key) !in collection) collection[item.child(key)] = item }
            }
            ok("restored" to true)
        }
            else -> fail("UNKNOWN_METHOD", "未知设置操作")
        }
    }

    private fun torrentCacheStatus() = ok("usageBytes" to torrentCacheUsage, "limitBytes" to torrentCacheLimit, "active" to false)

    private fun catalogCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "set_preferences" -> { settings["catalogPreferences"] = p.toString(); ok("preferences" to p) }
        "get_tmdb_config" -> CoreCallResult.Success(tmdb)
        "set_tmdb_config" -> {
            tmdb = JsonObject(tmdb + p.filterKeys { it in setOf("apiBase", "imageBase", "language", "region", "watchRegion") })
            if (p.text("apiKey").isNotBlank() || p.text("readAccessToken").isNotBlank()) tmdb = tmdb.with("configured" to true)
            ok("configured" to tmdb.bool("configured"))
        }
        "clear_tmdb_credentials" -> { tmdb = tmdb.with("configured" to false); ok("configured" to false) }
        "test_tmdb" -> ok("ok" to tmdb.bool("configured"), "imageBase" to tmdb.text("imageBase"))
        "get_bangumi_config" -> CoreCallResult.Success(bangumi)
        "set_bangumi_config" -> { bangumi = JsonObject(bangumi + p.filterKeys { it in setOf("apiBase", "imageBase") }); ok("saved" to true) }
        "bangumi_calendar" -> ok("todayWeekday" to 1, "days" to (1..7).map { obj("weekday" to it, "items" to if (it in listOf(1, 3, 6)) listOf(anime) else emptyList()) })
        "bangumi_browse" -> ok("items" to listOf(anime), "total" to 1, "offset" to p.number("offset"), "limit" to p.number("limit", 20))
        "tmdb_home", "tmdb_discover", "tmdb_search", "tmdb_detail" -> if (!tmdb.bool("configured")) fail("TMDB_KEY_MISSING", "请配置 TMDB API Key") else when (method) {
            "tmdb_detail" -> catalogDetail("tmdb", p.text("kind", "tv"))
            "tmdb_search" -> results(p.text("query"), drama)
            else -> ok("items" to listOf(if (p.text("kind") == "movie") entry("tmdb", "movie", "10", "样本电影") else drama), "page" to 1, "totalPages" to 1)
        }
        "bangumi_search" -> results(p.text("keyword"), anime)
        "bangumi_detail" -> catalogDetail("bangumi", p.text("kind", "subject"))
        "unified_search" -> {
            val query = p.text("query")
            val limit = p.number("limit", 10).coerceIn(0, 20).toInt()
            val matches = listOf(drama, anime).filter { it.text("title").contains(query.trim(), true) }
                .groupBy { it.child("key").text("provider") }.mapValues { (_, items) -> items.take(limit) }
            ok("rawQuery" to query, "tmdb" to matches["tmdb"].orEmpty(), "bangumi" to matches["bangumi"].orEmpty(),
                "items" to matches.values.flatten(), "partialErrors" to emptyList<JsonObject>())
        }
        "suggest_titles" -> ok("rawQuery" to p.text("prefix"), "suggestions" to listOf(drama, anime).filter { it.text("title").contains(p.text("prefix"), true) })
        else -> fail("UNKNOWN_METHOD", "未知资料操作")
    }

    private fun sourceCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "source_pack.status" -> CoreCallResult.Success(packStatus())
        "source_pack.install_or_update", "source_pack.install_fixture" -> {
            previousPackVersion = packVersion.takeIf { pack }
            packVersion++
            ok("status" to packStatus(), "unchanged304" to false)
        }
        "source_pack.rollback" -> previousPackVersion?.let { previous ->
            packVersion = previous; previousPackVersion = null; ok("status" to packStatus(), "rolledBack" to true)
        } ?: fail("NOT_CONFIGURED", "没有可回滚的源包版本")
        "source_pack.uninstall" -> { packVersion = 0; previousPackVersion = null; ok("installed" to false) }
        "source_pack.list_sites" -> ok("sites" to packStatus().items("sites"))
        "source_pack.set_site_enabled" -> { if (p.bool("enabled")) disabledSites.remove(p.text("siteKey")) else disabledSites.add(p.text("siteKey")); ok("saved" to true) }
        "source_pack.search_sync" -> ok("requestId" to ids.incrementAndGet(), "rawQuery" to p.text("query"), "siteResults" to listOf(siteEvent(p.text("query")), siteEvent(p.text("query"), "mirror")), "outcome" to "completed")
        "source_pack.retry_site_search" -> ok("event" to siteEvent(p.text("query", "样本剧"), p.text("siteKey", "sample")))
        "source_pack.site_detail" -> if (!pack) fail("SOURCE_PACK_MISSING", "请安装源包") else {
            val key = p.child("mediaKey")
            ok("detail" to hit(key.text("siteKey", "sample")).with("lines" to listOf(line("main", "主线", "ep"), line("backup", "备用线", "b"), line("pan", "网盘", "p"))))
        }
        "source_pack.resolve_episode" -> if (p.text("lineKey") == "pan" && "quark" !in panAccounts) {
            ok("outcome" to "needsAuth", "authRequirement" to obj("requirementId" to "fixture-pan", "panId" to "quark"))
        } else ok("outcome" to "media", "playRequest" to media(requestId, p.text("lineName"), p.number("startPositionMs")))
        "pan.capabilities" -> ok("capabilities" to previewPanCapabilities())
        "pan.sms_send" -> ok("sessionId" to "preview-sms", "captchaRequired" to false, "message" to "示范验证码已发送")
        "pan.login_password", "pan.sms_verify" -> {
            val id = p.text("panId")
            panAccounts.add(id)
            emit(obj("kind" to "pan_auth_changed", "panId" to id))
            CoreCallResult.Success(previewPan(id).with("state" to "authorized"))
        }
        "pan.accounts" -> ok("accounts" to panAccounts.map { previewPan(it).with("state" to "authorized") })
        "pan.verify", "pan.verify_account" -> ok("state" to if (p.text("panId") in panAccounts) "authorized" else "missing")
        "pan.delete_creds" -> { panAccounts.remove(p.text("panId")); ok("deleted" to true) }
        "pan.open_auth" -> {
            val id = ids.incrementAndGet()
            val pan = p.text("panId", "quark")
            authRequests[id] = pan
            ok("requestId" to id, "panId" to pan, "purpose" to p.text("entry"), "accountState" to "missing", "methods" to listOf(obj("id" to "manual", "name" to "确认示范授权")))
        }
        "pan.start_auth" -> ok("authAttemptId" to p.number("requestId"), "state" to "waitingInput")
        "pan.advance_auth" -> {
            val pan = authRequests.remove(p.number("authAttemptId"))
            if (pan == null) fail("STALE_REQUEST", "授权请求已失效") else { panAccounts.add(pan); ok("state" to "authorized", "continuationResult" to "none") }
        }
        "pan.cancel_auth" -> { authRequests.remove(p.number("authAttemptId")); ok("cancelled" to true) }
        "pan.cleanup_temp_copies" -> ok("deletedCount" to 0, "skippedActiveCount" to 0, "failedCount" to 0)
        else -> fail("UNKNOWN_METHOD", "未知片源操作")
    }

    private fun libraryCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "watch_history" -> ok("items" to history.values.toList().asReversed(), "hasMore" to false)
        "continue_watching" -> ok("items" to history.values.toList().asReversed().filter { it.text("historyScope", "drama") == p.text("scope") })
        "remove_watch_history" -> { history.remove(p.child("mediaKey")); changed("watch_history"); ok("deleted" to true) }
        "clear_watch_history" -> { history.clear(); changed("watch_history"); ok("cleared" to true) }
        "list_catalog_favorites" -> ok("items" to catalogFavorites.values.filter { p.text("provider").isEmpty() || it.child("key").text("provider") == p.text("provider") })
        "list_source_favorites" -> ok("items" to sourceFavorites.values)
        "set_catalog_favorite" -> favorite(catalogFavorites, "key", "catalog_favorites", p)
        "set_source_favorite" -> favorite(sourceFavorites, "mediaKey", "source_favorites", p)
        "search_history" -> ok("items" to searchHistory.reversed().map { obj("keyword" to it) })
        "add_search_history" -> { searchHistory.remove(p.text("keyword")); searchHistory.add(p.text("keyword")); ok("saved" to true) }
        "clear_search_history" -> { searchHistory.clear(); ok("cleared" to true) }
        else -> fail("UNKNOWN_METHOD", "未知本地库操作")
    }

    private fun viewingCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "live.platforms" -> ok("platforms" to platforms.map { (id, name) -> obj("id" to id, "name" to name, "supportsGuest" to true, "supportsQrLogin" to (id == "bilibili"), "supportsManualCreds" to false, "canCast" to false, "canFavorite" to false) })
        "live.recommended", "live.category_rooms" -> ok("rooms" to platforms.filter { p.text("platform").isEmpty() || it.first == p.text("platform") }.flatMap { (id, name) -> (1..2).map { room(id, "$it", "$name 示范房间 $it") } }, "platformErrors" to obj())
        "live.categories" -> ok("categories" to listOf(obj("id" to "featured", "name" to "推荐"), obj("id" to "games", "name" to "游戏")))
        "live.enter_room" -> {
            val platform = p.text("platform")
            val id = p.text("roomId")
            when (id) {
                "offline" -> fail("ROOM_OFFLINE", "房间已下播")
                "expired" -> fail("LOGIN_EXPIRED", "直播登录已失效")
                "network" -> fail("NETWORK_ERROR", "直播网络请求失败")
                else -> {
                    val generation = ids.incrementAndGet()
                    scope.launch { delay(100); emit(obj("kind" to "live_danmaku", "generation" to generation, "items" to listOf(obj("text" to "欢迎观看示范直播")))) }
                    ok("room" to room(platform, id, "${platforms.toMap()[platform]} 示范房间 $id"), "playRequest" to media(generation, "默认线路"), "canCast" to false, "danmakuGeneration" to generation)
                }
            }
        }
        "live.stop_room", "lan.stop_receiver" -> ok("stopped" to true)
        "live.accounts" -> ok("accounts" to if (liveAccount) listOf(obj("platform" to "bilibili", "nickname" to "示范账号", "state" to "authorized")) else emptyList())
        "live.start_qr_login" -> ok("sessionId" to "preview-qr", "url" to "https://preview.invalid/bilibili")
        "live.poll_qr_login" -> { liveAccount = true; ok("state" to "authorized", "nickname" to "示范账号") }
        "live.cancel_qr_login" -> ok("cancelled" to true)
        "live.clear_account" -> { liveAccount = false; ok("cleared" to true) }
        else -> tvAndCastCall(method, p)
    }

    private fun tvAndCastCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "iptv.list_sources" -> ok("sources" to sources.values)
        "iptv.set_epg_offset" -> {
            val id = p.text("sourceId")
            sources[id]?.let { sources[id] = it.with("epgOffsetHours" to p.number("offsetHours")) }
            ok("saved" to true)
        }
        "iptv.list_channel_mappings" -> ok("mappings" to mappings.filterKeys { it.first == p.text("sourceId") }.values)
        "iptv.set_channel_mapping" -> { mappings[p.text("sourceId") to p.text("channelId")] = p; ok("saved" to true) }
        "iptv.delete_channel_mapping" -> { mappings.remove(p.text("sourceId") to p.text("channelId")); ok("deleted" to true) }
        "iptv.add_source" -> {
            val id = "user-${ids.incrementAndGet()}"
            val source = source(id, p.text("name"), p.text("url")).with("epgUrl" to p["epgUrl"])
            sources[id] = source
            ok("source" to source, "snapshot" to snapshot(id))
        }
        "iptv.remove_source" -> { sources.remove(p.text("sourceId")); mappings.keys.removeAll { it.first == p.text("sourceId") }; ok("removed" to true) }
        "iptv.get_snapshot" -> ok("snapshot" to p.text("sourceId").takeIf(sources::containsKey)?.let(::snapshot))
        "iptv.refresh_source" -> if (p.text("sourceId") == "demo-2") ok("snapshot" to snapshot("demo-2"), "refreshed" to false, "error" to obj("code" to "NETWORK_ERROR", "message" to "刷新失败，已保留频道表")) else ok("snapshot" to snapshot(p.text("sourceId")), "refreshed" to true)
        "iptv.get_epg" -> if (p.text("channelId") == "1") ok("current" to obj("title" to "示范新闻"), "next" to obj("title" to "示范节目"), "canCatchup" to false) else ok("programmes" to emptyList<JsonObject>(), "canCatchup" to false)
        "iptv.get_last_channel" -> ok("record" to lastChannel)
        "iptv.select_channel" -> {
            val id = ids.incrementAndGet()
            pendingChannels.clear()
            pendingChannels[id] = p.with("channelName" to "示范频道 ${p.text("channelId")}")
            ok("playRequest" to media(id, "线路 ${p.number("lineIndex") + 1}"), "channel" to obj("id" to p.text("channelId"), "name" to pendingChannels.getValue(id).text("channelName")))
        }
        "iptv.confirm_first_frame" -> { val selected = pendingChannels.remove(p.number("requestId")); if (selected != null) lastChannel = selected; ok("committed" to (selected != null)) }
        "cast.discover" -> ok("devices" to listOf(obj("id" to "preview-tv", "name" to "示范 DLNA 电视")))
        "cast.start" -> if (p.text("scene") !in setOf("vod", "iptv")) fail("UNSUPPORTED_SCENE", "平台直播不支持投屏") else {
            cast = obj("active" to true, "deviceId" to p.text("deviceId"), "title" to p.text("title"), "positionMs" to p.number("startPositionMs"), "playing" to true)
            ok("castState" to cast)
        }
        "cast.control" -> {
            val position = cast.number("positionMs")
            cast = when (p.text("action")) {
                "stop", "transfer_back" -> obj("active" to false)
                "seek" -> cast.with("positionMs" to p.number("positionMs"))
                else -> cast.with("playing" to (p.text("action") == "play"))
            }
            ok("castState" to cast, "resumeLocalPositionMs" to position)
        }
        "cast.status" -> ok("castState" to cast)
        "lan.start_receiver" -> ok("running" to true, "url" to "http://127.0.0.1/", "udn" to "preview-tv")
        "lan.stop_receiver" -> ok("running" to false)
        "lan.publish_receiver_feedback" -> ok("published" to true)
        "lan.start_search_input" -> ok("sessionId" to "preview-search", "url" to "http://127.0.0.1:49152/search-input#previewtoken", "expiresAtMs" to Long.MAX_VALUE)
        "lan.stop_search_input" -> ok("stopped" to true)
        else -> fail("UNKNOWN_METHOD", "未知播放场景操作")
    }

    private fun playbackCall(method: String, p: JsonObject): CoreCallResult = when (method) {
        "state" -> CoreCallResult.Success(playbackState())
        "select" -> { active = p.child("target"); if (active.child("mediaKey").isEmpty()) active = active.with("mediaKey" to mediaKey); newPlayback() }
        "retry" -> newPlayback()
        "stop" -> { requestId++; phase = "idle"; active = obj(); playbackError = null; ok("state" to playbackState()) }
        "engine_event" -> playbackEvent(p)
        "line_switch" -> {
            val previous = active.text("episodeName", if (active.text("episodeKey").endsWith("2")) "第2集" else "第1集")
            val candidates = p.items("targetEpisodes").filter { it.text("name", it.text("episodeName")) == previous }
            val window = p.child("seekWindow")
            val canSeek = window.number("endMs") > window.number("startMs")
            ok("matchedEpisode" to candidates.singleOrNull(), "ambiguous" to (candidates.size != 1), "canSeek" to canSeek,
                "seekTargetMs" to if (canSeek) p.number("currentPositionMs").coerceIn(window.number("startMs"), window.number("endMs")) else null, "state" to playbackState())
        }
        "bind_thumb" -> { val key = p.child("mediaKey"); val record = history[key]; if (record != null) history[key] = record.with("thumbRef" to p["thumbRef"]); ok("bound" to (record != null)) }
        "proxy_stats" -> ok("upstreamMediaBytes" to 0)
        else -> fail("UNKNOWN_METHOD", "未知播放器操作")
    }

    private fun playbackEvent(p: JsonObject): CoreCallResult {
        var commits = emptyList<JsonObject>()
        if (p.number("requestId") == requestId) when (p.text("type")) {
            "resolved" -> if (phase == "resolving") phase = "waitingFirstFrame"
            "firstFrame" -> if (phase == "waitingFirstFrame") {
                phase = "playing"
                confirmedEpisode = active.text("episodeKey")
                val key = active.child("mediaKey")
                history.remove(key)
                val recordFields = setOf("mediaKey", "lineKey", "lineName", "episodeKey", "episodeName", "title", "posterUrl", "siteName", "packName", "historyScope")
                history[key] = JsonObject(active.filterKeys(recordFields::contains)).with(
                    "positionMs" to p.number("positionMs"), "durationMs" to p.number("durationMs"), "updatedAtMs" to System.currentTimeMillis(),
                )
                commits = listOf(obj("requestId" to requestId, "episodeKey" to confirmedEpisode))
                changed("watch_history")
            }
            "failed" -> if (phase != "idle") { phase = "failed"; playbackError = p.text("errorCode", "PLAYBACK_FAILED") }
            "progress" -> if (phase == "playing") {
                val key = active.child("mediaKey")
                history[key]?.let { history[key] = it.with("positionMs" to p["positionMs"], "durationMs" to p["durationMs"]) }
            }
            "ended" -> if (phase == "playing") phase = "ended"
        }
        return ok("state" to playbackState(), "commits" to commits)
    }

    override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
        val keyword = Json.parseToJsonElement(paramsJson).asObject().text("query")
        val id = ids.incrementAndGet()
        searches[id] = onEvent
        scope.launch {
            delay(15)
            val sites = synchronized(this@PreviewIrisCoreGateway) { listOf(siteEvent(keyword), siteEvent(keyword, "mirror")) }
            for (site in sites) {
                val listener = searches[id] ?: return@launch
                listener(obj("kind" to "search_site_finished", "requestId" to id, "event" to site).toString())
                delay(15)
            }
            searches.remove(id)?.invoke(obj("kind" to "search_finished", "requestId" to id, "outcome" to "completed").toString())
        }
        return id
    }
    override fun cancelRequest(requestId: Long) { searches.remove(requestId)?.invoke(obj("kind" to "search_finished", "requestId" to requestId, "outcome" to "cancelled").toString()) }
    override fun subscribeEvents(onEvent: (String) -> Unit) = ids.incrementAndGet().also { subscriptions[it] = onEvent }
    override fun unsubscribeEvents(subId: Long) { subscriptions.remove(subId) }
    override fun close() { searches.clear(); subscriptions.clear(); scope.cancel() }

    private fun emit(event: JsonObject) = subscriptions.values.forEach { it(event.toString()) }
    private fun changed(collection: String) = emit(obj("kind" to "library_changed", "collection" to collection))
    private fun autoNext() = settings["vod_auto_next_enabled"] != "false"
    private fun newPlayback(): CoreCallResult { requestId++; phase = "resolving"; playbackError = null; return ok("state" to playbackState()) }
    private fun playbackState() = obj("requestId" to requestId, "phase" to phase, "activeEpisode" to active.text("episodeKey").ifEmpty { null }, "confirmedEpisode" to confirmedEpisode, "errorCode" to playbackError)
    private fun favorite(records: MutableMap<JsonObject, JsonObject>, key: String, collection: String, p: JsonObject): CoreCallResult {
        if (p.bool("desired")) records[p.child(key)] = JsonObject(p - "desired") else records.remove(p.child(key))
        changed(collection)
        return ok("favorited" to p.bool("desired"))
    }
    private fun packStatus(): JsonObject {
        val sites = if (pack) listOf("sample", "mirror").map { site -> obj("siteKey" to site, "tier" to 2, "name" to siteName(site), "enabled" to (site !in disabledSites)) } else emptyList()
        return obj("installed" to pack, "packId" to "fixture", "name" to "示范源包", "version" to packVersion.toString(), "configId" to "fixture", "siteCount" to sites.size, "sites" to sites)
    }
    private fun siteName(site: String) = if (site == "sample") "示范站" else "备用站"
    private fun hit(site: String) = obj("mediaKey" to mediaKey.with("site_key" to site), "title" to "样本剧", "siteName" to siteName(site), "packName" to "示范源包")
    private fun siteEvent(keyword: String, site: String = "sample") = obj("siteKey" to site, "tier" to 2, "siteName" to siteName(site), "hits" to if (pack && site !in disabledSites && listOf("样本剧", "样本动画").any { it.contains(keyword, true) }) listOf(hit(site)) else emptyList())
    private fun line(id: String, name: String, prefix: String) = obj("lineKey" to id, "lineName" to name, "episodes" to (1..2).map { obj("episodeKey" to "$prefix$it", "episodeName" to "第${it}集", "name" to "第${it}集", "episodeToken" to "$prefix$it") })
    private fun entry(provider: String, kind: String, id: String, title: String) = obj("key" to obj("provider" to provider, "kind" to kind, "id" to id), "title" to title)
    private fun results(query: String, entry: JsonObject): CoreCallResult {
        val entries = listOf(entry).filter { it.text("title").contains(query, true) }
        return ok("items" to entries, "empty" to entries.isEmpty(), "rawQuery" to query, "page" to 1, "totalPages" to 1, "total" to entries.size)
    }
    private fun catalogDetail(provider: String, kind: String): CoreCallResult {
        val bangumi = provider == "bangumi"
        val work = if (bangumi) anime else drama
        val person = entry(provider, "person", if (bangumi) "12" else "9", if (bangumi) "示范声优" else "示范演员")
        val character = entry(provider, "character", "11", "示范角色")
        if (kind == "person" || kind == "character") {
            val entity = if (kind == "person") person else character
            return ok("item" to entity, "person" to entity.with("name" to entity.text("title")), "appearances" to listOf(work))
        }
        val summary = obj("item" to work, "airDate" to "2025-04-01", "backdropUrl" to "https://preview.invalid/backdrop.jpg",
            "stills" to listOf("https://preview.invalid/still.jpg"), "related" to listOf(work),
            "credits" to listOf(obj("person" to person.with("name" to person.text("title")))))
        return CoreCallResult.Success(if (bangumi) summary.with("rank" to 42, "ratingCounts" to obj("8" to 24, "10" to 12),
            "episodes" to (0..1).map { obj("id" to "$it", "sort" to 1, "epType" to it, "name" to if (it == 0) "第一集" else "特别篇") },
            "characters" to listOf(obj("character" to character)), "persons" to listOf(obj("person" to person)))
        else summary.with("trailers" to listOf(obj("name" to "预告片", "kind" to "Trailer", "url" to "https://preview.invalid/trailer"))))
    }
    private fun room(platform: String, id: String, title: String) = obj("platform" to platform, "roomId" to id, "title" to title, "isLive" to true, "canAutoPlay" to true)
    private fun source(id: String, name: String, url: String) = obj("id" to id, "epgOffsetHours" to 0, "sourceId" to id, "name" to name, "url" to url)
    private fun snapshot(id: String) = obj("sourceId" to id, "epgOffsetHours" to sources[id]?.number("epgOffsetHours"), "groups" to listOf(obj("name" to "综合", "channels" to (1..3).map { obj("id" to "$it", "channelId" to "$it", "number" to it, "name" to "示范频道 $it", "lines" to listOf(obj("name" to "主线"), obj("name" to "备线"))) })))
    private fun media(id: Long, line: String, position: Long = 0) = obj("requestId" to id, "uri" to "preview://video", "lineName" to line, "startPositionMs" to position)
    private fun ok(vararg fields: Pair<String, Any?>) = CoreCallResult.Success(obj(*fields))
    private fun fail(code: String, message: String) = CoreCallResult.Failure(CoreError(code, message))
    private companion object { val BACKUP_KEYS = setOf("dark_theme", "vod_auto_next_enabled", "default_player_engine", "always_show_playback_info") }
}
