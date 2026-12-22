package app.irisoptic.uimobile.explore

import androidx.compose.runtime.Immutable
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import kotlinx.serialization.json.JsonObject
import java.util.Locale

enum class ExploreMode(val wireValue: String) {
    Filter("filter"),
    Calendar("calendar"),
    ;

    companion object {
        fun fromInitial(raw: String): ExploreMode = when (raw.lowercase(Locale.US)) {
            "calendar", "schedule", "weekly" -> Calendar
            else -> Filter
        }
    }
}

enum class ExploreCalendarPeriod(val wireValue: String, val label: String) {
    Day("day", "按日"),
    Month("month", "按月"),
}

@Immutable
data class ExploreOption(
    val value: String,
    val label: String,
)

@Immutable
data class ExploreFilterState(
    val genre: String = "",
    val decade: String = "",
    val language: String = "",
    val region: String = "",
    val minScore: String = "",
    val minVotes: String = "",
    val tvStatus: String = "",
    val tvType: String = "",
    val sort: String = "votes",
    val animeForm: String = "",
    val animeTag: String = "",
    val animeYear: Int? = null,
    val animeSeason: String = "",
    val animeMinScore: String = "",
    val animeSort: String = "",
) {
    fun activeCount(kind: String): Int = if (kind == "anime") {
        listOf(
            animeForm.isNotBlank(),
            animeTag.isNotBlank(),
            animeYear != null,
            animeSeason.isNotBlank(),
            animeMinScore.isNotBlank(),
        ).count { it }
    } else {
        listOf(
            genre.isNotBlank(),
            decade.isNotBlank(),
            language.isNotBlank(),
            region.isNotBlank(),
            minScore.isNotBlank(),
            minVotes.isNotBlank(),
            kind == "tv" && tvStatus.isNotBlank(),
            kind == "tv" && tvType.isNotBlank(),
        ).count { it }
    }

    fun hasChanges(kind: String): Boolean = if (kind == "anime") {
        activeCount(kind) > 0 || animeSort.isNotBlank()
    } else {
        activeCount(kind) > 0 || sort != "votes"
    }

    fun effectiveAnimeTag(): String = animeTag.ifBlank { animeForm }

    fun animeQuarter(): Int? = when (animeSeason) {
        "winter" -> 1
        "spring" -> 2
        "summer" -> 3
        "autumn" -> 4
        else -> null
    }

    fun resetFor(kind: String): ExploreFilterState = if (kind == "anime") {
        copy(
            animeForm = "",
            animeTag = "",
            animeYear = null,
            animeSeason = "",
            animeMinScore = "",
            animeSort = "",
        )
    } else {
        copy(
            genre = "",
            decade = "",
            language = "",
            region = "",
            minScore = "",
            minVotes = "",
            tvStatus = "",
            tvType = "",
            sort = "votes",
        )
    }
}

@Immutable
data class ExploreCardItem(
    val id: String,
    val card: PosterCardModel,
    val raw: JsonObject,
    val releaseDate: String = "",
    val badges: List<String> = emptyList(),
)

@Immutable
data class ExploreDateGroup(
    val date: String,
    val displayTitle: String,
    val items: List<ExploreCardItem>,
)

@Immutable
data class ExploreCollectionShortcut(
    val id: String,
    val title: String,
    val backdropUrl: String? = null,
)

object ExploreCatalogOptions {
    val DefaultCalendarPeriod: ExploreCalendarPeriod = ExploreCalendarPeriod.Day
    val FeaturedCalendarBadges: Set<String> = setOf("首播", "主发行", "首映")

