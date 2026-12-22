package app.irisoptic.uimobile

import android.content.pm.ActivityInfo
import app.irisoptic.corebridge.obj
import app.irisoptic.designsystem.liquid.components.nav.isTopBarOverHero
import app.irisoptic.designsystem.liquid.components.nav.resolveTopBarScrolled
import app.irisoptic.uimobile.detail.extractPersonAvatarUrl
import app.irisoptic.uimobile.detail.normalizePersonAvatarUrl
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.player.resolvePlayerOrientationExitPlan
import app.irisoptic.uimobile.shell.resolveRootHeroImmersive
import app.irisoptic.uimobile.shell.shouldUseLightStatusBarIcons
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Standalone JVM checks for active mobile UI pure logic. */
object MobileUiLogicTest {
    @JvmStatic
    fun main(args: Array<String>) {
        playerOrientationExitPlans()
        bangumiPersonAvatarExtraction()
        statusBarIconAppearance()
        val hero = resolveRootHeroImmersive(true, MobileRoute.Movie, true, 1200f)
        check(isTopBarOverHero(hero, resolveTopBarScrolled(495f, 600f, true)))
        check(!isTopBarOverHero(hero, resolveTopBarScrolled(496f, 600f, true)))
        check(!isTopBarOverHero(false, false))
        println("2 mobile UI logic checks and 8 status bar icon combinations passed")
    }

    private fun statusBarIconAppearance() {
        check(!shouldUseLightStatusBarIcons(darkTheme = false, overDarkHero = false, settingsOpen = false))
        check(shouldUseLightStatusBarIcons(darkTheme = false, overDarkHero = true, settingsOpen = false))
        check(!shouldUseLightStatusBarIcons(darkTheme = false, overDarkHero = false, settingsOpen = true))
        check(!shouldUseLightStatusBarIcons(darkTheme = false, overDarkHero = true, settingsOpen = true))
        check(shouldUseLightStatusBarIcons(darkTheme = true, overDarkHero = false, settingsOpen = false))
        check(shouldUseLightStatusBarIcons(darkTheme = true, overDarkHero = true, settingsOpen = false))
        check(shouldUseLightStatusBarIcons(darkTheme = true, overDarkHero = false, settingsOpen = true))
        check(shouldUseLightStatusBarIcons(darkTheme = true, overDarkHero = true, settingsOpen = true))
        check(!resolveRootHeroImmersive(showsRootChrome = true, route = MobileRoute.Live, hasHeroHeader = true, viewportWidthDp = 390f))
        check(resolveRootHeroImmersive(showsRootChrome = true, route = MobileRoute.Live, hasHeroHeader = true, viewportWidthDp = 800f))
        check(resolveRootHeroImmersive(showsRootChrome = true, route = MobileRoute.Movie, hasHeroHeader = true, viewportWidthDp = 390f))
    }

    private fun playerOrientationExitPlans() {
        val lockedPlan = resolvePlayerOrientationExitPlan(
            initialOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            enteredFromPortrait = true,
            autoRotateEnabled = false,
        )
        check(lockedPlan.immediateOrientation == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)
        check(lockedPlan.releaseOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        for (enabled in listOf(false, true)) {
            val landscape = resolvePlayerOrientationExitPlan(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, false, enabled)
            check(landscape.immediateOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }

        // Auto-rotate ON: switch to USER_PORTRAIT first, then release to initial UNSPECIFIED
        val autoRotatePlan = resolvePlayerOrientationExitPlan(
            initialOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            enteredFromPortrait = true,
            autoRotateEnabled = true,
        )
        check(autoRotatePlan.immediateOrientation == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)
        check(autoRotatePlan.releaseOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)

        // Re-entered when initialOrientation was USER_PORTRAIT, then user turned auto-rotate ON
        val reenterPlan = resolvePlayerOrientationExitPlan(
            initialOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT,
            enteredFromPortrait = true,
            autoRotateEnabled = true,
        )
        check(reenterPlan.immediateOrientation == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)
        check(reenterPlan.releaseOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }

    private fun bangumiPersonAvatarExtraction() {
        val bgmNested = obj(
            "character" to obj(
                "name" to "鹿野千夏",
                "images" to obj("medium" to "//lain.bgm.tv/pic/crt/m/12/34.jpg"),
            ),
        )
        check(
            extractPersonAvatarUrl(bgmNested.getValue("character") as JsonObject, bgmNested, isAnime = true) ==
                "https://lain.bgm.tv/pic/crt/m/12/34.jpg",
        )

        val bgmRelative = obj(
            "name" to "猪股大喜",
            "images" to obj("grid" to "/pic/crt/g/56/78.jpg"),
        )
        check(
            extractPersonAvatarUrl(bgmRelative, bgmRelative, isAnime = true) ==
                "https://lain.bgm.tv/pic/crt/g/56/78.jpg",
        )

        val bgmActorFallback = obj(
            "name" to "声优角色",
            "actors" to JsonArray(
                listOf(
                    obj("name" to "上田丽奈", "images" to obj("small" to "http://lain.bgm.tv/pic/crt/s/99/00.jpg")),
                ),
            ),
        )
        check(
            extractPersonAvatarUrl(bgmActorFallback, bgmActorFallback, isAnime = true) ==
                "https://lain.bgm.tv/pic/crt/s/99/00.jpg",
        )

        check(normalizePersonAvatarUrl("/abc123.jpg", isAnime = false) == "https://image.tmdb.org/t/p/w185/abc123.jpg")
    }
}
