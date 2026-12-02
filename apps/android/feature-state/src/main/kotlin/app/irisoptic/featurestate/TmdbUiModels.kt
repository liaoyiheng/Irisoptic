package app.irisoptic.featurestate

import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaKey
import uniffi.iris_ffi.FfiTmdbConfig
import uniffi.iris_ffi.FfiTmdbTestResult

const val TMDB_CONFIG_ID = "builtin-tmdb"
const val TMDB_SITE_KEY = "tmdb"
const val TMDB_DEFAULT_API_BASE = "https://api.themoviedb.org/3"
const val TMDB_DEFAULT_IMAGE_BASE = "https://image.tmdb.org/t/p"
const val TMDB_DEFAULT_REGION = "CN"
const val TMDB_DEFAULT_LANGUAGE = "zh-CN"
const val TMDB_KEY_MISSING_PREFIX = "TMDB_KEY_MISSING:"

data class TmdbConfigState(
    val apiKey: String = "",
    val region: String = TMDB_DEFAULT_REGION,
    val language: String = TMDB_DEFAULT_LANGUAGE,
    val apiBaseUrl: String = "",
    val imageBaseUrl: String = "",
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    fun toFfi(): FfiTmdbConfig = FfiTmdbConfig(
        apiKey = apiKey,
        region = region,
        language = language,
        apiBaseUrl = apiBaseUrl,
        imageBaseUrl = imageBaseUrl,
    )
}

fun FfiTmdbConfig.toState(): TmdbConfigState = TmdbConfigState(
    apiKey = apiKey,
    region = region,
    language = language,
    apiBaseUrl = apiBaseUrl,
    imageBaseUrl = imageBaseUrl,
)

data class TmdbTestUiResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long,
)

fun FfiTmdbTestResult.toUi(): TmdbTestUiResult = TmdbTestUiResult(
    ok = ok,
    message = message,
    latencyMs = latencyMs.toLong(),
)

data class TmdbHomeFeedState(
    val hero: List<FfiMediaCard> = emptyList(),
    val trending: List<FfiMediaCard> = emptyList(),
    val nowPlaying: List<FfiMediaCard> = emptyList(),
    val onTheAir: List<FfiMediaCard> = emptyList(),
    val topRated: List<FfiMediaCard> = emptyList(),
    val upcoming: List<FfiMediaCard> = emptyList(),
) {
    val isEmpty: Boolean
        get() = hero.isEmpty() &&
            trending.isEmpty() &&
            nowPlaying.isEmpty() &&
            onTheAir.isEmpty() &&
            topRated.isEmpty() &&
            upcoming.isEmpty()
}

data class TmdbBrandBadgeUi(
    val name: String,
    val logoUrl: String? = null,
)

data class TmdbWatchProviderUi(
    val name: String,
    val logoUrl: String? = null,
    val kind: String = "",
)

data class TmdbPersonCreditUi(
    val id: Long,
    val name: String,
    val role: String = "",
    val department: String = "",
    val profileUrl: String? = null,
    val episodeCount: Int? = null,
)

data class TmdbSeasonSummaryUi(
    val seasonNumber: Int,
    val name: String = "",
    val overview: String = "",
    val airDate: String? = null,
    val episodeCount: Int = 0,
    val posterUrl: String? = null,
    val voteAverage: Double = 0.0,
)

data class TmdbImageAssetUi(
    val thumbUrl: String,
    val fullUrl: String,
    val width: Int = 0,
    val height: Int = 0,
)

data class TmdbVideoAssetUi(
    val name: String,
    val site: String = "",
    val key: String = "",
    val videoType: String = "",
    val official: Boolean = false,
    val url: String = "",
    val thumbUrl: String? = null,
)

