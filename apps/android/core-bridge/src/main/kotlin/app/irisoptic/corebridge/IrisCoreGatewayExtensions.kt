package app.irisoptic.corebridge

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private suspend fun IrisCoreGateway.rpc(method: String, vararg params: Pair<String, Any?>): CoreCallResult =
    callJson(method, obj(*params).toString())

suspend fun IrisCoreGateway.getTorrentCacheStatus(): CoreCallResult = callJson("torrent.get_cache_status")

suspend fun IrisCoreGateway.setTorrentCacheLimit(limitBytes: Long = 2L * 1024 * 1024 * 1024): CoreCallResult =
    rpc("torrent.set_cache_limit", "limitBytes" to limitBytes)

suspend fun IrisCoreGateway.clearTorrentCache(): CoreCallResult = callJson("torrent.clear_cache")

suspend fun IrisCoreGateway.tmdbDetailCore(key: JsonObject): CoreCallResult =
    rpc("catalog.tmdb_detail_core", "key" to key)

suspend fun IrisCoreGateway.tmdbPerson(id: Long): CoreCallResult = rpc("catalog.tmdb_person", "id" to id)

suspend fun IrisCoreGateway.tmdbCollection(id: Long): CoreCallResult = rpc("catalog.tmdb_collection", "id" to id)

suspend fun IrisCoreGateway.tmdbEpisode(id: Long, seasonNumber: Int, episodeNumber: Int): CoreCallResult =
    rpc("catalog.tmdb_episode", "id" to id, "seasonNumber" to seasonNumber, "episodeNumber" to episodeNumber)

suspend fun IrisCoreGateway.tmdbMovieShelves(page: Int = 1): CoreCallResult = rpc("catalog.tmdb_movie_shelves", "page" to page)

suspend fun IrisCoreGateway.tmdbTvShelves(page: Int = 1): CoreCallResult = rpc("catalog.tmdb_tv_shelves", "page" to page)

suspend fun IrisCoreGateway.tmdbShelf(kind: String, page: Int = 1): CoreCallResult =
    rpc("catalog.tmdb_shelf", "kind" to kind, "page" to page)

suspend fun IrisCoreGateway.tmdbDiscover(
    kind: String,
    page: Int = 1,
    region: String? = null,
    language: String? = null,
    year: Int? = null,
    withGenres: String? = null,
    withoutGenres: String? = null,
    sortBy: String? = null,
    extra: JsonObject = obj(),
): CoreCallResult = rpc(
    "catalog.tmdb_discover", "kind" to kind, "page" to page,
    "filter" to obj(
        "region" to region, "language" to language, "year" to year, "withGenres" to withGenres,
        "withoutGenres" to withoutGenres, "sortBy" to sortBy, "extra" to extra,
    ),
)

suspend fun IrisCoreGateway.bangumiFilter(
    keyword: String = "",
    sort: String = "",
    tags: List<String> = emptyList(),
    metaTags: List<String> = emptyList(),
    airDate: List<String> = emptyList(),
    rating: List<String> = emptyList(),
    ratingCount: List<String> = emptyList(),
    rank: List<String> = emptyList(),
    year: Int? = null,
    month: Int? = null,
    quarter: Int? = null,
    page: Int = 1,
    limit: Int = 20,
    offset: Int? = null,
): CoreCallResult = rpc(
    "catalog.bangumi_filter", "keyword" to keyword, "sort" to sort, "tags" to tags,
    "metaTags" to metaTags, "airDate" to airDate, "rating" to rating, "ratingCount" to ratingCount,
    "rank" to rank, "year" to year, "month" to month, "quarter" to quarter,
    "page" to page, "limit" to limit, "offset" to offset,
)

suspend fun IrisCoreGateway.bangumiArt(subjectId: Long, includeEpisodeStills: Boolean = false): CoreCallResult =
    rpc("catalog.bangumi_art", "subjectId" to subjectId, "includeEpisodeStills" to includeEpisodeStills)

suspend fun IrisCoreGateway.bangumiArtBatch(
    subjectIds: List<Long>,
    includeEpisodeStills: Boolean = false,
): CoreCallResult = rpc("catalog.bangumi_art_batch", "subjectIds" to subjectIds, "includeEpisodeStills" to includeEpisodeStills)

suspend fun IrisCoreGateway.getBangumiConfig(): CoreCallResult = callJson("catalog.get_bangumi_config")

