package app.irisoptic.uimobile.detail

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

internal object DetailMapper {
    fun buildCatalogKey(route: MobileRoute.Detail): JsonObject {
        val normalized = normalizeMediaKind(route.kind)
        val isAnime = normalized == "anime"
        val provider = if (isAnime) "bangumi" else "tmdb"
        val normalizedKind = when (normalized) {
            "anime" -> "subject"
            "movie" -> "movie"
            else -> "tv"
        }
        return obj("provider" to provider, "kind" to normalizedKind, "id" to route.id)
    }

    fun buildSeed(route: MobileRoute.Detail, key: JsonObject): JsonObject? {
        val hasAny = route.title.isNotBlank() || !route.posterUrl.isNullOrBlank() || !route.backdropUrl.isNullOrBlank()
        if (!hasAny) return null
        return obj(
            "key" to key,
            "title" to route.title.ifBlank { null },
            "posterUrl" to route.posterUrl,
            "backdropUrl" to route.backdropUrl,
        )
    }

    fun map(
        route: MobileRoute.Detail,
        catalog: CatalogState,
        library: LibraryState,
        selectedTmdbEpisode: Pair<Int, Int>? = null,
    ): DetailUiModel {
        val routeKey = buildCatalogKey(route)
        val data = detailCatalogData(route, routeKey, catalog)
        val (result, detail, mergedItem) = data
        val provider = routeKey.text("provider")
        val normalizedRouteKind = normalizeMediaKind(route.kind, provider)
        val isAnime = normalizedRouteKind == "anime"
        val matchedArt = if (isAnime) resolveMatchedBangumiArt(route.id, detail, result, catalogArt(route.id, catalog)) else null
        val title = firstNonBlank(mergedItem.text("title"), mergedItem.text("nameCn"), mergedItem.text("name"), route.title)
            .ifBlank { "作品详情" }
        val originalTitle = firstNonBlank(mergedItem.text("originalTitle"), mergedItem.text("originalName"), detail.text("originalTitle"))
            .takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }

