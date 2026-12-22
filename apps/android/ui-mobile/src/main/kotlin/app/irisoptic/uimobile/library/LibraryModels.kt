package app.irisoptic.uimobile.library

import androidx.compose.runtime.Immutable
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.featurestate.LibraryResumeOutcome
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.MediaKey
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val TmdbPosterBase = "https://image.tmdb.org/t/p/w500"
private const val TmdbBackdropBase = "https://image.tmdb.org/t/p/w780"

/**
 * Library root and sidebar deep links.
 */
enum class LibrarySection(
    val key: String,
    val label: String,
) {
    All("all", "全部"),
    Works("works", "作品收藏"),
    Versions("versions", "片源收藏"),
    History("history", "观看历史"),
    Live("live", "关注主播"),
    Iptv("iptv", "收藏频道"),
    ;

    companion object {
        fun fromKey(raw: String?): LibrarySection {
            val normalized = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return entries.firstOrNull { it.key == normalized } ?: All
        }
    }
}

@Immutable
internal data class LibraryWorkItem(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val rating: String?,
    val sharedKey: String,
    val raw: JsonObject,
    val genres: List<String> = emptyList(),
) {
    fun toPosterCardModel(): PosterCardModel = PosterCardModel(
        id = id,
        title = title,
        subtitle = subtitle,
        imageUrl = posterUrl ?: backdropUrl,
        aspect = PosterAspect.Portrait,
        rating = null,
        sharedKey = sharedKey,
    )

    fun toDetailRoute(): MobileRoute.Detail = MobileRoute.Detail(
        kind = kind,
        id = id,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        sharedKey = sharedKey,
    )
}

@Immutable
internal data class LibrarySourceItem(
    val id: String,
    val mediaKey: MediaKey,
    val detailKey: String,
    val title: String,
    val siteName: String,
    val remarks: String,
    val packName: String,
    val posterUrl: String?,
    val broken: Boolean,
    val raw: JsonObject,
) {
    fun toVersionRoute(): MobileRoute.Version = MobileRoute.Version(
        kind = "source",
        id = detailKey,
        title = title,
        detailKey = detailKey,
        configId = mediaKey.configId,
        siteKey = mediaKey.siteKey,
        itemId = mediaKey.itemId,
    )
}

internal sealed interface LibraryResumeAction {
    data class OpenPlayer(val route: MobileRoute.Player) : LibraryResumeAction
    data object StayForOverlay : LibraryResumeAction
    data class ChooseEpisode(val choices: LibraryResumeOutcome.EpisodeChoices) : LibraryResumeAction
    data class ShowError(val message: String, val searchTitle: String? = null) : LibraryResumeAction
}

internal fun resolveHistoryResumeAction(
    item: LibraryHistoryItem,
    outcome: LibraryResumeOutcome,
): LibraryResumeAction = when (outcome) {
    is LibraryResumeOutcome.Started -> LibraryResumeAction.OpenPlayer(
        MobileRoute.Player(
            title = item.title,
            streamId = item.id,
            isLocal = false,
        ),
    )
    is LibraryResumeOutcome.EpisodeChoices -> LibraryResumeAction.ChooseEpisode(outcome)
    is LibraryResumeOutcome.NeedsAuth,
    is LibraryResumeOutcome.FileChoices,
    -> LibraryResumeAction.StayForOverlay
    is LibraryResumeOutcome.Failed -> LibraryResumeAction.ShowError(
        outcome.message.trim().ifBlank { "继续播放失败，请稍后重试" },
        item.title.trim().takeIf { it.isNotEmpty() && outcome.canSearchAgain },
    )
}

@Immutable
internal data class LibraryHistoryItem(
    val id: String,
    val mediaKey: MediaKey,
    val title: String,
    val episodeName: String,
    val siteName: String,
    val lineName: String,
    val posterUrl: String?,
    val thumbnailRef: String?,
    val positionMs: Long,
    val durationMs: Long,
    val progress: Float,
    val statusText: String,
    val raw: JsonObject,
    val broken: Boolean = false,
)

@Immutable
internal data class LibraryLiveFollowItem(
    val id: String,
    val platform: String,
    val roomId: String,
    val anchorName: String,
    val roomTitle: String,
    val categoryName: String,
    val coverUrl: String?,
    val live: Boolean? = null,
) {
    fun toRoomRoute(): MobileRoute.Room = MobileRoute.Room(
        platform = platform,
        roomId = roomId,
        title = roomTitle.ifBlank { anchorName },
        coverUrl = coverUrl,
    )
}

