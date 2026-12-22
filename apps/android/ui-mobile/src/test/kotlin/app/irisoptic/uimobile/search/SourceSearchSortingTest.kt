package app.irisoptic.uimobile.search

import app.irisoptic.corebridge.obj
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.SourceSearchState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Standalone dependency-free JVM checks for source search relevance sorting,
 * weak-match separation, site capability filtering, Bangumi character retention,
 * TMDB poster sizing, and focusSources loop prevention.
 */
object SourceSearchSortingTest {
    @JvmStatic
    fun main(args: Array<String>) {
        siteTiersAndCapabilities()
        bestTierStrictlyOutranksHitCount()
        sameBestTierFollowsSiteGroupPriorityThenRelevanceCount()
        weakTitleTierFourItemsAreSeparatedAndCollapsed()
        searchableCapabilitiesCompatibilityAcrossManifestSchemas()
        bangumiCharacterPreservesCharacterEntityKind()
        thirdPartyVodPicSkipsTmdbUpgradeWhileCatalogUsesPosterSizing()
        focusSourcesGuardConsumesOnceWithoutReturnLoop()
        onlyUserSearchActionsResetScroll()
        searchGroupsAndArtwork()
        supplementalResultsStayLast()
        filterSnapshotSurvivesBackNavigation()
        filterSnapshotIsDiscardedForDifferentQuery()
        filterSnapshotIsDiscardedForNewPack()
        pendingCollapseAndJumpLabelChecks()
        println("15 source & catalog search checks passed")
    }

    private fun siteTiersAndCapabilities() {
        check((1..4).map(::sourceTierLabel) == listOf("4K 网盘", "在线站", "CMS 采集", "磁力"))
        val caps = obj("search" to true, "detail" to false, "play" to true, "home" to true)
        val site = obj("siteKey" to "pan", "tier" to 1, "capabilities" to caps, "searchable" to false)
        check(isSiteSearchable(site) && !site.supportsDetail() && site.supportsPlay())
        val readOnly = obj("capabilities" to obj("detail" to true, "play" to false, "filter" to true))
        check(readOnly.supportsDetail() && !readOnly.supportsPlay())
        val hits = JsonArray(listOf(rawHit("id", "示例", 1)))
        val results = listOf(
            obj("siteKey" to "missing", "hits" to hits),
            obj("siteKey" to "magnet", "tier" to 4, "hits" to hits),
            obj("siteKey" to "invalid", "tier" to 5, "hits" to hits),
            obj("siteKey" to "cms", "tier" to 3, "hits" to hits),
            obj("siteKey" to "online", "tier" to 2, "hits" to hits),
            obj("siteKey" to "pan", "hits" to hits),
            obj("siteKey" to "empty", "tier" to 2, "status" to "success", "hits" to JsonArray(emptyList())),
            obj("siteKey" to "disabled", "hits" to hits),
        )
        val disabled = obj("siteKey" to "disabled", "capabilities" to obj("search" to false))
        val pack = obj("sites" to JsonArray(listOf(site, disabled)), "configId" to "cfg")
        val buckets = parseSourceSearchBuckets(SourceSearchState(pack = pack, siteResults = results))
        check(buckets.hits.map { it.tier } == listOf(1, 2, 3, 4, null, null))
        check(buckets.hits.takeLast(2).map { it.siteKey }.toSet() == setOf("missing", "invalid"))
        check(!buckets.hits.first().items.single().canOpenDetail)
        check(buckets.empty.single().siteKey == "empty" && buckets.failed.isEmpty())
        check(buckets.tierHitCounts() == mapOf(1 to 1, 2 to 1, 3 to 1, 4 to 1, UnclassifiedSourceTier to 2))
        assertHitCountsMatchFilters(buckets)
        val pan = buckets.hits.first()
        val weak = pan.items.map { it.copy(titleTier = 4) }
        val mixed = buckets.copy(hits = buckets.hits + listOf(
            pan.copy(siteKey = "mixed", items = pan.items, weakItems = weak),
            pan.copy(siteKey = "weak", tier = 4, items = emptyList(), weakItems = weak),
            pan.copy(siteKey = "outOfRange", tier = 6, items = emptyList(), weakItems = weak),
        ))
        check(mixed.tierHitCounts() == mapOf(1 to 2, 2 to 1, 3 to 1, 4 to 2, UnclassifiedSourceTier to 3))
        assertHitCountsMatchFilters(mixed)
        check(buckets.forTier(2).totalSites == 2)
        check((1..4).all { tier -> buckets.forTier(tier).hits.single().tier == tier })
    }