data class TmdbDetailState(
    val mediaType: String,
    val tmdbId: Long,
    val itemId: String,
    val title: String,
    val originalTitle: String = "",
    val tagline: String? = null,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Long = 0L,
    val certification: String? = null,
    val releaseDate: String? = null,
    val lastAirDate: String? = null,
    val year: String? = null,
    val runtimeMinutes: Int? = null,
    val status: String = "",
    val genres: List<String> = emptyList(),
    val originCountries: List<String> = emptyList(),
    val productionCountries: List<String> = emptyList(),
    val originalLanguage: String = "",
    val spokenLanguages: List<String> = emptyList(),
    val budget: Long = 0L,
    val revenue: Long = 0L,
    val imdbId: String? = null,
    val numberOfSeasons: Int = 0,
    val numberOfEpisodes: Int = 0,
    val seriesType: String? = null,
    val nextEpisodeAirDate: String? = null,
    val nextEpisodeLabel: String? = null,
    val createdBy: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val networks: List<TmdbBrandBadgeUi> = emptyList(),
    val productionCompanies: List<TmdbBrandBadgeUi> = emptyList(),
    val watchProviders: List<TmdbWatchProviderUi> = emptyList(),
    val cast: List<TmdbPersonCreditUi> = emptyList(),
    val crew: List<TmdbPersonCreditUi> = emptyList(),
    val seasons: List<TmdbSeasonSummaryUi> = emptyList(),
    val collectionId: Long? = null,
    val collectionName: String? = null,
    val collectionBackdropUrl: String? = null,
    val backdrops: List<TmdbImageAssetUi> = emptyList(),
    val videos: List<TmdbVideoAssetUi> = emptyList(),
    val recommendations: List<FfiMediaCard> = emptyList(),
)

data class TmdbEpisodeUi(
    val episodeNumber: Int,
    val seasonNumber: Int,
    val name: String = "",
    val overview: String = "",
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val stillUrl: String? = null,
    val voteAverage: Double = 0.0,
    val episodeType: String = "",
    val directors: List<String> = emptyList(),
    val guestStars: List<String> = emptyList(),
)

data class TmdbSeasonDetailState(
    val seriesId: Long,
    val seasonNumber: Int,
    val name: String = "",
    val overview: String = "",
    val airDate: String? = null,
    val posterUrl: String? = null,
    val voteAverage: Double = 0.0,
    val episodes: List<TmdbEpisodeUi> = emptyList(),
)

data class TmdbCollectionDetailState(
    val id: Long,
    val name: String = "",
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val parts: List<FfiMediaCard> = emptyList(),
)

fun parseTmdbItemId(raw: String): Pair<String, Long>? {
    val trimmed = raw.trim()
    val colonIdx = trimmed.indexOf(':')
    if (colonIdx <= 0) return null
    val mediaType = trimmed.substring(0, colonIdx).lowercase()
    if (mediaType != "movie" && mediaType != "tv") return null
    val tmdbId = trimmed.substring(colonIdx + 1).toLongOrNull() ?: return null
    return if (tmdbId > 0L) mediaType to tmdbId else null
}

internal fun isTmdbKeyMissingError(error: Throwable?): Boolean =
    error?.message?.contains(TMDB_KEY_MISSING_PREFIX) == true

internal fun cleanTmdbErrorMessage(error: Throwable): String {
    val raw = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    if (raw.contains(TMDB_KEY_MISSING_PREFIX)) {
        return raw.substringAfter(TMDB_KEY_MISSING_PREFIX)
            .trim()
            .ifEmpty { "请先在设置中配置 TMDB API Key" }
    }
    return if (raw.startsWith("detail=")) raw.removePrefix("detail=").trim() else raw
}

internal fun normalizeHomeRecommendMode(raw: String?): String =
    when (raw?.trim()?.lowercase()) {
        IrisUiState.HOME_MODE_OFF -> IrisUiState.HOME_MODE_OFF
        else -> IrisUiState.HOME_MODE_TMDB
    }

fun parseTmdbHomeFeedJson(json: String): TmdbHomeFeedState {
    if (json.isBlank()) return TmdbHomeFeedState()
    val obj = MiniJsonReader(json).readObject()
    return TmdbHomeFeedState(
        hero = obj.mediaCardList("hero"),
        trending = obj.mediaCardList("trending"),
        nowPlaying = obj.mediaCardList("now_playing"),
        onTheAir = obj.mediaCardList("on_the_air"),
        topRated = obj.mediaCardList("top_rated"),
        upcoming = obj.mediaCardList("upcoming"),
    )
}

