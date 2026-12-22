package app.irisoptic.uimobile.detail

import app.irisoptic.uimobile.person.personAvatarDp
import app.irisoptic.uimobile.person.personColumns
import app.irisoptic.corebridge.obj
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.irisImageMemoryCacheKey
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.person.parsePersonDetail
import app.irisoptic.uimobile.person.resolvePersonProviderAndKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Standalone JVM checks for DetailMapper, DetailMediaSelector, and PersonModels:
 * - textless high-res hero poster selection and no w500 downgrade
 * - parseRelatedGroups defaulting to route.kind instead of hardcoded "movie"
 * - parsePeople preserving Bangumi character entityKind == "character"
 * - episode searchQuery using clean work title without episode number suffix
 * - extractStableId rejecting title fallback and normalizing "film" -> "movie"
 * - isolated cache consumption (detailFor / episodeFor / personFor) and authority share URLs
 */
object DetailMapperTest {
    @JvmStatic
    fun main(args: Array<String>) {
        check(detailHeroBottomPad(600.dp, dark = false, wide = true) == 96.dp)
        check(detailHeroBottomPad(400.dp, dark = false, wide = true) == 84.dp)
        check(detailHeroBottomPad(900.dp, dark = false, wide = true) == 128.dp)
        check(detailHeroBottomPad(600.dp, dark = true, wide = true) == 48.dp)
        heroPosterPrefersTextlessArtAndRespectsTargetWidth()
        detailMapsFullCardSeedBeforeCoreReturns()
        relatedGroupsDefaultToCurrentRouteKind()
        parsePeoplePreservesBangumiCharacterEntityKind()
        episodeSearchQueryUsesCleanTitleWithoutEpisodeNumber()
        extractStableIdRejectsTitleFallbackAndNormalizesFilmKind()
        isolatedCachesPreventCrossItemBleedAndBuildAuthorityShareUrl()
        continueHistoryRequiresExactTitleOrCatalogIdentity()
        heroUsesScreenPixelsBeforeMeasurement()
        detailPrefetchIsBoundedAndDeduplicated()
        placeholdersMatchDecodedThumbnailKeys()
        bangumiArtworkComesFromTheCurrentSubject()
        splitMediaRails()
        responsiveLayouts()
        s2aDetailAndPersonLayoutChecks()
        println("15 detail & person mapper checks passed")
    }

    private fun splitMediaRails() {
        val detail = obj(
            "trailers" to listOf(obj("name" to "Trailer", "url" to "https://example.org/video")),
            "stills" to listOf("https://example.org/frame.jpg"),
        )
        val images = obj("posters" to listOf(obj("filePath" to "/poster.jpg")))
        val (videos, photos) = DetailMapper.parseStills(detail, obj("images" to images), "/hero.jpg").mediaRails()
        check(videos.single().externalUrl == "https://example.org/video")
        check(videos.single().mediaAspect() == 16f / 9f)
        check(photos.size == 2 && photos.none { it.isTrailer })
        check(photos.first().mediaAspect() == 16f / 9f)
        check(photos.last().imageUrl.endsWith("/poster.jpg") && photos.last().mediaAspect() == 2f / 3f)
    }

    private fun responsiveLayouts() {
        check(episodeColumns(699) == 1 && episodeColumns(700) == 2)
        check(reviewColumns(759) == 1 && reviewColumns(760) == 2)
        check(personColumns(759) == 1 && personColumns(760) == 2)
        check(personAvatarDp(360f) == 142f)
        check(personAvatarDp(800f) == 192f)
        check(personAvatarDp(1200f) == 244f)
    }