    private fun assertHitCountsMatchFilters(buckets: SourceSearchBuckets) {
        val counts = buckets.tierHitCounts()
        check(counts.values.sum() == buckets.forTier(null).hits.size)
        check(counts.all { (tier, count) -> count == buckets.forTier(tier).hits.size })
    }

    private fun pendingCollapseAndJumpLabelChecks() {
        check(!shouldCollapsePendingSites(0))
        check(!shouldCollapsePendingSites(3))
        check(shouldCollapsePendingSites(4))
        check(formatJumpToSourcesLabel(searching = true, totalSites = 5, hitCount = 0) == "正在搜源…")
        check(formatJumpToSourcesLabel(searching = true, totalSites = 5, hitCount = 3) == "片源 · 命中 3 ↓")
        check(formatJumpToSourcesLabel(searching = false, totalSites = 5, hitCount = 7) == "片源 · 命中 7 ↓")
        check(formatJumpToSourcesLabel(searching = false, totalSites = 0, hitCount = 0) == "查看片源 ↓")
        val pending = (1..5).map { idx ->
            SourceSiteGroupUi(siteKey = "s$idx", siteName = "站点$idx", status = SiteSearchStatus.Pending)
        }
        check(formatPendingSitesNote(pending) == "站点1、站点2、站点3、站点4 等 5 个站点")
        check(formatPendingSitesNote(emptyList()) == "")
    }

    private fun filterSnapshotSurvivesBackNavigation() {
        val (scope, saved) = savedFilters()
        val restored = checkNotNull(SourceSearchFilters.restore(saved, scope))
        check(restored.tier == 2 && restored.siteKey == "site-a" && restored.onlyHits)
        check(restored.showOther && restored.emptyExpanded)
        check(restored.expanded == setOf("site-a") && restored.weak == setOf("site-a"))
    }

    private fun filterSnapshotIsDiscardedForDifferentQuery() {
        val (scope, saved) = savedFilters()
        check(SourceSearchFilters.restore(saved, scope.copy(query = "?????")) == null)
    }

    private fun filterSnapshotIsDiscardedForNewPack() {
        val (scope, saved) = savedFilters()
        check(SourceSearchFilters.restore(saved, scope.copy(packRevision = scope.packRevision + 1)) == null)
    }

    private fun savedFilters(): Pair<SourceSearchFilterScope, List<Any?>> {
        val scope = SourceSearchFilterScope("??", 42)
        val filters = SourceSearchFilters(scope).apply {
            selectTier(2)
            siteKey = "site-a"
            onlyHits = true
            showOther = true
            emptyExpanded = true
            toggleExpanded("site-a")
            toggleWeak("site-a")
            toggleWeak("site-b")
            toggleWeak("site-b")
        }
        return scope to filters.save()
    }

    private fun supplementalResultsStayLast() {
        val extras = listOf("music24bit", "bili-2", "biliych", "music-ai163").map { key ->
            val site = hitBucket(key, if (key.startsWith("bili")) "anime" else "other", 0, 40)
            site.copy(items = site.items.map { it.copy(title = "复仇者联盟5") })
        }
        val main = listOf("4k-pan", "vod", "anime", "short").map { hitBucket(it, it, 3, 1) }
        val hits = sortHitSiteBuckets(extras + main)
        val overview = SourceOverview(SourceSearchBuckets(hits = hits))
        check(hits.take(main.size) == main && overview.main == main)
        check(overview.other.toSet() == extras.toSet())
        val initial = SourceSearchFilters(SourceSearchFilterScope("??", 0))
        check(!initial.showOther && "biliych" !in initial.expanded)
        initial.toggleExpanded("biliych")
        check("biliych" in initial.expanded && "vod" !in initial.expanded)
        check(sitePreviewLimit(2, false) == 4 && sitePreviewLimit(1, false) == 6)
        check(sitePreviewLimit(2, true) >= 40 && sitePreviewLimit(2, false, true) >= 40)
    }