/** Omitted fields keep their previous values. An empty access token clears the saved token. */
suspend fun IrisCoreGateway.setBangumiConfig(
    apiBase: String? = null,
    imageBase: String? = null,
    accessToken: String? = null,
): CoreCallResult = callJson("catalog.set_bangumi_config", obj(
    *listOf("apiBase" to apiBase, "imageBase" to imageBase, "accessToken" to accessToken)
        .filter { it.second != null }.toTypedArray(),
).toString())

suspend fun IrisCoreGateway.bangumiCalendar(forceRefresh: Boolean = false): CoreCallResult =
    rpc("catalog.bangumi_calendar", "forceRefresh" to forceRefresh)

suspend fun IrisCoreGateway.bangumiBrowse(
    offset: Int,
    limit: Int,
    tag: String? = null,
    year: Int? = null,
    sort: String? = null,
    season: String? = null,
    forceRefresh: Boolean = false,
): CoreCallResult = rpc(
    "catalog.bangumi_browse", "offset" to offset, "limit" to limit, "tag" to tag,
    "year" to year, "sort" to sort, "season" to season, "forceRefresh" to forceRefresh,
)

suspend fun IrisCoreGateway.bangumiDetail(
    id: String,
    kind: String = "subject",
    includeEpisodeStills: Boolean = false,
): CoreCallResult = rpc("catalog.bangumi_detail", "id" to id, "kind" to kind, "includeEpisodeStills" to includeEpisodeStills)

suspend fun IrisCoreGateway.listPacks(): CoreCallResult = callJson("sources.list_packs")

suspend fun IrisCoreGateway.importLocalPack(path: String, activate: Boolean = false): CoreCallResult =
    rpc("sources.import_local", "path" to path, "activate" to activate)

suspend fun IrisCoreGateway.switchPack(packId: String): CoreCallResult = rpc("sources.switch_pack", "packId" to packId)

suspend fun IrisCoreGateway.removePack(packId: String): CoreCallResult = rpc("sources.remove_pack", "packId" to packId)

suspend fun IrisCoreGateway.checkPackUpdates(packId: String? = null, autoApply: Boolean = false): CoreCallResult =
    rpc("sources.check_updates", "packId" to packId, "autoApply" to autoApply)

suspend fun IrisCoreGateway.searchSources(query: String, siteKeys: List<String>? = null): CoreCallResult =
    rpc("sources.search", "query" to query, "siteKeys" to siteKeys)

suspend fun IrisCoreGateway.retrySiteSearch(requestId: Long, siteKey: String): CoreCallResult =
    rpc("source_pack.retry_site_search", "requestId" to requestId, "siteKey" to siteKey)

suspend fun IrisCoreGateway.enterLiveRoom(
    platform: String,
    roomId: String,
    qualityId: String? = null,
    lineIndex: Int = 0,
): CoreCallResult = rpc("live.enter_room", "platform" to platform, "roomId" to roomId, "qualityId" to qualityId, "lineIndex" to lineIndex)

suspend fun IrisCoreGateway.getIptvEpg(
    sourceId: String,
    groupName: String,
    channelId: String,
    atMs: Long? = null,
    startAtMs: Long? = null,
    endAtMs: Long? = null,
    days: Int? = null,
    forceRefresh: Boolean = false,
): CoreCallResult = rpc(
    "iptv.get_epg", "sourceId" to sourceId, "groupName" to groupName, "channelId" to channelId,
    "atMs" to atMs, "startAtMs" to startAtMs, "endAtMs" to endAtMs, "days" to days, "forceRefresh" to forceRefresh,
)

suspend fun IrisCoreGateway.importIptvContent(name: String, content: String, epgUrl: String? = null): CoreCallResult =
    rpc("iptv.import_local", "name" to name, "content" to content, "epgUrl" to epgUrl)

suspend fun IrisCoreGateway.importIptvFile(name: String, path: String, epgUrl: String? = null): CoreCallResult =
    rpc("iptv.import_local", "name" to name, "path" to path, "epgUrl" to epgUrl)

suspend fun IrisCoreGateway.refreshIptvSource(sourceId: String): CoreCallResult =
    rpc("iptv.refresh_source", "sourceId" to sourceId)

suspend fun IrisCoreGateway.followedAnchors(): CoreCallResult = callJson("library.followed_anchors")

suspend fun IrisCoreGateway.followAnchor(
    platform: String,
    roomId: String,
    anchorName: String,
    avatar: String? = null,
    title: String? = null,
): CoreCallResult = rpc(
    "library.follow_anchor", "platform" to platform, "roomId" to roomId,
    "anchorName" to anchorName, "avatar" to avatar, "title" to title,
)