    val MovieGenres: List<ExploreOption> = listOf(
        ExploreOption("18", "剧情"),
        ExploreOption("28", "动作"),
        ExploreOption("35", "喜剧"),
        ExploreOption("878", "科幻"),
        ExploreOption("53", "惊悚"),
        ExploreOption("12", "冒险"),
        ExploreOption("16", "动画"),
        ExploreOption("14", "奇幻"),
        ExploreOption("80", "犯罪"),
        ExploreOption("9648", "悬疑"),
        ExploreOption("10749", "爱情"),
        ExploreOption("27", "恐怖"),
        ExploreOption("99", "纪录"),
        ExploreOption("10751", "家庭"),
        ExploreOption("36", "历史"),
        ExploreOption("10752", "战争"),
        ExploreOption("10402", "音乐"),
        ExploreOption("37", "西部"),
    )

    val TvGenres: List<ExploreOption> = listOf(
        ExploreOption("18", "剧情"),
        ExploreOption("35", "喜剧"),
        ExploreOption("16", "动画"),
        ExploreOption("10759", "动作冒险"),
        ExploreOption("10765", "科幻奇幻"),
        ExploreOption("9648", "悬疑"),
        ExploreOption("80", "犯罪"),
        ExploreOption("99", "纪录"),
        ExploreOption("10751", "家庭"),
        ExploreOption("10764", "真人秀"),
        ExploreOption("10768", "战争政治"),
        ExploreOption("10762", "儿童"),
    )

    val AnimeForms: List<ExploreOption> = listOf(
        ExploreOption("TV", "TV"),
        ExploreOption("剧场版", "剧场版"),
        ExploreOption("OVA", "OVA"),
        ExploreOption("WEB", "WEB"),
    )

    val AnimeTags: List<ExploreOption> = listOf(
        ExploreOption("原创", "原创"),
        ExploreOption("漫画改", "漫画改"),
        ExploreOption("轻小说改", "轻小说改"),
        ExploreOption("游戏改", "游戏改"),
        ExploreOption("奇幻", "奇幻"),
        ExploreOption("科幻", "科幻"),
        ExploreOption("日常", "日常"),
        ExploreOption("恋爱", "恋爱"),
        ExploreOption("战斗", "战斗"),
        ExploreOption("悬疑", "悬疑"),
        ExploreOption("治愈", "治愈"),
        ExploreOption("搞笑", "搞笑"),
        ExploreOption("校园", "校园"),
        ExploreOption("运动", "运动"),
        ExploreOption("音乐", "音乐"),
    )

    val Decades: List<ExploreOption> = listOf(
        ExploreOption("2020", "2020 年代"),
        ExploreOption("2010", "2010 年代"),
        ExploreOption("2000", "2000 年代"),
        ExploreOption("1990", "1990 年代"),
        ExploreOption("1980", "1980 年代"),
    )

    val Languages: List<ExploreOption> = listOf(
        ExploreOption("zh", "中文"),
        ExploreOption("cn", "粤语"),
        ExploreOption("en", "英语"),
        ExploreOption("ja", "日语"),
        ExploreOption("ko", "韩语"),
        ExploreOption("fr", "法语"),
        ExploreOption("de", "德语"),
        ExploreOption("es", "西班牙语"),
        ExploreOption("it", "意大利语"),
    )

    val Regions: List<ExploreOption> = listOf(
        ExploreOption("CN", "中国大陆"),
        ExploreOption("HK", "中国香港"),
        ExploreOption("TW", "中国台湾"),
        ExploreOption("US", "美国"),
        ExploreOption("JP", "日本"),
        ExploreOption("KR", "韩国"),
        ExploreOption("GB", "英国"),
        ExploreOption("FR", "法国"),
        ExploreOption("DE", "德国"),
    )

    val MovieMarkets: List<ExploreOption> = listOf(
        ExploreOption("main", "主发行日"),
    ) + Regions

    val Scores: List<ExploreOption> = listOf(
        ExploreOption("6", "≥ 6 分"),
        ExploreOption("7", "≥ 7 分"),
        ExploreOption("8", "≥ 8 分"),
        ExploreOption("9", "≥ 9 分"),
    )

