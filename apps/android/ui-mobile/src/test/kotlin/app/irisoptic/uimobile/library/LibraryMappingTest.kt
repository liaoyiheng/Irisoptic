package app.irisoptic.uimobile.library

import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.CoreError
import app.irisoptic.featurestate.LibraryResumeOutcome
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.uimobile.live.LiveModelMapper
import app.irisoptic.uimobile.live.extractAnchorAvatarUrl
import app.irisoptic.uimobile.navigation.MobileRoute

/** Standalone JVM checks for Library mapping, Version routing, resume dispatch, and Live avatar priority. */
object LibraryMappingTest {
    @JvmStatic
    fun main(args: Array<String>) {
        workItemKindMapping()
        sourceRowVersionRouteIncludesDetailKey()
        historyResumeOutcomeDispatch()
        historyResumeAfterFileChoice()
        liveAnchorAvatarPriority()
        emptyHistoryCancelsPendingDeletes()
        responsiveLibrary()
        worksFilteringAndInlineSearchThreshold()
        multiTagParsingAndLiveFiltering()
        println("9 library & live mapping checks passed")
    }

    private fun historyResumeAfterFileChoice() {
        val key = MediaKey("pack", "site", "item")
        val record = obj("mediaKey" to key.toJson(), "lineKey" to "line", "episodeKey" to "episode")
        val item = LibraryHistoryItem(
            "history-id", key, "本地测试", "", "", "", null, null, 0L, 0L, 0f, "", record,
        )
        val continuation = HistoryResumeContinuation(item, requestBefore = 12L)
        val deferred = PlaybackState(scene = PlaybackScene.VOD, target = record)
        check(continuation.matchesTarget(deferred) && continuation.action(deferred) == null)
        val waiting = deferred.copy(engine = PlayerSnapshot(requestId = 12, phase = PlaybackPhase.CONNECTING))
        check(continuation.action(waiting) == null)
        check(continuation.action(waiting.copy(engine = waiting.engine.copy(requestId = 11))) == null)
        val selected = waiting.copy(
            engine = waiting.engine.copy(requestId = 13),
            target = obj("mediaKey" to key.toJson(), "lineKey" to "line", "episodeKey" to "episode", "fileId" to "file"),
        )
        val action = continuation.action(selected) as LibraryResumeAction.OpenPlayer
        check(action.route.streamId == item.id && action.route.title == item.title)
        check(continuation.action(selected.copy(engine = selected.engine.copy(phase = PlaybackPhase.FAILED))) == null)
        val other = selected.copy(target = obj("mediaKey" to key.toJson(), "lineKey" to "other", "episodeKey" to "episode"))
        check(!continuation.matchesTarget(other) && continuation.action(other) == null)
        val failed = deferred.copy(error = CoreError("TEST_FAILURE", "文件暂不可用"))
        check(continuation.action(failed) == LibraryResumeAction.ShowError("文件暂不可用"))
        check(continuation.action(other.copy(error = failed.error)) == null)
    }