    private fun searchGroupsAndArtwork() {
        val hits = listOf(
            obj("kind" to "person", "id" to 1, "avatarUrl" to "//example.org/actor.jpg"),
            obj("kind" to "character", "id" to 2, "avatarUrl" to "/pic/crt/l/a.jpg"),
            obj("kind" to "person", "provider" to "bgm", "id" to 3),
            obj("kind" to "unsupported", "id" to 4),
        )
        val groups = parseCatalogSearchGroups(hits, emptyList())
        check(groups.tvHits.isEmpty() && groups.totalCount == 3)
        check(personSections(groups.personHits).keys.toList() == listOf("影视人物", "动画角色", "声优与制作"))
        check(groups.personHits[0].avatarUrl == "https://example.org/actor.jpg")
        check(groups.personHits[1].avatarUrl == "https://lain.bgm.tv/pic/crt/l/a.jpg")
        check(sourceColumns(719f) == 1 && sourceColumns(720f) == 2)
        check(DefaultSearchCategoryShortcuts.size == 8)
    }

    private fun onlyUserSearchActionsResetScroll() {
        val initialInput = SourceSearchScrollInput(querySubmission = 0, siteKey = null, onlyHits = false)
        val firstStreamFrame = SourceSearchState(rawQuery = "沙丘", searching = true)
        val nextStreamFrame = firstStreamFrame.copy(
            searching = false,
            siteResults = listOf(obj("siteKey" to "first-hit", "hits" to listOf(rawHit("1", "沙丘", 0)))),
        )
        check(parseSourceSearchBuckets(firstStreamFrame).hits.isEmpty())
        check(parseSourceSearchBuckets(nextStreamFrame).hits.isNotEmpty())

        check(!shouldResetSourceSearchScroll(initialInput, initialInput.copy()))
        check(shouldResetSourceSearchScroll(initialInput, initialInput.copy(onlyHits = true)))
        check(shouldResetSourceSearchScroll(initialInput, initialInput.copy(siteKey = "first-hit")))
        check(shouldResetSourceSearchScroll(initialInput, initialInput.copy(querySubmission = 1)))
        check(shouldResetSourceSearchScroll(initialInput, initialInput.copy(routeQuery = "沙丘")))
    }

    fun bestTierStrictlyOutranksHitCount() {
        val exactPanSite = hitBucket(siteKey = "exact-pan", siteGroup = "other", bestTier = 0, relevantCount = 1)
        val prefixVodSite = hitBucket(siteKey = "prefix-vod", siteGroup = "4k-pan", bestTier = 1, relevantCount = 5)
        val containsAnimeSite = hitBucket(siteKey = "contains-anime", siteGroup = "4k-pan", bestTier = 2, relevantCount = 12)
        val weakVodSite = hitBucket(siteKey = "weak-vod", siteGroup = "4k-pan", bestTier = 3, relevantCount = 25)
        val unrelatedMusicSite = hitBucket(siteKey = "noise-music", siteGroup = "music", bestTier = 4, relevantCount = 0, weakCount = 50)

        val sorted = sortHitSiteBuckets(
            listOf(unrelatedMusicSite, weakVodSite, containsAnimeSite, prefixVodSite, exactPanSite),
        )
        check(sorted.map { it.siteKey } == listOf("exact-pan", "prefix-vod", "contains-anime", "weak-vod", "noise-music"))
    }

    fun sameBestTierFollowsSiteGroupPriorityThenRelevanceCount() {
        val music = hitBucket(siteKey = "music", siteGroup = "music", bestTier = 1, relevantCount = 30)
        val book = hitBucket(siteKey = "book", siteGroup = "book", bestTier = 1, relevantCount = 25)
        val live = hitBucket(siteKey = "live", siteGroup = "live", bestTier = 1, relevantCount = 20)
        val short = hitBucket(siteKey = "short", siteGroup = "short", bestTier = 1, relevantCount = 18)
        val other = hitBucket(siteKey = "other", siteGroup = "other", bestTier = 1, relevantCount = 15)
        val anime = hitBucket(siteKey = "anime", siteGroup = "anime", bestTier = 1, relevantCount = 4)
        val vod = hitBucket(siteKey = "vod", siteGroup = "Drama", bestTier = 1, relevantCount = 8)
        val panSearch = hitBucket(siteKey = "pansearch", siteGroup = "pansearch", bestTier = 1, relevantCount = 2)
        val fourKPan = hitBucket(siteKey = "4k-pan", siteGroup = "4k-pan", bestTier = 1, relevantCount = 1)

        val sorted = sortHitSiteBuckets(
            listOf(music, short, other, anime, vod, panSearch, fourKPan, book, live),
        )
        check(sorted.take(6).map { it.siteKey } == listOf("4k-pan", "pansearch", "vod", "anime", "other", "short"))
        check(sorted.drop(6).map { it.siteKey }.toSet() == setOf("music", "book", "live"))
    }

