package app.irisoptic.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class IrisRealm { DRAMA, ANIME, LIVE, TV }

@Immutable
data class IrisRealmAccent(val fg: Color, val solid: Color, val tint: Color, val rim: Color)

@Immutable
data class IrisThemeTokens(
    val drama: Color,
    val anime: Color,
    val live: Color,
    val iptv: Color,
    val surface: Color,
    val error: Color,
    val warning: Color,
    val success: Color,
    val focus: Color,
    val isDark: Boolean = true,
    val elevated: Color = surface,
    val playerBg: Color = Color(0xFF050507),
    val textPrimary: Color = Color.White.copy(alpha = 0.96f),
    val textSecondary: Color = Color.White.copy(alpha = 0.72f),
    val textMuted: Color = Color.White.copy(alpha = 0.48f),
    val focusInk: Color = Color(0xFF0B0B0E),
    val dramaAccent: IrisRealmAccent = accent(drama, drama, 0.22f, 0.54f),
    val animeAccent: IrisRealmAccent = accent(anime, anime, 0.24f, 0.54f),
    val liveAccent: IrisRealmAccent = accent(live, live, 0.24f, 0.54f),
    val tvAccent: IrisRealmAccent = accent(iptv, iptv, 0.24f, 0.54f),
    val successBg: Color = success.copy(alpha = 0.16f),
    val warningBg: Color = warning.copy(alpha = 0.16f),
    val errorBg: Color = error.copy(alpha = 0.18f),
    val info: Color = Color.White.copy(alpha = 0.80f),
    val infoBg: Color = Color.White.copy(alpha = 0.10f),
    val borderDefault: Color = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF141416).copy(alpha = 0.12f),
    val borderSubtle: Color = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF141416).copy(alpha = 0.07f),
    val cardBg: Color = if (isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.72f),
    val cardHoverBg: Color = if (isDark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.88f),
    val accentInverseInk: Color = if (isDark) Color(0xFF0B0B0E) else Color.White,
) {
    val canvas get() = surface
    val focusBg get() = focus
    val radius = IrisRadius
    val spacing = IrisSpacing
    val fontSizes = IrisFontSizes

    fun accentFor(realm: IrisRealm): IrisRealmAccent = when (realm) {
        IrisRealm.DRAMA -> dramaAccent
        IrisRealm.ANIME -> animeAccent
        IrisRealm.LIVE -> liveAccent
        IrisRealm.TV -> tvAccent
    }

    /** Platform signature color for live/streaming providers (Bilibili, Douyu, Huya). */
    fun platformColor(platformId: String): Color = when (platformId.trim().lowercase()) {
        "bilibili", "bili", "b站" -> Color(0xFFFB7299)
        "douyu", "斗鱼" -> Color(0xFFFF7849)
        "huya", "虎牙" -> Color(0xFFF5A623)
        else -> liveAccent.solid
    }
}

object IrisRadius {
    val sm = 12.dp
    val md = 18.dp
    val lg = 24.dp
    val slab = 32.dp
    val pill = 999.dp
}

object IrisSpacing {
    val small = 8.dp
    val medium = 16.dp
    val large = 24.dp
}

object IrisFontSizes {
    val label = 12.sp
    val body = 16.sp
    val title = 22.sp
}

private fun accent(fg: Color, solid: Color, tintAlpha: Float, rimAlpha: Float, rim: Color = fg) =
    IrisRealmAccent(fg, solid, solid.copy(alpha = tintAlpha), rim.copy(alpha = rimAlpha))

private fun lightAccent(fg: Long, solid: Long): IrisRealmAccent =
    accent(Color(fg), Color(solid), 0.14f, 0.36f, Color(solid))

private fun darkAccent(fg: Long, solid: Long, alpha: Float = 0.24f): IrisRealmAccent =
    accent(Color(fg), Color(solid), alpha, 0.54f)

internal val lightIrisTokens = palette(
    dark = false,
    drama = lightAccent(0xFF9A6300, 0xFFC4820A),
    anime = lightAccent(0xFFB8235E, 0xFFD93675),
    live = lightAccent(0xFFC22D1C, 0xFFDC3B28),
    tv = lightAccent(0xFF0B7A67, 0xFF0F9981),
    success = Color(0xFF15803D), warning = Color(0xFFB45309), error = Color(0xFFB91C1C),
)

internal val darkIrisTokens = palette(
    dark = true,
    drama = darkAccent(0xFFF5C66D, 0xFFE5A93C, 0.22f),
    anime = darkAccent(0xFFFF85B3, 0xFFF25590),
    live = darkAccent(0xFFFF7862, 0xFFF04A36),
    tv = darkAccent(0xFF4DE0C5, 0xFF1DB99C),
    success = Color(0xFF52E58E), warning = Color(0xFFFBBF24), error = Color(0xFFF87171),
)

private fun palette(
    dark: Boolean,
    drama: IrisRealmAccent,
    anime: IrisRealmAccent,
    live: IrisRealmAccent,
    tv: IrisRealmAccent,
    success: Color,
    warning: Color,
    error: Color,
): IrisThemeTokens {
    val ink = if (dark) Color.White else Color(0xFF141416)
    val statusAlpha = if (dark) 0.16f else 0.12f
    return IrisThemeTokens(
        drama = drama.fg, anime = anime.fg, live = live.fg, iptv = tv.fg,
        surface = if (dark) Color(0xFF09090B) else Color(0xFFF2F1EE),
        error = error, warning = warning, success = success, focus = ink, isDark = dark,
        elevated = if (dark) Color(0xFF16161A) else Color.White,
        textPrimary = ink.copy(alpha = if (dark) 0.96f else 0.94f),
        textSecondary = ink.copy(alpha = if (dark) 0.72f else 0.68f),
        textMuted = ink.copy(alpha = 0.48f),
        focusInk = if (dark) Color(0xFF0B0B0E) else Color.White,
        dramaAccent = drama, animeAccent = anime, liveAccent = live, tvAccent = tv,
        successBg = success.copy(alpha = statusAlpha), warningBg = warning.copy(alpha = statusAlpha),
        errorBg = error.copy(alpha = if (dark) 0.18f else statusAlpha),
        info = ink.copy(alpha = if (dark) 0.80f else 0.72f),
        infoBg = ink.copy(alpha = if (dark) 0.10f else 0.065f),
    )
}
