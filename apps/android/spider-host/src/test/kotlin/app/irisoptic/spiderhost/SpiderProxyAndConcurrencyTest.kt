package app.irisoptic.spiderhost

import android.content.Context
import com.github.catvod.Proxy
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.net.OkHttp
import fi.iki.elonen.NanoHTTPD
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SpiderProxyAndConcurrencyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val activeServers = mutableListOf<SpiderLocalProxyServer>()

    @After
    fun tearDown() {
        activeServers.forEach { runCatching { it.stop() } }
        activeServers.clear()
        Proxy.set(Proxy.DEFAULT_PORT)
    }

    @Test
    fun proxyRegistryAndRewriteProxyUrlsNormalizeAllFormats() {
        Proxy.set(9983)
        assertEquals(9983, Proxy.getPort())
        assertEquals("http://127.0.0.1:9983/proxy", Proxy.getUrl())
        assertEquals("http://127.0.0.1:9983/proxy", Proxy.getUrl(true))
        assertEquals("http://127.0.0.1:9983/proxy", Proxy.getProxyUrl())

        val input = """
            {
              "url": "proxy://do=ali&type=m3u8&id=1",
              "alt": "proxy://?do=quark&id=2",
              "legacy": "http://127.0.0.1:9978/proxy?do=uc&id=3",
              "neg": "http://127.0.0.1:-1/proxy?do=pan&id=4",
              "escaped": "http:\/\/127.0.0.1:9978\/proxy?do=115",
              "bare": "http://127.0.0.1:9978/proxy",
              "keepSiteKey": "proxy://do=ali&siteKey=already_set&id=5",
              "vod_play_url": "第1集${'$'}proxy://do=a&ep=1#第2集${'$'}http://127.0.0.1:-1/proxy?do=a&ep=2",
              "untouched": "http://127.0.0.1:9978/proxyM3u8?url=https://cdn.example/a.m3u8"
            }
        """.trimIndent()

        val rewritten = SpiderLocalProxyServer.rewriteProxyUrls(
            rawJson = input,
            siteKey = "wogg_4k",
            port = 9983,
        )

        assertTrue(rewritten.contains("\"url\": \"http://127.0.0.1:9983/proxy?do=ali&type=m3u8&id=1&siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"alt\": \"http://127.0.0.1:9983/proxy?do=quark&id=2&siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"legacy\": \"http://127.0.0.1:9983/proxy?do=uc&id=3&siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"neg\": \"http://127.0.0.1:9983/proxy?do=pan&id=4&siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"escaped\": \"http://127.0.0.1:9983/proxy?do=115&siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"bare\": \"http://127.0.0.1:9983/proxy?siteKey=wogg_4k\""))
        assertTrue(rewritten.contains("\"keepSiteKey\": \"http://127.0.0.1:9983/proxy?do=ali&siteKey=already_set&id=5\""))
        assertTrue(
            rewritten.contains(
                "第1集\$http://127.0.0.1:9983/proxy?do=a&ep=1&siteKey=wogg_4k#第2集\$http://127.0.0.1:9983/proxy?do=a&ep=2&siteKey=wogg_4k",
            ),
        )
        assertTrue(rewritten.contains("\"untouched\": \"http://127.0.0.1:9978/proxyM3u8?url=https://cdn.example/a.m3u8\""))
    }

    @Test
    fun proxyServerIncrementsPortWhenOccupiedAndRoutesBySiteKeyAndJarFallback() {
        val siteASpider = ProxyTestSpider(
            tag = "siteA",
            useProxyLocal = true,
        )
        val siteBSpider = ProxyTestSpider(
            tag = "siteB",
            useProxyLocal = false,
            returnDirectNanoResponse = true,
        )
        val spiders = mapOf("siteA" to siteASpider, "siteB" to siteBSpider)
        val jarFallbackCalls = AtomicInteger(0)

        ServerSocket(0).use { occupiedSocket ->
            val occupiedPort = occupiedSocket.localPort
            val server = SpiderLocalProxyServer(
                spiderLookup = { key -> spiders[key] },
                fallbackSpiders = { spiders.values.toList() },
                jarProxyFallback = { params, _ ->
                    if (params["do"] == "jarFallback") {
                        jarFallbackCalls.incrementAndGet()
                        val bytes = "from-jar-proxy".toByteArray(StandardCharsets.UTF_8)
                        arrayOf(
                            200,
                            "text/plain",
                            ByteArrayInputStream(bytes),
                            mapOf("Content-Length" to bytes.size.toString(), "X-Source" to "jar"),
                        )
                    } else {
                        null
                    }
                },
            )
            activeServers.add(server)
            val boundPort = server.start(preferredPort = occupiedPort, maxPort = occupiedPort + 10)
            assertTrue("Expected fallback port > $occupiedPort, got $boundPort", boundPort > occupiedPort)
            assertEquals(boundPort, Proxy.getPort())
            assertEquals("http://127.0.0.1:$boundPort/proxy", Proxy.getUrl())

            // 1. Route to siteA.proxyLocal with merged HTTP headers
            val connA = (URL("http://127.0.0.1:$boundPort/proxy?do=ali&id=ep1&siteKey=siteA").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=0-9")
                setRequestProperty("X-Custom-Token", "secret-42")
            }
            assertEquals(206, connA.responseCode)
            assertEquals("bytes 0-9/100", connA.getHeaderField("Content-Range"))
            assertEquals("siteA", connA.getHeaderField("X-Handler"))
            val bodyA = connA.inputStream.bufferedReader().use { it.readText() }
            assertTrue(bodyA.contains("tag=siteA"))
            assertTrue(bodyA.contains("range=bytes=0-9"))
            assertTrue(bodyA.contains("token=secret-42"))
            connA.disconnect()

            // 2. Route to siteB.proxy returning Object[]{NanoHTTPD.Response} via "/" + ?do=
            val connB = (URL("http://127.0.0.1:$boundPort/?do=direct&siteKey=siteB").openConnection() as HttpURLConnection)
            assertEquals(200, connB.responseCode)
            val bodyB = connB.inputStream.bufferedReader().use { it.readText() }
            assertEquals("nano-direct-siteB", bodyB)
            connB.disconnect()

            // 3. Fallback to JAR com.github.catvod.spider.Proxy.proxy(Map) when spider returns null
            val connJar = (URL("http://127.0.0.1:$boundPort/proxy?do=jarFallback&siteKey=siteA").openConnection() as HttpURLConnection)
            assertEquals(200, connJar.responseCode)
            assertEquals("jar", connJar.getHeaderField("X-Source"))
            assertEquals("from-jar-proxy", connJar.inputStream.bufferedReader().use { it.readText() })
            assertEquals(1, jarFallbackCalls.get())
            connJar.disconnect()

            // 4. Unknown path without do=/go= returns 404
            val conn404 = (URL("http://127.0.0.1:$boundPort/unknown").openConnection() as HttpURLConnection)
            assertEquals(404, conn404.responseCode)
            conn404.disconnect()

            // 5. Verify OkHttp host facade can call the localhost server directly
            val fetched = OkHttp.string("http://127.0.0.1:$boundPort/?do=direct&siteKey=siteB")
            assertEquals("nano-direct-siteB", fetched)
        }
    }

    @Test
    fun concurrentDispatcherDoesNotBlockFastSitesBehindSlowSiteAndRewritesUrls() {
        val jarFile = File(tempFolder.root, "multi-site.jar").apply {
            writeText("mock-multi-site-jar")
        }
        val customClassLoader = object : ClassLoader(SlowOrFastSpider::class.java.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == "com.github.catvod.spider.SlowOrFast") {
                    return SlowOrFastSpider::class.java
                }
                return super.loadClass(name, resolve)
            }
        }
        val loader = JarSpiderLoader(
            cacheRootDir = File(tempFolder.root, "concurrent-cache"),
            injectedClassLoader = customClassLoader,
        )
        loader.updateProxyPort(9987)

        val dispatcher = SpiderSandboxDispatcher(
            loader = loader,
            context = null,
            proxyPortProvider = { 9987 },
        )

        try {
            val fastCount = 6
            val fastDoneLatch = CountDownLatch(fastCount)
            val allDoneLatch = CountDownLatch(fastCount + 1)
            val results = ConcurrentHashMap<String, SpiderCallResult>()
            val completionTimes = ConcurrentHashMap<String, Long>()

            // Launch 1 slow site (1200ms) first
            dispatcher.executeAsync(
                SpiderSandboxRequest(
                    requestId = 100L,
                    jarPath = jarFile.absolutePath,
                    className = "csp_SlowOrFast",
                    initExtend = "slow:1200",
                    siteKey = "slow_site",
                    call = SpiderCallRequest(
                        action = SpiderAction.SEARCH,
                        keyword = "matrix",
                        timeoutMs = 5_000L,
                    ),
                ),
            ) { res ->
                results["slow_site"] = res
                completionTimes["slow_site"] = System.nanoTime()
                allDoneLatch.countDown()
            }

            // Launch 6 fast sites right after; none should wait for slow_site
            val startNanos = System.nanoTime()
            for (i in 1..fastCount) {
                val siteKey = "fast_$i"
                dispatcher.executeAsync(
                    SpiderSandboxRequest(
                        requestId = i.toLong(),
                        jarPath = jarFile.absolutePath,
                        className = "csp_SlowOrFast",
                        initExtend = "fast:$i",
                        siteKey = siteKey,
                        call = SpiderCallRequest(
                            action = SpiderAction.PLAY,
                            flag = "4k",
                            playId = "vid-$i",
                            timeoutMs = 5_000L,
                        ),
                    ),
                ) { res ->
                    results[siteKey] = res
                    completionTimes[siteKey] = System.nanoTime()
                    fastDoneLatch.countDown()
                    allDoneLatch.countDown()
                }
            }

            assertTrue(
                "Fast sites should finish concurrently without waiting for slow site",
                fastDoneLatch.await(800, TimeUnit.MILLISECONDS),
            )
            val fastElapsedMs = TimeUnit.NANOSECONDS.toMillis(
                (1..fastCount).maxOf { completionTimes["fast_$it"]!! } - startNanos,
            )
            assertTrue("Expected fast sites < 800ms, took ${fastElapsedMs}ms", fastElapsedMs < 800L)

            assertTrue(allDoneLatch.await(5, TimeUnit.SECONDS))
            assertTrue(
                "slow_site failed: ${results["slow_site"]}",
                results["slow_site"]?.ok == true,
            )
            for (i in 1..fastCount) {
                val key = "fast_$i"
                val res = results[key]
                assertNotNull(res)
                assertTrue(res!!.ok)
                assertEquals(
                    """{"url":"http://127.0.0.1:9987/proxy?do=pan&id=vid-$i&siteKey=$key"}""",
                    res.payloadJson,
                )
            }
        } finally {
            dispatcher.shutdown()
        }
    }

    @Test
    fun jarSpiderLoaderExtractsAbiNativeLibsAndInjectsSiteKeyAndSpiderApi() {
        val jarWithLibs = File(tempFolder.root, "native-spider.jar")
        ZipOutputStream(FileOutputStream(jarWithLibs)).use { zip ->
            zip.putNextEntry(ZipEntry("lib/armeabi-v7a/libcore.so"))
            zip.write("v7a-so".toByteArray())
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("lib/arm64-v8a/libcore.so"))
            zip.write("arm64-so".toByteArray())
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("assets/libhelper.so"))
            zip.write("asset-so".toByteArray())
            zip.closeEntry()
        }

        val cacheDir = File(tempFolder.root, "native-cache")
        val loader = JarSpiderLoader(
            cacheRootDir = cacheDir,
            classLoaderFactory = { _, _, _ -> SlowOrFastSpider::class.java.classLoader!! },
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        )
        loader.updateProxyPort(9991)

        val isolated = loader.prepareIsolatedJar(jarWithLibs)
        val coreSo = File(isolated.nativeLibDir, "libcore.so")
        val helperSo = File(isolated.nativeLibDir, "libhelper.so")
        assertTrue(coreSo.exists())
        assertTrue(helperSo.exists())
        assertEquals("arm64-so", coreSo.readText())
        assertEquals("asset-so", helperSo.readText())

        val spider = loader.loadSpiderFromClassLoader(
            className = SlowOrFastSpider::class.java.name,
            classLoader = SlowOrFastSpider::class.java.classLoader!!,
            context = null,
            extend = "fast:api",
            invokeInit = true,
            siteKey = "huajuan_4k",
        )
        assertEquals("huajuan_4k", spider.siteKey)
        assertNotNull(spider.api)
        assertEquals("9991", spider.api.port)
        assertEquals("http://127.0.0.1:9991/", spider.api.getAddress(true))
    }

    @Test
    fun spiderInitDeduplicatesConcurrentInitializationForSameSite() {
        val jarFile = File(tempFolder.root, "dedup-init.jar").apply {
            writeText("mock-dedup-jar")
        }
        CountingInitSpider.initCount.set(0)
        val loader = JarSpiderLoader(
            cacheRootDir = File(tempFolder.root, "dedup-cache"),
            injectedClassLoader = CountingInitSpider::class.java.classLoader!!,
        )
        val dispatcher = SpiderSandboxDispatcher(loader = loader)
        try {
            val workers = 8
            val startGate = CountDownLatch(1)
            val doneLatch = CountDownLatch(workers)
            val results = ConcurrentHashMap<Int, SpiderCallResult>()

            for (i in 0 until workers) {
                dispatcher.executeAsync(
                    SpiderSandboxRequest(
                        requestId = i.toLong(),
                        jarPath = jarFile.absolutePath,
                        className = CountingInitSpider::class.java.name,
                        initExtend = "shared-ext",
                        siteKey = "same_site",
                        call = SpiderCallRequest(action = SpiderAction.HOME),
                    ),
                ) { res ->
                    results[i] = res
                    doneLatch.countDown()
                }
            }
            startGate.countDown()
            assertTrue(doneLatch.await(5, TimeUnit.SECONDS))
            assertEquals(1, CountingInitSpider.initCount.get())
            assertFalse(results.values.any { !it.ok })
        } finally {
            dispatcher.shutdown()
        }
    }

    private class ProxyTestSpider(
        private val tag: String,
        private val useProxyLocal: Boolean,
        private val returnDirectNanoResponse: Boolean = false,
    ) : Spider() {
        override fun proxyLocal(params: MutableMap<String, String>?): Array<Any>? {
            if (!useProxyLocal || params?.get("do") == "jarFallback") return null
            val range = params?.get("range").orEmpty()
            val token = params?.get("x-custom-token").orEmpty()
            val body = "tag=$tag;range=$range;token=$token".toByteArray(StandardCharsets.UTF_8)
            return arrayOf(
                206,
                "text/plain",
                ByteArrayInputStream(body),
                mapOf(
                    "Content-Length" to body.size.toString(),
                    "Content-Range" to "bytes 0-9/100",
                    "X-Handler" to tag,
                ),
            )
        }

        override fun proxy(params: MutableMap<String, String>?): Array<Any>? {
            if (returnDirectNanoResponse) {
                return arrayOf(
                    NanoHTTPD.newFixedLengthResponse(
                        NanoHTTPD.Response.Status.OK,
                        "text/plain",
                        "nano-direct-$tag",
                    ),
                )
            }
            return super.proxy(params)
        }
    }

    class SlowOrFastSpider : Spider() {
        private var ext: String = ""

        override fun init(context: Context?, extend: String?) {
            ext = extend.orEmpty()
        }

        override fun searchContent(key: String?, quick: Boolean, pg: String?): String {
            if (ext.startsWith("slow:")) {
                val delayMs = ext.substringAfter("slow:").toLongOrNull() ?: 1000L
                Thread.sleep(delayMs)
            }
            return """{"list":[{"vod_id":"1","vod_name":"$key","site":"$siteKey"}]}"""
        }

        override fun playerContent(flag: String?, id: String?, vipFlags: MutableList<String>?): String {
            return """{"url":"proxy://do=pan&id=$id"}"""
        }
    }

    class CountingInitSpider : Spider() {
        override fun init(context: Context?, extend: String?) {
            Thread.sleep(60L)
            initCount.incrementAndGet()
        }

        override fun homeContent(filter: Boolean): String = """{"site":"$siteKey"}"""

        companion object {
            val initCount = AtomicInteger(0)
        }
    }
}