        return buildDetailUi(route, routeKey, catalog, library, data, normalizedRouteKind, matchedArt, title, originalTitle, selectedTmdbEpisode)
    }

    private fun buildDetailUi(
        route: MobileRoute.Detail, routeKey: JsonObject, catalog: CatalogState, library: LibraryState,
        data: DetailCatalogData, normalizedRouteKind: String, matchedArt: JsonObject?,
        title: String, originalTitle: String?, selectedTmdbEpisode: Pair<Int, Int>?,
    ): DetailUiModel {
        val (result, detail, mergedItem, loadedItem, matchesActiveSlot) = data
        val isAnime = normalizedRouteKind == "anime"
        val hasLoadedData = result.isNotEmpty()
        val loadingCore = (!hasLoadedData && !matchesActiveSlot) || (matchesActiveSlot && catalog.detailLoadingCore && !hasLoadedData)
        val loadingSections = if (matchesActiveSlot) catalog.detailLoadingSections else emptySet()
        val loadingTmdbDetails = !isAnime && "details" in loadingSections
        val detailError = catalog.detailError.takeIf { matchesActiveSlot }
        val hasCoreData = hasLoadedData || route.title.isNotBlank()

        val continueRecord = findContinueRecord(routeKey, title, originalTitle, library)
        val seedPosterUrl = route.posterUrl?.trim()?.takeIf(String::isNotBlank)
        val seedBackdropUrl = route.backdropUrl?.trim()?.takeIf(String::isNotBlank)
        val posterUrl = resolveHeroPosterUrl(result, detail, loadedItem, matchedArt, seedPosterUrl)
        val backdropUrl = resolveHeroBackdropUrl(result, detail, loadedItem, matchedArt, seedBackdropUrl)

        val ratingBars = parseRatingBars(detail.child("ratingCounts"))
        val totalVotes = ratingBars.sumOf { it.count }.takeIf { it > 0L }
            ?: detail.number("voteCount", mergedItem.number("voteCount"))
        val ratingVal = mergedItem.doubleOrNull("rating") ?: detail.doubleOrNull("rating") ?: detail.doubleOrNull("voteAverage")
        val rank = detail.number("rank", mergedItem.number("rank")).toInt().takeIf { it > 0 }
        val cleanTitle = cleanSearchTitle(title)
        val episodeGroups = parseEpisodeGroups(result, detail, isAnime, cleanTitle, continueRecord, matchedArt)
        val people = parsePeople(detail, result, isAnime)
        val stills = parseStills(detail, result, backdropUrl ?: posterUrl, matchedArt)
        val reviews = if (isAnime) emptyList() else parseReviews(result, detail)
        val relatedGroups = parseRelatedGroups(detail, result, isAnime, normalizedRouteKind)
        return DetailUiModel(
            catalogKey = routeKey,
            isAnime = isAnime,
            kind = normalizedRouteKind,
            id = route.id,
            title = title,
            originalTitle = originalTitle,
            cleanSearchTitle = cleanTitle,
            shareIdentity = "${routeKey.text("provider")}:${routeKey.text("kind")}:${routeKey.text("id")}",
            shareUrl = buildAuthorityShareUrl(routeKey),
            logoUrl = resolveHeroLogoUrl(result, detail, matchedArt),
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            seedPosterUrl = seedPosterUrl,
            seedBackdropUrl = seedBackdropUrl,
            certification = firstNonBlank(detail.text("certification"), mergedItem.text("certification")).ifBlank { null },
            badges = parseBadges(mergedItem, detail, isAnime, normalizedRouteKind),
            metaItems = parseMetaItems(mergedItem, detail, result, isAnime, episodeGroups),
            ratingText = ratingVal?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) },
            ratingVotesText = totalVotes.takeIf { it > 0L }?.let { "${formatCompactCount(it)} 人" },
            rank = rank,
            tagline = firstNonBlank(detail.text("tagline"), mergedItem.text("tagline")).ifBlank { null },
            overview = firstNonBlank(detail.text("overview"), mergedItem.text("overview"), mergedItem.text("synopsis"), mergedItem.text("description")),
            isFavorite = library.catalogFavorites.any { keysMatch(it.child("key"), routeKey) },
            favoritePayload = obj("key" to routeKey, "title" to title, "posterUrl" to (posterUrl ?: backdropUrl)),
            continueRecord = continueRecord,
            episodeGroups = episodeGroups,
            people = people,
            stills = stills,
            collection = parseCollectionBanner(detail, result, isAnime),
            ratingBars = ratingBars,
            totalRatingVotes = totalVotes,
            communityStats = parseCommunityStats(detail, result),
            communityTags = parseCommunityTags(detail, mergedItem, result, isAnime),
            infoFacts = parseInfoFacts(mergedItem, detail, result, isAnime, originalTitle, rank),
            reviews = reviews,
            relatedGroups = relatedGroups,
            loadingCore = loadingCore,
            loadingSections = loadingSections,
            loadingEpisodes = "episodes" in loadingSections || (loadingTmdbDetails && normalizedRouteKind != "movie" && episodeGroups.isEmpty()),
            loadingCast = "characters" in loadingSections || "persons" in loadingSections || (loadingTmdbDetails && people.isEmpty()) || (loadingCore && !hasCoreData),
            loadingGallery = "tmdbArt" in loadingSections || (loadingTmdbDetails && stills.isEmpty()),
            loadingReviews = loadingTmdbDetails && reviews.isEmpty(),
            loadingRelated = "related" in loadingSections || (loadingTmdbDetails && relatedGroups.isEmpty()),
            errorMessage = detailError?.message?.takeIf { !hasLoadedData && !loadingCore },
            partialWarning = resolvePartialWarning(detail, result, detailError?.message?.takeIf { hasLoadedData }),
            activeTmdbEpisode = parseTmdbEpisodeDetail(resolveActiveEpisode(catalog, route.id, isAnime, selectedTmdbEpisode)),
        )
    }
    private data class DetailCatalogData(
        val result: JsonObject,
        val detail: JsonObject,
        val item: JsonObject,
        val loadedItem: JsonObject,
        val matchesActiveSlot: Boolean,
    )

    private fun detailCatalogData(route: MobileRoute.Detail, key: JsonObject, catalog: CatalogState): DetailCatalogData {
        val result = catalog.detailFor(key.text("provider"), key.text("kind"), route.id) ?: obj()
        val detail = result.child("detail").takeIf { it.isNotEmpty() } ?: result
        val loadedItem = detail.child("item").takeIf { it.isNotEmpty() } ?: detail
        val matchesActiveSlot = keysMatch(catalog.detailKey, key)
        val seed = catalog.detailSeed.takeIf { matchesActiveSlot } ?: buildSeed(route, key)
        return DetailCatalogData(result, detail, mergeItem(seed, loadedItem, key), loadedItem, matchesActiveSlot)
    }

    private fun resolvePartialWarning(detail: JsonObject, result: JsonObject, errorMessage: String?): String? {
        if (errorMessage != null) return errorMessage
        val hasPartialErrors = detail.items("partialErrors").isNotEmpty() || result.items("partialErrors").isNotEmpty()
        return if (hasPartialErrors) "部分资料读取失败，已展示可用内容" else null
    }

    fun catalogArt(id: String, catalog: CatalogState): JsonObject? {
        val cached = id.toLongOrNull()?.let { catalog.bangumiArtMap[it] }
        return cached ?: catalog.bangumiArt?.takeIf { it.text("subjectId") == id }
    }

    fun resolveActiveEpisode(
        catalog: CatalogState, id: String, isAnime: Boolean, selected: Pair<Int, Int>?,
    ): JsonObject? {
        if (isAnime || selected == null) return null
        val tvId = id.toLongOrNull() ?: return null
        return catalog.episodeFor(tvId, selected.first, selected.second)
    }

    private fun parseBadges(item: JsonObject, detail: JsonObject, isAnime: Boolean, kind: String): List<String> {
        val genres = parseStringArray(detail, "genres")
            .ifEmpty { parseStringArray(item, "genreLabels") }
            .ifEmpty { parseStringArray(item, "tags") }
            .take(2)
        val form = firstNonBlank(
            detail.text("platform"),
            item.text("form"),
            when {
                isAnime -> "动画"
                kind == "movie" -> "电影"
                else -> "剧集"
            },
        )
        return (genres + listOfNotNull(form.ifBlank { null })).distinct()
    }

    private fun parseMetaItems(
        item: JsonObject,
        detail: JsonObject,
        result: JsonObject,
        isAnime: Boolean,
        episodeGroups: List<DetailEpisodeGroup>,
    ): List<String> {
        val list = mutableListOf<String>()
        val year = firstNonBlank(detail.text("airDate"), item.text("airDate"), item.text("year")).take(4)
        if (year.isNotBlank()) list += year
        val runtimeMs = detail.number("runtimeMs", item.number("runtimeMs"))
        val totalEpisodes = episodeGroups.firstOrNull()?.entries?.size
            ?: result.items("seasons").sumOf { it.number("episodeCount").toInt() }
        val seasonCount = result.items("seasons").count { it.number("number", -1) > 0 }
        when {
            runtimeMs > 0L -> list += "${(runtimeMs / 60_000L).coerceAtLeast(1L)} 分钟"
            isAnime && totalEpisodes > 0 -> list += "$totalEpisodes 话"
            !isAnime && totalEpisodes > 0 -> list += "$totalEpisodes 集"
            !isAnime && seasonCount > 0 -> list += "$seasonCount 季"
        }
        return list
    }

    private fun parseEpisodeGroups(
        result: JsonObject,
        detail: JsonObject,
        isAnime: Boolean,
        cleanTitle: String,
        continueRecord: DetailContinueRecord?,
        matchedArt: JsonObject?,
    ): List<DetailEpisodeGroup> {
        val raw = (result.items("episodes") + detail.items("episodes")).distinctBy {
            "${it.text("id")}-${it.text("seasonNumber")}-${it.text("episodeNumber")}-${it.text("epType")}-${it.text("sort")}"
        }
        if (raw.isEmpty()) return emptyList()
        return if (isAnime) parseAnimeEpisodes(raw, cleanTitle, continueRecord, matchedArt)
        else parseTvEpisodes(raw, result.items("seasons"), cleanTitle, continueRecord)
    }

    private fun parseAnimeEpisodes(
        raw: List<JsonObject>,
        cleanTitle: String,
        continueRecord: DetailContinueRecord?,
        matchedArt: JsonObject?,
    ): List<DetailEpisodeGroup> {
        val byType = raw.groupBy { it.number("epType", 0L).toInt().coerceIn(0, AnimeGroupLabels.lastIndex) }
        return AnimeGroupLabels.mapIndexedNotNull { type, groupLabel ->
            val list = byType[type].orEmpty().sortedBy { it.doubleOrNull("sort") ?: 0.0 }
            if (list.isEmpty()) return@mapIndexedNotNull null
            val entries = list.mapIndexed { idx, ep ->
                val sortNum = ep.doubleOrNull("sort") ?: (idx + 1).toDouble()
                val numStr = formatEpisodeNumber(sortNum)
                val epLabel = if (type == 0) "第 $numStr 话" else "$groupLabel $numStr"
                val epName = firstNonBlank(ep.text("nameCn"), ep.text("name")).takeIf { it != epLabel }.orEmpty()
                val epInSeason = ep.doubleOrNull("ep")
                val fact = if (type == 0 && epInSeason != null && epInSeason > 0.0 && epInSeason != sortNum) {
                    "本季第 ${formatEpisodeNumber(epInSeason)} 话"
                } else ""
                val stillUrl = ep.text("stillUrl").ifBlank { null }
                    ?: if (type == 0) resolveBangumiEpisodeStill(matchedArt, epInSeason, sortNum) else null
                DetailEpisodeItem(
                    id = ep.text("id").ifBlank { "bgm-$type-$idx" },
                    number = sortNum,
                    label = epLabel,
                    name = epName,
                    overview = firstNonBlank(ep.text("overview"), ep.text("desc")),
                    airDate = firstNonBlank(ep.text("airDate"), ep.text("airdate")),
                    stillUrl = stillUrl,
                    durationLabel = formatDurationText(ep.text("duration"), ep.number("durationSeconds")),
                    facts = fact,
                    progress = matchEpisodeProgress(epLabel, numStr, continueRecord),
                    searchQuery = cleanTitle,
                )
            }
            DetailEpisodeGroup(id = "bgm-type-$type", label = groupLabel, seasonNumber = null, entries = entries)
        }
    }

    private fun parseTvEpisodes(
        raw: List<JsonObject>,
        seasons: List<JsonObject>,
        cleanTitle: String,
        continueRecord: DetailContinueRecord?,
    ): List<DetailEpisodeGroup> {
        val seasonMeta = seasons.associateBy {
            it.number("number", it.number("seasonNumber", 1)).toInt()
        }
        val bySeason = raw.groupBy { ep ->
            val explicit = ep.field("seasonNumber") ?: ep.field("season_number")
            if (explicit != null) ep.number("seasonNumber", 1).toInt()
            else if (ep.number("epType", 0) == 1L) 0 else 1
        }
        val sortedKeys = bySeason.keys.sortedWith(compareBy<Int> { it == 0 }.thenBy { it })
        return sortedKeys.mapNotNull { seasonNum ->
            val list = bySeason[seasonNum].orEmpty().sortedBy {
                it.doubleOrNull("episodeNumber") ?: it.doubleOrNull("sort") ?: 0.0
            }
            if (list.isEmpty()) return@mapNotNull null
            val seasonObj = seasonMeta[seasonNum]
            val seasonName = seasonObj?.text("name").orEmpty()
            val groupLabel = when {
                seasonNum == 0 -> "特别篇"
                seasonName.isNotBlank() && seasonName.length <= 8 -> seasonName
                else -> "第 $seasonNum 季"
            }
            val entries = list.mapIndexed { idx, ep ->
                val epNum = ep.doubleOrNull("episodeNumber") ?: ep.doubleOrNull("sort") ?: (idx + 1).toDouble()
                val numStr = formatEpisodeNumber(epNum)
                val epLabel = if (seasonNum == 0) "SP $numStr" else "第 $numStr 集"
                val voteAvg = ep.doubleOrNull("voteAverage")
                val voteCount = ep.number("voteCount")
                val fact = if (voteAvg != null && voteAvg > 0.0 && voteCount > 0L) {
                    "TMDB ${String.format(Locale.US, "%.1f", voteAvg)}/10（${formatCompactCount(voteCount)} 人）"
                } else ""
                val runtimeMin = ep.number("runtime")
                DetailEpisodeItem(
                    id = ep.text("id").ifBlank { "tv-$seasonNum-$idx" },
                    number = epNum,
                    label = epLabel,
                    name = firstNonBlank(ep.text("nameCn"), ep.text("name")).takeIf { it != epLabel }.orEmpty(),
                    overview = ep.text("overview"),
                    airDate = ep.text("airDate"),
                    stillUrl = resolveTmdbImage(ep.text("stillUrl").ifBlank { ep.text("stillPath") }, "w780")
                        ?.let { sizeTmdbUrl(it, IrisImageUsage.StillCard) ?: it },
                    durationLabel = if (runtimeMin > 0L) "$runtimeMin:00" else formatDurationText(ep.text("duration"), 0L),
                    facts = fact,
                    progress = matchEpisodeProgress(epLabel, numStr, continueRecord),
                    searchQuery = cleanTitle,
                    seasonNumber = seasonNum,
                )
            }
            DetailEpisodeGroup(
                id = "season-$seasonNum",
                label = groupLabel,
                seasonNumber = seasonNum,
                entries = entries,
                airDate = seasonObj?.text("airDate")?.ifBlank { null },
                episodeCount = seasonObj?.number("episodeCount", 0L)?.toInt()?.takeIf { it > 0 },
                posterUrl = seasonObj?.text("posterUrl")?.ifBlank { null },
            )
        }
    }

    internal fun parsePeople(detail: JsonObject, result: JsonObject, isAnime: Boolean): List<DetailPersonItem> {
        val raw = detail.items("credits").map { it to "person" } +
            result.items("characters").map { it to "character" } +
            result.items("persons").map { it to "person" }
        val seen = LinkedHashSet<String>()
        val people = mutableListOf<DetailPersonItem>()
        for ((entry, bucketKind) in raw) {
            val charObj = entry.child("character").takeIf { it.child("key").isNotEmpty() || it.text("name").isNotBlank() }
            val personObj = entry.child("person").takeIf { it.child("key").isNotEmpty() || it.text("name").isNotBlank() }
            val entity = personObj ?: charObj
                ?: entry.takeIf { it.child("key").isNotEmpty() || it.text("name").isNotBlank() || it.text("title").isNotBlank() }
                ?: continue
            val key = entity.child("key")
            val source = key.text("provider").ifBlank { if (isAnime) "bangumi" else "tmdb" }
            val rawKind = firstNonBlank(key.text("kind"), entity.text("kind"), entry.text("kind")).lowercase(Locale.ROOT)
            val entityKind = when {
                rawKind == "character" -> "character"
                rawKind == "person" -> "person"
                charObj != null || bucketKind == "character" -> "character"
                else -> "person"
            }
            val id = extractStableId(entity)
            val name = firstNonBlank(entity.text("name"), entity.text("title"))
            if (id.isBlank() || name.isBlank() || !seen.add("$source:$entityKind:$id")) continue
            val role = firstNonBlank(entry.text("character"), entry.text("role"), entry.text("relation"), entry.text("staff"))
            val avatar = extractPersonAvatarUrl(entity, entry, isAnime)?.let {
                if (source == "tmdb") sizeTmdbUrl(it, IrisImageUsage.Avatar) ?: it else it
            }
            people += DetailPersonItem(
                source = source,
                id = id,
                name = name,
                role = role,
                avatarUrl = avatar,
                sharedKey = "person-$source-$entityKind-$id",
                entityKind = entityKind,
            )
            if (people.size >= 22) break
        }
        return people
    }

    internal fun parseStills(
        detail: JsonObject,
        result: JsonObject,
        backdropUrl: String?,
        matchedArt: JsonObject? = null,
    ): List<DetailStillItem> {
        val list = mutableListOf<DetailStillItem>()
        val seen = LinkedHashSet<String>()
        detail.items("trailers").ifEmpty { result.items("trailers") }.take(6).forEachIndexed { idx, trailer ->
            val caption = trailer.text("name").ifBlank { "预告片 ${idx + 1}" }
            val preview = firstNonBlank(trailer.text("thumbnailUrl"), backdropUrl.orEmpty())
            list += DetailStillItem(
                "trailer-$idx", preview, caption, true, trailer.text("url").ifBlank { null },
                videoType = videoLabel(firstNonBlank(trailer.text("kind"), trailer.text("type"))),
            )
        }
        (detail.field("stills") as? JsonArray).orEmpty().forEachIndexed { idx, el ->
            val url = when (el) {
                is JsonPrimitive -> el.contentOrNull.orEmpty()
                is JsonObject -> firstNonBlank(el.text("url"), el.text("img"))
                else -> ""
            }
            if (url.isNotBlank() && seen.add(url)) {
                list += DetailStillItem("still-$idx", url, (el as? JsonObject)?.text("caption").orEmpty(), false)
            }
        }
        val images = result.child("images")
        val landscapeRows = images.items("backdrops").ifEmpty { detail.child("images").items("backdrops") }.take(16)
        landscapeRows.forEachIndexed { idx, img ->
            val url = img.text("url")
            if (url.isNotBlank() && seen.add(url)) list += DetailStillItem("tmdb-img-$idx", url, "", false)
        }
        extractTmdbPosterCandidates(result, detail, matchedArt).take(16).forEachIndexed { idx, poster ->
            if (seen.add(poster.url)) list += DetailStillItem("poster-$idx", poster.url, "", false, isPoster = true)
        }
        return list
    }

    internal fun parseRelatedGroups(
        detail: JsonObject,
        result: JsonObject,
        isAnime: Boolean,
        defaultKind: String = if (isAnime) "anime" else "movie",
    ): List<DetailRelatedGroup> {
        val fallbackKind = normalizeMediaKind(defaultKind)
        if (isAnime) {
            val raw = (result.items("relatedSubjects") + detail.items("related"))
                .map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }
            val mapped = mapRelatedItems(raw, "anime", "bgm-related")
            return if (mapped.isEmpty()) emptyList() else listOf(DetailRelatedGroup("bgm-related", "关联动画", mapped))
        }
        val groups = mutableListOf<DetailRelatedGroup>()
        mapRelatedItems(result.items("recommendations"), fallbackKind, "tmdb-rec").takeIf { it.isNotEmpty() }
            ?.let { groups += DetailRelatedGroup("tmdb-rec", "推荐作品", it) }
        mapRelatedItems(result.items("similar"), fallbackKind, "tmdb-sim").takeIf { it.isNotEmpty() }
            ?.let { groups += DetailRelatedGroup("tmdb-sim", "类似作品", it) }
        if (groups.isEmpty()) {
            mapRelatedItems(detail.items("related"), fallbackKind, "tmdb-rel").takeIf { it.isNotEmpty() }
                ?.let { groups += DetailRelatedGroup("tmdb-rel", "相关推荐", it) }
        }
        return groups
    }

    private fun mapRelatedItems(raw: List<JsonObject>, defaultKind: String, groupId: String): List<DetailRelatedItem> {
        val seen = LinkedHashSet<String>()
        return raw.mapNotNull { entry ->
            val key = entry.child("key")
            val rawKind = firstNonBlank(
                key.text("kind"),
                entry.text("kind"),
                entry.text("mediaType"),
                entry.text("media_type"),
                defaultKind,
            )
            val routeKind = normalizeMediaKind(rawKind, key.text("provider"))
            val id = extractStableId(entry)
            val title = firstNonBlank(entry.text("title"), entry.text("nameCn"), entry.text("name"))
            if (id.isBlank() || title.isBlank() || !seen.add("$routeKind:$id")) return@mapNotNull null
            val poster = entry.text("posterUrl").ifBlank { null }?.let { sizeTmdbUrl(it, IrisImageUsage.PosterCard) ?: it }
            val backdrop = entry.text("backdropUrl").ifBlank { null }?.let { sizeTmdbUrl(it, IrisImageUsage.LandscapeCard) ?: it }
            val year = firstNonBlank(entry.text("year"), entry.text("airDate")).take(4).ifBlank { null }
            val rating = entry.doubleOrNull("rating")?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
            DetailRelatedItem(
                kind = routeKind,
                id = id,
                posterUrl = poster,
                backdropUrl = backdrop,
                card = PosterCardModel("$routeKind-$id", title, year, poster ?: backdrop, PosterAspect.Portrait, rating, sharedKey = "related-$groupId-$routeKind-$id"),
            )
        }
    }

    private fun matchEpisodeProgress(label: String, numStr: String, continueRecord: DetailContinueRecord?): Float? {
        val epName = continueRecord?.episodeLabel?.takeIf(String::isNotBlank) ?: return null
        val matched = epName.contains(label, ignoreCase = true) || Regex("""\b0*$numStr\b""").containsMatchIn(epName)
        return if (matched) continueRecord.progress else null
    }

    private fun mergeItem(seed: JsonObject?, loaded: JsonObject, key: JsonObject): JsonObject =
        JsonObject(seed.orEmpty() + loaded.filterValues { it != JsonNull && it != JsonPrimitive("") } + ("key" to key))

    fun keysMatch(a: JsonObject?, b: JsonObject): Boolean =
        a != null && a.isNotEmpty() && a.text("provider") == b.text("provider") && a.text("kind") == b.text("kind") && a.text("id") == b.text("id")
}
