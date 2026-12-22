package app.irisoptic.uimobile.iptv

import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.obj
import app.irisoptic.featurestate.IptvState
import app.irisoptic.uimobile.live.nextLivePage
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Standalone dependency-free JVM checks for IPTV initial-load guard,
 * channel number parsing/formatting, and cross-source favorite channel resolution.
 */
object IptvLoadGuardTest {
    @JvmStatic
    fun main(args: Array<String>) {
        initialLoadGuardPreventsEmptySourceInfiniteLoop()
        channelNumberParsingAndFormatting()
        crossSourceFavoriteResolution()
        programmeFormatsRemainStableAcrossMidnight()
        channelRowPositions()
        liveAppendGuard()
        guideFavoritesAndWideRow()
        iptvCastHudOffsetAndEpgTimelineSegments()
        channelMonogramSingleLineSizing()
        println("9 IPTV and live model checks passed")
    }

    private fun channelMonogramSingleLineSizing() {
        for (width in listOf(48f, 52f, 56f, 57f, 88f)) {
            val inner = width - 4f
            for (name in listOf("七彩戏剧", "上海外语")) {
                val font = channelLogoFontDp(name, inner)
                check(font > 0f && 4 * font <= inner)
            }
        }
        check(channelLogoFontDp("卫视", 84f) == 24f)
        check(channelLogoFontDp("CCTV-1", 53f) * 4.5f <= 53f)
    }

    private fun iptvCastHudOffsetAndEpgTimelineSegments() {
        check(resolveIptvHudCastBottomPaddingDp(false) == 0f)
        check(resolveIptvHudCastBottomPaddingDp(true) == 72f)
        check(resolveEpgTimelineSegment(isFirst = true, isLast = true) == (false to false))
        check(resolveEpgTimelineSegment(isFirst = true, isLast = false) == (false to true))
        check(resolveEpgTimelineSegment(isFirst = false, isLast = false) == (true to true))
        check(resolveEpgTimelineSegment(isFirst = false, isLast = true) == (true to false))
    }

    fun guideFavoritesAndWideRow() {
        val sources = listOf(IptvSourceUi("s1", "卫视"), IptvSourceUi("s2", "地方"))
        check(guideSourceLabels(sources) == listOf("卫视", "地方", "收藏频道"))
        check(guideSourceLabels(emptyList()) == listOf("收藏频道"))
        check(guideRowColumns(879.dp) == 3)
        check(guideRowColumns(880.dp) == 4)
        check(guideRowColumns(1280.dp) == 4)
    }

    fun initialLoadGuardPreventsEmptySourceInfiniteLoop() {
        // First visit with empty sources and not currently loading -> trigger load once
        check(shouldTriggerInitialIptvLoad(hasAttempted = false, sourcesEmpty = true, loading = false))
        // After load finishes with empty sources -> must NOT trigger again (fixes Image #1 loop)
        check(!shouldTriggerInitialIptvLoad(hasAttempted = true, sourcesEmpty = true, loading = false))
        // Already loading -> must NOT trigger
        check(!shouldTriggerInitialIptvLoad(hasAttempted = false, sourcesEmpty = true, loading = true))
        // Already has sources -> must NOT trigger
        check(!shouldTriggerInitialIptvLoad(hasAttempted = false, sourcesEmpty = false, loading = false))
    }

