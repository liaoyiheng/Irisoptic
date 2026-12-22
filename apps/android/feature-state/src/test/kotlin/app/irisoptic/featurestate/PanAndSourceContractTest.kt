package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PanAndSourceContractTest {
    private val key = MediaKey("pack", "demo", "item")

    private class Gateway(
        scope: TestScope,
        val preview: IrisCoreGateway = PreviewIrisCoreGateway(scope.backgroundScope),
    ) : IrisCoreGateway by preview {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var intercept: suspend (String, JsonObject) -> CoreCallResult? = { _, _ -> null }
        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            val params = Json.parseToJsonElement(paramsJson).jsonObject
            calls += method to params
            return intercept(method, params) ?: preview.callJson(method, paramsJson)
        }

        override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
            val event = obj("siteKey" to "demo", "tier" to 4, "bestTier" to 1)
            onEvent(obj("kind" to "search_site_finished", "requestId" to 8, "event" to event).toString())
            onEvent(obj("kind" to "search_finished", "requestId" to 8).toString())
            return 8
        }
    }

    @Test fun panIdsAndPreviewCapabilitiesRoundTrip() = runTest {
        val ids = listOf("quark", "uc", "baidu", "123", "115", "139", "189", "guangya", "xunlei", "aliyun")
        val sourceIds = listOf("quark", "uc", "baidu", "p123", "p115", "p139", "p189", "guangya", "thunder", "aliyun")
        (ids + "direct").zip(sourceIds + "direct").forEach { (id, source) ->
            assertEquals(id, normalizePanId(" ${source.uppercase()} "))
            assertEquals(source, toSourcePanId(id))
            if (id.toIntOrNull() != null) assertEquals(id, normalizePanId("pan$id"))
        }
        assertEquals("139", normalizePanId("mobile"))
        assertEquals("189", normalizePanId("tianyi"))
        val settings = IrisAppContainer(Gateway(this), backgroundScope).settings
        settings.refresh()
        runCurrent()
        val capabilities = settings.state.value.panCapabilities
        assertEquals(10, capabilities.size)
        assertEquals(ids.zip(sourceIds).toMap(), capabilities.associate { it.text("panId") to it.text("sourcePanId") })
    }

    @Test fun backgroundEventReloadsAccountsAndClearsSourceCache() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        app.initialize()
        runCurrent()
        app.sourceSearch.cacheDetail("d", obj("title" to "cached"))
        core.preview.loginPanPassword("123", "a", "b")
        runCurrent()
        assertEquals("p123", app.settings.state.value.panAccounts.single().text("sourcePanId"))
        assertNull(app.sourceSearch.sourceDetailFor("d"))
    }

    @Test fun settingsLoginMaintenanceAndPreferences() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val settings = app.settings
        app.sourceSearch.cacheDetail("d", obj())
        repeat(2) { settings.loginPanPassword("p123", "u", "pass") }
        assertTrue(settings.state.value.loggingInPanPassword)
        runCurrent()
        assertEquals(1, core.calls.count { it.first == "pan.login_password" })
        assertNull(app.sourceSearch.sourceDetailFor("d"))
        assertEquals("123", settings.state.value.panAccounts.single().text("panId"))
        settings.sendPanSmsCode("mobile", "1")
        runCurrent()
        val session = settings.state.value.panSmsSession!!.text("sessionId")
        assertEquals("preview-sms", session)
        settings.verifyPanSmsCode("p139", "1", "2", session, "device")
        runCurrent()
        assertNull(settings.state.value.panSmsSession)
        assertEquals(2, settings.state.value.panAccounts.size)
        settings.verifyPanAccount("139")
        runCurrent()
        assertEquals("网盘凭据验证有效", settings.state.value.message)
        settings.cleanupPanTempCopies("p139")
        runCurrent()
        assertTrue(settings.state.value.message!!.contains("已清理"))
        assertEquals(4, core.calls.count { it.first == "pan.accounts" })
        settings.setCatalogPreferences("zh", "CN", "", false, "JP")
        runCurrent()
        assertEquals("JP", settings.state.value.catalogPreferences.text("watchRegion"))
        assertEquals(1L, app.catalog.state.value.configRevision)
        settings.refresh()
        runCurrent()
        assertEquals("JP", settings.state.value.catalogPreferences.text("watchRegion"))
    }

    @Test fun smsChallengeCanBeCancelledWithoutPublishingLateResponses() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val settings = app.settings
        val challenge = obj("sessionId" to "s", "captchaRequired" to true, "captchaImage" to "image",
            "captchaUrl" to "https://example.org/captcha", "message" to "图形验证")
        val stale = kotlinx.coroutines.CompletableDeferred<CoreCallResult>()
        core.intercept = { method, params ->
            when {
                method != "pan.sms_send" -> null
                params.text("phone") == "1" -> kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { stale.await() }
                params.text("phone") == "2" -> CoreCallResult.Success(challenge)
                else -> CoreCallResult.Failure(CoreError("SMS_REJECTED", ""))
            }
        }
        settings.sendPanSmsCode("thunder", "1")
        runCurrent()
        settings.clearPanSmsSession()
        settings.sendPanSmsCode("thunder", "2")
        runCurrent()
        stale.complete(CoreCallResult.Success(obj("message" to "old")))
        runCurrent()
        assertEquals(challenge, settings.state.value.panSmsSession)
        settings.clearPanSmsSession()
        settings.sendPanSmsCode("thunder", "3")
        runCurrent()
        assertNull(settings.state.value.panSmsSession)
        assertFalse(settings.state.value.sendingPanSms)
        assertEquals("短信验证码发送失败", app.error.value?.message)
    }

    @Test fun siteTierAndDetailPasswordRetry() = runTest {
        val core = Gateway(this)
        val source = IrisAppContainer(core, backgroundScope).sourceSearch
        val requirement = obj("action" to "detail", "message" to "请输入")
        core.intercept = { method, p ->
            when (method) {
                "source_pack.status" -> CoreCallResult.Success(obj("installed" to true,
                    "sites" to listOf(obj("siteKey" to "other", "tier" to 2))))
                "source_pack.site_detail" -> CoreCallResult.Success(
                    if (p.text("sharePassword") == "abc") obj("detail" to obj("title" to "opened"))
                    else obj("status" to "sharePasswordRequired", "sharePasswordRequirement" to requirement))
                else -> null
            }
        }
        source.search("q")
        source.openDetail(key)
        runCurrent()
        assertEquals(4, source.state.value.siteTier("demo"))
        assertEquals(2, source.state.value.siteTier("other"))
        assertNull(source.state.value.siteTier("missing"))
        assertEquals(requirement, source.state.value.sharePasswordRequirement)
        assertNull(source.state.value.detailError)
        assertFalse(core.calls.first { it.first == "source_pack.site_detail" }.second.containsKey("sharePassword"))
        source.submitSharePassword("abc")
        runCurrent()
        assertEquals("opened", source.state.value.detail!!.text("title"))
        assertNull(source.state.value.sharePasswordRequirement)
    }

    @Test fun episodePasswordAndSniffHandoffRetainSelectionAndHeaders() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val player = app.playback
        val sniff = obj("needsSniff" to true, "sniffUrl" to "https://example.org/page", "headers" to obj("X" to "a"))
        core.intercept = { method, params ->
            when (method) {
                "playback.select" -> CoreCallResult.Success(obj("state" to obj("requestId" to 1), "loadToken" to "one"))
                "source_pack.resolve_episode" -> if (params.text("sharePassword") == "ok") CoreCallResult.Success(sniff)
                    else CoreCallResult.Failure(CoreError("SHARE_PASSWORD_REQUIRED", "请输入"))
                "playback.sniff_result" -> CoreCallResult.Success(obj("outcome" to "media", "loadToken" to "one",
                    "playRequest" to obj("requestId" to 1, "engineUri" to "http://127.0.0.1/media", "formatHint" to "hls",
                        "delivery" to "loopbackProxy", "proxyTaskId" to "fixture", "engineHeaders" to obj("Referer" to "media"))))
                else -> null
            }
        }
        app.sourceSearch.cacheDetail("d", obj("mediaKey" to key.toJson()))
        app.sourceSearch.selectEpisode(obj("lineKey" to "l"), obj("episodeKey" to "e"), startPositionMs = 500)
        runCurrent()
        assertEquals("play", player.state.value.sharePasswordRequirement!!.text("action"))
        assertNull(player.state.value.error)
        player.submitSharePassword("ok")
        runCurrent()
        val request = player.state.value.sniffRequest!!
        assertEquals(sniff.text("sniffUrl"), request.pageUrl)
        assertEquals(sniff.child("headers"), request.navigationHeaders)
        assertNull(player.state.value.sharePasswordRequirement)
        assertFalse(player.state.value.target.containsKey("sharePassword"))
        player.completeSniff(request, PlaybackSniffResult.Confirmed(
            "http://127.0.0.1/stream", PlaybackSniffFormat.HLS, mapOf("Accept" to "application/vnd.apple.mpegurl")))
        runCurrent()
        assertNull(player.state.value.sniffRequest)
        val transfer = player.prepareTransfer()!!
        assertEquals("http://127.0.0.1/media", transfer.request.text("engineUri"))
        assertEquals("media", transfer.request.child("engineHeaders").text("Referer"))
        assertEquals(500L, player.state.value.engine.positionMs)
    }

    @Test fun structuredFailureAndSniffStatusAreRecoverableAndDismissible() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val failure = CoreCallResult.parse("""{"ok":false,"error":{"code":"SHARE_PASSWORD_REQUIRED",
            "message":"请输入","sharePasswordRequirement":{"action":"detail","pan":"p115"}}}""")
        core.intercept = { method, p ->
            when (method) {
                "source_pack.site_detail" -> failure
                "playback.select" -> if (p.text("sharePassword") == "ok")
                    CoreCallResult.Success(obj("status" to "needsSniff", "sniffUrl" to "https://example.org",
                        "state" to obj("requestId" to 2), "loadToken" to "two"))
                else CoreCallResult.Success(obj("status" to "sharePasswordRequired",
                    "sharePasswordRequirement" to obj("action" to "play", "episodeToken" to "e")))
                "playback.sniff_result" -> CoreCallResult.Success(obj("outcome" to "cancelled"))
                else -> null
            }
        }
        app.sourceSearch.openDetail(key)
        app.playback.select(obj("episodeKey" to "e"))
        runCurrent()
        assertEquals("p115", app.sourceSearch.state.value.sharePasswordRequirement!!.text("pan"))
        assertNull(app.error.value)
        app.sourceSearch.dismissSharePassword()
        assertNull(app.sourceSearch.state.value.sharePasswordRequirement)
        assertEquals("e", app.playback.state.value.sharePasswordRequirement!!.text("episodeToken"))
        app.playback.submitSharePassword("ok")
        runCurrent()
        val request = app.playback.state.value.sniffRequest!!
        assertEquals("https://example.org", request.pageUrl)
        app.playback.completeSniff(request, PlaybackSniffResult.Cancelled)
        app.playback.completeSniff(request, PlaybackSniffResult.Confirmed(
            "http://127.0.0.1/late", PlaybackSniffFormat.MP4, emptyMap()))
        runCurrent()
        assertNull(app.playback.prepareTransfer())
    }

    @Test fun guideOffsetAndMappingsRefreshOnlyAffectedGuide() = runTest {
        val core = Gateway(this)
        val app = IrisAppContainer(core, backgroundScope)
        val guide = app.iptv
        guide.load(false)
        runCurrent()
        val id = guide.state.value.sourceId!!
        guide.loadEpg(id, "综合", "1")
        guide.listChannelMappings(id)
        runCurrent()
        assertTrue(guide.state.value.channelMappings.getValue(id).isEmpty())
        guide.setEpgOffset(id, 13)
        guide.setEpgOffset(id, -12)
        runCurrent()
        assertEquals(2, core.calls.count { it.first == "iptv.get_epg" })
        guide.setChannelMapping(id, "1", "manual")
        runCurrent()
        assertEquals(1, core.calls.count { it.first == "iptv.set_epg_offset" })
        assertEquals(-12, guide.state.value.epgOffsetHours)
        assertEquals("manual", guide.state.value.channelMappings.getValue(id).single().text("epgChannelId"))
        assertEquals(3, core.calls.count { it.first == "iptv.get_epg" })
        guide.deleteChannelMapping(id, "1")
        guide.setChannelMapping("demo-2", "1", "other")
        runCurrent()
        assertTrue(guide.state.value.channelMappings.getValue(id).isEmpty())
        assertEquals(4, core.calls.count { it.first == "iptv.get_epg" })
    }
}