    private fun detailMapsFullCardSeedBeforeCoreReturns() {
        val route = MobileRoute.Detail(kind = "movie", id = "438631", title = "Dune")
        val key = DetailMapper.buildCatalogKey(route)
        val seed = obj(
            "key" to key,
            "title" to route.title,
            "rating" to 8.1,
            "airDate" to "2021-09-15",
            "overview" to "A desert world",
            "genreLabels" to listOf("Science Fiction"),
        )
        val catalog = CatalogState(detailKey = key, detailSeed = seed, detailLoadingCore = true)
        val firstFrame = DetailMapper.map(route, catalog, LibraryState())
        check(firstFrame.ratingText == "8.1")
        check("2021" in firstFrame.metaItems)
        check(firstFrame.overview == "A desert world")
        check("Science Fiction" in firstFrame.badges)
    }

    private fun continueHistoryRequiresExactTitleOrCatalogIdentity() {
        val dune = MobileRoute.Detail(kind = "movie", id = "438631", title = "沙丘")
        val sequel = dune.copy(id = "1311031", title = "沙丘3")
        val titleOnly = obj("title" to " 沙 - 丘 ", "positionMs" to 300L, "durationMs" to 1000L)
        val legacyLibrary = LibraryState(history = listOf(titleOnly))
        check(DetailMapper.map(sequel, CatalogState(), legacyLibrary).continueRecord == null)
        check(DetailMapper.map(dune, CatalogState(), legacyLibrary).continueRecord?.raw == titleOnly)

        val otherKey = obj("title" to sequel.title, "catalogKey" to DetailMapper.buildCatalogKey(dune))
        val exactKey = obj("title" to "Dune: Part Three", "catalogKey" to DetailMapper.buildCatalogKey(sequel))
        val exactTitle = obj("title" to sequel.title)
        val keyedLibrary = LibraryState(history = listOf(otherKey, exactTitle, exactKey))
        check(DetailMapper.map(sequel, CatalogState(), keyedLibrary).continueRecord?.raw == exactKey)
        check(DetailMapper.map(sequel, CatalogState(), LibraryState(history = listOf(otherKey))).continueRecord?.raw == otherKey)

        val kindAndId = obj("kind" to "movie", "id" to sequel.id, "title" to "Dune: Part Three")
        val legacyIdentity = LibraryState(history = listOf(kindAndId))
        check(DetailMapper.map(sequel, CatalogState(), legacyIdentity).continueRecord == null)
    }

    fun heroPosterPrefersTextlessArtAndRespectsTargetWidth() {
        val route = MobileRoute.Detail(
            kind = "tv",
            id = "93405",
            title = "鱿鱼游戏",
            posterUrl = "https://image.tmdb.org/t/p/original/seed-poster.jpg",
        )
        val key = DetailMapper.buildCatalogKey(route)
        val detailPayload = obj(
            "detail" to obj(
                "item" to obj(
                    "title" to "鱿鱼游戏",
                    "posterUrl" to "https://image.tmdb.org/t/p/w500/seed-poster.jpg",
                ),
            ),
            "images" to obj(
                "posters" to JsonArray(
                    listOf(
                        obj(
                            "url" to "https://image.tmdb.org/t/p/w500/texted-zh.jpg",
                            "width" to 1000,
                            "height" to 1500,
                            "iso6391" to "zh",
                            "voteAverage" to 9.5,
                            "voteCount" to 200,
                        ),
                        obj(
                            "url" to "https://image.tmdb.org/t/p/w500/textless-clean.jpg",
                            "width" to 1000,
                            "height" to 1500,
                            "voteAverage" to 7.8,
                            "voteCount" to 40,
                        ),
                    ),
                ),
            ),
        )
        val catalog = CatalogState(
            detailKey = key,
            detail = detailPayload,
            detailCache = mapOf("tmdb:tv:93405" to detailPayload),
        )
        val ui = DetailMapper.map(route, catalog, LibraryState())
        check(ui.posterUrl == "https://image.tmdb.org/t/p/w780/textless-clean.jpg") {
            "Expected textless w780 hero poster, got ${ui.posterUrl}"
        }
        val largeWidth = detailHeroTargetWidth(containerWidthPx = 0, screenWidthDp = 412, density = 3.5f)
        check(sizeTmdbUrl(ui.posterUrl, IrisImageUsage.HeroPortrait, largeWidth) ==
            "https://image.tmdb.org/t/p/original/textless-clean.jpg")

        // Without images.posters, upgrade the loaded card poster to the default hero size.
        val noGalleryPayload = obj(
            "detail" to obj(
                "item" to obj(
                    "title" to "鱿鱼游戏",
                    "posterUrl" to "https://image.tmdb.org/t/p/w500/seed-poster.jpg",
                ),
            ),
        )
        val uiNoGallery = DetailMapper.map(
            route,
            CatalogState(detailKey = key, detail = noGalleryPayload),
            LibraryState(),
        )
        check(uiNoGallery.posterUrl == "https://image.tmdb.org/t/p/w780/seed-poster.jpg") {
            "Expected upgraded hero poster, got ${uiNoGallery.posterUrl}"
        }
        check(uiNoGallery.seedPosterUrl == "https://image.tmdb.org/t/p/original/seed-poster.jpg") {
            "Seed poster URL should be preserved for placeholderMemoryCacheKey"
        }
    }

