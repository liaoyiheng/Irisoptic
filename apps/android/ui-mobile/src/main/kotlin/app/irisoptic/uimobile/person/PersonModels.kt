package app.irisoptic.uimobile.person

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.designsystem.sizeTmdbUrl
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

const val PERSON_CREDITS_BATCH_SIZE: Int = 36

enum class PersonMediaFilter(val label: String) {
    All("全部"),
    Movie("电影"),
    Tv("剧集"),
}

enum class PersonRoleFilter(val id: String, val label: String) {
    All("all", "全部职责"),
    Acting("acting", "出演"),
    Directing("directing", "导演"),
    Writing("writing", "编剧"),
    Voice("voice", "配音"),
    Production("production", "制作"),
}

@Immutable
data class PersonExternalLink(
    val label: String,
    val url: String,
)

@Immutable
data class PersonInfoRow(
    val label: String,
    val value: String,
)

@Immutable
data class PersonCreditUi(
    val id: String,
    val kind: String,
    val title: String,
    val originalTitle: String?,
    val roleLabel: String?,
    val roleCategory: PersonRoleFilter,
    val year: Int?,
    val releaseDate: String?,
    val rating: Double?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val isInCatalog: Boolean,
) {
    val ratingText: String?
        get() = rating?.takeIf { it > 0.0 }?.let { String.format("%.1f", it) }

    val sharedKey: String
        get() = "detail-$kind-$id"

    fun toPosterCardModel(): PosterCardModel = PosterCardModel(
        id = "person-work-$kind-${id.ifBlank { title }}",
        title = title,
        subtitle = listOfNotNull(year?.toString(), roleLabel).joinToString(" · ").ifBlank { null },
        imageUrl = sizeTmdbUrl(posterUrl, IrisImageUsage.PosterCard)
            ?: sizeTmdbUrl(backdropUrl, IrisImageUsage.LandscapeCard)
            ?: posterUrl
            ?: backdropUrl,
        aspect = PosterAspect.Portrait,
        rating = ratingText,
        badge = if (!isInCatalog) "找片源" else null,
        sharedKey = sharedKey,
    )
}

@Immutable
data class PersonYearGroup(
    val yearLabel: String,
    val sortKey: Int,
    val items: List<PersonCreditUi>,
)

@Immutable
data class PersonDetailUi(
    val id: String,
    val provider: String,
    val sourceBadge: String,
    val identityBadge: String,
    val name: String,
    val originalName: String?,
    val avatarUrl: String?,
    val metaLine: String?,
    val biography: String?,
    val infoRows: List<PersonInfoRow>,
    val photos: List<String>,
    val representativeWorks: List<PersonCreditUi>,
    val allCredits: List<PersonCreditUi>,
    val isBangumi: Boolean,
    val aliases: List<String> = emptyList(),
    val externalLinks: List<PersonExternalLink> = emptyList(),
)

fun resolvePersonProviderAndKind(
    routeSource: String,
    entityKind: String = "person",
): Pair<String, String> {
    val normalizedSource = routeSource.trim().lowercase()
    val normalizedEntity = entityKind.trim().lowercase()
    return when {
        normalizedEntity == "character" || normalizedSource.contains("character") -> "bangumi" to "character"
        normalizedSource.contains("bangumi") || normalizedSource == "bgm" -> "bangumi" to "person"
        else -> "tmdb" to "person"
    }
}

fun personAvatarColor(seed: String): Color {
    val palette = listOf(
        Color(0xFF3E63DD),
        Color(0xFF0E7C7B),
        Color(0xFFB55D3C),
        Color(0xFF6B5B95),
        Color(0xFF2B6CB0),
        Color(0xFF8C4A68),
        Color(0xFF38765A),
        Color(0xFF7B613E),
    )
    var hash = 0x811C9DC5.toInt()
    for (ch in seed) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return palette[abs(hash) % palette.size]
}

