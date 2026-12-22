package app.irisoptic.uimobile.live

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.media.HeroSlideModel
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.PosterCardModel
import app.irisoptic.uimobile.navigation.MobileRoute
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

@Immutable
data class LivePlatformSpec(
    val id: String,
    val label: String,
    val shortLabel: String,
    val mark: String,
    val brandColor: Color,
)

object LivePlatforms {
    val All = LivePlatformSpec(
        id = "all",
        label = "全部",
        shortLabel = "全部",
        mark = "全",
        brandColor = Color(0xFF0A84FF),
    )
    val Bilibili = LivePlatformSpec(
        id = "bilibili",
        label = "哔哩哔哩",
        shortLabel = "B站",
        mark = "B",
        brandColor = Color(0xFFFB7299),
    )
    val Huya = LivePlatformSpec(
        id = "huya",
        label = "虎牙",
        shortLabel = "虎牙",
        mark = "虎",
        brandColor = Color(0xFFFF9600),
    )
    val Douyu = LivePlatformSpec(
        id = "douyu",
        label = "斗鱼",
        shortLabel = "斗鱼",
        mark = "斗",
        brandColor = Color(0xFFFF5D23),
    )

    /** Strict prototype platform order: 全部、哔哩哔哩、虎牙、斗鱼. */
    val FilterOrder: List<LivePlatformSpec> = listOf(All, Bilibili, Huya, Douyu)

    /** Supported concrete streaming platforms in strict order. */
    val ConcreteOrder: List<LivePlatformSpec> = listOf(Bilibili, Huya, Douyu)

    fun byId(id: String): LivePlatformSpec =
        FilterOrder.firstOrNull { it.id == id } ?: All

    fun isSupportedConcrete(id: String): Boolean =
        ConcreteOrder.any { it.id == id }
}

@Immutable
data class LiveQualityUi(
    val id: String,
    val label: String,
    val requiresAuth: Boolean = false,
)

@Immutable
data class LiveCategoryUi(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val coverUrl: String? = null,
)

@Immutable
data class LiveSuperChatUi(
    val id: String,
    val user: String,
    val avatarUrl: String? = null,
    val priceCny: Double? = null,
    val message: String,
    val messageJpn: String? = null,
    val durationSecs: Long = 60L,
    val backgroundColor: Color? = null,
    val backgroundBottomColor: Color? = null,
    val startTimeMs: Long = 0L,
)

@Immutable
data class FollowedAnchorUi(
    val platform: String,
    val roomId: String,
    val anchorName: String,
    val avatarUrl: String? = null,
    val title: String? = null,
    val room: LiveRoomUi? = null,
) {
    val key: String get() = "$platform:$roomId"
    val platformSpec: LivePlatformSpec get() = LivePlatforms.byId(platform)

    fun toRoute(): MobileRoute.Room = MobileRoute.Room(
        platform = platform,
        roomId = roomId,
        title = title?.takeIf { it.isNotBlank() } ?: anchorName.ifBlank { "直播间 $roomId" },
        coverUrl = room?.coverUrl ?: avatarUrl,
        sharedKey = "room-$platform-$roomId",
    )
}

@Immutable
data class LiveDanmakuUi(
    val id: String,
    val sender: String,
    val text: String,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val receivedAtMs: Long = 0L,
    val superChat: LiveSuperChatUi? = null,
)

@Immutable
data class LiveAccountUi(
    val platform: String,
    val accountRef: String,
    val displayName: String,
    val authenticated: Boolean,
)

