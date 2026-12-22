package app.irisoptic.uimobile.version

import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.search.supportsDetail
import app.irisoptic.uimobile.search.supportsPlay
import app.irisoptic.uimobile.shell.normalizedPanAuth
import kotlinx.serialization.json.JsonObject

@Immutable
data class VersionProgressUi(
    val ratio: Float,
    val label: String,
    val isFinished: Boolean,
    val resumePositionMs: Long,
)

@Immutable
data class VersionEpisodeUi(
    val key: String,
    val name: String,
    val index: Int,
    val sizeLabel: String?,
    val qualityLabel: String?,
    val durationLabel: String?,
    val progress: VersionProgressUi?,
    val raw: JsonObject,
)

@Immutable
data class VersionLineUi(
    val key: String,
    val name: String,
    val panBadge: String?,
    val episodes: List<VersionEpisodeUi>,
    val raw: JsonObject,
)

@Immutable
data class VersionFileUi(
    val id: String,
    val name: String,
    val index: Int,
    val sizeLabel: String?,
    val qualityLabel: String?,
    val progress: VersionProgressUi?,
    val raw: JsonObject,
)

@Immutable
data class VersionPanAuthUi(
    val panId: String,
    val panName: String,
    val message: String,
)

@Immutable
data class VersionUnavailableReason(
    val title: String,
    val description: String,
    val canRetry: Boolean = true,
)

@Immutable
data class VersionDetailUi(
    val title: String,
    val posterUrl: String?,
    val siteKey: String,
    val siteName: String,
    val panBadge: String?,
    val remarks: String,
    val remarkTags: List<String>,
    val packName: String,
    val mediaKey: MediaKey?,
    val historyScope: String,
    val lines: List<VersionLineUi>,
    val files: List<VersionFileUi>,
    val activeLineKey: String?,
    val isFavorited: Boolean,
    val auth: VersionPanAuthUi?,
    val unavailable: VersionUnavailableReason?,
    val favoritePayload: JsonObject?,
    val needsSourceSearch: Boolean = false,
    val activeEpisodeKey: String? = null,
    val activeFileId: String? = null,
)

const val VERSION_EPISODE_PAGE_SIZE: Int = 24

fun MediaKey.toDetailCacheKey(): String = "$configId:$siteKey:$itemId"

private val namespacedConfigIds = setOf("pack", "local", "builtin", "remote", "sub")

fun parseMediaKeyFromDetailKey(detailKey: String?): MediaKey? {
    val raw = detailKey?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val parts = raw.split(':', limit = 4)
    if (parts.size < 3) return null
    val namespaced = parts.size == 4 && parts[0] in namespacedConfigIds
    val configId = if (namespaced) "${parts[0]}:${parts[1]}" else parts[0]
    val siteKey = if (namespaced) parts[2] else parts[1]
    val itemId = if (namespaced) parts[3] else parts.drop(2).joinToString(":")
    if (namespaced && parts[1].isBlank()) return null
    if (configId.isBlank() || siteKey.isBlank() || itemId.isBlank()) return null
    return MediaKey(configId = configId, siteKey = siteKey, itemId = itemId)
}

internal fun resolveVersionMediaKey(route: MobileRoute.Version, sourceState: SourceSearchState): MediaKey? {
    if (route.configId.isNotBlank() && route.siteKey.isNotBlank() && route.itemId.isNotBlank()) {
        return MediaKey(route.configId, route.siteKey, route.itemId)
    }
    val detailKey = route.detailKey?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val currentKey = sourceState.detail?.let(::extractMediaKey)
    if (currentKey?.toDetailCacheKey() == detailKey) return currentKey
    val cachedKey = sourceState.sourceDetailFor(detailKey)?.let(::extractMediaKey)
    if (cachedKey?.toDetailCacheKey() == detailKey) return cachedKey
    val requestKey = sourceState.detailKey
    if (requestKey?.toDetailCacheKey() == detailKey) return requestKey
    return parseMediaKeyFromDetailKey(detailKey)
}

private fun SourceSearchState.siteMetadata(key: String): JsonObject? =
    pack.items("sites").firstOrNull { it.text("siteKey", it.text("key")) == key }

internal fun shouldRequestVersionDetail(key: MediaKey?, sourceState: SourceSearchState): Boolean {
    if (key == null) return false
    if (sourceState.siteMetadata(key.siteKey)?.supportsDetail() == false) return false
    if (sourceState.detailKey != key) return true
    return !sourceState.loadingDetail && sourceState.detail.isNullOrEmpty() &&
        sourceState.detailError == null && sourceState.sourceDetailFor(key.toDetailCacheKey()) == null
}

