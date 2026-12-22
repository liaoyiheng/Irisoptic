package app.irisoptic.uimobile.version

import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.obj
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Standalone dependency-free JVM checks for Version detail anti-cross-movie matching
 * ([resolveMatchedSourceDetail], [parseVersionDetail]) and resolve-before-play gating
 * ([evaluateVersionLaunchOutcome]).
 */
object VersionDetailMatchingTest {
    @JvmStatic
    fun main(args: Array<String>) {
        detailKeyHitsCachedDetailAndRejectsStaleStateDetail()
        movieBRejectsMovieADetailEvenWithMissingCache()
        missingDetailKeyRejectsMismatchedStateDetailAndEnablesSourceSearch()
        missingDetailKeyMatchesOnlyWhenItemIdAndTitleAlign()
        resolveBeforePlayWaitsDuringReplaceAndDefersAuthFilesAndErrors()
        quotaAndReadOnlySiteHideInvalidActions()
        namespacedDetailKeysPreserveItemId()
        routeAndStatePreferStructuredMediaKeys()
        detailLoadSkipsInFlightAndCompletedRequestsForSameKey()
        check(visibleLineIndices(12, 9) == (0..6).toList() + 9)
        check(visibleLineIndices(9, 8).last() == 8)
        check(visibleLineIndices(4, 2) == (0..3).toList())
        val floating = versionSheetSize(960f, 640f)
        check(floating.drawerWidth == 470f && floating.inset == 16 && floating.corner == 28)
        val compact = versionSheetSize(759f, 920f)
        check(compact.drawerWidth == null && compact.corner == 32 && compact.inset == 0)
        check(compact.heightFraction == null && compact.maxHeight == 640f)
        check(versionSheetSize(390f, 800f).maxHeight == 600f)
        check(versionSheetSize(390f, 800f, expanded = true).heightFraction == 1f)
        check(versionSheetSize(760f, 1080f).drawerWidth == 760f * 0.49f)
        check(versionSheetSize(720f, 520f).heightFraction == 0.92f)
        check(versionSheetSize(720f, 520f, expanded = true).heightFraction == 1f)
        check(versionSheetSize(390f, 840f).heightFraction == null && versionSheetSize(390f, 840f).maxHeight == 630f)
        println("9 version detail matching & launch gating checks passed")
    }

    private val packKey = MediaKey(
        configId = "pack:3f2a8b1c-4d5e-6f70-8a9b-0c1d2e3f4a5b",
        siteKey = "ai-new-wan-ou",
        itemId = "https://example.com/v/123",
    )

    private fun quotaAndReadOnlySiteHideInvalidActions() {
        val route = MobileRoute.Version("source", packKey.itemId, "影片", detailKey = packKey.toDetailCacheKey())
        val message = "本月存储额度不足，升级VIP可继续接收"
        val state = SourceSearchState(
            detailKey = packKey,
            auth = obj("panId" to "p115"),
            detailError = CoreError("PAN_QUOTA_FULL", message, retryable = true),
        )
        val quota = parseVersionDetail(state, LibraryState(), route)
        check(quota.auth == null)
        check(quota.unavailable == VersionUnavailableReason("网盘额度不足", message, canRetry = false))
        val site = obj("siteKey" to packKey.siteKey, "capabilities" to obj("play" to false))
        val readOnly = SourceSearchState(
            pack = obj("installed" to true, "sites" to JsonArray(listOf(site))),
            detailKey = packKey,
            detail = fakeSourceDetail(packKey, "影片", "线路", "第一集"),
        )
        val detail = parseVersionDetail(readOnly, LibraryState(), route)
        check(detail.lines.isEmpty() && detail.files.isEmpty() && detail.unavailable?.canRetry == false)
    }

