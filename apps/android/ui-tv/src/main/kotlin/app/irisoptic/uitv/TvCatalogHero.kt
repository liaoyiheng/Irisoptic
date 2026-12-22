package app.irisoptic.uitv

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.LibraryPresenter
import app.irisoptic.featurestate.LibraryState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

internal fun JsonObject.tvBackdrop() =
    text("backdropUrl", text("backdrop", text("imageUrl", text("posterUrl")))).ifBlank { null }

internal fun fmtCount(n: Long): String = when {
    n <= 0L -> ""
    n >= 10_000L -> String.format(Locale.US, "%.1f万", n / 10_000.0)
    else -> String.format(Locale.US, "%,d", n)
}

internal fun JsonObject.tvRatingDouble(): Double = text("rating", text("score")).toDoubleOrNull() ?: 0.0
internal fun JsonObject.tvFormattedRating(): String? =
    tvRatingDouble().takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }

internal fun JsonObject.tvYearLabel(): String =
    text("year").ifBlank { text("airDate", text("releaseDate")).take(4) }

internal fun JsonObject.tvStringArray(key: String): List<String> =
    (field(key) as? JsonArray).orEmpty().mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)
            is JsonObject -> el.text("name", el.text("label")).takeIf(String::isNotBlank)
            else -> null
        }
    }

internal fun findHeroContinueRecord(item: JsonObject, history: List<JsonObject>): JsonObject? {
    val itemKey = item.catalogKey()
    val itemId = itemKey.text("id")
    val title = item.tvName()
    return history.firstOrNull { rec ->
        (rec.child("catalogKey").isNotEmpty() && rec.child("catalogKey") == itemKey) ||
            (itemId.isNotBlank() && rec.text("workId") == itemId) ||
            rec.tvName().equals(title, ignoreCase = true)
    }
}

internal data class TvStillEntry(val imageUrl: String, val caption: String, val isTrailer: Boolean)

internal fun JsonObject.buildStillEntries(artwork: String?): List<TvStillEntry> {
    val stills = (field("stills") as? JsonArray).orEmpty().mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)?.let { TvStillEntry(it, "", false) }
            is JsonObject -> el.text("img", el.text("url")).takeIf(String::isNotBlank)
                ?.let { TvStillEntry(it, el.text("caption"), el.bool("isTrailer")) }
            else -> null
        }
    }
    val trailers = if (!artwork.isNullOrBlank()) {
        items("trailers").map { TvStillEntry(artwork, it.text("name").ifBlank { "先导预告" }, true) }
    } else emptyList()
    return (trailers + stills).distinctBy { it.imageUrl to it.isTrailer }
}

@Composable
internal fun TvCatalogHero(
    items: List<JsonObject>,
    height: Dp,
    library: LibraryPresenter,
    favorites: LibraryState,
    isAnime: Boolean = false,
    continueRecords: List<JsonObject> = emptyList(),
    open: (JsonObject) -> Unit,
    find: (String) -> Unit,
    resume: (JsonObject) -> Unit = {},
    openDiscover: (String) -> Unit = {},
) {
    val frames = remember(items, isAnime) {
        val unique = items.distinctBy { it.catalogId() }
        if (isAnime) unique.take(1) else unique.take(3)
    }
    if (frames.isEmpty()) return
    var frame by rememberSaveable(isAnime) { mutableIntStateOf(0) }
    val safeFrame = frame.coerceIn(frames.indices)
    val item = frames[safeFrame]
    val backdrop = item.tvBackdrop()
    val setAmbient = LocalTvAmbient.current
    val motion = IrisTheme.motion
    val context = LocalContext.current
    val width = context.resources.displayMetrics.widthPixels
    LaunchedEffect(context, frames, safeFrame, width) {
        val slides = frames.map { HeroSlidePrefetchSpec(irisUpgradeTmdbImageUrl(it.tvBackdrop())) }
        IrisImagePrefetcher.prefetchHeroSlides(context, slides, safeFrame, IrisImageUsage.HeroLandscape, width)
    }
    LaunchedEffect(backdrop) { setAmbient(backdrop) }

    val topPad = if (isAnime) 96.dp else 112.dp
    val bottomPad = if (isAnime) 18.dp else 38.dp

    Box(Modifier.fillMaxWidth().height(height).padding(start = 56.dp, end = 56.dp, top = topPad, bottom = bottomPad)) {
        Row(
            Modifier.fillMaxWidth().align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).widthIn(max = 640.dp)) {
                Crossfade(
                    targetState = safeFrame,
                    animationSpec = tween(if (motion.reduced || isAnime) 0 else 240),
                    label = "tv hero crossfade",
                ) { idx ->
                    val current = frames.getOrNull(idx) ?: return@Crossfade
                    val fav = favorites.catalogFavorites.any { it.catalogKey() == current.catalogKey() }
                    val matchedRec = remember(current, continueRecords) { findHeroContinueRecord(current, continueRecords) }
                    TvHeroCopy(
                        item = current,
                        isAnime = isAnime,
                        favorite = fav,
                        continueRecord = matchedRec,
                        onToggleFavorite = { library.setCatalogFavorite(current, !fav) },
                        open = open,
                        find = find,
                        resume = resume,
                        openDiscover = openDiscover,
                    )
                }
            }
            if (!isAnime && frames.size > 1) TvHeroDots(frames, safeFrame) { frame = it }
        }
    }
}