fun resolveMatchedSourceDetail(
    route: MobileRoute.Version,
    state: SourceSearchState,
    cachedDetail: JsonObject?,
): JsonObject? {
    val expectedKey = resolveVersionMediaKey(route, state)
    val routeDetailKey = expectedKey?.toDetailCacheKey() ?: route.detailKey?.trim()?.takeIf(String::isNotEmpty)
    if (routeDetailKey != null) {
        val cached = cachedDetail.takeIf { route.detailKey?.trim() == routeDetailKey }
            ?: state.sourceDetailFor(routeDetailKey)
        if (!cached.isNullOrEmpty() && cachedDetailMatches(cached, expectedKey)) return cached
        val currentDetail = state.detail?.takeIf { it.isNotEmpty() } ?: return null
        val embeddedKey = extractMediaKey(currentDetail)
        if (embeddedKey != null) {
            return currentDetail.takeIf {
                if (expectedKey != null) embeddedKey == expectedKey else embeddedKey.toDetailCacheKey() == routeDetailKey
            }
        }
        return if (state.detailKey?.toDetailCacheKey() == routeDetailKey) currentDetail else null
    }

    val currentDetail = state.detail?.takeIf { it.isNotEmpty() } ?: return null
    val detailMediaKey = extractMediaKey(currentDetail) ?: state.detailKey ?: return null
    val idMatches = route.id.isNotBlank() && detailMediaKey.itemId == route.id
    if (!idMatches) return null
    return if (isTitleCompatible(route.title, currentDetail.text("title"))) currentDetail else null
}

private fun cachedDetailMatches(detail: JsonObject, expectedKey: MediaKey?): Boolean =
    extractMediaKey(detail)?.let { expectedKey == null || it == expectedKey } ?: true

fun parseVersionDetail(
    sourceState: SourceSearchState,
    libraryState: LibraryState,
    route: MobileRoute.Version,
    cachedDetail: JsonObject? = route.detailKey?.let(sourceState::sourceDetailFor),
): VersionDetailUi {
    val routeMediaKey = resolveVersionMediaKey(route, sourceState)
    val detail = resolveMatchedSourceDetail(route, sourceState, cachedDetail)
    val seed = resolveMatchedSeed(route, routeMediaKey, sourceState)
    val effective = detail ?: seed ?: obj()
    val mediaKey = resolveMatchedMediaKey(routeMediaKey, detail, sourceState)
    val isBoundToCurrentState = if (routeMediaKey != null) {
        sourceState.detailKey == routeMediaKey ||
            sourceState.detail?.let(::extractMediaKey) == routeMediaKey
    } else {
        detail != null
    }
    val title = effective.text("title").ifBlank { route.title.ifBlank { "片源版本" } }
    val posterUrl = effective.text("posterUrl").ifBlank { effective.text("pic") }.ifBlank { null }
    val siteKey = mediaKey?.siteKey?.ifBlank { effective.text("siteKey") } ?: effective.text("siteKey")
    val siteName = effective.text("siteName").ifBlank {
        resolveSiteName(sourceState.pack, siteKey).ifBlank { "片源站点" }
    }
    val remarks = effective.text("remarks").ifBlank { effective.text("note") }
    val packName = effective.text("packName").ifBlank { sourceState.pack.text("name") }
    val matchedSelection = sourceState.selection?.takeIf { sel ->
        val selKey = MediaKey.fromJson(sel.child("mediaKey")).takeIf {
            it.configId.isNotBlank() && it.siteKey.isNotBlank() && it.itemId.isNotBlank()
        }
        if (selKey != null) selKey == mediaKey else isBoundToCurrentState
    }
    val historyScope = resolveHistoryScope(route, matchedSelection)
    val historyMatches = findHistoryForMedia(libraryState.history, mediaKey)
    val playable = sourceState.siteMetadata(siteKey)?.supportsPlay() != false
    val lines = if (playable) parseLines(detail, historyMatches) else emptyList()
    val files = if (playable && isBoundToCurrentState) parseFiles(sourceState.files, historyMatches) else emptyList()
    val activeLineKey = matchedSelection?.text("lineKey")?.ifBlank { null } ?: lines.firstOrNull()?.key
    val activeEpisodeKey = matchedSelection?.text("episodeKey")?.ifBlank { null }
        ?: historyMatches.firstOrNull {
            activeLineKey == null || it.text("lineKey").isBlank() || it.text("lineKey") == activeLineKey
        }?.text("episodeKey")?.ifBlank { null }
    val activeFileId = matchedSelection?.text("fileId")?.ifBlank { null }
    val panBadge = inferPanBadge(
        effective.text("panName"),
        effective.text("panType"),
        siteName,
        remarks,
        lines.firstOrNull()?.name.orEmpty(),
    )
    val isFavorited = mediaKey != null && libraryState.sourceFavorites.any { fav ->
        MediaKey.fromJson(fav.child("mediaKey")) == mediaKey
    }
    val auth = if (isBoundToCurrentState) sourceState.versionAuth() else null
    val unavailable = resolveUnavailableReason(sourceState, route, routeMediaKey, siteKey, detail, lines, files)
    val needsSourceSearch = detail == null &&
        routeMediaKey == null &&
        route.detailKey.isNullOrBlank() &&
        unavailable == null &&
        files.isEmpty()
    val favoritePayload = mediaKey?.takeIf { detail != null }?.let {
        obj(
            "mediaKey" to it.toJson(),
            "title" to title,
            "posterUrl" to posterUrl,
            "remarks" to remarks.ifBlank { null },
            "siteName" to siteName.ifBlank { null },
            "packName" to packName.ifBlank { null },
        )
    }

    return VersionDetailUi(
        title = title, posterUrl = posterUrl, siteKey = siteKey, siteName = siteName,
        panBadge = panBadge, remarks = remarks, remarkTags = extractRemarkTags(remarks),
        packName = packName, mediaKey = mediaKey, historyScope = historyScope,
        lines = lines, files = files, activeLineKey = activeLineKey,
        isFavorited = isFavorited, auth = auth, unavailable = unavailable,
        favoritePayload = favoritePayload, needsSourceSearch = needsSourceSearch,
        activeEpisodeKey = activeEpisodeKey, activeFileId = activeFileId,
    )
}