@Immutable
internal data class LibraryIptvFavoriteItem(
    val id: String,
    val channelId: String,
    val channelName: String,
    val groupName: String,
    val logoUrl: String?,
    val sourceId: String? = null,
    val programme: String? = null,
    val progress: Float? = null,
) {
    fun toChannelRoute(): MobileRoute.Channel = MobileRoute.Channel(
        channelId = channelId,
        title = channelName,
    )
}

@Immutable
internal data class LibraryUiModel(
    val works: List<LibraryWorkItem>,
    val sources: List<LibrarySourceItem>,
    val history: List<LibraryHistoryItem>,
    val liveFollows: List<LibraryLiveFollowItem> = emptyList(),
    val iptvFavorites: List<LibraryIptvFavoriteItem> = emptyList(),
)

internal object LibraryMapper {
    fun map(
        state: LibraryState,
        siteNameByKey: Map<String, String> = emptyMap(),
    ): LibraryUiModel {
        val works = state.catalogFavorites
            .map(::toWorkItem)
            .distinctBy { it.sharedKey }
        val sources = state.sourceFavorites
            .map { toSourceItem(it, siteNameByKey) }
            .distinctBy { it.id }
        val mergedHistory = (state.history + state.dramaContinue + state.animeContinue)
            .map { toHistoryItem(it, siteNameByKey) }
            .distinctBy { it.id }
        val liveFollows = state.followedAnchors
            .mapNotNull(::toLiveFollowItem)
            .distinctBy { it.id }
        val iptvFavorites = state.favoriteChannels
            .mapNotNull(::toIptvFavoriteItem)
            .distinctBy { it.id }
        return LibraryUiModel(
            works = works,
            sources = sources,
            history = mergedHistory,
            liveFollows = liveFollows,
            iptvFavorites = iptvFavorites,
        )
    }

    private fun toLiveFollowItem(item: JsonObject): LibraryLiveFollowItem? {
        val platform = item.text("platform").trim()
        val roomId = item.text("roomId", item.text("room_id")).trim()
        if (platform.isEmpty() || roomId.isEmpty()) return null
        val anchorName = item.text("anchorName", item.text("anchor_name", item.text("name", roomId)))
        val roomTitle = item.text("title", item.text("roomTitle", item.text("room_title")))
        val categoryName = item.text("categoryName", item.text("category"))
        val coverUrl = listOf("anchorAvatarUrl", "anchor_avatar_url", "avatar", "avatarUrl", "coverUrl", "cover_url", "cover")
            .firstNotNullOfOrNull { key -> item.text(key).trim().takeIf(String::isNotBlank) }
        return LibraryLiveFollowItem(
            id = "$platform:$roomId",
            platform = platform,
            roomId = roomId,
            anchorName = anchorName.ifBlank { roomId },
            roomTitle = roomTitle,
            categoryName = categoryName,
            coverUrl = coverUrl,
            live = when {
                "isLive" in item -> item.bool("isLive")
                "live" in item -> item.bool("live")
                else -> null
            },
        )
    }

    private fun toIptvFavoriteItem(item: JsonObject): LibraryIptvFavoriteItem? {
        val channelId = item.text("channelId", item.text("channel_id", item.text("id"))).trim()
        if (channelId.isEmpty()) return null
        val channelName = item.text("name", item.text("channelName", item.text("title", channelId)))
        val groupName = item.text("group", item.text("groupName", item.text("group_name")))
        val logoUrl = listOf("logo", "logoUrl", "logo_url", "icon")
            .firstNotNullOfOrNull { key -> item.text(key).trim().takeIf(String::isNotBlank) }
        return LibraryIptvFavoriteItem(
            id = channelId,
            channelId = channelId,
            channelName = channelName.ifBlank { channelId },
            groupName = groupName,
            logoUrl = logoUrl,
            sourceId = item.text("sourceId").ifBlank { null },
            programme = item.text("currentProgram").ifBlank { item.child("currentProgramme").text("title") }
                .ifBlank { item.child("current").text("title") }
                .takeIf(String::isNotBlank),
        )
    }