    fun relatedGroupsDefaultToCurrentRouteKind() {
        val result = obj(
            "recommendations" to JsonArray(
                listOf(
                    obj("id" to "2001", "title" to "暗黑"),
                    obj("key" to obj("provider" to "tmdb", "kind" to "movie", "id" to "2002"), "title" to "盗梦空间"),
                ),
            ),
            "similar" to JsonArray(
                listOf(
                    obj("id" to "2003", "title" to "人生切割术"),
                ),
            ),
        )
        val tvGroups = DetailMapper.parseRelatedGroups(
            detail = obj(),
            result = result,
            isAnime = false,
            defaultKind = "tv",
        )
        check(tvGroups.size == 2) { "Expected 2 related groups, got ${tvGroups.size}" }
        val recItems = tvGroups[0].items
        check(recItems[0].kind == "tv") { "Missing kind should inherit route.kind='tv', got ${recItems[0].kind}" }
        check(recItems[1].kind == "movie") { "Explicit kind='movie' should be preserved, got ${recItems[1].kind}" }
        check(tvGroups[1].items[0].kind == "tv") {
            "Similar items without kind should inherit route.kind='tv', got ${tvGroups[1].items[0].kind}"
        }
    }

    fun parsePeoplePreservesBangumiCharacterEntityKind() {
        val result = obj(
            "characters" to JsonArray(
                listOf(
                    obj(
                        "character" to obj(
                            "key" to obj("provider" to "bangumi", "kind" to "character", "id" to "8801"),
                            "name" to "芙莉莲",
                        ),
                        "relation" to "主角",
                    ),
                    obj(
                        "id" to "8802",
                        "name" to "菲伦",
                        "relation" to "主角",
                    ),
                ),
            ),
            "persons" to JsonArray(
                listOf(
                    obj(
                        "person" to obj(
                            "key" to obj("provider" to "bangumi", "kind" to "person", "id" to "9901"),
                            "name" to "斋藤圭一郎",
                        ),
                        "relation" to "监督",
                    ),
                ),
            ),
        )
        val people = DetailMapper.parsePeople(detail = obj(), result = result, isAnime = true)
        check(people.size == 3) { "Expected 3 people entries, got ${people.size}" }
        check(people[0].entityKind == "character" && people[0].id == "8801") {
            "Expected character entityKind for 芙莉莲, got ${people[0]}"
        }
        check(people[1].entityKind == "character" && people[1].id == "8802") {
            "Expected character bucket default entityKind for 菲伦, got ${people[1]}"
        }
        check(people[2].entityKind == "person" && people[2].id == "9901") {
            "Expected person entityKind for 斋藤圭一郎, got ${people[2]}"
        }
        check(resolvePersonProviderAndKind("bangumi", "character") == ("bangumi" to "character")) {
            "resolvePersonProviderAndKind must honor entityKind='character'"
        }
        check(resolvePersonProviderAndKind("bangumi", "person") == ("bangumi" to "person")) {
            "resolvePersonProviderAndKind must keep person for staff"
        }
    }

