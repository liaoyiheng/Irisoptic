package app.irisoptic.uimobile

/** Standalone JVM checks for the dependency-free mobile behavior. */
object MobileUiLogicTest {
    @JvmStatic
    fun main(args: Array<String>) {
        tabletBreakpoint()
        episodePagination()
        historyArtworkFallback()
        touchRegionsAndSeekBounds()
        dragAxis()
        backPriority()
        println("6 mobile UI logic checks passed")
    }

    private fun tabletBreakpoint() {
        check(!isMobileTablet(839.9f))
        check(isMobileTablet(840f))
    }

    private fun episodePagination() {
        val episodes = (1..50).toList()
        val ascending = episodePages(episodes, descending = false)
        val descending = episodePages(episodes, descending = true)
        check(ascending.map { it.size } == listOf(24, 24, 2))
        check(descending.map { it.size } == listOf(2, 24, 24))
        check(descending.flatten() == episodes.reversed())
        check(episodeRange(0, episodes.size) == "1–24")
        check(episodeRange(2, episodes.size) == "49–50")
        check(episodePages(emptyList<Int>(), descending = false).isEmpty())
    }

    private fun historyArtworkFallback() {
        val valid = "a".repeat(64) + ".jpg"
        val poster = "https://example.test/poster.jpg"
        check(thumbnailCandidates(valid, poster) == listOf(valid, poster))
        check(thumbnailCandidates("../$valid", poster) == listOf(poster))
        check(thumbnailCandidates("", "").isEmpty())
    }

    private fun touchRegionsAndSeekBounds() {
        check(playerTouchRegion(.1f) == PlayerTouchRegion.LEFT)
        check(playerTouchRegion(.5f) == PlayerTouchRegion.CENTER)
        check(playerTouchRegion(.9f) == PlayerTouchRegion.RIGHT)
        check(playerDragSeek(25_000, -1f, 10_000, 100_000) == 10_000L)
        check(playerDragSeek(90_000, 1f, 10_000, 100_000) == 100_000L)
        check(playerDragSeek(400_000, .5f, 0, 1_000_000) == 490_000L)
        check(playerTapSeek(470_000, true, 0, 475_000) == 475_000L)
        check(playerTapSeek(8_000, false, 2_000, 475_000) == 2_000L)
        check(playerTapSeek(20_000, false, 2_000, 475_000) == 10_000L)
    }

    private fun dragAxis() {
        check(playerDragAxis(-30f, 10f, .25f) == PlayerDragAxis.SEEK)
        check(playerDragAxis(10f, -30f, .25f) == PlayerDragAxis.BRIGHTNESS)
        check(playerDragAxis(10f, -30f, .75f) == PlayerDragAxis.VOLUME)
    }

    private fun backPriority() {
        check(mobileBackAction(true, true, true) == MobileBackAction.LEAVE_CAST)
        check(mobileBackAction(false, true, true) == MobileBackAction.EXIT_FULLSCREEN)
        check(mobileBackAction(false, false, true) == MobileBackAction.POP_ROUTE)
        check(mobileBackAction(false, false, false) == MobileBackAction.NONE)
    }
}