fun parseTmdbDetailJson(json: String): TmdbDetailState {
    val obj = MiniJsonReader(json).readObject()
    return TmdbDetailState(
        mediaType = obj.str("media_type"),
        tmdbId = obj.longVal("tmdb_id"),
        itemId = obj.str("item_id"),
        title = obj.str("title"),
        originalTitle = obj.str("original_title"),
        tagline = obj.optStr("tagline"),
        overview = obj.str("overview"),
        posterUrl = obj.optStr("poster_url"),
        backdropUrl = obj.optStr("backdrop_url"),
        logoUrl = obj.optStr("logo_url"),
        voteAverage = obj.doubleVal("vote_average"),
        voteCount = obj.longVal("vote_count"),
        certification = obj.optStr("certification"),
        releaseDate = obj.optStr("release_date"),
        lastAirDate = obj.optStr("last_air_date"),
        year = obj.optStr("year"),
        runtimeMinutes = obj.optInt("runtime_minutes"),
        status = obj.str("status"),
        genres = obj.strList("genres"),
        originCountries = obj.strList("origin_countries"),
        productionCountries = obj.strList("production_countries"),
        originalLanguage = obj.str("original_language"),
        spokenLanguages = obj.strList("spoken_languages"),
        budget = obj.longVal("budget"),
        revenue = obj.longVal("revenue"),
        imdbId = obj.optStr("imdb_id"),
        numberOfSeasons = obj.intVal("number_of_seasons"),
        numberOfEpisodes = obj.intVal("number_of_episodes"),
        seriesType = obj.optStr("series_type"),
        nextEpisodeAirDate = obj.optStr("next_episode_air_date"),
        nextEpisodeLabel = obj.optStr("next_episode_label"),
        createdBy = obj.strList("created_by"),
        directors = obj.strList("directors"),
        writers = obj.strList("writers"),
        networks = obj.objList("networks").map { it.toBrandBadge() },
        productionCompanies = obj.objList("production_companies").map { it.toBrandBadge() },
        watchProviders = obj.objList("watch_providers").map { it.toWatchProvider() },
        cast = obj.objList("cast").map { it.toPersonCredit() },
        crew = obj.objList("crew").map { it.toPersonCredit() },
        seasons = obj.objList("seasons").map { it.toSeasonSummary() },
        collectionId = obj.optLong("collection_id"),
        collectionName = obj.optStr("collection_name"),
        collectionBackdropUrl = obj.optStr("collection_backdrop_url"),
        backdrops = obj.objList("backdrops").map { it.toImageAsset() },
        videos = obj.objList("videos").map { it.toVideoAsset() },
        recommendations = obj.mediaCardList("recommendations"),
    )
}

fun parseTmdbSeasonDetailJson(json: String): TmdbSeasonDetailState {
    val obj = MiniJsonReader(json).readObject()
    return TmdbSeasonDetailState(
        seriesId = obj.longVal("series_id"),
        seasonNumber = obj.intVal("season_number"),
        name = obj.str("name"),
        overview = obj.str("overview"),
        airDate = obj.optStr("air_date"),
        posterUrl = obj.optStr("poster_url"),
        voteAverage = obj.doubleVal("vote_average"),
        episodes = obj.objList("episodes").map { it.toEpisodeUi() },
    )
}

fun parseTmdbCollectionDetailJson(json: String): TmdbCollectionDetailState {
    val obj = MiniJsonReader(json).readObject()
    return TmdbCollectionDetailState(
        id = obj.longVal("id"),
        name = obj.str("name"),
        overview = obj.str("overview"),
        posterUrl = obj.optStr("poster_url"),
        backdropUrl = obj.optStr("backdrop_url"),
        parts = obj.mediaCardList("parts"),
    )
}

private fun Map<String, Any?>.toBrandBadge(): TmdbBrandBadgeUi = TmdbBrandBadgeUi(
    name = str("name"),
    logoUrl = optStr("logo_url"),
)

private fun Map<String, Any?>.toWatchProvider(): TmdbWatchProviderUi = TmdbWatchProviderUi(
    name = str("name"),
    logoUrl = optStr("logo_url"),
    kind = str("kind"),
)