suspend fun IrisCoreGateway.unfollowAnchor(platform: String, roomId: String): CoreCallResult =
    rpc("library.unfollow_anchor", "platform" to platform, "roomId" to roomId)

suspend fun IrisCoreGateway.favoriteChannels(): CoreCallResult = callJson("library.favorite_channels")

suspend fun IrisCoreGateway.favoriteChannel(
    channelId: String,
    name: String,
    group: String? = null,
    logo: String? = null,
    url: String? = null,
): CoreCallResult = rpc("library.favorite_channel", "channelId" to channelId, "name" to name, "group" to group, "logo" to logo, "url" to url)

suspend fun IrisCoreGateway.unfavoriteChannel(channelId: String): CoreCallResult = rpc("library.unfavorite_channel", "channelId" to channelId)

suspend fun IrisCoreGateway.searchHistory(limit: Int? = null): CoreCallResult = rpc("library.search_history", "limit" to limit)

suspend fun IrisCoreGateway.addSearchHistory(keyword: String): CoreCallResult = rpc("library.add_search_history", "keyword" to keyword)

suspend fun IrisCoreGateway.removeSearchHistory(keyword: String): CoreCallResult = rpc("library.remove_search_history", "keyword" to keyword)

suspend fun IrisCoreGateway.clearSearchHistory(): CoreCallResult = callJson("library.clear_search_history")

suspend fun IrisCoreGateway.getSetting(key: String): CoreCallResult = rpc("settings.get", "key" to key)

suspend fun IrisCoreGateway.setSetting(key: String, value: String): CoreCallResult = rpc("settings.set", "key" to key, "value" to value)

suspend fun IrisCoreGateway.getGlassTransparency(): CoreCallResult = getSetting("glassTransparency")

suspend fun IrisCoreGateway.setGlassTransparency(value: Double): CoreCallResult = setSetting("glassTransparency", value.toString())

suspend fun IrisCoreGateway.getCatalogPreferences(): CoreCallResult = getSetting("catalogPreferences")

suspend fun IrisCoreGateway.setCatalogPreferences(
    language: String,
    region: String,
    certification: String,
    includeAdult: Boolean,
    watchRegion: String? = null,
): CoreCallResult {
    val params = obj(
        "language" to language, "region" to region, "certification" to certification, "includeAdult" to includeAdult,
    )
    return if (watchRegion == null) setSetting("catalogPreferences", params.toString())
    else callJson("catalog.set_preferences", params.with("watchRegion" to watchRegion).toString())
}

suspend fun IrisCoreGateway.getLiveDanmakuBlocklist(): CoreCallResult = getSetting("liveDanmakuBlocklist")

suspend fun IrisCoreGateway.liveRecommended(platform: String? = null, page: Int = 1): CoreCallResult =
    rpc("live.recommended", "platform" to platform, "page" to page)

suspend fun IrisCoreGateway.setLiveDanmakuBlocklist(items: List<String>): CoreCallResult =
    setSetting("liveDanmakuBlocklist", JsonArray(items.map(::JsonPrimitive)).toString())

suspend fun IrisCoreGateway.exportBackup(): CoreCallResult = callJson("backup.export")

/** The core accepts a backup object or a string containing the backup JSON. */
suspend fun IrisCoreGateway.restoreBackup(payload: JsonElement, overwriteExisting: Boolean): CoreCallResult =
    rpc("backup.restore", "payload" to payload, "overwriteExisting" to overwriteExisting)

suspend fun IrisCoreGateway.getRenderTierOverride(): CoreCallResult = getSetting("appearance.renderTierOverride")

suspend fun IrisCoreGateway.setRenderTierOverride(value: String): CoreCallResult = setSetting("appearance.renderTierOverride", value)

suspend fun IrisCoreGateway.panCapabilities(): CoreCallResult = callJson("pan.capabilities")

suspend fun IrisCoreGateway.panAccounts(): CoreCallResult = callJson("pan.accounts")

suspend fun IrisCoreGateway.verifyPan(panId: String): CoreCallResult = rpc("pan.verify", "panId" to panId)

suspend fun IrisCoreGateway.deletePanCredentials(panId: String): CoreCallResult = rpc("pan.delete_creds", "panId" to panId)

suspend fun IrisCoreGateway.openPanSettingsAuth(panId: String): CoreCallResult =
    rpc("pan.open_auth", "entry" to "settings", "panId" to panId)

suspend fun IrisCoreGateway.openPanPlaybackAuth(requirementId: String): CoreCallResult =
    rpc("pan.open_auth", "entry" to "playback", "requirementId" to requirementId)