    fun channelNumberParsingAndFormatting() {
        check(parseIptvChannelNumber(obj("number" to 1)) == 1)
        check(parseIptvChannelNumber(obj("number" to "08")) == 8)
        check(parseIptvChannelNumber(obj("tvg-chno" to "15")) == 15)
        check(parseIptvChannelNumber(obj("channel-number" to "102")) == 102)
        check(parseIptvChannelNumber(obj("number" to 0)) == null)
        check(parseIptvChannelNumber(obj("number" to "abc")) == null)

        check(formatIptvChannelNumber(1) == "01")
        check(formatIptvChannelNumber(9) == "09")
        check(formatIptvChannelNumber(10) == "10")
        check(formatIptvChannelNumber(0) == null)
        check(formatIptvChannelNumber(null) == null)

        val state = IptvState(
            sources = listOf(obj("sourceId" to "src-1", "name" to "默认源")),
            sourceId = "src-1",
            snapshots = mapOf(
                "src-1" to obj(
                    "groups" to JsonArray(
                        listOf(
                            obj(
                                "name" to "央视",
                                "channels" to JsonArray(
                                    listOf(
                                        obj("channelId" to "cctv1", "name" to "CCTV-1 综合", "number" to 1),
                                        obj("channelId" to "cctv5", "name" to "CCTV-5 体育", "tvg-chno" to "5"),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val snapshot = mapIptvGuideSnapshot(state, nowMs = 1_700_000_000_000L)
        check(snapshot.allChannels.size == 2)
        check(snapshot.allChannels[0].number == 1)
        check(snapshot.allChannels[1].number == 5)
        check(filterIptvChannels(snapshot.allChannels, query = "05", groupName = null).map { it.channelId } == listOf("cctv5"))
    }

    fun crossSourceFavoriteResolution() {
        val snapA = snapshotOf("央视", "cctv1" to "CCTV-1")
        val snapB = snapshotOf("卫视", "hunan" to "湖南卫视")
        val state = IptvState(
            sources = listOf(
                obj("sourceId" to "src-a", "name" to "源 A"),
                obj("sourceId" to "src-b", "name" to "源 B"),
            ),
            sourceId = "src-a",
            snapshots = mapOf("src-a" to snapA, "src-b" to snapB),
        )

        // 1. Favorite without explicit sourceId that exists in another loaded snapshot
        val favFromB = IptvFavoriteChannelUi(channelId = "hunan", name = "湖南卫视")
        check(resolveFavoriteChannelSourceId(favFromB, state) == "src-b")
        check(resolveFavoriteChannelGroup(favFromB, "src-b", state) == "卫视")

        // 2. Favorite with explicit sourceId whose snapshot is not yet loaded
        val stateWithoutSnapB = state.copy(snapshots = mapOf("src-a" to snapA))
        val favExplicitB = IptvFavoriteChannelUi(channelId = "hunan", name = "湖南卫视", group = "卫视", sourceId = "src-b")
        check(resolveFavoriteChannelSourceId(favExplicitB, stateWithoutSnapB) == "src-b")
        check(resolveFavoriteChannelGroup(favExplicitB, "src-b", stateWithoutSnapB) == "卫视")

        // 3. Favorite present in current active source
        val favActive = IptvFavoriteChannelUi(channelId = "cctv1", name = "CCTV-1")
        check(resolveFavoriteChannelSourceId(favActive, state) == "src-a")

        // 4. Favorite referencing a removed source falls back to snapshot match
        val favDeletedSrc = IptvFavoriteChannelUi(channelId = "hunan", name = "湖南卫视", sourceId = "src-deleted")
        check(resolveFavoriteChannelSourceId(favDeletedSrc, state) == "src-b")

        // 5. Mapper preserves sourceId on favorite items
        val mapped = mapIptvFavoriteChannels(
            listOf(obj("channelId" to "hunan", "name" to "湖南卫视", "group" to "卫视", "sourceId" to "src-b")),
        )
        check(mapped.single().sourceId == "src-b")

        // 6. Direct lookup across snapshots by channelId when route.sourceId is omitted
        check(resolveChannelSourceById("hunan", state) == "src-b")
        check(resolveChannelSourceById("cctv1", state) == "src-a")
        check(resolveChannelSourceById("missing", state) == null)
    }

    private fun programmeFormatsRemainStableAcrossMidnight() {
        val oldZone = TimeZone.getDefault()
        val oldLocale = Locale.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            Locale.setDefault(Locale.US)
            val start = 1_704_065_400_000L // 2023-12-31 23:30 UTC
            val programme = obj("title" to "跨年", "startAtMs" to start, "endAtMs" to start + 3_600_000L)
            fun readProgramme() = mapIptvEpgTimeline(obj(), listOf(programme), nowMs = start).programmes.single()
            val first = readProgramme()
            check(first.dateKey == "2023-12-31" && first.endDateKey == "2024-01-01")
            check(first.dateLabel == "12月31日" && first.timeRangeLabel == "23:30–次日 00:30")
            repeat(100) { check(readProgramme() == first) }
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+08:00"))
            check(readProgramme().timeRangeLabel == "07:30–08:30")
        } finally {
            TimeZone.setDefault(oldZone)
            Locale.setDefault(oldLocale)
        }
    }

    private fun channelRowPositions() {
        check(channelRowPosition(0, 1) == ChannelRowPosition.Single)
        check(channelRowPosition(0, 3) == ChannelRowPosition.First)
        check(channelRowPosition(1, 3) == ChannelRowPosition.Middle)
        check(channelRowPosition(2, 3) == ChannelRowPosition.Last)
    }

    private fun liveAppendGuard() {
        check(nextLivePage(1, loadingMore = false) == 2)
        check(nextLivePage(8, loadingMore = false) == 9)
        check(nextLivePage(2, loadingMore = true) == null)
        check(nextLivePage(2, loadingMore = false, loadingRooms = true) == null)
        check(nextLivePage(Int.MAX_VALUE, loadingMore = false) == null)
    }

    private fun snapshotOf(groupName: String, vararg channels: Pair<String, String>): JsonObject = obj(
        "groups" to JsonArray(
            listOf(
                obj(
                    "name" to groupName,
                    "channels" to JsonArray(
                        channels.map { (id, name) -> obj("channelId" to id, "name" to name) },
                    ),
                ),
            ),
        ),
    )
}
