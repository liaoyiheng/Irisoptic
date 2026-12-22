package app.irisoptic.uimobile.person

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.uimobile.detail.extractStableId
import app.irisoptic.uimobile.detail.normalizeMediaKind
import java.util.Calendar
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

internal fun extractPersonExternalLinks(
    root: JsonObject,
    personBlock: JsonObject,
    id: String,
    kind: String,
    isBangumi: Boolean,
): List<PersonExternalLink> = buildList {
    val homepage = listOf(
        personBlock.text("homepage"),
        root.text("homepage"),
    ).firstOrNull { isHttpUrl(it) }
    if (!homepage.isNullOrBlank()) {
        add(PersonExternalLink(label = "官网", url = homepage.trim()))
    }
    val imdbId = listOf(
        personBlock.text("imdbId", personBlock.text("imdb_id")),
        root.text("imdbId", root.text("imdb_id")),
    ).firstOrNull { Regex("""^nm\d+$""").matches(it.trim()) }?.trim()
    if (!imdbId.isNullOrBlank()) {
        add(PersonExternalLink(label = "IMDb", url = "https://www.imdb.com/name/$imdbId/"))
    }
    if (isBangumi && id.isNotBlank()) {
        val segment = if (kind == "character") "character" else "person"
        add(PersonExternalLink(label = "Bangumi", url = "https://bgm.tv/$segment/$id"))
    }
}

private fun isHttpUrl(raw: String): Boolean {
    val trimmed = raw.trim().lowercase()
    return trimmed.startsWith("https://") || trimmed.startsWith("http://")
}

internal fun parseGenderLabel(root: JsonObject, personBlock: JsonObject): String? {
    val rawText = root.text("gender", personBlock.text("gender")).lowercase()
    return when (rawText) {
        "1", "female", "f", "女" -> "女"
        "2", "male", "m", "男" -> "男"
        "3", "non_binary" -> "非二元"
        else -> null
    }
}

internal fun formatLifespan(birthday: String?, deathday: String?): String? {
    val birthYear = birthday?.take(4)?.toIntOrNull() ?: return null
    val deathYear = deathday?.take(4)?.toIntOrNull()
    if (deathYear != null && deathYear >= birthYear) {
        val age = deathYear - birthYear
        return "$birthYear–$deathYear（享年 $age 岁）"
    }
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    val age = (currentYear - birthYear).coerceAtLeast(0)
    return if (age in 1..130) "$age 岁" else "$birthYear 年生"
}

internal fun localizeDepartment(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    return when (trimmed.lowercase()) {
        "acting" -> "演员"
        "directing" -> "导演"
        "writing" -> "编剧"
        "production" -> "制片"
        "sound" -> "音乐与音效"
        "camera" -> "摄影"
        "editing" -> "剪辑"
        "art" -> "美术"
        else -> trimmed
    }
}

internal fun extractPersonAliases(root: JsonObject, personBlock: JsonObject): List<String> =
    (extractStringArray(root, "alsoKnownAs").ifEmpty { extractStringArray(personBlock, "alsoKnownAs") })
        .distinct()
        .take(6)

internal fun buildPersonInfoRows(
    root: JsonObject,
    personBlock: JsonObject,
    genderLabel: String?,
    birthday: String?,
    deathday: String?,
    ageOrLifespan: String?,
    department: String?,
    birthPlace: String?,
    aliases: List<String>,
): List<PersonInfoRow> = buildList {
    genderLabel?.let { add(PersonInfoRow("性别", it)) }
    department?.let { add(PersonInfoRow("主要职业", it)) }
    birthday?.let { add(PersonInfoRow("出生日期", it)) }
    deathday?.let { add(PersonInfoRow("逝世日期", it)) }
    if (birthday == null && ageOrLifespan != null) {
        add(PersonInfoRow("年龄", ageOrLifespan))
    }
    birthPlace?.let { add(PersonInfoRow("出生地", it)) }
    if (aliases.isNotEmpty()) {
        add(PersonInfoRow("别名", aliases.joinToString(" / ")))
    }
    val popularity = (root.field("popularity") as? JsonPrimitive)?.doubleOrNull
    if (popularity != null && popularity > 0.0) {
        add(PersonInfoRow("热门度", String.format("%.1f", popularity)))
    }
}

internal fun extractPersonPhotos(
    root: JsonObject,
    detailBlock: JsonObject,
    avatarUrl: String?,
): List<String> {
    val urls = LinkedHashSet<String>()
    urls.addAll(extractStringArray(root, "profiles"))
    root.items("profiles").forEach { img ->
        val url = img.text("url", img.text("filePath"))
        if (url.isNotBlank()) urls.add(url)
    }
    urls.addAll(extractStringArray(detailBlock, "stills"))
    root.child("images").items("profiles").forEach { img ->
        val url = img.text("url", img.text("filePath"))
        if (url.isNotBlank()) urls.add(url)
    }
    if (urls.isNotEmpty() && !avatarUrl.isNullOrBlank()) {
        val ordered = LinkedHashSet<String>()
        ordered.add(avatarUrl)
        ordered.addAll(urls)
        return ordered.take(16)
    }
    return urls.take(16)
}