    internal fun toWorkItem(item: JsonObject): LibraryWorkItem {
        val keyObj = item.child("key")
        val id = listOf(
            keyObj.text("id"),
            keyObj.text("subjectId"),
            item.text("id"),
            item.text("subjectId"),
            item.text("tmdbId"),
        ).firstOrNull { it.isNotBlank() } ?: extractTitle(item)
        val provider = listOf(
            keyObj.text("provider"),
            item.text("provider"),
            item.text("source"),
        ).firstOrNull { it.isNotBlank() }?.lowercase(Locale.US).orEmpty()
        val rawKind = listOf(
            keyObj.text("kind"),
            item.text("mediaType"),
            item.text("media_type"),
            item.text("kind"),
            item.text("type"),
        ).firstOrNull { it.isNotBlank() }?.lowercase(Locale.US).orEmpty()
        val normalizedKind = when {
            provider == "bangumi" || rawKind in setOf("anime", "bangumi", "subject") -> "anime"
            rawKind in setOf("movie", "film") -> "movie"
            else -> "tv"
        }
        val title = extractTitle(item)
        val rating = extractRating(item)
        val year = item.text("year").ifBlank { item.text("airDate", item.text("releaseDate")).take(4) }
        val genres = extractGenres(item)
        val genre = genres.firstOrNull().orEmpty()
        val subtitle = listOf(
            genre,
            year,
            rating?.let { "★ $it" }.orEmpty(),
        ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }

        return LibraryWorkItem(
            id = id,
            kind = normalizedKind,
            title = title,
            subtitle = subtitle,
            posterUrl = extractPosterUrl(item),
            backdropUrl = extractBackdropUrl(item),
            rating = rating,
            sharedKey = "detail-$normalizedKind-$id",
            raw = item,
            genres = genres,
        )
    }

    internal fun toSourceItem(
        item: JsonObject,
        siteNameByKey: Map<String, String> = emptyMap(),
    ): LibrarySourceItem {
        val mediaKey = MediaKey.fromJson(item.child("mediaKey"))
        val rawKey = "${mediaKey.configId}:${mediaKey.siteKey}:${mediaKey.itemId}"
        val detailKey = rawKey.takeIf { it != "::" && mediaKey.siteKey.isNotBlank() && mediaKey.itemId.isNotBlank() }
            ?: item.text("detailKey").trim().takeIf(String::isNotBlank)
            ?: extractTitle(item)
        return LibrarySourceItem(
            id = detailKey,
            mediaKey = mediaKey,
            detailKey = detailKey,
            title = extractTitle(item),
            siteName = resolveReadableSiteName(item, mediaKey.siteKey, siteNameByKey),
            remarks = item.text("remarks"),
            packName = item.text("packName"),
            posterUrl = extractPosterUrl(item),
            broken = item.bool("broken") || ("ready" in item && !item.bool("ready")),
            raw = item,
        )
    }

    fun toHistoryItem(
        item: JsonObject,
        siteNameByKey: Map<String, String>,
    ): LibraryHistoryItem {
        val mediaKey = MediaKey.fromJson(item.child("mediaKey"))
        val id = "${mediaKey.configId}:${mediaKey.siteKey}:${mediaKey.itemId}"
            .takeIf { it != "::" }
            ?: "${extractTitle(item)}:${item.text("episodeKey")}"
        val positionMs = item.number("positionMs").coerceAtLeast(0L)
        val durationMs = item.number("durationMs").coerceAtLeast(0L)
        val (progress, statusText) = formatHistoryProgress(positionMs, durationMs)
        val thumbRef = item.text("thumbRef").ifBlank { item.text("thumbnailRef") }.takeIf { it.isNotBlank() }

        val rawLine = item.text("lineName").trim()
        return LibraryHistoryItem(
            id = id,
            mediaKey = mediaKey,
            title = extractTitle(item),
            episodeName = item.historyEpisodeLabel(),
            siteName = resolveReadableSiteName(item, mediaKey.siteKey, siteNameByKey),
            lineName = rawLine.takeUnless(::isInternalSiteKey).orEmpty(),
            posterUrl = extractPosterUrl(item) ?: extractBackdropUrl(item),
            thumbnailRef = thumbRef,
            positionMs = positionMs,
            durationMs = durationMs,
            progress = progress,
            statusText = statusText,
            raw = item,
            broken = item.bool("broken") || ("ready" in item && !item.bool("ready")),
        )
    }