    fun episodeSearchQueryUsesCleanTitleWithoutEpisodeNumber() {
        val route = MobileRoute.Detail(kind = "tv", id = "100", title = "人生切割术 (2022)")
        val key = DetailMapper.buildCatalogKey(route)
        val tvPayload = obj(
            "detail" to obj("item" to obj("title" to "人生切割术 (2022)")),
            "episodes" to JsonArray(
                listOf(
                    obj("id" to "e1", "seasonNumber" to 1, "episodeNumber" to 1, "name" to "Good News About Hell"),
                    obj("id" to "e2", "seasonNumber" to 1, "episodeNumber" to 2, "name" to "Half Loop"),
                ),
            ),
        )
        val tvUi = DetailMapper.map(route, CatalogState(detailKey = key, detail = tvPayload), LibraryState())
        val tvEpisodes = tvUi.episodeGroups.first().entries
        check(tvEpisodes.all { it.searchQuery == "人生切割术" }) {
            "TV episode searchQuery must be clean title without number: ${tvEpisodes.map { it.searchQuery }}"
        }

        val animeRoute = MobileRoute.Detail(kind = "anime", id = "400602", title = "葬送的芙莉莲 (2023)")
        val animeKey = DetailMapper.buildCatalogKey(animeRoute)
        val animePayload = obj(
            "detail" to obj("item" to obj("title" to "葬送的芙莉莲 (2023)")),
            "episodes" to JsonArray(
                listOf(
                    obj("id" to "ep1", "epType" to 0, "sort" to 1, "nameCn" to "冒险的结束"),
                ),
            ),
        )
        val animeUi = DetailMapper.map(animeRoute, CatalogState(detailKey = animeKey, detail = animePayload), LibraryState())
        val animeEp = animeUi.episodeGroups.first().entries.first()
        check(animeEp.searchQuery == "葬送的芙莉莲") {
            "Anime episode searchQuery must be clean title without number, got ${animeEp.searchQuery}"
        }
    }

    fun extractStableIdRejectsTitleFallbackAndNormalizesFilmKind() {
        val noIdEntry = obj("title" to "无编号影片", "name" to "无编号影片")
        check(extractStableId(noIdEntry).isEmpty()) {
            "extractStableId must never fall back to title/name"
        }
        val titleWithSpacesAsId = obj("id" to "Invalid Title With Spaces", "title" to "测试片")
        check(extractStableId(titleWithSpacesAsId).isEmpty()) {
            "extractStableId must reject whitespace strings"
        }
        val validNumeric = obj("id" to 4242)
        check(extractStableId(validNumeric) == "4242") {
            "extractStableId should extract numeric id"
        }
        val validKeyId = obj("key" to obj("provider" to "tmdb", "kind" to "film", "id" to "7788"))
        check(extractStableId(validKeyId) == "7788") {
            "extractStableId should prefer key.id"
        }

        check(normalizeMediaKind("film") == "movie") { "film must normalize to movie" }
        val filmKey = DetailMapper.buildCatalogKey(MobileRoute.Detail(kind = "film", id = "550", title = "搏击俱乐部"))
        check(filmKey["provider"].toString().trim('"') == "tmdb")
        check(filmKey["kind"].toString().trim('"') == "movie") {
            "buildCatalogKey must map kind='film' to 'movie', got $filmKey"
        }
    }

