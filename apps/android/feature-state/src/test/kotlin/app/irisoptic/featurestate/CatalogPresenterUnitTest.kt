package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.obj
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogPresenterUnitTest {
    @Test fun calendarUpdatesWhileBrowseIsPending() = verifyFirstResponse(calendarFirst = true)

    @Test fun browseUpdatesWhileCalendarIsPending() = verifyFirstResponse(calendarFirst = false)

    @Test fun defaultLoadRequestsRankWithoutForceRefresh() = runTest {
        val gateway = PendingBangumiGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(gateway, backgroundScope)

        app.catalog.loadAnime()
        runCurrent()

        assertEquals(obj(), gateway.requests[CALENDAR])
        assertEquals(obj("sort" to "rank", "offset" to 0, "limit" to 20), gateway.requests[BROWSE])
    }

    @Test fun forcedLoadRefreshesBothCalendarAndRankedBrowse() = runTest {
        val gateway = PendingBangumiGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(gateway, backgroundScope)

        app.catalog.loadAnime(forceRefresh = true)
        runCurrent()

        assertEquals(obj("forceRefresh" to true), gateway.requests[CALENDAR])
        assertEquals(
            obj("sort" to "rank", "offset" to 0, "limit" to 20, "forceRefresh" to true),
            gateway.requests[BROWSE],
        )
    }

    @Test fun silentLoadSettlesWithoutReportingErrors() = runTest {
        val gateway = PendingBangumiGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(gateway, backgroundScope)
        val failure = CoreCallResult.Failure(CoreError("NETWORK_ERROR", "offline"))

        app.catalog.loadAnime(silent = true)
        runCurrent()
        assertEquals(setOf(CALENDAR, BROWSE), gateway.started)

        gateway.calendar.complete(failure)
        runCurrent()
        assertTrue(app.catalog.state.value.loadingAnime)
        assertNull(app.error.value)

        gateway.browse.complete(failure)
        runCurrent()
        assertFalse(app.catalog.state.value.loadingAnime)
        assertNull(app.error.value)
    }

    private fun verifyFirstResponse(calendarFirst: Boolean) = runTest {
        val gateway = PendingBangumiGateway(PreviewIrisCoreGateway(backgroundScope))
        val app = IrisAppContainer(gateway, backgroundScope)
        val calendar = listOf(obj("weekday" to 3))
        val anime = listOf(obj("title" to "Anime"))
        val calendarResponse = CoreCallResult.Success(obj("days" to calendar, "todayWeekday" to 3))
        val browseResponse = CoreCallResult.Success(obj("items" to anime))

        app.catalog.loadAnime()
        runCurrent()
        assertEquals(setOf(CALENDAR, BROWSE), gateway.started)
        assertTrue(app.catalog.state.value.loadingAnime)

        if (calendarFirst) gateway.calendar.complete(calendarResponse) else gateway.browse.complete(browseResponse)
        runCurrent()
        with(app.catalog.state.value) {
            assertEquals(if (calendarFirst) calendar else emptyList(), this.calendar)
            assertEquals(if (calendarFirst) 3 else 1, weekday)
            assertEquals(if (calendarFirst) emptyList() else anime, this.anime)
            assertTrue(loadingAnime)
            assertEquals(!calendarFirst, loadingCalendar)
            assertEquals(calendarFirst, loadingAnimeBrowse)
        }

        if (calendarFirst) gateway.browse.complete(browseResponse) else gateway.calendar.complete(calendarResponse)
        runCurrent()
        with(app.catalog.state.value) {
            assertEquals(calendar, this.calendar)
            assertEquals(3, weekday)
            assertEquals(anime, this.anime)
            assertFalse(loadingAnime)
            assertFalse(loadingCalendar)
            assertFalse(loadingAnimeBrowse)
        }
    }

    private class PendingBangumiGateway(private val delegate: IrisCoreGateway) : IrisCoreGateway by delegate {
        val requests = mutableMapOf<String, JsonObject>()
        val started: Set<String> get() = requests.keys
        val calendar = CompletableDeferred<CoreCallResult>()
        val browse = CompletableDeferred<CoreCallResult>()

        override suspend fun callJson(method: String, paramsJson: String): CoreCallResult {
            val response = when (method) {
                CALENDAR -> calendar
                BROWSE -> browse
                else -> return delegate.callJson(method, paramsJson)
            }
            requests[method] = Json.parseToJsonElement(paramsJson).jsonObject
            return response.await()
        }
    }

    private companion object {
        const val CALENDAR = "catalog.bangumi_calendar"
        const val BROWSE = "catalog.bangumi_browse"
    }
}