@Immutable
data class LiveRoomUi(
    val platform: String,
    val roomId: String,
    val title: String,
    val anchorName: String,
    val coverUrl: String?,
    val avatarUrl: String?,
    val isLive: Boolean,
    val viewerCount: Long?,
    val popularityKind: String = "unknown",
    val popularityLabel: String?,
    val categoryId: String,
    val categoryName: String,
    val description: String,
    val isReplayCarousel: Boolean,
    val qualities: List<LiveQualityUi>,
    val superChats: List<LiveSuperChatUi>,
    val raw: JsonObject,
) {
    val key: String get() = "$platform:$roomId"

    val platformSpec: LivePlatformSpec get() = LivePlatforms.byId(platform)

    val resolvedPopularityLabel: String?
        get() = resolvePopularityLabel(popularityKind, popularityLabel)

    val metricText: String get() = formatViewerMetric(viewerCount, resolvedPopularityLabel)

    fun toRoute(): MobileRoute.Room = MobileRoute.Room(
        platform = platform,
        roomId = roomId,
        title = title,
        coverUrl = coverUrl,
        sharedKey = "room-$platform-$roomId",
    )

    fun toPosterCardModel(sharedKeyPrefix: String = "room"): PosterCardModel {
        val subtitleParts = listOf(
            anchorName.ifBlank { platformSpec.label },
            platformSpec.shortLabel,
            categoryName,
        ).filter { it.isNotBlank() }
        return PosterCardModel(
            id = key,
            title = title.ifBlank { "直播间 $roomId" },
            subtitle = subtitleParts.joinToString(" · "),
            imageUrl = coverUrl,
            aspect = PosterAspect.LiveLandscape,
            badge = if (isReplayCarousel) "轮播" else categoryName.ifBlank { null },
            viewerCount = metricText,
            isLive = isLive && !isReplayCarousel,
            sharedKey = "$sharedKeyPrefix-$platform-$roomId",
        )
    }

    fun toHeroSlideModel(isFavorite: Boolean = false): HeroSlideModel {
        val badgeText = when {
            isReplayCarousel -> "${platformSpec.label} · 轮播"
            categoryName.isNotBlank() -> "${platformSpec.label} · $categoryName"
            else -> platformSpec.label
        }
        val metaParts = listOf(
            anchorName.takeIf { it.isNotBlank() }?.let { "主播 $it" },
            metricText.takeIf { it.isNotBlank() },
        ).filterNotNull()
        return HeroSlideModel(
            id = key,
            title = title.ifBlank { "直播间 $roomId" },
            subtitle = description.ifBlank { "${platformSpec.label}热门直播" },
            meta = metaParts.joinToString(" · "),
            badge = badgeText,
            backdropUrl = coverUrl,
            isFavorite = isFavorite,
            sharedKey = "hero-room-$platform-$roomId",
        )
    }
}

object LiveModelMapper {
    fun parseRooms(items: List<JsonObject>): List<LiveRoomUi> = items
        .mapNotNull { raw ->
            val parsed = parseRoom(raw)
            parsed.takeIf { LivePlatforms.isSupportedConcrete(it.platform) && it.roomId.isNotBlank() }
        }
        .distinctBy { it.key }

    fun parseRoom(raw: JsonObject): LiveRoomUi {
        val nestedRoom = raw.child("room")
        val keyObj = raw.child("key").takeIf { it.isNotEmpty() } ?: nestedRoom.child("key")
        val platform = raw.text("platform").ifBlank { keyObj.text("platform") }
        val roomId = raw.text("roomId").ifBlank { keyObj.text("roomId").ifBlank { raw.text("id") } }
        val categoryObj = raw.child("category")
        val categoryId = categoryObj.text("id").ifBlank { raw.text("categoryId", raw.text("areaId")) }
        val categoryName = categoryObj.text("name")
            .ifBlank { raw.text("categoryName", raw.text("areaName")) }
        val viewerCount = parseOptionalLong(raw, "viewerCount")
            ?: parseOptionalLong(raw, "online")
            ?: parseOptionalLong(raw, "popularity")
            ?: parseOptionalLong(nestedRoom, "viewerCount")
        val qualities = raw.items("qualities").mapNotNull { item ->
            val id = item.text("id")
            if (id.isBlank()) null else LiveQualityUi(
                id = id,
                label = item.text("label", id),
                requiresAuth = item.bool("requiresAuth"),
            )
        }
        val isReplay = raw.bool("isReplay", raw.bool("isReplayCarousel", nestedRoom.bool("isReplay")))
        val superChats = raw.items("superChats").mapIndexedNotNull { idx, item ->
            parseSuperChat(item, "room-sc-$idx")
        }
        return LiveRoomUi(
            platform = platform,
            roomId = roomId,
            title = raw.text("title", nestedRoom.text("title")).ifBlank { "直播间 $roomId" },
            anchorName = raw.text("anchorName")
                .ifBlank { raw.text("anchor") }
                .ifBlank { raw.text("userName") }
                .ifBlank { nestedRoom.text("anchorName") },
            coverUrl = raw.text("coverUrl")
                .ifBlank { raw.text("cover") }
                .ifBlank { raw.text("backdropUrl") }
                .ifBlank { nestedRoom.text("coverUrl") }
                .ifBlank { null },
            avatarUrl = extractAnchorAvatarUrl(raw, nestedRoom),
            isLive = raw.bool("isLive", nestedRoom.bool("isLive", true)),
            viewerCount = viewerCount,
            popularityKind = raw.text("popularityKind", nestedRoom.text("popularityKind", "unknown"))
                .ifBlank { "unknown" },
            popularityLabel = raw.text("popularityLabel", nestedRoom.text("popularityLabel")).ifBlank { null },
            categoryId = categoryId,
            categoryName = categoryName,
            description = raw.text("description"),
            isReplayCarousel = isReplay,
            qualities = qualities,
            superChats = superChats,
            raw = raw,
        )
    }