    private fun formatHistoryProgress(positionMs: Long, durationMs: Long): Pair<Float, String> {
        if (durationMs <= 0L) {
            val minutes = (positionMs / 60_000L).coerceAtLeast(0L)
            val text = if (minutes > 0L) "已播 $minutes 分钟" else "刚刚观看"
            return 0f to text
        }
        val ratio = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        if (ratio >= 0.96f) return 1f to "已看完"
        val percent = (ratio * 100f).roundToInt().coerceIn(1, 99)
        val remainMins = ceil(((durationMs - positionMs).coerceAtLeast(0L)) / 60_000.0).toInt().coerceAtLeast(1)
        return ratio to "已看 $percent% · 剩 $remainMins 分钟"
    }

    private fun extractTitle(item: JsonObject): String =
        item.text("title", item.text("name", item.text("nameCn", item.text("label", "未命名"))))

    private fun extractRating(item: JsonObject): String? {
        val value = item.text("rating", item.text("score", item.text("voteAverage"))).toDoubleOrNull() ?: 0.0
        return value.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
    }

    private fun extractGenres(item: JsonObject): List<String> {
        val array = (item["genres"] ?: item["tags"]) as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
            .distinct()
    }

    private fun extractPosterUrl(item: JsonObject): String? {
        val raw = listOf("posterUrl", "imageUrl", "coverUrl", "posterPath", "poster_path")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: return null
        return resolveImageUrl(raw, TmdbPosterBase, IrisImageUsage.PosterCard)
    }

    private fun extractBackdropUrl(item: JsonObject): String? {
        val raw = listOf("backdropUrl", "bannerUrl", "backdropPath", "backdrop_path")
            .firstNotNullOfOrNull { key -> item.text(key).takeIf(String::isNotBlank) }
            ?: return null
        return resolveImageUrl(raw, TmdbBackdropBase, IrisImageUsage.LandscapeCard)
    }

    private fun resolveReadableSiteName(
        item: JsonObject,
        fallbackKey: String,
        siteNameByKey: Map<String, String>,
    ): String {
        val mappedName = fallbackKey.trim().takeIf(String::isNotEmpty)?.let(siteNameByKey::get).orEmpty()
        val candidates = listOf(
            item.text("siteName"),
            mappedName,
            item.text("site_name"),
            item.text("sourceName"),
            item.text("packName"),
            item.text("pack_name"),
            fallbackKey,
        ).map(String::trim).filter(String::isNotEmpty)
        if (candidates.isEmpty()) return ""
        return candidates.firstOrNull { !isInternalSiteKey(it) } ?: "点播源"
    }

    private fun isInternalSiteKey(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty()) return true
        if (':' in value) return true
        if (UuidPattern.matches(value) || HexIdPattern.matches(value)) return true
        if (InternalPrefixKeyPattern.matches(value) || InternalVersionKeyPattern.matches(value)) return true
        if (HyphenatedSlugPattern.matches(value) || LowercaseAsciiSlugPattern.matches(value)) return true
        return false
    }

    private fun resolveImageUrl(raw: String, tmdbBase: String, usage: IrisImageUsage): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val full = if (trimmed.startsWith("/")) "$tmdbBase$trimmed" else trimmed
        return sizeTmdbUrl(full, usage) ?: full
    }

    private val UuidPattern = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
    )
    private val HexIdPattern = Regex("^[0-9a-fA-F]{12,}$")
    private val InternalPrefixKeyPattern = Regex(
        "^(?:app|site|src|source|pack|vod|cfg|config|spider)[-_][a-z0-9_-]+$",
        RegexOption.IGNORE_CASE,
    )
    private val InternalVersionKeyPattern = Regex(
        "^[a-z]+[-_]v?\\d+(?:[-_][a-z0-9]+)*$",
        RegexOption.IGNORE_CASE,
    )
    private val HyphenatedSlugPattern = Regex("^[a-z0-9]+(?:[-_][a-z0-9]+)+$")
    private val LowercaseAsciiSlugPattern = Regex("^[a-z0-9_-]{3,}$")
}

internal fun historyColumns(width: Int) = when {
    width >= 925 -> 3
    width >= 480 -> 2
    else -> 1
}

internal fun libraryRowColumns(width: Int) = if (width >= 710) 2 else 1

internal val libraryGroups = LibrarySection.entries.filterNot { it == LibrarySection.All }

internal fun LibraryUiModel.count(section: LibrarySection) = when (section) {
    LibrarySection.History -> history.size
    LibrarySection.Works -> works.size
    LibrarySection.Versions -> sources.size
    LibrarySection.Live -> liveFollows.size
    LibrarySection.Iptv -> iptvFavorites.size
    LibrarySection.All -> 0
}