    private fun namespacedDetailKeysPreserveItemId() {
        val raw = "pack:3f2a8b1c-4d5e-6f70-8a9b-0c1d2e3f4a5b:ai-new-wan-ou:https://example.com/v/123"
        check(parseMediaKeyFromDetailKey(raw) == packKey)
        check(packKey.toDetailCacheKey() == raw)
        for (namespace in listOf("local", "builtin", "remote", "sub")) {
            check(parseMediaKeyFromDetailKey("$namespace:id:site:item:extra") == MediaKey("$namespace:id", "site", "item:extra"))
        }
        check(parseMediaKeyFromDetailKey("cfg:site:item:extra") == MediaKey("cfg", "site", "item:extra"))
        check(parseMediaKeyFromDetailKey("cfg:site:item") == MediaKey("cfg", "site", "item"))
    }

    private fun routeAndStatePreferStructuredMediaKeys() {
        val route = MobileRoute.Version("source", packKey.itemId, "影片", detailKey = "wrong:site:id").copy(
            configId = packKey.configId,
            siteKey = packKey.siteKey,
            itemId = packKey.itemId,
        )
        check(resolveVersionMediaKey(route, SourceSearchState()) == packKey)

        val customKey = MediaKey("custom:config", "site", "item:extra")
        val detailKey = customKey.toDetailCacheKey()
        val legacyRoute = MobileRoute.Version("source", customKey.itemId, "影片", detailKey = detailKey)
        val detail = fakeSourceDetail(customKey, "影片", "线路", "第1集")
        check(resolveVersionMediaKey(legacyRoute, SourceSearchState(detail = detail)) == customKey)
        check(resolveVersionMediaKey(legacyRoute, SourceSearchState(detailCache = mapOf(detailKey to detail))) == customKey)
    }

    private fun detailLoadSkipsInFlightAndCompletedRequestsForSameKey() {
        val inFlight = SourceSearchState(detailKey = packKey, loadingDetail = true)
        check(!shouldRequestVersionDetail(packKey, inFlight))
        check(shouldRequestVersionDetail(packKey.copy(itemId = "different"), inFlight))
        check(shouldRequestVersionDetail(packKey, SourceSearchState()))
        val detail = fakeSourceDetail(packKey, "影片", "线路", "第1集")
        val loaded = inFlight.cacheDetail(packKey.toDetailCacheKey(), detail)
        check(!shouldRequestVersionDetail(packKey, loaded))
        check(shouldRequestVersionDetail(packKey, loaded.copy(detailKey = null, detail = null)))
    }

    fun detailKeyHitsCachedDetailAndRejectsStaleStateDetail() {
        val movieAKey = MediaKey(configId = "cfg1", siteKey = "siteA", itemId = "movie-a")
        val movieBKey = MediaKey(configId = "cfg1", siteKey = "siteB", itemId = "movie-b")
        val detailA = fakeSourceDetail(movieAKey, "电影 A", "线路 A", "A 第1集")
        val detailB = fakeSourceDetail(movieBKey, "电影 B", "线路 B", "B 第1集")

        val state = SourceSearchState(
            pack = obj("installed" to true),
            detail = detailA,
            detailKey = movieAKey,
            files = listOf(obj("fileId" to "stale-file", "name" to "电影A网盘文件.mkv")),
            auth = obj("panId" to "quark", "panName" to "夸克网盘"),
            detailCache = mapOf("cfg1:siteB:movie-b" to detailB),
        )
        val routeB = MobileRoute.Version(
            kind = "source",
            id = "movie-b",
            title = "电影 B",
            detailKey = "cfg1:siteB:movie-b",
        )

        val matched = resolveMatchedSourceDetail(routeB, state, state.sourceDetailFor("cfg1:siteB:movie-b"))
        check(matched == detailB)

        val parsed = parseVersionDetail(state, LibraryState(), routeB, state.sourceDetailFor("cfg1:siteB:movie-b"))
        check(parsed.title == "电影 B")
        check(parsed.mediaKey == movieBKey)
        check(parsed.lines.map { it.name } == listOf("线路 B"))
        check(parsed.lines.first().episodes.map { it.name } == listOf("B 第1集"))
        check(parsed.files.isEmpty())
        check(parsed.auth == null)
        val withSelection = state.copy(
            selection = obj("mediaKey" to movieBKey.toJson(), "lineKey" to "line-1", "episodeKey" to "ep-1"),
        )
        check(parseVersionDetail(withSelection, LibraryState(), routeB, detailB).activeEpisodeKey == "ep-1")
    }