    fun isolatedCachesPreventCrossItemBleedAndBuildAuthorityShareUrl() {
        val tvAKey = obj("provider" to "tmdb", "kind" to "tv", "id" to "101")
        val tvADetail = obj("detail" to obj("item" to obj("title" to "剧集 A")))
        val tvBDetail = obj("detail" to obj("item" to obj("title" to "剧集 B")))
        val epA = obj("seasonNumber" to 1, "episodeNumber" to 1, "name" to "A 的第一集")
        val epB = obj("seasonNumber" to 1, "episodeNumber" to 1, "name" to "B 的第一集")
        val bgmChar = obj("person" to obj("name" to "芙莉莲", "biography" to "精灵魔法使"))

        val catalog = CatalogState(
            detailKey = tvAKey,
            detail = tvADetail,
            detailCache = mapOf(
                "tmdb:tv:101" to tvADetail,
                "tmdb:tv:202" to tvBDetail,
            ),
            tmdbEpisode = epA,
            tmdbEpisodeCache = mapOf(
                "101:1:1" to epA,
                "202:1:1" to epB,
            ),
            tmdbPersonCache = mapOf(
                "bangumi:character:8801" to bgmChar,
            ),
        )

        val routeB = MobileRoute.Detail(kind = "tv", id = "202", title = "剧集 B")
        val uiB = DetailMapper.map(routeB, catalog, LibraryState(), selectedTmdbEpisode = 1 to 1)
        check(uiB.title == "剧集 B") { "Should read tv B from detailCache even while active detailKey is tv A" }
        check(uiB.activeTmdbEpisode?.name == "B 的第一集") {
            "Should read isolated episodeFor(202, 1, 1), got ${uiB.activeTmdbEpisode?.name}"
        }
        check(uiB.shareUrl == "https://www.themoviedb.org/tv/202") {
            "Expected TMDB authority URL, got ${uiB.shareUrl}"
        }

        val animeShareUrl = buildAuthorityShareUrl(obj("provider" to "bangumi", "kind" to "subject", "id" to "400602"))
        check(animeShareUrl == "https://bgm.tv/subject/400602") {
            "Expected Bangumi authority URL, got $animeShareUrl"
        }

        val personUi = parsePersonDetail(
            route = MobileRoute.Person(source = "bangumi", id = "8801", name = "芙莉莲", entityKind = "character"),
            catalogState = catalog,
        )
        check(personUi.name == "芙莉莲" && personUi.identityBadge == "动画角色") {
            "PersonScreen must read isolated personFor(bangumi, character, 8801) without touching catalog.detail"
        }
    }

    private fun heroUsesScreenPixelsBeforeMeasurement() {
        val first = detailHeroTargetWidth(containerWidthPx = 0, screenWidthDp = 412, density = 3.5f)
        check(first == 1442)
        check(first == detailHeroTargetWidth(1442, 412, 3.5f))
        check(detailHeroTargetWidth(0, 360, 2f) == 720)
        check(detailHeroTargetWidth(704, 412, 3.5f) == 704)
        check(detailHeroTargetWidth(0, 0, 2f) > 0)
    }

    private fun detailPrefetchIsBoundedAndDeduplicated() {
        val base = "https://image.tmdb.org/t/p"
        val people = List(10) { i ->
            DetailPersonItem("tmdb", "$i", "Actor", "", "$base/original/a$i.jpg", "cast-$i")
        }
        val gallery = List(9) { i -> DetailStillItem("still-$i", "$base/w500/g$i.jpg", "", false) }
        val episodes = List(9) { i ->
            DetailEpisodeItem("$i", i.toDouble(), "", "", "", "", "$base/original/e$i.jpg", null, "", null, "")
        }
        val full = detailPrefetchPlan(people, gallery, episodes)
        check(full.avatars == List(8) { "$base/w185/a$it.jpg" })
        check(full.stills == List(6) { "$base/w780/g$it.jpg" } + List(6) { "$base/w780/e$it.jpg" })

        val duplicates = detailPrefetchPlan(
            listOf(people.first(), people.first().copy(avatarUrl = "$base/w500/a0.jpg"), people.last().copy(avatarUrl = " ")),
            gallery.take(1),
            listOf(episodes.first().copy(stillUrl = "$base/original/g0.jpg"), episodes.last().copy(stillUrl = null)),
        )
        check(duplicates.avatars == listOf("$base/w185/a0.jpg"))
        check(duplicates.stills == listOf("$base/w780/g0.jpg"))
    }

