package app.irisoptic.spiderhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpiderJsonProtocolTest {

    @Test
    fun parsesAllFiveActionsFromRustAdapterPayloads() {
        val home = SpiderJsonProtocol.parseRequest(
            action = "home",
            paramsJson = """{"filter":true}""",
            timeoutMs = 12_000L,
        ).getOrThrow()
        assertEquals(SpiderAction.HOME, home.action)
        assertTrue(home.filter)
        assertEquals(12_000L, home.timeoutMs)

        val list = SpiderJsonProtocol.parseRequest(
            action = "list",
            paramsJson = """{"tid":"movie-1","pg":"2","filter":true,"extend":{"year":"2026","area":"中国大陆"}}""",
        ).getOrThrow()
        assertEquals(SpiderAction.LIST, list.action)
        assertEquals("movie-1", list.typeId)
        assertEquals("2", list.page)
        assertTrue(list.filter)
        assertEquals(mapOf("year" to "2026", "area" to "中国大陆"), list.extend)
        assertEquals(SpiderCallRequest.DEFAULT_TIMEOUT_MS, list.timeoutMs)

        val search = SpiderJsonProtocol.parseRequest(
            action = "search",
            paramsJson = """{"key":"流浪地球","quick":false,"pg":"3"}""",
        ).getOrThrow()
        assertEquals(SpiderAction.SEARCH, search.action)
        assertEquals("流浪地球", search.keyword)
        assertFalse(search.quick)
        assertEquals("3", search.page)

        val detail = SpiderJsonProtocol.parseRequest(
            action = "detail",
            paramsJson = """{"ids":["vod-100","vod-200"]}""",
        ).getOrThrow()
        assertEquals(SpiderAction.DETAIL, detail.action)
        assertEquals(listOf("vod-100", "vod-200"), detail.ids)

        val play = SpiderJsonProtocol.parseRequest(
            action = "play",
            paramsJson = """{"flag":"hls","id":"ep-01","vipFlags":["iqiyi","youku"]}""",
        ).getOrThrow()
        assertEquals(SpiderAction.PLAY, play.action)
        assertEquals("hls", play.flag)
        assertEquals("ep-01", play.playId)
        assertEquals(listOf("iqiyi", "youku"), play.vipFlags)
    }

    @Test
    fun handlesEscapesUnicodeNumbersAndDefaults() {
        val search = SpiderJsonProtocol.parseRequest(
            action = " SEARCH ",
            paramsJson = """{"key":"a\"b\\c\nd\u4E2D\u6587","quick":true,"pg":5}""",
        ).getOrThrow()
        assertEquals(SpiderAction.SEARCH, search.action)
        assertEquals("a\"b\\c\nd中文", search.keyword)
        assertTrue(search.quick)
        assertEquals("5", search.page)

        val listDefaults = SpiderJsonProtocol.parseRequest(
            action = "list",
            paramsJson = "{}",
        ).getOrThrow()
        assertEquals("", listDefaults.typeId)
        assertEquals("1", listDefaults.page)
        assertFalse(listDefaults.filter)
        assertTrue(listDefaults.extend.isEmpty())

        val blankHome = SpiderJsonProtocol.parseRequest(
            action = "home",
            paramsJson = "   ",
        ).getOrThrow()
        assertEquals(SpiderAction.HOME, blankHome.action)
        assertFalse(blankHome.filter)

        val numericList = SpiderJsonProtocol.parseRequest(
            action = "list",
            paramsJson = """{"tid":42,"pg":3,"extend":{"year":2026}}""",
        ).getOrThrow()
        assertEquals("42", numericList.typeId)
        assertEquals("3", numericList.page)
        assertEquals(mapOf("year" to "2026"), numericList.extend)
    }

    @Test
    fun rejectsUnsupportedActionAndInvalidJson() {
        val unknownAction = SpiderJsonProtocol.parseRequest("unknown", "{}")
        assertTrue(unknownAction.isFailure)
        assertTrue(unknownAction.exceptionOrNull()?.message?.contains("Unsupported spider action") == true)

        val blankAction = SpiderJsonProtocol.parseRequest("  ", "{}")
        assertTrue(blankAction.isFailure)

        val malformedJson = SpiderJsonProtocol.parseRequest("home", """{"filter":""")
        assertTrue(malformedJson.isFailure)

        val nonObjectRoot = SpiderJsonProtocol.parseRequest("detail", """["vod-1"]""")
        assertTrue(nonObjectRoot.isFailure)
    }
}