private fun Map<String, Any?>.toPersonCredit(): TmdbPersonCreditUi = TmdbPersonCreditUi(
    id = longVal("id"),
    name = str("name"),
    role = str("role"),
    department = str("department"),
    profileUrl = optStr("profile_url"),
    episodeCount = optInt("episode_count"),
)

private fun Map<String, Any?>.toSeasonSummary(): TmdbSeasonSummaryUi = TmdbSeasonSummaryUi(
    seasonNumber = intVal("season_number"),
    name = str("name"),
    overview = str("overview"),
    airDate = optStr("air_date"),
    episodeCount = intVal("episode_count"),
    posterUrl = optStr("poster_url"),
    voteAverage = doubleVal("vote_average"),
)

private fun Map<String, Any?>.toImageAsset(): TmdbImageAssetUi = TmdbImageAssetUi(
    thumbUrl = str("thumb_url"),
    fullUrl = str("full_url"),
    width = intVal("width"),
    height = intVal("height"),
)

private fun Map<String, Any?>.toVideoAsset(): TmdbVideoAssetUi = TmdbVideoAssetUi(
    name = str("name"),
    site = str("site"),
    key = str("key"),
    videoType = str("video_type"),
    official = boolVal("official"),
    url = str("url"),
    thumbUrl = optStr("thumb_url"),
)

private fun Map<String, Any?>.toEpisodeUi(): TmdbEpisodeUi = TmdbEpisodeUi(
    episodeNumber = intVal("episode_number"),
    seasonNumber = intVal("season_number"),
    name = str("name"),
    overview = str("overview"),
    airDate = optStr("air_date"),
    runtimeMinutes = optInt("runtime_minutes"),
    stillUrl = optStr("still_url"),
    voteAverage = doubleVal("vote_average"),
    episodeType = str("episode_type"),
    directors = strList("directors"),
    guestStars = strList("guest_stars"),
)

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.mediaCardList(key: String): List<FfiMediaCard> =
    objList(key).mapNotNull { item ->
        val mkObj = item["media_key"] as? Map<String, Any?> ?: emptyMap()
        val title = item.str("title")
        val itemId = mkObj.str("item_id")
        if (title.isEmpty() && itemId.isEmpty()) {
            null
        } else {
            FfiMediaCard(
                mediaKey = FfiMediaKey(
                    configId = mkObj.str("config_id", TMDB_CONFIG_ID),
                    siteKey = mkObj.str("site_key", TMDB_SITE_KEY),
                    itemId = itemId,
                ),
                title = title,
                posterUrl = item.optStr("poster_url"),
                remarks = item.optStr("remarks"),
                year = item.optStr("year"),
                isFolder = item.boolVal("is_folder"),
                backdropUrl = item.optStr("backdrop_url"),
                synopsis = item.optStr("synopsis"),
            )
        }
    }

private fun Map<String, Any?>.str(key: String, default: String = ""): String =
    (this[key] as? String) ?: default

private fun Map<String, Any?>.optStr(key: String): String? =
    (this[key] as? String)?.takeIf { it.isNotEmpty() }

private fun Map<String, Any?>.longVal(key: String, default: Long = 0L): Long =
    (this[key] as? Number)?.toLong() ?: default

private fun Map<String, Any?>.optLong(key: String): Long? =
    (this[key] as? Number)?.toLong()

private fun Map<String, Any?>.intVal(key: String, default: Int = 0): Int =
    (this[key] as? Number)?.toInt() ?: default

private fun Map<String, Any?>.optInt(key: String): Int? =
    (this[key] as? Number)?.toInt()

private fun Map<String, Any?>.doubleVal(key: String, default: Double = 0.0): Double =
    (this[key] as? Number)?.toDouble() ?: default

private fun Map<String, Any?>.boolVal(key: String, default: Boolean = false): Boolean =
    (this[key] as? Boolean) ?: default

private fun Map<String, Any?>.strList(key: String): List<String> =
    (this[key] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.objList(key: String): List<Map<String, Any?>> =
    (this[key] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