    val Votes: List<ExploreOption> = listOf(
        ExploreOption("100", "≥ 100 人"),
        ExploreOption("500", "≥ 500 人"),
        ExploreOption("1000", "≥ 1000 人"),
        ExploreOption("5000", "≥ 5000 人"),
        ExploreOption("10000", "≥ 10000 人"),
    )

    val TmdbSorts: List<ExploreOption> = listOf(
        ExploreOption("votes", "评分人数最多"),
        ExploreOption("score", "评分最高"),
        ExploreOption("date", "日期最新"),
    )

    val AnimeSeasons: List<ExploreOption> = listOf(
        ExploreOption("winter", "一月"),
        ExploreOption("spring", "四月"),
        ExploreOption("summer", "七月"),
        ExploreOption("autumn", "十月"),
    )

    val AnimeSorts: List<ExploreOption> = listOf(
        ExploreOption("", "综合热度"),
        ExploreOption("rank", "评分最高"),
        ExploreOption("date", "最新放送"),
    )

    val AnimeScores: List<ExploreOption> = listOf(
        ExploreOption("6", "≥ 6 分"),
        ExploreOption("7", "≥ 7 分"),
        ExploreOption("7.5", "≥ 7.5 分"),
        ExploreOption("8", "≥ 8 分"),
    )

    val TvStatuses: List<ExploreOption> = listOf(
        ExploreOption("0", "连载中"),
        ExploreOption("3", "已完结"),
        ExploreOption("2", "制作中"),
        ExploreOption("1", "计划中"),
        ExploreOption("4", "已取消"),
    )

    val TvTypes: List<ExploreOption> = listOf(
        ExploreOption("4", "剧情剧"),
        ExploreOption("2", "迷你剧"),
        ExploreOption("0", "纪录片"),
        ExploreOption("3", "真人秀"),
        ExploreOption("5", "脱口秀"),
    )

    fun genresFor(kind: String): List<ExploreOption> =
        if (kind == "tv") TvGenres else MovieGenres

    fun animeYears(): List<Int> {
        val current = ExploreDate.currentYear()
        return (current downTo 2000).toList()
    }

    fun kindTitle(kind: String): String = when (kind) {
        "tv" -> "剧集"
        "anime" -> "动画"
        else -> "电影"
    }

    fun calendarTitle(kind: String): String = when (kind) {
        "tv" -> "播出日历"
        "anime" -> "每周放送"
        else -> "发行日历"
    }

    fun normalizeKind(raw: String): String = when (raw.lowercase(Locale.US)) {
        "movie", "film" -> "movie"
        "tv", "series", "show", "drama" -> "tv"
        "anime", "bangumi", "subject" -> "anime"
        else -> "movie"
    }
}

internal fun exploreScrollStateKey(kind: String, mode: ExploreMode): String =
    "${ExploreCatalogOptions.normalizeKind(kind)}:${mode.wireValue}"

internal fun exploreFilterResetKey(kind: String, filter: ExploreFilterState): String {
    val normalized = ExploreCatalogOptions.normalizeKind(kind)
    return if (normalized == "anime") {
        "anime:${filter.animeSort}:${filter.animeForm}:${filter.animeTag}:${filter.animeYear}:${filter.animeSeason}:${filter.animeMinScore}"
    } else {
        "$normalized:${filter.sort}:${filter.genre}:${filter.decade}:${filter.language}:${filter.region}:${filter.minScore}:${filter.minVotes}:${filter.tvStatus}:${filter.tvType}"
    }
}

internal fun exploreCalendarResetKey(
    kind: String,
    period: ExploreCalendarPeriod,
    anchorDate: ExploreDate,
    market: String,
    weekday: Int,
): String {
    val normalized = ExploreCatalogOptions.normalizeKind(kind)
    return if (normalized == "anime") {
        "anime:cal:$weekday"
    } else {
        "$normalized:cal:${period.wireValue}:${anchorDate.isoString()}:$market"
    }
}