    private fun worksFilteringAndInlineSearchThreshold() {
        check(!shouldShowLibraryInlineSearch(12))
        check(shouldShowLibraryInlineSearch(13))
        val container = libraryContentWidthDp(viewportWidthDp = 1000, sidebarInsetDp = 276, pageMarginDp = 44)
        check(container == 636)
        check(historyColumns(container) == 2 && libraryRowColumns(container) == 1)

        val movie = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("provider" to "tmdb", "kind" to "movie", "id" to "1"),
                "title" to "沙丘",
                "genres" to listOf("科幻", "冒险"),
            ),
        )
        val anime = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("provider" to "bangumi", "kind" to "subject", "id" to "2"),
                "title" to "葬送的芙莉莲",
                "genres" to listOf("奇幻", "冒险"),
            ),
        )
        val choices = buildWorkFilterChoices(listOf(movie, anime))
        check(choices.take(4).map { it.id } == listOf("", "movie", "tv", "anime"))
        check(choices.drop(4).first().id == "tag:冒险")
        check(filterWorks(listOf(movie, anime), query = "", activeFilter = "movie") == listOf(movie))
        check(filterWorks(listOf(movie, anime), query = "", activeFilter = "tag:科幻") == listOf(movie))
        check(filterWorks(listOf(movie, anime), query = "芙莉莲", activeFilter = "tag:冒险") == listOf(anime))
    }

    private fun multiTagParsingAndLiveFiltering() {
        check(parseAnchorTags("常看，深夜档, 常看 ,  ") == listOf("常看", "深夜档"))
        val tags = LibraryTags()
        val live = LibraryLiveFollowItem("bilibili:1", "bilibili", "1", "主播甲", "聊天室", "日常", null, live = true)
        val offline = LibraryLiveFollowItem("huya:2", "huya", "2", "主播乙", "游戏房", "主机", null, live = false)
        tags.save(live.id, "常看，深夜档")
        check(tags.tagsFor(live.id) == listOf("常看", "深夜档"))
        tags.activeFilter = "online"
        check(tags.matches(live) && !tags.matches(offline))
        tags.activeFilter = "tag:深夜档"
        check(tags.matches(live) && !tags.matches(offline))
        val matched = filterLiveFollows(listOf(live, offline), query = "深夜", tagsForAnchor = tags::tagsFor)
        check(matched == listOf(live))
        val iptv = listOf(
            LibraryIptvFavoriteItem("cctv1", "cctv1", "CCTV-1 综合", "央视", null, programme = "新闻联播"),
            LibraryIptvFavoriteItem("cctv5", "cctv5", "CCTV-5 体育", "央视", null, programme = "体育赛事"),
        )
        check(filterIptvFavorites(iptv, "新闻").map { it.id } == listOf("cctv1"))
    }

    private fun responsiveLibrary() {
        check(listOf(479, 480, 924, 925).map(::historyColumns) == listOf(1, 2, 2, 3))
        check(libraryRowColumns(709) == 1 && libraryRowColumns(710) == 2)
        check(libraryGroups.map { it.key } == listOf("works", "versions", "history", "live", "iptv"))
        libraryGroups.forEach {
            check(LibrarySection.fromKey(it.key) == it)
            check(LibrarySection.fromKey(null) == LibrarySection.All)
        }
        check(LibrarySection.fromKey("invalid") == LibrarySection.All)
    }

    private fun emptyHistoryCancelsPendingDeletes() {
        val pending = mutableListOf("episode")
        check(!cancelPendingIfEmpty(false, pending) && pending.size == 1)
        check(cancelPendingIfEmpty(true, pending) && pending.isEmpty())
        check(!cancelPendingIfEmpty(false, pending) && pending.isEmpty())
    }

    private fun workItemKindMapping() {
        val bangumiByProvider = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("provider" to "bangumi", "kind" to "tv", "id" to "428735"),
                "title" to "葬送的芙莉莲",
            ),
        )
        check(bangumiByProvider.kind == "anime") {
            "Expected provider=bangumi to map to anime, got ${bangumiByProvider.kind}"
        }
        check(bangumiByProvider.toDetailRoute().kind == "anime")

        val bangumiBySubjectKind = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("kind" to "subject", "id" to "364450"),
                "title" to "孤独摇滚！",
            ),
        )
        check(bangumiBySubjectKind.kind == "anime") {
            "Expected rawKind=subject to map to anime, got ${bangumiBySubjectKind.kind}"
        }

        val movieByFilmKind = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("provider" to "tmdb", "kind" to "film", "id" to "157336"),
                "title" to "星际穿越",
            ),
        )
        check(movieByFilmKind.kind == "movie") {
            "Expected rawKind=film to map to movie, got ${movieByFilmKind.kind}"
        }

        val tvDefault = LibraryMapper.toWorkItem(
            obj(
                "key" to obj("provider" to "tmdb", "kind" to "tv", "id" to "1396"),
                "title" to "绝命毒师",
            ),
        )
        check(tvDefault.kind == "tv") {
            "Expected rawKind=tv to map to tv, got ${tvDefault.kind}"
        }
    }

    private fun sourceRowVersionRouteIncludesDetailKey() {
        val raw = obj(
            "mediaKey" to obj("configId" to "pack-1", "siteKey" to "site-a", "itemId" to "vod-99"),
            "title" to "沙丘 2",
            "siteName" to "极速线路",
            "remarks" to "4K HDR",
        )
        val source = LibraryMapper.toSourceItem(raw)
        val route: MobileRoute.Version = source.toVersionRoute()
        check(source.detailKey == "pack-1:site-a:vod-99") {
            "Expected detailKey pack-1:site-a:vod-99, got ${source.detailKey}"
        }
        check(!route.detailKey.isNullOrBlank() && route.detailKey == "pack-1:site-a:vod-99") {
            "Expected MobileRoute.Version.detailKey to be non-blank, got ${route.detailKey}"
        }
        check(route.kind == "source" && route.id == "pack-1:site-a:vod-99" && route.title == "沙丘 2")
    }

    private fun historyResumeOutcomeDispatch() {
        val sample = LibraryHistoryItem(
            id = "pack-1:site-a:vod-99",
            mediaKey = MediaKey(configId = "pack-1", siteKey = "site-a", itemId = "vod-99"),
            title = "沙丘 2",
            episodeName = "正片",
            siteName = "极速线路",
            lineName = "主线",
            posterUrl = null,
            thumbnailRef = null,
            positionMs = 120_000L,
            durationMs = 3_600_000L,
            progress = 0.03f,
            statusText = "已看 3%",
            raw = obj(),
        )

        val key = obj("configId" to "pack-1", "siteKey" to "site-a", "itemId" to "vod-99")
        val revised = sample.copy(raw = obj("mediaKey" to key, "positionMs" to 130_000L))
        val queue = mutableListOf(sample)
        val updated = LibraryState(history = listOf(revised.raw), libraryRevision = 2L)
        pruneHistoryQueue(queue, updated)
        check(queue.isEmpty())
        queue.add(revised)
        pruneHistoryQueue(queue, updated.copy(libraryRevision = 3L))
        check(queue.single() == revised)
        pruneHistoryQueue(queue, LibraryState())
        check(queue.isEmpty())

        val started = resolveHistoryResumeAction(sample, LibraryResumeOutcome.Started(obj("title" to "沙丘 2")))
        check(started is LibraryResumeAction.OpenPlayer)
        check(started.route.title == "沙丘 2" && started.route.streamId == sample.id && !started.route.isLocal)

        val needsAuth = resolveHistoryResumeAction(sample, LibraryResumeOutcome.NeedsAuth(obj("provider" to "quark")))
        check(needsAuth === LibraryResumeAction.StayForOverlay)

        val fileChoices = resolveHistoryResumeAction(sample, LibraryResumeOutcome.FileChoices(obj("items" to "[]")))
        check(fileChoices === LibraryResumeAction.StayForOverlay)

        val failed = resolveHistoryResumeAction(sample, LibraryResumeOutcome.Failed("原线路或剧集已失效"))
        check(failed is LibraryResumeAction.ShowError && failed.message == "原线路或剧集已失效")

        val failedBlank = resolveHistoryResumeAction(sample, LibraryResumeOutcome.Failed("   "))
        check(failedBlank is LibraryResumeAction.ShowError && failedBlank.message.isNotBlank())
    }

    private fun liveAnchorAvatarPriority() {
        val withAnchorAvatar = obj(
            "platform" to "bilibili",
            "roomId" to "21452505",
            "title" to "测试直播间",
            "anchorName" to "测试主播",
            "anchorAvatarUrl" to "https://cdn.example.test/anchor-new.jpg",
            "avatarUrl" to "https://cdn.example.test/legacy-avatar.jpg",
            "avatar" to "https://cdn.example.test/older-avatar.jpg",
        )
        check(extractAnchorAvatarUrl(withAnchorAvatar) == "https://cdn.example.test/anchor-new.jpg")
        val parsed = LiveModelMapper.parseRoom(withAnchorAvatar)
        check(parsed.avatarUrl == "https://cdn.example.test/anchor-new.jpg")

        val fallbackOnly = obj(
            "platform" to "huya",
            "roomId" to "123456",
            "title" to "虎牙房间",
            "anchorName" to "虎牙主播",
            "avatarUrl" to "https://cdn.example.test/huya-avatar.jpg",
        )
        check(LiveModelMapper.parseRoom(fallbackOnly).avatarUrl == "https://cdn.example.test/huya-avatar.jpg")

        val noAvatar = obj(
            "platform" to "douyu",
            "roomId" to "99999",
            "title" to "斗鱼房间",
            "anchorName" to "斗鱼主播",
        )
        check(LiveModelMapper.parseRoom(noAvatar).avatarUrl == null)
    }
}