fun cleanBbCode(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace(Regex("\\[url=[^\\]]*](.*?)\\[/url]", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "$1")
        .replace(Regex("\\[/?(?:url|b|i|u|s|mask|code|quote|color|size|img)(?:=[^\\]]*)?]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\r\\n?"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}

fun parsePersonDetail(
    route: MobileRoute.Person,
    catalogState: CatalogState,
): PersonDetailUi {
    val (provider, kind) = resolvePersonProviderAndKind(route.source, route.entityKind)
    val isBangumi = provider == "bangumi"
    val root = catalogState.personFor(provider, kind, route.id)
        ?: catalogState.tmdbPerson?.takeIf { !isBangumi && matchesPersonId(it, route.id) }
        ?: JsonObject(emptyMap())
    val detailBlock = root.child("detail")
    val itemBlock = detailBlock.child("item").takeIf(JsonObject::isNotEmpty) ?: root.child("item")
    val personBlock = root.child("person").takeIf(JsonObject::isNotEmpty) ?: detailBlock.child("person")

    val name = personBlock.text("name").ifBlank { root.text("name") }.ifBlank { itemBlock.text("title") }.ifBlank { route.name.ifBlank { "演职员" } }
    val originalName = personBlock.text("originalName").ifBlank { itemBlock.text("originalTitle") }.ifBlank { root.text("originalName") }
        .takeIf { it.isNotBlank() && it != name }
    val rawAvatarUrl = personBlock.text("imageUrl").ifBlank { root.text("profileUrl") }.ifBlank { itemBlock.text("posterUrl") }
        .ifBlank { route.avatarUrl.orEmpty() }.ifBlank { null }
    val avatarUrl = if (isBangumi) rawAvatarUrl else sizeTmdbUrl(rawAvatarUrl, IrisImageUsage.LargeAvatar) ?: rawAvatarUrl
    val rawBio = personBlock.text("biography").ifBlank { root.text("biography") }.ifBlank { detailBlock.text("overview") }.ifBlank { itemBlock.text("biography") }
    val genderLabel = parseGenderLabel(root, personBlock)
    val birthday = root.text("birthday", personBlock.text("birthday")).ifBlank { null }
    val deathday = root.text("deathday", personBlock.text("deathday")).ifBlank { null }
    val ageOrLifespan = formatLifespan(birthday, deathday)
    val department = localizeDepartment(root.text("knownForDepartment", personBlock.text("knownForDepartment")).ifBlank { personBlock.text("career") })
    val birthPlace = root.text("placeOfBirth", root.text("birthPlace", personBlock.text("birthPlace"))).ifBlank { null }
    val aliases = extractPersonAliases(root, personBlock)
    val allCredits = extractAllCredits(root, detailBlock, isBangumi)

    return PersonDetailUi(
        id = route.id,
        provider = provider,
        sourceBadge = if (isBangumi) "Bangumi" else "TMDB",
        identityBadge = when { kind == "character" -> "动画角色"; isBangumi -> "声优与制作"; else -> "影视人物" },
        name = name,
        originalName = originalName,
        avatarUrl = avatarUrl,
        metaLine = listOfNotNull(genderLabel, ageOrLifespan, department, birthPlace).filter(String::isNotBlank).joinToString(" · ").ifBlank { null },
        biography = cleanBbCode(rawBio).ifBlank { null },
        infoRows = buildPersonInfoRows(root, personBlock, genderLabel, birthday, deathday, ageOrLifespan, department, birthPlace, aliases),
        photos = extractPersonPhotos(root, detailBlock, avatarUrl),
        representativeWorks = selectRepresentativeWorks(root, allCredits, isBangumi),
        allCredits = allCredits,
        isBangumi = isBangumi,
        aliases = aliases,
        externalLinks = extractPersonExternalLinks(root, personBlock, route.id, kind, isBangumi),
    )
}

fun filterPersonCredits(
    credits: List<PersonCreditUi>,
    mediaFilter: PersonMediaFilter,
    roleFilter: PersonRoleFilter,
): List<PersonCreditUi> = credits.filter { credit ->
    val mediaOk = when (mediaFilter) {
        PersonMediaFilter.All -> true
        PersonMediaFilter.Movie -> credit.kind == "movie"
        PersonMediaFilter.Tv -> credit.kind == "tv" || credit.kind == "anime"
    }
    val roleOk = roleFilter == PersonRoleFilter.All || credit.roleCategory == roleFilter
    mediaOk && roleOk
}

fun groupCreditsByYear(credits: List<PersonCreditUi>): List<PersonYearGroup> {
    if (credits.isEmpty()) return emptyList()
    val grouped = credits.groupBy { it.year ?: -1 }
    return grouped.entries
        .sortedByDescending { it.key }
        .map { (yearKey, list) ->
            PersonYearGroup(
                yearLabel = if (yearKey > 0) "${yearKey} 年" else "年份未知",
                sortKey = yearKey,
                items = list.sortedWith(
                    compareByDescending<PersonCreditUi> { it.releaseDate.orEmpty() }
                        .thenByDescending { it.rating ?: 0.0 },
                ),
            )
        }
}

internal fun matchesPersonId(raw: JsonObject, routeId: String): Boolean {
    val textId = raw.text("id")
    if (textId.isNotBlank()) return textId == routeId
    val numId = raw.number("id", -1L)
    return numId > 0L && numId.toString() == routeId
}