    fun weakTitleTierFourItemsAreSeparatedAndCollapsed() {
        val state = SourceSearchState(
            pack = obj("installed" to true, "configId" to "pack-1"),
            searching = false,
            siteResults = listOf(
                obj(
                    "siteKey" to "mixed-site",
                    "siteName" to "综合站",
                    "siteGroup" to "vod",
                    "bestTier" to 0,
                    "hits" to JsonArray(
                        listOf(
                            rawHit("w1", "无关主题曲翻唱", tier = 4),
                            rawHit("r2", "沙丘 剧场版", tier = 2),
                            rawHit("r0", "沙丘", tier = 0),
                            rawHit("w2", "沙丘 原声音乐教程", tier = 4),
                        ),
                    ),
                ),
                obj(
                    "siteKey" to "weak-only",
                    "siteName" to "杂项站",
                    "siteGroup" to "music",
                    "bestTier" to 4,
                    "hits" to JsonArray(
                        listOf(
                            rawHit("m1", "OST 1", tier = 4),
                            rawHit("m2", "OST 2", tier = 4),
                        ),
                    ),
                ),
            ),
        )

        val buckets = parseSourceSearchBuckets(state)
        check(buckets.hits.map { it.siteKey } == listOf("mixed-site", "weak-only"))

        val mixed = buckets.hits[0]
        check(mixed.items.map { it.title } == listOf("沙丘", "沙丘 剧场版"))
        check(mixed.weakItems.map { it.title } == listOf("无关主题曲翻唱", "沙丘 原声音乐教程"))
        check(mixed.totalItemCount == 4)

        val weakOnly = buckets.hits[1]
        check(weakOnly.items.isEmpty())
        check(weakOnly.weakItems.size == 2)
        check(weakOnly.bestTier == 4)
    }

    fun searchableCapabilitiesCompatibilityAcrossManifestSchemas() {
        val pack = obj(
            "installed" to true,
            "configId" to "pack-156",
            "sites" to JsonArray(
                listOf(
                    obj("siteKey" to "top-cap-true", "capabilities" to obj("search" to true)),
                    obj("siteKey" to "top-cap-false", "capabilities" to obj("search" to false), "searchable" to true),
                    obj("siteKey" to "meta-cap-true", "irisMeta" to obj("capabilities" to obj("search" to true))),
                    obj("siteKey" to "meta-cap-false", "irisMeta" to obj("capabilities" to obj("search" to false))),
                    obj("siteKey" to "null-cap-fallback", "capabilities" to obj("search" to JsonNull), "searchable" to true),
                    obj("siteKey" to "legacy-searchable-false", "searchable" to false),
                    obj("siteKey" to "meta-searchable-false", "irisMeta" to obj("searchable" to false)),
                    obj("siteKey" to "disabled-site", "enabled" to false, "searchable" to true),
                ),
            ),
        )

        val state = SourceSearchState(pack = pack, searching = true, siteResults = emptyList())
        val buckets = parseSourceSearchBuckets(state)
        check(buckets.pending.map { it.siteKey }.toSet() == setOf(
            "top-cap-true", "meta-cap-true", "meta-cap-false", "meta-searchable-false", "null-cap-fallback",
        ))
    }

    fun bangumiCharacterPreservesCharacterEntityKind() {
        val characterItem = obj(
            "key" to obj("provider" to "bangumi", "kind" to "character", "id" to "109359"),
            "name" to "芙莉莲",
            "avatarUrl" to "https://lain.bgm.tv/pic/crt/l/12/34/109359.jpg",
        )
        val personItem = obj(
            "key" to obj("provider" to "bangumi", "kind" to "person", "id" to "7575"),
            "name" to "种崎敦美",
            "avatarUrl" to "https://lain.bgm.tv/pic/crt/l/ab/cd/7575.jpg",
        )

        check(resolveMediaKind(characterItem) == "character")
        check(resolveMediaKind(personItem) == "person")

        val groups = parseCatalogSearchGroups(listOf(characterItem, personItem), emptyList())
        check(groups.personHits.size == 2)
        check(groups.personHits[0].entityKind == "character")
        check(groups.personHits[0].source == "bangumi")
        check(groups.personHits[1].entityKind == "person")

        val suggestions = parseSearchSuggestions(listOf(characterItem, personItem))
        check(suggestions[0].kind == "character")
        check(suggestions[1].kind == "person")
    }