    fun parseCategories(items: List<JsonObject>): List<LiveCategoryUi> = items
        .mapNotNull { item ->
            val id = item.text("id", item.text("categoryId"))
            val name = item.text("name", item.text("title"))
            if (id.isBlank() || name.isBlank()) null else LiveCategoryUi(
                id = id,
                name = name,
                parentId = item.text("parentId").ifBlank { null },
                coverUrl = item.text("coverUrl")
                    .ifBlank { item.text("cover") }
                    .ifBlank { item.text("pic") }
                    .ifBlank { item.text("iconUrl") }
                    .ifBlank { null },
            )
        }
        .distinctBy { it.id }

    fun parseDanmaku(items: List<JsonObject>): List<LiveDanmakuUi> = items.mapIndexedNotNull { index, item ->
        val text = item.text("text", item.text("message")).trim()
        val scObj = item.child("superChat")
        val superChat = if (scObj.isNotEmpty()) parseSuperChat(scObj, "dm-sc-$index") else null
        if (text.isEmpty() && superChat == null) return@mapIndexedNotNull null
        val sender = item.text("sender")
            .ifBlank { item.text("user") }
            .ifBlank { item.text("nickname") }
            .ifBlank { superChat?.user.orEmpty() }
            .ifBlank { "观众" }
        val rgb = parseOptionalLong(item, "colorRgb")?.toInt()?.and(0x00FFFFFF) ?: 0xFFFFFF
        val receivedAt = item.number("receivedAtMs")
        val rawId = item.text("id").ifBlank { "${receivedAt}-${index}-${text.hashCode()}" }
        LiveDanmakuUi(
            id = rawId,
            sender = sender,
            text = text.ifBlank { superChat?.message.orEmpty() },
            colorArgb = (0xFF shl 24) or rgb,
            receivedAtMs = receivedAt,
            superChat = superChat,
        )
    }

    fun parseSuperChats(items: List<JsonObject>): List<LiveSuperChatUi> = items.mapIndexedNotNull { index, item ->
        val nested = item.child("superChat")
        val target = if (nested.isNotEmpty()) nested else item
        parseSuperChat(
            sc = target,
            fallbackId = "state-sc-$index-${item.number("receivedAtMs")}",
            fallbackUser = item.text("sender").ifBlank { item.text("user") },
            fallbackMessage = item.text("text"),
        )
    }

    fun extractSuperChats(
        stateSuperChats: List<LiveSuperChatUi>,
        danmaku: List<LiveDanmakuUi>,
        roomSuperChats: List<LiveSuperChatUi>,
    ): List<LiveSuperChatUi> {
        val fromDanmaku = danmaku.mapNotNull { it.superChat }
        return (roomSuperChats + stateSuperChats + fromDanmaku).distinctBy { it.id }
    }

    fun parseFollowedAnchors(items: List<JsonObject>): List<FollowedAnchorUi> = items.mapNotNull { item ->
        val platform = item.text("platform")
        val roomId = item.text("roomId")
        if (!LivePlatforms.isSupportedConcrete(platform) || roomId.isBlank()) null else FollowedAnchorUi(
            platform = platform,
            roomId = roomId,
            anchorName = item.text("anchorName").ifBlank { "主播 $roomId" },
            avatarUrl = extractAnchorAvatarUrl(item),
            title = item.text("title").ifBlank { null },
            room = parseRoom(item).copy(
                isLive = item.bool("isLive", item.child("room").bool("isLive", false)),
                title = item.text("title").ifBlank { item.text("anchorName").ifBlank { "直播间 $roomId" } },
            ),
        )
    }.distinctBy { it.key }

    fun parseAccounts(items: List<JsonObject>): List<LiveAccountUi> = items.mapNotNull { item ->
        val platform = item.text("platform")
        if (!LivePlatforms.isSupportedConcrete(platform)) null else LiveAccountUi(
            platform = platform,
            accountRef = item.text("accountRef"),
            displayName = item.text("displayName", LivePlatforms.byId(platform).label),
            authenticated = item.bool("authenticated", true),
        )
    }

