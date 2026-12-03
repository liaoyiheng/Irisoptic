package app.irisoptic.featurestate

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiMediaKey

class SearchRankingUtilsTest {

    private fun card(siteKey: String, itemId: String, title: String): FfiMediaCard =
        FfiMediaCard(
            mediaKey = FfiMediaKey(configId = "cfg", siteKey = siteKey, itemId = itemId),
            title = title,
            posterUrl = null,
            remarks = null,
            year = null,
            isFolder = false,
            backdropUrl = null,
            synopsis = null,
        )

    @Test
    fun titleRelevanceTierClassifiesAllFiveTiers() {
        assertEquals(SearchRankingUtils.TIER_EXACT, SearchRankingUtils.titleRelevanceTier("庆余年", "庆余年"))
        assertEquals(SearchRankingUtils.TIER_EXACT, SearchRankingUtils.titleRelevanceTier("庆余年 (2019)", "庆余年"))
        assertEquals(SearchRankingUtils.TIER_PREFIX, SearchRankingUtils.titleRelevanceTier("庆余年 第二季", "庆余年"))
        assertEquals(SearchRankingUtils.TIER_CONTAINS, SearchRankingUtils.titleRelevanceTier("剧场版 庆余年", "庆余年"))
        assertEquals(SearchRankingUtils.TIER_PARTIAL, SearchRankingUtils.titleRelevanceTier("流浪地球II", "流浪地球2"))
        assertEquals(SearchRankingUtils.TIER_UNRELATED, SearchRankingUtils.titleRelevanceTier("斗破苍穹", "庆余年"))
    }

    @Test
    fun queueRanksByRealTimeArrivalOrderAndDemotesUnrelatedOnlySites() {
        val groups = listOf(
            SiteSearchGroup(
                siteKey = "spam-fast",
                siteName = "垃圾采集站",
                status = SiteSearchState.Done,
                items = listOf(card("spam-fast", "1", "今日热门榜")),
                elapsedMs = 40L,
                arrivalOrder = 1,
            ),
            SiteSearchGroup(
                siteKey = "slow-second",
                siteName = "后到但单次快",
                status = SiteSearchState.Done,
                items = listOf(card("slow-second", "2", "庆余年")),
                elapsedMs = 120L,
                arrivalOrder = 3,
            ),
            SiteSearchGroup(
                siteKey = "first-hit",
                siteName = "先到站",
                status = SiteSearchState.Done,
                items = listOf(card("first-hit", "3", "庆余年")),
                elapsedMs = 850L,
                arrivalOrder = 2,
            ),
            SiteSearchGroup(
                siteKey = "loading-site",
                siteName = "请求中",
                status = SiteSearchState.Loading,
            ),
            SiteSearchGroup(
                siteKey = "empty-site",
                siteName = "空站",
                status = SiteSearchState.Empty,
                arrivalOrder = 4,
            ),
            SiteSearchGroup(
                siteKey = "error-site",
                siteName = "失败站",
                status = SiteSearchState.Error,
                arrivalOrder = 5,
            ),
        )

        val ordered = SearchRankingUtils.sortQueueGroups(groups, "庆余年")
        assertEquals(
            listOf("first-hit", "slow-second", "spam-fast", "loading-site", "empty-site", "error-site"),
            ordered.map { it.siteKey },
        )
    }

    @Test
    fun aggregatedResultsPutBestMatchFirstThenArrivalOrderAndSinkUnrelated() {
        val siteFirst = SiteSearchGroup(
            siteKey = "first",
            siteName = "先到站",
            status = SiteSearchState.Done,
            items = listOf(
                card("first", "f1", "庆余年 第二季"),
                card("first", "f2", "庆余年"),
                card("first", "f3", "无关推荐A"),
            ),
            elapsedMs = 900L,
            playCapability = SitePlayCapability.PAN,
            arrivalOrder = 1,
        )
        val siteSecond = SiteSearchGroup(
            siteKey = "second",
            siteName = "后到站",
            status = SiteSearchState.Done,
            items = listOf(
                card("second", "s1", "无关推荐B"),
                card("second", "s2", "庆余年"),
                card("second", "s3", "特别篇 庆余年"),
            ),
            elapsedMs = 110L,
            playCapability = SitePlayCapability.M3U8,
            arrivalOrder = 2,
        )

        val ranked = SearchRankingUtils.rankAggregatedResults(listOf(siteFirst, siteSecond), "庆余年")
        assertEquals(
            listOf("f2", "s2", "f1", "s3", "f3", "s1"),
            ranked.map { it.card.mediaKey.itemId },
        )
    }
}