    private fun placeholdersMatchDecodedThumbnailKeys() {
        val base = "https://image.tmdb.org/t/p"
        val source = " $base/original/art.jpg "
        val poster = IrisImageUsage.PosterCard
        val still = IrisImageUsage.StillCard
        val landscape = IrisImageUsage.LandscapeCard
        check(detailPlaceholderKey(source, poster, 378, 567) ==
            irisImageMemoryCacheKey("$base/w500/art.jpg", poster, 378, 567))
        check(detailPlaceholderKey(source, landscape, 696, 392) ==
            irisImageMemoryCacheKey("$base/w780/art.jpg", landscape, 696, 392))
        check(detailPlaceholderKey(source, still, 780) ==
            irisImageMemoryCacheKey("$base/w780/art.jpg", still, 1080, 0))
        check(detailPlaceholderKey(source, poster, 500) ==
            irisImageMemoryCacheKey("$base/w500/art.jpg", poster, 1080, 0))
        check(detailPlaceholderKey(source, still, 780) != detailPlaceholderKey(source, landscape, 780))
        check(detailPlaceholderKey(" ", still, 780) == null)
    }

    private fun bangumiArtworkComesFromTheCurrentSubject() {
        val art = obj("subjectId" to 42, "status" to "matched")
        val catalog = CatalogState(bangumiArtMap = mapOf(42L to art), bangumiArt = obj("subjectId" to 7))
        check(DetailMapper.catalogArt("42", catalog) == art)
        check(DetailMapper.catalogArt("43", catalog) == null)
    }

    private fun s2aDetailAndPersonLayoutChecks() {
        check(shouldShowDetailQuickCast(sidePosterActive = false, viewportWidthDp = 760f, isCompactHeightLandscape = false, hasPeople = true))
        check(!shouldShowDetailQuickCast(sidePosterActive = false, viewportWidthDp = 759f, isCompactHeightLandscape = false, hasPeople = true))
        check(!shouldShowDetailQuickCast(sidePosterActive = true, viewportWidthDp = 1099f, isCompactHeightLandscape = false, hasPeople = true))
        check(shouldShowDetailQuickCast(sidePosterActive = true, viewportWidthDp = 1100f, isCompactHeightLandscape = false, hasPeople = true))
        check(!shouldShowDetailQuickCast(sidePosterActive = false, viewportWidthDp = 1200f, isCompactHeightLandscape = true, hasPeople = true))

        check(detailFloatingPosterWidthDp(1200f) == 285f)
        check(detailFloatingPosterWidthDp(800f) == 200f)
        check(detailFloatingPosterMaxHeightDp(heroHeightDp = 700f, viewportWidthDp = 1200f, isCompactHeightLandscape = false) == 508f)

        val personRaw = obj(
            "id" to "287",
            "name" to "布拉德·皮特",
            "homepage" to "https://example.org/pitt",
            "imdbId" to "nm0000093",
            "alsoKnownAs" to JsonArray(listOf(JsonPrimitive("Brad Pitt"), JsonPrimitive("William Bradley Pitt"))),
        )
        val personUi = parsePersonDetail(
            route = MobileRoute.Person(source = "tmdb", id = "287", name = "布拉德·皮特"),
            catalogState = CatalogState(tmdbPersonCache = mapOf("tmdb:person:287" to personRaw)),
        )
        check(personUi.aliases == listOf("Brad Pitt", "William Bradley Pitt"))
        check(personUi.externalLinks.any { it.label == "官网" && it.url == "https://example.org/pitt" })
        check(personUi.externalLinks.any { it.label == "IMDb" && it.url == "https://www.imdb.com/name/nm0000093/" })

        val bgmUi = parsePersonDetail(
            route = MobileRoute.Person(source = "bangumi", id = "8801", name = "芙莉莲", entityKind = "character"),
            catalogState = CatalogState(tmdbPersonCache = mapOf("bangumi:character:8801" to obj("id" to "8801", "name" to "芙莉莲"))),
        )
        check(bgmUi.externalLinks.any { it.label == "Bangumi" && it.url == "https://bgm.tv/character/8801" })
    }
}
