package app.irisoptic.spiderhost

import com.github.catvod.Proxy
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderDebug
import fi.iki.elonen.NanoHTTPD
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Localhost HTTP proxy server running inside the `:spider` process for CatVod spiders
 * that emit `proxy://` or `http://127.0.0.1:<port>/proxy` playback/resource URLs.
 */
class SpiderLocalProxyServer(
    private val spiderLookup: (siteKey: String) -> Spider? = { null },
    private val fallbackSpiders: () -> List<Spider> = { emptyList() },
    private val jarProxyFallback: (params: MutableMap<String, String>, siteKey: String) -> Array<Any?>? = { _, _ -> null },
    private val onPortBound: (port: Int) -> Unit = {},
) {

    @Volatile
    private var httpd: ProxyNanoHttpd? = null

    @Volatile
    var listeningPort: Int = 0
        private set

    val isRunning: Boolean
        get() = httpd?.isAlive == true && listeningPort > 0

    @Synchronized
    fun start(
        preferredPort: Int = DEFAULT_PORT,
        maxPort: Int = MAX_PORT,
    ): Int {
        if (isRunning) {
            return listeningPort
        }

        val candidates = if (preferredPort <= 0) {
            listOf(0)
        } else {
            (preferredPort..maxOf(preferredPort, maxPort)).toList()
        }

        var lastError: IOException? = null
        for (candidatePort in candidates) {
            val server = ProxyNanoHttpd(candidatePort)
            try {
                server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
                val actualPort = server.listeningPort
                httpd = server
                listeningPort = actualPort
                activePort = actualPort
                Proxy.set(actualPort)
                onPortBound(actualPort)
                return actualPort
            } catch (e: IOException) {
                lastError = e
                runCatching { server.stop() }
            }
        }

        throw IllegalStateException(
            "Failed to bind SpiderLocalProxyServer on 127.0.0.1 in range ${candidates.first()}..${candidates.last()}",
            lastError,
        )
    }

    @Synchronized
    fun stop() {
        val currentPort = listeningPort
        val server = httpd
        httpd = null
        listeningPort = 0
        if (activePort == currentPort) {
            activePort = 0
        }
        runCatching { server?.stop() }
    }

    fun rewriteProxyUrls(rawJson: String, siteKey: String = ""): String {
        val port = if (listeningPort > 0) listeningPort else activePortOrDefault()
        return Companion.rewriteProxyUrls(rawJson = rawJson, siteKey = siteKey, port = port)
    }

    internal fun handleHttpSession(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val rawUri = session.uri.orEmpty().trim()
        val path = rawUri.substringBefore('?')

        if (session.method == NanoHTTPD.Method.POST || session.method == NanoHTTPD.Method.PUT) {
            runCatching { session.parseBody(HashMap()) }
        }

        val queryParms = LinkedHashMap<String, String>()
        session.parameters?.forEach { (key, values) ->
            if (!key.isNullOrBlank() && !values.isNullOrEmpty()) {
                queryParms[key] = values[0]
            }
        }
        val isProxyRequest = path == "/proxy" ||
            (path == "/" && (queryParms.containsKey("do") || queryParms.containsKey("go")))
        if (!isProxyRequest) {
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.NOT_FOUND,
                NanoHTTPD.MIME_PLAINTEXT,
                "404",
            )
        }

        val mergedParams = LinkedHashMap<String, String>()
        session.headers?.forEach { (key, value) ->
            if (!key.isNullOrBlank() && value != null) {
                mergedParams[key] = value
            }
        }
        mergedParams.putAll(queryParms)

        val result = resolveProxyResult(mergedParams)
        return toNanoResponse(result)
    }

    private fun resolveProxyResult(params: MutableMap<String, String>): Array<Any?>? {
        val siteKey = params["siteKey"]?.trim().orEmpty()
        if (siteKey.isNotEmpty()) {
            val spider = spiderLookup(siteKey)
            if (spider != null) {
                val spiderResult = invokeSpiderProxy(spider, params)
                if (spiderResult != null) {
                    return spiderResult
                }
            }
        }

        val jarResult = try {
            jarProxyFallback(params, siteKey)
        } catch (t: Throwable) {
            SpiderDebug.log(t)
            null
        }
        if (jarResult != null) {
            return jarResult
        }

        if (siteKey.isEmpty()) {
            for (spider in fallbackSpiders()) {
                val spiderResult = invokeSpiderProxy(spider, params)
                if (spiderResult != null) {
                    return spiderResult
                }
            }
        }
        return null
    }

    private fun invokeSpiderProxy(spider: Spider, params: MutableMap<String, String>): Array<Any?>? {
        return try {
            spider.proxyLocal(params) ?: spider.proxy(params)
        } catch (t: Throwable) {
            SpiderDebug.log(t)
            null
        }
    }

    private fun toNanoResponse(rs: Array<Any?>?): NanoHTTPD.Response {
        if (rs == null || rs.isEmpty()) {
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.INTERNAL_ERROR,
                NanoHTTPD.MIME_PLAINTEXT,
                "500",
            )
        }
        val first = rs[0]
        if (first is NanoHTTPD.Response) {
            return first
        }
        if (rs.size < 3) {
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.INTERNAL_ERROR,
                NanoHTTPD.MIME_PLAINTEXT,
                "500",
            )
        }

        return try {
            val statusCode = (first as? Number)?.toInt()
                ?: return NanoHTTPD.newFixedLengthResponse(
                    NanoHTTPD.Response.Status.INTERNAL_ERROR,
                    NanoHTTPD.MIME_PLAINTEXT,
                    "500",
                )
            val mime = (rs[1] as? String)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            val stream = rs[2] as? InputStream
            val extraHeaders = extractHeaders(rs.getOrNull(3))

            val status = resolveStatus(statusCode)
            val contentLength = extraHeaders.entries
                .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
                ?.value
                ?.toLongOrNull()

            val response = when {
                stream == null -> NanoHTTPD.newFixedLengthResponse(status, mime, "")
                contentLength != null && contentLength >= 0L ->
                    NanoHTTPD.newFixedLengthResponse(status, mime, stream, contentLength)
                else -> NanoHTTPD.newChunkedResponse(status, mime, stream)
            }

            extraHeaders.forEach { (key, value) ->
                if (!key.equals("Content-Length", ignoreCase = true)) {
                    response.addHeader(key, value)
                }
            }
            response
        } catch (t: Throwable) {
            SpiderDebug.log(t)
            NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.INTERNAL_ERROR,
                NanoHTTPD.MIME_PLAINTEXT,
                "500",
            )
        }
    }

    private fun extractHeaders(raw: Any?): Map<String, String> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        if (map.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(map.size)
        for ((k, v) in map) {
            if (k != null && v != null) {
                result[k.toString()] = v.toString()
            }
        }
        return result
    }

    private fun resolveStatus(code: Int): NanoHTTPD.Response.IStatus {
        return NanoHTTPD.Response.Status.lookup(code) ?: object : NanoHTTPD.Response.IStatus {
            override fun getDescription(): String = code.toString()
            override fun getRequestStatus(): Int = code
        }
    }

    private inner class ProxyNanoHttpd(port: Int) : NanoHTTPD("127.0.0.1", port) {
        override fun serve(session: IHTTPSession): Response = handleHttpSession(session)
    }

    companion object {
        const val DEFAULT_PORT = Proxy.DEFAULT_PORT
        const val MAX_PORT = 9998

        @Volatile
        private var activePort: Int = 0

        private val PROXY_URL_REGEX = Regex(
            """(?:proxy:(?:\\/|/){2}|http:(?:\\/|/){2}127\.0\.0\.1:(?:-?\d+)(?:\\/|/)proxy(?=$|[\s"'#$\\<>?&/]))((?:\\/|[^"'\s#$\\<>])*)"""
        )
        private val EXISTING_SITE_KEY_REGEX = Regex("""(?:^|&)siteKey=""")

        fun activePortOrDefault(): Int {
            val current = activePort
            return if (current > 0) current else Proxy.getPort()
        }

        @JvmOverloads
        fun rewriteProxyUrls(
            rawJson: String,
            siteKey: String,
            port: Int = activePortOrDefault(),
        ): String {
            if (rawJson.isEmpty()) return rawJson
            if (!rawJson.contains("proxy") && !rawJson.contains("127.0.0.1")) {
                return rawJson
            }

            val resolvedPort = if (port > 0) port else Proxy.DEFAULT_PORT
            val trimmedSiteKey = siteKey.trim()
            val encodedSiteKey = if (trimmedSiteKey.isNotEmpty()) {
                URLEncoder.encode(trimmedSiteKey, StandardCharsets.UTF_8.name())
            } else {
                ""
            }
            val baseProxyUrl = "http://127.0.0.1:$resolvedPort/proxy"

            return PROXY_URL_REGEX.replace(rawJson) { match ->
                var suffix = match.groupValues[1]
                if (suffix.startsWith("\\/")) {
                    suffix = suffix.substring(2)
                } else if (suffix.startsWith("/")) {
                    suffix = suffix.substring(1)
                }

                val rawQuery = when {
                    suffix.startsWith("?") -> suffix.substring(1)
                    else -> suffix
                }

                val hasSiteKey = EXISTING_SITE_KEY_REGEX.containsMatchIn(rawQuery)
                val finalQuery = buildString {
                    append(rawQuery)
                    if (encodedSiteKey.isNotEmpty() && !hasSiteKey) {
                        if (isNotEmpty() && !endsWith('&')) {
                            append('&')
                        }
                        append("siteKey=")
                        append(encodedSiteKey)
                    }
                }

                if (finalQuery.isEmpty()) {
                    baseProxyUrl
                } else {
                    "$baseProxyUrl?$finalQuery"
                }
            }
        }
    }
}
