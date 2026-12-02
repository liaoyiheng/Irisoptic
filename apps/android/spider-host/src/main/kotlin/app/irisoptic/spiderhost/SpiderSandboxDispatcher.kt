package app.irisoptic.spiderhost

import android.content.Context
import com.github.catvod.crawler.Spider
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Concurrent request dispatcher for [SpiderSandboxService].
 *
 * Uses a multi-threaded dispatch pool so slow/timed-out spiders never stall unrelated sites,
 * while synchronizing initialization only per `(jarPath, sha256, className, initExtend, siteKey)`.
 */
class SpiderSandboxDispatcher(
    private val loader: JarSpiderLoader,
    private val context: Context? = null,
    private val executor: SpiderExecutor = SpiderExecutor(),
    private val dispatchExecutor: ExecutorService = defaultDispatchExecutor(),
    private val proxyPortProvider: () -> Int = { SpiderLocalProxyServer.activePortOrDefault() },
) {
    private val loadedSpiders = ConcurrentHashMap<String, Spider>()
    private val spidersBySiteKey = ConcurrentHashMap<String, Spider>()
    private val spiderInitLocks = ConcurrentHashMap<String, Any>()

    fun findSpiderBySiteKey(siteKey: String): Spider? {
        val trimmed = siteKey.trim()
        if (trimmed.isEmpty()) return null
        return spidersBySiteKey[trimmed]
    }

    fun activeSpiders(): List<Spider> = loadedSpiders.values.toList()

    fun executeAsync(
        requestProvider: () -> SpiderSandboxRequest,
        onResult: (SpiderCallResult) -> Unit,
    ) {
        try {
            dispatchExecutor.execute {
                val result = try {
                    executeSync(requestProvider())
                } catch (t: Throwable) {
                    SpiderCallResult.failure("Sandbox execution failed: ${t.describe()}")
                }
                onResult(result)
            }
        } catch (t: Throwable) {
            onResult(SpiderCallResult.failure("Sandbox dispatch failed: ${t.describe()}"))
        }
    }

    fun executeAsync(
        request: SpiderSandboxRequest,
        onResult: (SpiderCallResult) -> Unit,
    ) = executeAsync(requestProvider = { request }, onResult = onResult)

    fun executeSync(request: SpiderSandboxRequest): SpiderCallResult {
        val effectiveSiteKey = resolveEffectiveSiteKey(request)
        val spider = getOrLoadSpider(request, effectiveSiteKey)
        val result = executor.execute(spider, request.call)
        if (!result.ok || result.payloadJson == null) {
            return result
        }
        val rewritten = SpiderLocalProxyServer.rewriteProxyUrls(
            rawJson = result.payloadJson,
            siteKey = effectiveSiteKey,
            port = proxyPortProvider(),
        )
        return SpiderCallResult.success(rewritten)
    }

    fun getOrLoadSpider(
        request: SpiderSandboxRequest,
        effectiveSiteKey: String = resolveEffectiveSiteKey(request),
    ): Spider {
        val cacheKey = buildCacheKey(request, effectiveSiteKey)
        loadedSpiders[cacheKey]?.let { existing ->
            spidersBySiteKey.putIfAbsent(effectiveSiteKey, existing)
            return existing
        }

        val lock = spiderInitLocks.computeIfAbsent(cacheKey) { Any() }
        synchronized(lock) {
            loadedSpiders[cacheKey]?.let { existing ->
                spidersBySiteKey.putIfAbsent(effectiveSiteKey, existing)
                return existing
            }
            val spider = loader.loadSpider(
                jarFile = File(request.jarPath),
                className = request.className,
                expectedSha256 = request.expectedSha256,
                context = context,
                extend = request.initExtend,
                invokeInit = true,
                siteKey = effectiveSiteKey,
            )
            loadedSpiders[cacheKey] = spider
            spidersBySiteKey[effectiveSiteKey] = spider
            return spider
        }
    }

    fun destroyAll() {
        val iterator = loadedSpiders.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            iterator.remove()
            runCatching { entry.value.destroy() }
        }
        spidersBySiteKey.clear()
        spiderInitLocks.clear()
    }

    fun shutdown() {
        destroyAll()
        executor.shutdown()
        dispatchExecutor.shutdownNow()
    }

    private fun buildCacheKey(request: SpiderSandboxRequest, effectiveSiteKey: String): String {
        return "${request.jarPath}|${request.expectedSha256.orEmpty()}|${request.className}|${request.initExtend}|$effectiveSiteKey"
    }

    private fun Throwable.describe(): String {
        val detail = message?.takeIf { it.isNotBlank() }
        val name = this::class.java.simpleName.ifBlank { this::class.java.name }
        return if (detail != null) "$name: $detail" else name
    }

    companion object {
        const val DEFAULT_DISPATCH_THREADS = 8

        fun resolveEffectiveSiteKey(request: SpiderSandboxRequest): String {
            val explicit = request.siteKey.trim()
            if (explicit.isNotEmpty()) {
                return explicit
            }
            val raw = "${request.jarPath}|${request.expectedSha256.orEmpty()}|${request.className}|${request.initExtend}"
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(StandardCharsets.UTF_8))
            val shortHex = digest.take(6).joinToString("") { "%02x".format(it) }
            return "site_$shortHex"
        }

        fun defaultDispatchExecutor(threads: Int = DEFAULT_DISPATCH_THREADS): ExecutorService {
            val counter = AtomicInteger(1)
            return Executors.newFixedThreadPool(
                threads.coerceAtLeast(1),
                ThreadFactory { runnable ->
                    Thread(runnable, "iris-spider-dispatch-${counter.getAndIncrement()}").apply {
                        isDaemon = true
                    }
                },
            )
        }
    }
}