@Composable
private fun TvHeroDots(frames: List<JsonObject>, safeFrame: Int, select: (Int) -> Unit) {
    Row(
        Modifier.padding(start = 24.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        frames.forEachIndexed { index, frameItem ->
            TvHeroDot(
                title = frameItem.tvName(),
                index = index,
                active = index == safeFrame,
                ambient = frameItem.tvBackdrop(),
                onSelect = { select(index) },
            )
        }
    }
}

@Composable
private fun TvHeroCopy(
    item: JsonObject,
    isAnime: Boolean,
    favorite: Boolean,
    continueRecord: JsonObject?,
    onToggleFavorite: () -> Unit,
    open: (JsonObject) -> Unit,
    find: (String) -> Unit,
    resume: (JsonObject) -> Unit,
    openDiscover: (String) -> Unit,
) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val title = item.tvName()
    val lockup = item.text("originalTitle").ifBlank { if (isAnime) "BANGUMI ON AIR" else "TMDB FEATURED" }
    val titleShadow = Shadow(
        color = if (tokens.isDark) Color.Black.copy(alpha = 0.40f) else tokens.canvas.copy(alpha = 0.78f),
        offset = Offset(0f, 4f),
        blurRadius = 24f,
    )

    Column(verticalArrangement = Arrangement.spacedBy(if (isAnime) 8.dp else 10.dp)) {
        Text(
            lockup.uppercase(Locale.ROOT),
            color = accent.fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 3.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            title,
            color = tokens.textPrimary,
            style = TextStyle(
                fontSize = if (isAnime) 46.sp else 60.sp,
                lineHeight = if (isAnime) 50.sp else 63.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.6.sp,
                shadow = titleShadow,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TvHeroMeta(item, isAnime)
        if (!isAnime) {
            item.text("tagline").takeIf(String::isNotBlank)?.let {
                Text(
                    "「$it」",
                    color = tokens.textPrimary.copy(alpha = 0.88f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            item.text("overview", item.text("description")).takeIf(String::isNotBlank)?.let {
                Text(
                    it,
                    Modifier.widthIn(max = 560.dp),
                    color = tokens.textSecondary,
                    fontSize = 16.sp,
                    lineHeight = 25.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(if (isAnime) 4.dp else 10.dp))
        TvHeroButtons(item, title, isAnime, favorite, continueRecord, onToggleFavorite, open, find, resume, openDiscover)
    }
}

@Composable
private fun TvHeroMeta(item: JsonObject, isAnime: Boolean) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val rating = item.tvFormattedRating()
    val voteText = fmtCount(item.number("voteCount")).takeIf(String::isNotBlank)?.let { "($it)" }
    val badge = if (isAnime) {
        item.number("rank").takeIf { it > 0L }?.let { "Rank #$it" }
    } else {
        item.text("certification").ifBlank { null }
    }
    val segments = if (isAnime) {
        val doing = item.child("collection").number("doing", item.number("doing"))
        listOfNotNull(
            fmtCount(doing).takeIf(String::isNotBlank)?.let { "$it 人在看" },
            item.text("studio").ifBlank { null },
            item.text("airTime", item.text("airDate")).ifBlank { null },
            item.text("statusLabel").ifBlank { null },
        )
    } else {
        val genres = item.tvStringArray("genreLabels").ifEmpty { item.tvStringArray("genres") }.take(3).joinToString(" / ")
        listOfNotNull(
            item.tvYearLabel().ifBlank { null },
            item.tvStringArray("networks").firstOrNull()?.takeIf(String::isNotBlank)
                ?: item.text("network").ifBlank { null },
            genres.ifBlank { null },
            item.text("statusLabel").ifBlank { null },
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rating != null) {
            Text("★ $rating", color = accent.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!isAnime && voteText != null) {
            Text(voteText, color = tokens.textSecondary, fontSize = 14.sp)
        }
        if (badge != null) {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(tokens.infoBg)
                    .padding(horizontal = 9.dp, vertical = 2.dp),
            ) {
                Text(badge, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        segments.forEachIndexed { idx, seg ->
            if (idx > 0 || rating != null || badge != null) {
                Box(Modifier.size(3.5.dp).clip(CircleShape).background(tokens.textMuted))
            }
            Text(seg, color = tokens.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TvHeroButtons(
    item: JsonObject,
    title: String,
    isAnime: Boolean,
    favorite: Boolean,
    continueRecord: JsonObject?,
    onToggleFavorite: () -> Unit,
    open: (JsonObject) -> Unit,
    find: (String) -> Unit,
    resume: (JsonObject) -> Unit,
    openDiscover: (String) -> Unit,
) {
    val accent = IrisTheme.tokens.accentFor(IrisTheme.realm)
    val backdrop = item.tvBackdrop()
    val primaryHandle = rememberTvFocusHandle(if (isAnime) "anime-hero-detail" else "drama-hero-play", backdrop)
    val secondaryHandle = rememberTvFocusHandle(if (isAnime) "anime-hero-search" else "drama-hero-detail", backdrop)
    val favHandle = rememberTvFocusHandle(if (isAnime) "anime-hero-fav" else "drama-hero-fav", backdrop)
    val favFocused by favHandle.focus

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (isAnime) {
            LiquidGlassButton("番剧档案", { open(item) }, primaryHandle.modifier, style = LiquidGlassButtonStyle.Primary, compact = true)
            LiquidGlassButton(
                "全站找片源",
                { find(title) },
                secondaryHandle.modifier,
                leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(16.dp)) },
                compact = true,
            )
        } else {
            if (continueRecord != null) {
                val ep = continueRecord.text("episodeName").ifBlank { "正片" }
                LiquidGlassButton(
                    "继续观看 · $ep",
                    { resume(continueRecord) },
                    primaryHandle.modifier,
                    style = LiquidGlassButtonStyle.Primary,
                    leadingIcon = { Icon(IrisIcons.Play, null, Modifier.size(17.dp)) },
                )
            } else {
                LiquidGlassButton(
                    "全站搜索片源",
                    { find(title) },
                    primaryHandle.modifier,
                    style = LiquidGlassButtonStyle.Primary,
                    leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(17.dp)) },
                )
            }
            LiquidGlassButton("影片档案", { open(item) }, secondaryHandle.modifier)
        }

        LiquidGlassOrb(
            favHandle.modifier
                .semantics { contentDescription = if (favorite) "取消收藏" else "收藏作品" }
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onToggleFavorite),
            size = if (isAnime) 40.dp else 46.dp,
            accentTint = if (favorite) accent.tint else null,
            focused = favFocused,
        ) {
            Icon(
                if (favorite) IrisIcons.HeartFilled else IrisIcons.Heart,
                contentDescription = if (favorite) "取消收藏" else "收藏作品",
                modifier = Modifier.size(if (isAnime) 18.dp else 19.dp),
            )
        }

        if (!isAnime) {
            val discHandle = rememberTvFocusHandle("drama-hero-discover", backdrop)
            LiquidGlassButton(
                "分类筛选",
                { openDiscover("") },
                discHandle.modifier,
                leadingIcon = { Icon(IrisIcons.Filter, null, Modifier.size(17.dp)) },
            )
        }
    }
}

@Composable
private fun TvHeroDot(title: String, index: Int, active: Boolean, ambient: String?, onSelect: () -> Unit) {
    val handle = rememberTvFocusHandle("drama-hero-dot-$index", ambient)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val width by animateDpAsState(if (active || focused) 24.dp else 7.dp, IrisTheme.motion.springOrFast(), label = "hero dot width")
    val bg = when {
        focused -> tokens.focusBg
        active -> tokens.textPrimary
        else -> tokens.textMuted.copy(alpha = 0.48f)
    }
    Box(
        handle.modifier
            .semantics { contentDescription = "切换精选：$title" }
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onSelect)
            .size(width, if (focused) 9.dp else 7.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (focused) Modifier.border(1.5.dp, tokens.accentFor(IrisTheme.realm).solid, CircleShape) else Modifier),
    )
}