    fun movieBRejectsMovieADetailEvenWithMissingCache() {
        val movieAKey = MediaKey(configId = "cfg1", siteKey = "siteA", itemId = "movie-a")
        val detailA = fakeSourceDetail(movieAKey, "电影 A", "线路 A", "A 第1集")
        val state = SourceSearchState(
            pack = obj("installed" to true),
            detail = detailA,
            detailKey = movieAKey,
            detailSeed = obj("title" to "电影 A", "posterUrl" to "https://img.example/a.jpg"),
            files = listOf(obj("fileId" to "file-a", "name" to "MovieA.mp4")),
        )
        val routeB = MobileRoute.Version(
            kind = "source",
            id = "movie-b",
            title = "电影 B",
            detailKey = "cfg1:siteB:movie-b",
        )

        check(resolveMatchedSourceDetail(routeB, state, cachedDetail = null) == null)

        val parsed = parseVersionDetail(state, LibraryState(), routeB, cachedDetail = null)
        check(parsed.title == "电影 B")
        check(parsed.posterUrl == null)
        check(parsed.lines.isEmpty())
        check(parsed.files.isEmpty())
        check(parsed.favoritePayload == null)
    }

    fun missingDetailKeyRejectsMismatchedStateDetailAndEnablesSourceSearch() {
        val movieAKey = MediaKey(configId = "cfg1", siteKey = "siteA", itemId = "101")
        val detailA = fakeSourceDetail(movieAKey, "沙丘", "夸克线路", "正片")
        val state = SourceSearchState(
            pack = obj("installed" to true),
            detail = detailA,
            detailKey = movieAKey,
        )

        val routeDifferentId = MobileRoute.Version(kind = "movie", id = "999", title = "星际穿越")
        check(resolveMatchedSourceDetail(routeDifferentId, state, cachedDetail = null) == null)

        val parsedDifferentId = parseVersionDetail(state, LibraryState(), routeDifferentId)
        check(parsedDifferentId.lines.isEmpty())
        check(parsedDifferentId.needsSourceSearch)

        // Same numeric itemId across TMDB vs third-party site but incompatible title -> reject
        val routeCollidingId = MobileRoute.Version(kind = "movie", id = "101", title = "星际穿越")
        check(resolveMatchedSourceDetail(routeCollidingId, state, cachedDetail = null) == null)
    }

    fun missingDetailKeyMatchesOnlyWhenItemIdAndTitleAlign() {
        val key = MediaKey(configId = "cfg1", siteKey = "siteA", itemId = "202")
        val detail = fakeSourceDetail(key, "奥本海默", "主线路", "正片")
        val state = SourceSearchState(
            pack = obj("installed" to true),
            detail = detail,
            detailKey = key,
        )
        val route = MobileRoute.Version(kind = "movie", id = "202", title = "奥本海默")

        val matched = resolveMatchedSourceDetail(route, state, cachedDetail = null)
        check(matched == detail)
        val parsed = parseVersionDetail(state, LibraryState(), route)
        check(!parsed.needsSourceSearch)
        check(parsed.lines.size == 1)
    }