suspend fun IrisCoreGateway.startPanAuth(requestId: String, methodId: String): CoreCallResult =
    rpc("pan.start_auth", "requestId" to requestId, "methodId" to methodId)

suspend fun IrisCoreGateway.submitPanAuthFields(authAttemptId: String, fields: Map<String, String>): CoreCallResult =
    advancePanAuth(authAttemptId, obj("type" to "manual", "fields" to obj(*fields.toList().toTypedArray())))

suspend fun IrisCoreGateway.pollPanAuth(authAttemptId: String): CoreCallResult = advancePanAuth(authAttemptId, obj("type" to "poll"))

suspend fun IrisCoreGateway.submitPanBrowserCallback(authAttemptId: String, panId: String, url: String): CoreCallResult =
    advancePanAuth(authAttemptId, obj("type" to "browserCallback", "panId" to panId, "url" to url))

private suspend fun IrisCoreGateway.advancePanAuth(authAttemptId: String, input: JsonObject): CoreCallResult =
    rpc("pan.advance_auth", "authAttemptId" to authAttemptId, "input" to input)

suspend fun IrisCoreGateway.cancelPanAuth(authAttemptId: String): CoreCallResult = rpc("pan.cancel_auth", "authAttemptId" to authAttemptId)

suspend fun IrisCoreGateway.cleanupPanTempCopies(panId: String? = null): CoreCallResult = rpc("pan.cleanup_temp_copies", "panId" to panId)

suspend fun IrisCoreGateway.discoverCastDevices(timeoutMs: Long? = null): CoreCallResult = rpc("cast.discover", "timeoutMs" to timeoutMs)

suspend fun IrisCoreGateway.startCast(
    scene: String,
    deviceId: String,
    mediaUri: String,
    startPositionMs: Long,
    title: String,
    mimeType: String? = null,
    headers: Map<String, String> = emptyMap(),
): CoreCallResult = rpc(
    "cast.start", "scene" to scene, "deviceId" to deviceId, "mediaUri" to mediaUri,
    "startPositionMs" to startPositionMs, "title" to title, "mimeType" to mimeType,
    "headers" to obj(*headers.toList().toTypedArray()),
)

suspend fun IrisCoreGateway.controlCast(action: String, positionMs: Long? = null): CoreCallResult =
    rpc("cast.control", "action" to action, "positionMs" to positionMs)

suspend fun IrisCoreGateway.castStatus(): CoreCallResult = callJson("cast.status")

suspend fun IrisCoreGateway.loginPanPassword(panId: String, account: String, password: String): CoreCallResult =
    rpc("pan.login_password", "panId" to panId, "account" to account, "password" to password)

suspend fun IrisCoreGateway.sendPanSmsCode(
    panId: String, phone: String, captchaToken: String? = null, captchaCode: String? = null,
): CoreCallResult = rpc("pan.sms_send", "panId" to panId, "phone" to phone,
    *listOfNotNull(captchaToken?.let { "captchaToken" to it }, captchaCode?.let { "captchaCode" to it }).toTypedArray())

suspend fun IrisCoreGateway.verifyPanSmsCode(
    panId: String, phone: String, code: String, sessionId: String? = null, deviceId: String? = null,
): CoreCallResult = rpc("pan.sms_verify", "panId" to panId, "phone" to phone, "code" to code,
    *listOfNotNull(sessionId?.let { "sessionId" to it }, deviceId?.let { "deviceId" to it }).toTypedArray())

suspend fun IrisCoreGateway.verifyPanAccount(panId: String): CoreCallResult =
    rpc("pan.verify_account", "panId" to panId)

suspend fun IrisCoreGateway.setIptvEpgOffset(sourceId: String, offsetHours: Int): CoreCallResult =
    rpc("iptv.set_epg_offset", "sourceId" to sourceId, "offsetHours" to offsetHours)

suspend fun IrisCoreGateway.listIptvChannelMappings(sourceId: String): CoreCallResult =
    rpc("iptv.list_channel_mappings", "sourceId" to sourceId)

suspend fun IrisCoreGateway.setIptvChannelMapping(sourceId: String, channelId: String, epgChannelId: String): CoreCallResult =
    rpc("iptv.set_channel_mapping", "sourceId" to sourceId, "channelId" to channelId, "epgChannelId" to epgChannelId)

suspend fun IrisCoreGateway.deleteIptvChannelMapping(sourceId: String, channelId: String): CoreCallResult =
    rpc("iptv.delete_channel_mapping", "sourceId" to sourceId, "channelId" to channelId)
