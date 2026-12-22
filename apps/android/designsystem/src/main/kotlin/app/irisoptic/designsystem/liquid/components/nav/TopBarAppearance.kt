package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.runtime.compositionLocalOf

fun isTopBarOverHero(hasHero: Boolean, scrolled: Boolean) = hasHero && !scrolled

internal data class TopBarAppearance(
    val overHero: Boolean,
    val adaptiveDark: Boolean,
    val lightGlass: Boolean,
)

internal fun resolveTopBarAppearance(hasHero: Boolean, scrolled: Boolean, dark: Boolean): TopBarAppearance {
    val overHero = isTopBarOverHero(hasHero, scrolled)
    return TopBarAppearance(overHero, overHero && !dark, !dark && !overHero)
}

internal val LocalTopBarAppearance = compositionLocalOf { resolveTopBarAppearance(false, false, false) }

internal val topEdgeStops = listOf(
    0f to .94f, .22f to .91f, .40f to .79f, .54f to .60f,
    .68f to .35f, .82f to .13f, .92f to .03f, 1f to 0f,
)