fun buildEpisodeRangeLabels(totalCount: Int, pageSize: Int = VERSION_EPISODE_PAGE_SIZE): List<String> {
    if (totalCount <= pageSize) return emptyList()
    val groups = (totalCount + pageSize - 1) / pageSize
    return List(groups) { groupIndex ->
        val start = groupIndex * pageSize + 1
        val end = minOf((groupIndex + 1) * pageSize, totalCount)
        "$start–$end"
    }
}

fun filterVersionEpisodes(
    episodes: List<VersionEpisodeUi>,
    query: String,
    rangeIndex: Int,
    pageSize: Int = VERSION_EPISODE_PAGE_SIZE,
): List<VersionEpisodeUi> {
    val cleanQuery = query.trim()
    if (cleanQuery.isNotEmpty()) {
        val needle = cleanQuery.lowercase()
        return episodes.filter { ep ->
            val seq = formatTwoDigitIndex(ep.index)
            ep.name.lowercase().contains(needle) ||
                seq.contains(needle) ||
                ep.index.toString() == needle ||
                (ep.qualityLabel?.lowercase()?.contains(needle) == true)
        }
    }
    if (episodes.size <= pageSize) return episodes
    val safeIndex = rangeIndex.coerceAtLeast(0)
    val start = safeIndex * pageSize
    if (start >= episodes.size) return episodes.take(pageSize)
    return episodes.subList(start, minOf(start + pageSize, episodes.size))
}

fun formatTwoDigitIndex(oneBasedIndex: Int): String =
    if (oneBasedIndex < 10) "0$oneBasedIndex" else oneBasedIndex.toString()

private fun extractMediaKey(detail: JsonObject): MediaKey? {
    val rawKey = detail.child("mediaKey")
    if (rawKey.isEmpty()) return null
    val parsed = MediaKey.fromJson(rawKey)
    return parsed.takeIf { it.configId.isNotBlank() && it.siteKey.isNotBlank() && it.itemId.isNotBlank() }
}

private fun isTitleCompatible(routeTitle: String, detailTitle: String): Boolean {
    val expected = routeTitle.trim().lowercase()
    val actual = detailTitle.trim().lowercase()
    if (expected.isEmpty() || actual.isEmpty()) return true
    return expected == actual || actual.contains(expected) || expected.contains(actual)
}

private fun resolveMatchedSeed(
    route: MobileRoute.Version,
    routeMediaKey: MediaKey?,
    sourceState: SourceSearchState,
): JsonObject? {
    val seed = sourceState.detailSeed?.takeIf { it.isNotEmpty() } ?: return null
    if (routeMediaKey != null) {
        return seed.takeIf { sourceState.detailKey == routeMediaKey }
    }
    val matchesId = route.id.isNotBlank() && sourceState.detailKey?.itemId == route.id
    return if (matchesId && isTitleCompatible(route.title, seed.text("title"))) seed else null
}

private fun resolveMatchedMediaKey(
    routeMediaKey: MediaKey?,
    matchedDetail: JsonObject?,
    sourceState: SourceSearchState,
): MediaKey? {
    if (matchedDetail != null) {
        extractMediaKey(matchedDetail)?.let { return it }
    }
    if (routeMediaKey != null) return routeMediaKey
    return if (matchedDetail != null) sourceState.detailKey else null
}

