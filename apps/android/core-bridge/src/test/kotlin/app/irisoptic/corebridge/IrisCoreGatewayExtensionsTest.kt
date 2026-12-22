package app.irisoptic.corebridge

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Test

class IrisCoreGatewayExtensionsTest {
    private val gateway = RecordingGateway()

    @Test fun torrentCacheStatusSendsEmptyPayload() = runBlocking {
        gateway.getTorrentCacheStatus()
        gateway.assertRequest("torrent.get_cache_status", "{}")
    }

    @Test fun torrentCacheLimitSendsNumericByteCount() = runBlocking {
        gateway.setTorrentCacheLimit(4_294_967_296L)
        gateway.assertRequest("torrent.set_cache_limit", """{"limitBytes":4294967296}""")
    }

    @Test fun clearTorrentCacheSendsEmptyPayload() = runBlocking {
        gateway.clearTorrentCache()
        gateway.assertRequest("torrent.clear_cache", "{}")
    }

    @Test fun previewTorrentCacheRemembersLimitAndClearsUsage() = runBlocking {
        val preview = PreviewIrisCoreGateway()
        fun status(limit: Long) = CoreCallResult.Success(obj("usageBytes" to 0, "limitBytes" to limit, "active" to false))
        try {
            assertEquals(status(2_147_483_648L), preview.getTorrentCacheStatus())
            for (limit in listOf(1_073_741_824L, 4_294_967_296L, 2_147_483_648L)) {
                assertEquals(status(limit), preview.setTorrentCacheLimit(limit))
                assertEquals(status(limit), preview.getTorrentCacheStatus())
            }
            assertEquals(CoreCallResult.Success(obj("clearedBytes" to 0, "usageBytes" to 0)), preview.clearTorrentCache())
            assertEquals(status(2_147_483_648L), preview.getTorrentCacheStatus())
        } finally {
            preview.close()
        }
    }

    @Test
    fun bangumiArtBatchSendsNumericIdsAndStillsFlag() = runBlocking {
        gateway.bangumiArtBatch(listOf(7L, 4_294_967_296L), includeEpisodeStills = true)
        gateway.assertRequest(
            "catalog.bangumi_art_batch",
            """{"subjectIds":[7,4294967296],"includeEpisodeStills":true}""",
        )

        gateway.bangumiArtBatch(emptyList())
        gateway.assertRequest("catalog.bangumi_art_batch", """{"subjectIds":[],"includeEpisodeStills":false}""")
    }

    @Test
    fun liveRecommendedSupportsDefaultAndExplicitPages() = runBlocking {
        gateway.liveRecommended()
        gateway.assertRequest("live.recommended", """{"platform":null,"page":1}""")

        gateway.liveRecommended("huya")
        gateway.assertRequest("live.recommended", """{"platform":"huya","page":1}""")

        gateway.liveRecommended("huya", page = 3)
        gateway.assertRequest("live.recommended", """{"platform":"huya","page":3}""")
    }

    @Test fun panLoginAndMaintenancePayloads() = runBlocking {
        gateway.loginPanPassword("123", "a", "p")
        gateway.assertRequest("pan.login_password", """{"panId":"123","account":"a","password":"p"}""")
        gateway.sendPanSmsCode("139", "1")
        gateway.assertRequest("pan.sms_send", """{"panId":"139","phone":"1"}""")
        gateway.sendPanSmsCode("139", "1", "t", "c")
        gateway.assertRequest("pan.sms_send", """{"panId":"139","phone":"1","captchaToken":"t","captchaCode":"c"}""")
        gateway.verifyPanSmsCode("139", "1", "2", "s", "d")
        gateway.assertRequest("pan.sms_verify", """{"panId":"139","phone":"1","code":"2","sessionId":"s","deviceId":"d"}""")
        gateway.verifyPanSmsCode("139", "1", "2")
        gateway.assertRequest("pan.sms_verify", """{"panId":"139","phone":"1","code":"2"}""")
        gateway.verifyPanAccount("139")
        gateway.assertRequest("pan.verify_account", """{"panId":"139"}""")
        gateway.cleanupPanTempCopies()
        gateway.assertRequest("pan.cleanup_temp_copies", """{"panId":null}""")
    }

    @Test fun guideAndWatchRegionPayloads() = runBlocking {
        gateway.setIptvEpgOffset("s", -12)
        gateway.assertRequest("iptv.set_epg_offset", """{"sourceId":"s","offsetHours":-12}""")
        gateway.listIptvChannelMappings("s")
        gateway.assertRequest("iptv.list_channel_mappings", """{"sourceId":"s"}""")
        gateway.setIptvChannelMapping("s", "c", "e")
        gateway.assertRequest("iptv.set_channel_mapping", """{"sourceId":"s","channelId":"c","epgChannelId":"e"}""")
        gateway.deleteIptvChannelMapping("s", "c")
        gateway.assertRequest("iptv.delete_channel_mapping", """{"sourceId":"s","channelId":"c"}""")
        gateway.setCatalogPreferences("en", "US", "PG", false, "JP")
        gateway.assertRequest("catalog.set_preferences",
            """{"language":"en","region":"US","certification":"PG","includeAdult":false,"watchRegion":"JP"}""")
    }

    private class RecordingGateway : IrisCoreGateway {
        private lateinit var request: Pair<String, String>

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            request = method to paramsJson
            return CoreCallResult.Success(JsonNull)
        }

        fun assertRequest(method: String, paramsJson: String) {
            assertEquals(method, request.first)
            assertEquals(Json.parseToJsonElement(paramsJson), Json.parseToJsonElement(request.second))
        }

        override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit) = error("Unexpected search")
        override fun subscribeEvents(onEvent: (String) -> Unit) = error("Unexpected subscription")
        override fun cancelRequest(requestId: Long) = Unit
        override fun unsubscribeEvents(subId: Long) = Unit
        override fun close() = Unit
    }
}