    fun seedRoomJson(route: MobileRoute.Room): JsonObject = obj(
        "platform" to route.platform,
        "roomId" to route.roomId,
        "title" to route.title,
        "coverUrl" to route.coverUrl,
    )

    private fun parseSuperChat(
        sc: JsonObject,
        fallbackId: String,
        fallbackUser: String = "",
        fallbackMessage: String = "",
    ): LiveSuperChatUi? {
        val message = sc.text("message").ifBlank { fallbackMessage }.trim()
        if (message.isEmpty()) return null
        val id = sc.text("id").ifBlank { fallbackId }
        val price = (sc.field("priceCny") as? JsonPrimitive)?.doubleOrNull
        val duration = sc.number("durationSecs", 60L).coerceAtLeast(10L)
        return LiveSuperChatUi(
            id = id,
            user = sc.text("user").ifBlank { fallbackUser }.ifBlank { "观众" },
            avatarUrl = sc.text("avatar").ifBlank { null },
            priceCny = price,
            message = message,
            messageJpn = sc.text("messageJpn").trim().ifBlank { null },
            durationSecs = duration,
            backgroundColor = parseHexColorOrNull(sc.text("backgroundColor")),
            backgroundBottomColor = parseHexColorOrNull(sc.text("backgroundBottomColor")),
            startTimeMs = sc.number("startTimeMs"),
        )
    }

    private fun parseOptionalLong(json: JsonObject, key: String): Long? {
        val primitive = json.field(key) as? JsonPrimitive ?: return null
        return primitive.content.toLongOrNull()
    }
}

fun extractAnchorAvatarUrl(
    raw: JsonObject,
    nestedRoom: JsonObject = raw.child("room"),
): String? = listOf(
    raw.text("anchorAvatarUrl"),
    raw.text("anchor_avatar_url"),
    nestedRoom.text("anchorAvatarUrl"),
    nestedRoom.text("anchor_avatar_url"),
    raw.text("avatarUrl"),
    raw.text("avatar"),
    nestedRoom.text("avatarUrl"),
    nestedRoom.text("avatar"),
).map(String::trim).firstOrNull(String::isNotEmpty)

private val AnchorAvatarFallbackColors = listOf(
    Color(0xFF0A84FF),
    Color(0xFFFB7299),
    Color(0xFFFF9F0A),
    Color(0xFF30D158),
    Color(0xFFBF5AF2),
    Color(0xFFFF5D23),
    Color(0xFF64D2FF),
    Color(0xFFFF453A),
)

fun anchorAvatarAccentColor(seed: String): Color {
    val normalized = seed.trim()
    if (normalized.isEmpty()) return AnchorAvatarFallbackColors.first()
    val index = (normalized.hashCode() and Int.MAX_VALUE) % AnchorAvatarFallbackColors.size
    return AnchorAvatarFallbackColors[index]
}

fun resolvePopularityLabel(popularityKind: String, popularityLabel: String?): String? {
    if (!popularityLabel.isNullOrBlank()) return popularityLabel
    return when (popularityKind) {
        "onlineViewers" -> "在线"
        "heat" -> "热度"
        "popularity" -> "人气"
        else -> null
    }
}

fun filterBlockedDanmaku(
    danmaku: List<LiveDanmakuUi>,
    blocklist: List<String>,
): List<LiveDanmakuUi> {
    val keywords = blocklist.map { it.trim() }.filter { it.isNotEmpty() }
    if (keywords.isEmpty()) return danmaku
    return danmaku.filterNot { item ->
        keywords.any { keyword ->
            item.text.contains(keyword, ignoreCase = true) ||
                item.sender.contains(keyword, ignoreCase = true)
        }
    }
}

fun formatViewerMetric(count: Long?, label: String? = null): String {
    if (count == null || count <= 0L) return "直播中"
    val formatted = when {
        count >= 100_000_000L -> String.format(Locale.US, "%.1f亿", count / 100_000_000.0)
        count >= 10_000L -> String.format(Locale.US, "%.1f万", count / 10_000.0)
        else -> count.toString()
    }
    return if (!label.isNullOrBlank()) "$formatted $label" else formatted
}

fun parseHexColorOrNull(hex: String?): Color? {
    val clean = hex?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6 && clean.length != 8) return null
    val parsed = clean.toLongOrNull(16) ?: return null
    val argb = if (clean.length == 6) (0xFF000000L or parsed) else parsed
    return Color(argb.toInt())
}