    fun resolveBeforePlayWaitsDuringReplaceAndDefersAuthFilesAndErrors() {
        val mediaKey = MediaKey(configId = "cfg1", siteKey = "siteB", itemId = "movie-b")
        val epTarget = obj("mediaKey" to mediaKey.toJson(), "episodeKey" to "ep-1", "title" to "电影 B")
        val pending = PendingVersionLaunch(
            itemKey = "ep-line1-ep-1-1",
            title = "电影 B · 第1集",
            streamId = "ep-1",
            isFileChoice = false,
            targetMediaKey = mediaKey,
            targetBefore = obj(),
            requestIdBefore = 0L,
            errorBefore = null,
            detailErrorBefore = null,
        )

        // Synchronously after PlaybackPresenter.replace(): target updated, engine still IDLE/0 -> must wait
        val replacingPlayback = PlaybackState(
            scene = PlaybackScene.VOD,
            target = epTarget,
            engine = PlayerSnapshot(requestId = 0L, phase = PlaybackPhase.IDLE),
        )
        check(evaluateVersionLaunchOutcome(pending, SourceSearchState(), replacingPlayback) == VersionLaunchOutcome.Waiting)

        // Needs auth -> defer to MobileSourceAuthHost
        val authOutcome = evaluateVersionLaunchOutcome(
            pending,
            SourceSearchState(auth = obj("panId" to "quark")),
            replacingPlayback,
        )
        check(authOutcome == VersionLaunchOutcome.DeferredToResolutionHost(reason = "auth"))

        // File choices -> defer
        val filesOutcome = evaluateVersionLaunchOutcome(
            pending,
            SourceSearchState(files = listOf(obj("fileId" to "f1", "name" to "4K.mkv"))),
            replacingPlayback,
        )
        check(filesOutcome == VersionLaunchOutcome.DeferredToResolutionHost(reason = "files"))

        val quotaMessage = "本月存储额度不足，升级VIP可继续接收"
        val quotaError = CoreError("PAN_QUOTA_FULL", quotaMessage, retryable = true)
        val quota = evaluateVersionLaunchOutcome(
            pending, SourceSearchState(auth = obj("panId" to "p115")), replacingPlayback.copy(error = quotaError),
        )
        check(quota == VersionLaunchOutcome.Failed(quotaMessage, retryable = false))
        val direct = SourceSearchState(auth = obj("panId" to " Direct "))
        check(evaluateVersionLaunchOutcome(pending, direct, replacingPlayback) == VersionLaunchOutcome.Waiting)
        val password = replacingPlayback.copy(sharePasswordRequirement = obj("action" to "play"))
        check(evaluateVersionLaunchOutcome(pending, direct, password) == VersionLaunchOutcome.DeferredToResolutionHost("play"))
        val cancelled = replacingPlayback.copy(sniffCancelled = true)
        check(evaluateVersionLaunchOutcome(pending, direct, cancelled) == VersionLaunchOutcome.Cancelled)

        // Resolution error -> Failed
        val errPlayback = replacingPlayback.copy(error = CoreError("RESOLVE_FAILED", "线路失效", retryable = true))
        val errOutcome = evaluateVersionLaunchOutcome(pending, SourceSearchState(), errPlayback)
        check(errOutcome == VersionLaunchOutcome.Failed(message = "线路失效", retryable = true))

        // Real engine load started -> ReadyToPlay
        val loadedPlayback = replacingPlayback.copy(
            engine = PlayerSnapshot(requestId = 1L, phase = PlaybackPhase.CONNECTING),
        )
        val readyOutcome = evaluateVersionLaunchOutcome(pending, SourceSearchState(), loadedPlayback)
        check(
            readyOutcome == VersionLaunchOutcome.ReadyToPlay(
                MobileRoute.Player(title = "电影 B · 第1集", streamId = "ep-1", isLocal = false),
            ),
        )
    }

    private fun fakeSourceDetail(
        mediaKey: MediaKey,
        title: String,
        lineName: String,
        episodeName: String,
    ): JsonObject = obj(
        "mediaKey" to mediaKey.toJson(),
        "title" to title,
        "siteName" to "测试片源",
        "lines" to JsonArray(
            listOf(
                obj(
                    "lineKey" to "line-1",
                    "lineName" to lineName,
                    "episodes" to JsonArray(
                        listOf(obj("episodeKey" to "ep-1", "episodeName" to episodeName)),
                    ),
                ),
            ),
        ),
    )
}