internal fun extractAllCredits(
    root: JsonObject,
    detailBlock: JsonObject,
    isBangumi: Boolean,
): List<PersonCreditUi> {
    val list = mutableListOf<PersonCreditUi>()

    val creditsByRole = root.child("creditsByRole")
    if (creditsByRole.isNotEmpty()) {
        creditsByRole.entries.forEach { (roleKey, value) ->
            val arr = value as? JsonArray ?: return@forEach
            arr.mapNotNull { it as? JsonObject }.forEach { entry ->
                parseCreditEntry(entry, isBangumi, roleHint = roleKey)?.let(list::add)
            }
        }
    }

    (root.items("appearances") + root.items("subjects") + detailBlock.items("related") + root.items("related"))
        .forEach { entry ->
            parseCreditEntry(entry, isBangumi, roleHint = null)?.let(list::add)
        }

    return list.distinctBy { "${it.kind}:${it.id.ifBlank { it.title }}:${it.roleCategory.id}" }
}

internal fun selectRepresentativeWorks(
    root: JsonObject,
    allCredits: List<PersonCreditUi>,
    isBangumi: Boolean,
): List<PersonCreditUi> {
    val explicitKnownFor = root.items("knownFor")
        .mapNotNull { parseCreditEntry(it, isBangumi, roleHint = null) }
    val source = explicitKnownFor.ifEmpty { allCredits }
    return source
        .distinctBy { "${it.kind}:${it.id.ifBlank { it.title }}" }
        .sortedWith(
            compareByDescending<PersonCreditUi> { it.isInCatalog }
                .thenByDescending { it.rating ?: 0.0 }
                .thenByDescending { it.year ?: 0 },
        )
        .take(10)
}

private fun parseCreditEntry(
    entry: JsonObject,
    isBangumi: Boolean,
    roleHint: String?,
): PersonCreditUi? {
    val item = entry.child("item").takeIf(JsonObject::isNotEmpty) ?: entry
    val keyObj = item.child("key")
    val stableId = extractStableId(item)
    val title = item.text("title", item.text("name"))
    if (title.isBlank()) return null

    val provider = keyObj.text("provider", if (isBangumi) "bangumi" else "tmdb").lowercase()
    val rawKind = keyObj.text("kind", item.text("kind", item.text("mediaType", if (isBangumi) "subject" else "movie")))
    val kind = normalizeMediaKind(rawKind, provider)
    val relation = entry.text("relation", entry.text("job", entry.text("department", roleHint.orEmpty())))
    val character = entry.text("character")
    val episodeCount = entry.number("episodeCount", 0L).toInt().takeIf { it > 0 }
    val baseRole = when {
        character.isNotBlank() -> "饰 $character"
        relation.isNotBlank() -> relation
        else -> null
    }
    val roleLabel = when {
        baseRole != null && episodeCount != null -> "$baseRole · ${episodeCount} 集"
        baseRole != null -> baseRole
        episodeCount != null -> "${episodeCount} 集"
        else -> null
    }
    val roleCategory = classifyRole(relation, character, isBangumi)
    val releaseDate = item.text("airDate", item.text("releaseDate")).ifBlank { null }
    val year = item.number("year", 0L).toInt().takeIf { it > 0 }
        ?: releaseDate?.take(4)?.toIntOrNull()
    val rating = (item.field("rating") as? JsonPrimitive)?.doubleOrNull
    val originalTitle = item.text("originalTitle", item.text("originalName"))
        .takeIf { it.isNotBlank() && it != title }

    return PersonCreditUi(
        id = stableId,
        kind = kind,
        title = title,
        originalTitle = originalTitle,
        roleLabel = roleLabel,
        roleCategory = roleCategory,
        year = year,
        releaseDate = releaseDate,
        rating = rating,
        posterUrl = item.text("posterUrl").ifBlank { null },
        backdropUrl = item.text("backdropUrl").ifBlank { null },
        isInCatalog = stableId.isNotBlank(),
    )
}

private fun classifyRole(relation: String, character: String, isBangumi: Boolean): PersonRoleFilter {
    val joined = "$relation $character".lowercase()
    return when {
        joined.contains("声优") || joined.contains("配音") || joined.contains("cv") || joined.contains("voice") ->
            PersonRoleFilter.Voice
        joined.contains("导演") || joined.contains("监督") || joined.contains("direct") ->
            PersonRoleFilter.Directing
        joined.contains("编剧") || joined.contains("脚本") || joined.contains("系列构成") || joined.contains("writ") || joined.contains("screenplay") ->
            PersonRoleFilter.Writing
        joined.contains("制片") || joined.contains("制作") || joined.contains("动画制作") || joined.contains("produc") ->
            PersonRoleFilter.Production
        character.isNotBlank() || joined.contains("acting") || joined.contains("出演") || joined.contains("主演") || joined.contains("cast") ->
            PersonRoleFilter.Acting
        isBangumi -> PersonRoleFilter.Production
        else -> PersonRoleFilter.Acting
    }
}

internal fun extractStringArray(obj: JsonObject, key: String): List<String> {
    val arr = obj.field(key) as? JsonArray ?: return emptyList()
    return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter(String::isNotBlank)
}
