package app.irisoptic.spiderhost

import android.content.Context
import com.github.catvod.crawler.Spider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SpiderExecutorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val executor = SpiderExecutor()

    @After
    fun tearDown() {
        executor.shutdown()
    }

    @Test
    fun runsAllFiveCatVodActionsThroughSpiderExecutor() {
        val spider = DemoCatVodSpider()
        spider.init(null, "demo-ext")

        val home = executor.execute(
            spider,
            SpiderCallRequest(action = SpiderAction.HOME, filter = true),
        )
        assertTrue(home.ok)
        assertNull(home.error)
        assertEquals("""{"class":[{"type_id":"1","type_name":"Movie"}],"filter":true,"ext":"demo-ext"}""", home.payloadJson)

        val list = executor.execute(
            spider,
            SpiderCallRequest(
                action = SpiderAction.LIST,
                typeId = "1",
                page = "2",
                filter = true,
                extend = mapOf("year" to "2026"),
            ),
        )
        assertTrue(list.ok)
        assertEquals("""{"tid":"1","pg":"2","filter":true,"year":"2026"}""", list.payloadJson)

        val search = executor.execute(
            spider,
            SpiderCallRequest(
                action = SpiderAction.SEARCH,
                keyword = "iris",
                quick = false,
                page = "3",
            ),
        )
        assertTrue(search.ok)
        assertEquals("""{"key":"iris","quick":false,"pg":"3"}""", search.payloadJson)

        val detail = executor.execute(
            spider,
            SpiderCallRequest(
                action = SpiderAction.DETAIL,
                ids = listOf("vod-100"),
            ),
        )
        assertTrue(detail.ok)
        assertEquals("""{"ids":["vod-100"]}""", detail.payloadJson)

        val play = executor.execute(
            spider,
            SpiderCallRequest(
                action = SpiderAction.PLAY,
                flag = "hls",
                playId = "ep-01",
                vipFlags = listOf("vip1"),
            ),
        )
        assertTrue(play.ok)
        assertEquals("""{"flag":"hls","id":"ep-01","vip":["vip1"]}""", play.payloadJson)
    }

    @Test
    fun blockingSpiderTriggersTimeoutWithoutHanging() {
        val spider = BlockingSpider()
        val startMs = System.currentTimeMillis()
        val result = executor.execute(
            spider,
            SpiderCallRequest(action = SpiderAction.HOME, timeoutMs = 150L),
        )
        val elapsedMs = System.currentTimeMillis() - startMs

        assertFalse(result.ok)
        assertNull(result.payloadJson)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("timed out", ignoreCase = true))
        assertTrue("Expected fast timeout, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun throwingSpiderIsSafelyIsolated() {
        val spider = CrashingSpider()
        val result = executor.execute(
            spider,
            SpiderCallRequest(action = SpiderAction.PLAY, flag = "hls", playId = "broken"),
        )

        assertFalse(result.ok)
        assertNull(result.payloadJson)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("RuntimeException"))
        assertTrue(result.error!!.contains("boom from spider"))
    }

    @Test
    fun jarSpiderLoaderVerifiesSha256AndLoadsViaInjectedClassLoader() {
        val fakeJar = File(tempFolder.root, "demo-spider.jar").apply {
            writeText("fake-jar-bytes-for-sha256-check")
        }
        val expectedSha256 = JarSpiderLoader.computeSha256(fakeJar)
        val cacheRoot = File(tempFolder.root, "spider-cache")
        val loader = JarSpiderLoader(
            cacheRootDir = cacheRoot,
            injectedClassLoader = DemoCatVodSpider::class.java.classLoader!!,
        )

        val spider = loader.loadSpider(
            jarFile = fakeJar,
            className = DemoCatVodSpider::class.java.name,
            expectedSha256 = expectedSha256,
            context = null,
            extend = "loaded-via-loader",
            invokeInit = true,
        )

        val result = executor.executeAction(spider, "home", filter = false)
        assertTrue(result.ok)
        assertTrue(result.payloadJson!!.contains("loaded-via-loader"))
        assertTrue(File(cacheRoot, "$expectedSha256/plugin.jar").exists())

        var mismatchThrown = false
        try {
            loader.prepareIsolatedJar(fakeJar, expectedSha256 = "0".repeat(64))
        } catch (e: IllegalStateException) {
            mismatchThrown = e.message?.contains("SHA-256 mismatch") == true
        }
        assertTrue("Expected SHA-256 mismatch to fail", mismatchThrown)
    }

    class DemoCatVodSpider : Spider() {
        private var initExtend: String = ""

        override fun init(context: Context?, extend: String?) {
            initExtend = extend.orEmpty()
        }

        override fun homeContent(filter: Boolean): String =
            """{"class":[{"type_id":"1","type_name":"Movie"}],"filter":$filter,"ext":"$initExtend"}"""

        override fun categoryContent(
            tid: String?,
            pg: String?,
            filter: Boolean,
            extend: HashMap<String, String>?,
        ): String {
            val year = extend?.get("year").orEmpty()
            return """{"tid":"$tid","pg":"$pg","filter":$filter,"year":"$year"}"""
        }

        override fun searchContent(key: String?, quick: Boolean, pg: String?): String =
            """{"key":"$key","quick":$quick,"pg":"$pg"}"""

        override fun detailContent(ids: MutableList<String>?): String {
            val joined = ids.orEmpty().joinToString(",") { "\"$it\"" }
            return """{"ids":[$joined]}"""
        }

        override fun playerContent(
            flag: String?,
            id: String?,
            vipFlags: MutableList<String>?,
        ): String {
            val joined = vipFlags.orEmpty().joinToString(",") { "\"$it\"" }
            return """{"flag":"$flag","id":"$id","vip":[$joined]}"""
        }
    }

    private class BlockingSpider : Spider() {
        override fun homeContent(filter: Boolean): String {
            Thread.sleep(10_000L)
            return """{"never":"reached"}"""
        }
    }

    private class CrashingSpider : Spider() {
        override fun playerContent(
            flag: String?,
            id: String?,
            vipFlags: MutableList<String>?,
        ): String {
            throw RuntimeException("boom from spider")
        }
    }
}