    fun thirdPartyVodPicSkipsTmdbUpgradeWhileCatalogUsesPosterSizing() {
        val sourceState = SourceSearchState(
            pack = obj("installed" to true, "configId" to "pack-1"),
            siteResults = listOf(
                obj(
                    "siteKey" to "vod-site",
                    "siteName" to "影视站",
                    "hits" to JsonArray(
                        listOf(
                            obj(
                                "titleTier" to 0,
                                "card" to obj(
                                    "itemId" to "vod-42",
                                    "title" to "沙丘",
                                    "vod_pic" to "//cdn.example.com/t/p/w185/cover.jpg",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val sourceItem = parseSourceSearchBuckets(sourceState).hits.first().items.first()
        check(sourceItem.posterUrl == "https://cdn.example.com/t/p/w185/cover.jpg")
        check(sourceItem.detailKey == "pack-1:vod-site:vod-42")
        InlineSourceSelection.select("电影", sourceItem.mediaKey)
        check(InlineSourceSelection.take("电影", "vod-site") == sourceItem.mediaKey)
        check(InlineSourceSelection.take("电影", "vod-site") == null)

        val tmdbHit = obj(
            "key" to obj("provider" to "tmdb", "kind" to "movie", "id" to "438631"),
            "title" to "沙丘",
            "posterUrl" to "https://image.tmdb.org/t/p/original/dune_poster.jpg",
            "backdropUrl" to "https://image.tmdb.org/t/p/original/dune_backdrop.jpg",
        )
        val movieHit = parseCatalogSearchGroups(listOf(tmdbHit), emptyList()).movieHits.first()
        check(movieHit.posterCard.imageUrl == "https://image.tmdb.org/t/p/w500/dune_poster.jpg")
    }

    fun focusSourcesGuardConsumesOnceWithoutReturnLoop() {
        SearchTabSessionMemory.resetInitGuardsIfIdle(focusSources = false)
        check(SearchTabSessionMemory.shouldAutoSubmit("沙丘"))
        check(!SearchTabSessionMemory.shouldAutoSubmit("沙丘"))
        check(SearchTabSessionMemory.shouldConsumeFocusSources("沙丘", focusSources = true))
        // Returning from Sources or recomposing backgroundContent must NOT re-trigger push
        check(!SearchTabSessionMemory.shouldConsumeFocusSources("沙丘", focusSources = true))
        // Different query triggers normally
        check(SearchTabSessionMemory.shouldConsumeFocusSources("权力的游戏", focusSources = true))
        SearchTabSessionMemory.resetInitGuardsIfIdle(focusSources = false)
    }

    private fun hitBucket(
        siteKey: String,
        siteGroup: String,
        bestTier: Int,
        relevantCount: Int,
        weakCount: Int = 0,
    ): SourceSiteResultUi {
        val relevant = List(relevantCount) { idx ->
            SourceHitItemUi(
                id = "pack:$siteKey:$idx",
                mediaKey = MediaKey("pack", siteKey, "$idx"),
                siteKey = siteKey,
                siteName = siteKey,
                title = "Item $idx",
                remarks = "",
                year = "",
                typeName = "",
                posterUrl = null,
                lines = emptyList(),
                raw = JsonObject(emptyMap()),
                titleTier = bestTier.coerceAtMost(3),
            )
        }
        val weak = List(weakCount) { idx ->
            SourceHitItemUi(
                id = "pack:$siteKey:w$idx",
                mediaKey = MediaKey("pack", siteKey, "w$idx"),
                siteKey = siteKey,
                siteName = siteKey,
                title = "Noise $idx",
                remarks = "",
                year = "",
                typeName = "",
                posterUrl = null,
                lines = emptyList(),
                raw = JsonObject(emptyMap()),
                titleTier = 4,
            )
        }
        return SourceSiteResultUi(
            siteKey = siteKey,
            siteName = siteKey,
            status = SiteSearchStatus.Hits,
            items = relevant,
            weakItems = weak,
            siteGroup = siteGroup,
            bestTier = bestTier,
        )
    }

    private fun rawHit(id: String, title: String, tier: Int): JsonObject = obj(
        "titleTier" to tier,
        "card" to obj(
            "itemId" to id,
            "title" to title,
        ),
    )
}