private fun resolveSiteName(pack: JsonObject, siteKey: String): String {
    if (siteKey.isBlank()) return ""
    return pack.items("sites")
        .firstOrNull { it.text("siteKey", it.text("key")) == siteKey }
        ?.text("name")
        .orEmpty()
}

private fun resolveHistoryScope(route: MobileRoute.Version, selection: JsonObject?): String {
    val fromSelection = selection?.text("historyScope").orEmpty()
    if (fromSelection.isNotBlank()) return fromSelection
    return if (route.kind.equals("anime", ignoreCase = true)) "anime" else "drama"
}

private fun findHistoryForMedia(history: List<JsonObject>, mediaKey: MediaKey?): List<JsonObject> {
    if (mediaKey == null) return emptyList()
    return history.filter { MediaKey.fromJson(it.child("mediaKey")) == mediaKey }
}

private fun SourceSearchState.versionAuth(): VersionPanAuthUi? {
    if (detailError?.code == "PAN_QUOTA_FULL") return null
    return parsePanAuth(auth?.normalizedPanAuth())
}

private fun parsePanAuth(auth: JsonObject?): VersionPanAuthUi? {
    if (auth == null || auth.isEmpty()) return null
    val panId = auth.text("panId", auth.text("provider", "pan"))
    val panName = auth.text("panName", auth.text("title", inferPanBadge(panId) ?: "网盘"))
    val message = auth.text("message").ifBlank { "当前片源需要完成「$panName」授权后才能解析播放地址。" }
    return VersionPanAuthUi(panId = panId, panName = panName, message = message)
}

private fun resolveUnavailableReason(
    sourceState: SourceSearchState,
    route: MobileRoute.Version,
    routeMediaKey: MediaKey?,
    siteKey: String,
    detail: JsonObject?,
    lines: List<VersionLineUi>,
    files: List<VersionFileUi>,
): VersionUnavailableReason? {
    val loadingThisRoute = sourceState.loadingDetail && routeMediaKey != null && sourceState.detailKey == routeMediaKey
    if (loadingThisRoute) return null
    if (detail == null && routeMediaKey == null && route.detailKey.isNullOrBlank() && files.isEmpty()) {
        return null
    }
    val errorForThisRoute = sourceState.detailError?.takeIf {
        routeMediaKey != null && sourceState.detailKey == routeMediaKey
    }
    if (errorForThisRoute?.code == "PAN_QUOTA_FULL") {
        return VersionUnavailableReason("网盘额度不足", errorForThisRoute.message, canRetry = false)
    }
    val packInstalled = sourceState.pack.bool("installed")
    if (!packInstalled && detail == null && files.isEmpty()) {
        return VersionUnavailableReason("无法打开目录", "尚未安装或启用点播源包，请先前往片源设置完成配置。")
    }
    val siteMeta = sourceState.siteMetadata(siteKey)
    if (siteMeta?.supportsDetail() == false && detail == null) {
        return VersionUnavailableReason("无法打开目录", "该站点不支持查看详情，请切换其他片源。", false)
    }
    if (siteMeta?.supportsPlay() == false && detail != null) {
        return VersionUnavailableReason("站点仅提供资料", "该站点不支持播放，请切换其他片源。", false)
    }
    val siteDisabled = siteMeta != null && !siteMeta.bool("enabled", siteMeta.child("irisMeta").bool("enabled", true))
    if (siteDisabled && detail == null) {
        return VersionUnavailableReason("无法打开目录", "该站点当前已停用，可在片源设置中重新启用或切换其他片源。")
    }
    errorForThisRoute?.let { error ->
        return VersionUnavailableReason("无法打开目录", error.message.ifBlank { "片源目录解析失败，请重新搜源或检查源包配置。" })
    }
    if (detail != null && lines.isEmpty() && files.isEmpty() && sourceState.auth == null) {
        return VersionUnavailableReason("无法打开目录", "当前片源暂无可播放的线路或文件，请尝试重新搜源。")
    }
    if (detail == null && !route.detailKey.isNullOrBlank() && routeMediaKey == null) {
        return VersionUnavailableReason("片源标识无效", "当前片源链接缺少有效站点信息，请重新聚合搜源。")
    }
    return null
}

private fun extractRemarkTags(remarks: String): List<String> {
    if (remarks.isBlank()) return emptyList()
    return remarks.split(Regex("[/|·,，\\s]+"))
        .map(String::trim)
        .filter { it.length in 2..18 }
        .distinct()
        .take(5)
}
