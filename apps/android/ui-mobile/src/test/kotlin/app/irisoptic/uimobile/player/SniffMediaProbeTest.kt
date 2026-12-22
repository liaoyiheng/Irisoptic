package app.irisoptic.uimobile.player

import app.irisoptic.featurestate.PlaybackSniffFormat
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

object SniffMediaProbeTest {
    @JvmStatic
    fun main(args: Array<String>) = runCases()

    fun runCases(baseline: ((String, Boolean) -> Boolean)? = null) {
        val manifest = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-ENDLIST\n".toByteArray()
        val html = "<!doctype html><video src='/movie.mp4'></video><iframe src='/embed?type=video/mp4'></iframe>".toByteArray()
        val server = LoopbackServer()
        val otherOrigin = LoopbackServer()
        val methods = ConcurrentHashMap<Pair<String, String>, AtomicInteger>()
        val leakedContext = AtomicInteger()
        val escaped = AtomicInteger()
        val base = server.base
        fun endpoint(path: String, mime: String, body: ByteArray, status: Int = 200, location: String? = null) {
            server.routes[path] = { method, headers, output ->
                methods.computeIfAbsent(path to method) { AtomicInteger() }.incrementAndGet()
                val privateHeaders = setOf("cookie", "authorization", "x-private", "range")
                if (method == "HEAD" && headers.keys.any { it in privateHeaders }) leakedContext.incrementAndGet()
                val redirect = location?.let { "Location: $it\r\n" }.orEmpty()
                val response = "HTTP/1.1 $status Fixture\r\nContent-Type: $mime\r\n" +
                    "Content-Length: ${body.size}\r\nConnection: close\r\n$redirect\r\n"
                output.write(response.toByteArray(Charsets.ISO_8859_1))
                if (method != "HEAD") output.write(body)
            }
        }
        val hls = "application/vnd.apple.mpegurl"
        endpoint("/watch", "text/html", html)
        endpoint("/embed", "text/html", html)
        endpoint("/embed.mp4", "text/html", html)
        endpoint("/playlist", hls, manifest)
        endpoint("/playlist.m3u8", hls, manifest)
        endpoint("/hop", "text/plain", byteArrayOf(), 302, "/playlist")
        endpoint("/movie.mp4", "video/mp4", byteArrayOf(0, 0, 0, 16, 102, 116, 121, 112))
        endpoint("/segment.m4s", "video/iso.segment", byteArrayOf(0))
        endpoint("/hop-away", "text/plain", byteArrayOf(), 302, "${otherOrigin.base}/other")
        endpoint("/failed.mp4", "video/mp4", byteArrayOf(), 403)
        otherOrigin.routes["/other"] = { _, _, output ->
            escaped.incrementAndGet()
            output.write("HTTP/1.1 404 Fixture\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        }
        val received = AtomicInteger()
        endpoint("/partial.mp4", "video/mp4", byteArrayOf(), 206)
        fun fallback(path: String, status: Int, mime: String, body: ByteArray) {
            server.routes[path] = { method, headers, output ->
                val code = if (method == "HEAD") status else 206
                if (headers["cookie"] == "synthetic" && headers["referer"] == "$base/page?q=1" &&
                    (method == "HEAD" || headers["range"] == "bytes=0-511")) received.incrementAndGet()
                output.write(("HTTP/1.1 $code Fixture\r\nContent-Type: $mime\r\nContent-Length: ${body.size}\r\n" +
                    "Connection: close\r\n\r\n").toByteArray())
                if (method != "HEAD") output.write(body)
            }
        }
        fallback("/range.mp4", 405, "application/octet-stream", byteArrayOf(0, 0, 0, 16, 102, 116, 121, 112))
        fallback("/range.m3u8", 403, hls, manifest)
        fallback("/html.mp4", 501, "video/mp4", html)
        fallback("/json.mp4", 405, "application/json", "{}".toByteArray())
        fallback("/fragment.mp4", 405, "video/mp4", "0000moof".toByteArray())
        server.start()
        otherOrigin.start()
        try {
            fun browserGet(path: String): ByteArray {
                val connection = URI(base + path).toURL().openConnection() as HttpURLConnection
                return try {
                    connection.connectTimeout = 1_500
                    connection.readTimeout = 1_500
                    check(connection.responseCode == 200) { "Synthetic browser GET failed" }
                    connection.inputStream.use { it.readBytes() }
                } finally {
                    connection.disconnect()
                }
            }
            val getCounts = { methods.entries.filter { it.key.second == "GET" }.sumOf { it.value.get() } }
            val headCounts = { methods.entries.filter { it.key.second == "HEAD" }.sumOf { it.value.get() } }
            fun verify(case: ProbeCase) {
                val url = base + case.path
                val gets = getCounts()
                val heads = headCounts()
                val candidate = sniffCandidate(url, "GET", case.mainFrame, case.headers)
                val confirmed = candidate?.let { confirmSniffCandidate(it) { true } }
                check((candidate != null) == case.candidate && confirmed?.format == case.format) { case.label }
                check(getCounts() - gets == (if (case.path == "/failed.mp4") 1 else 0) && headCounts() - heads == case.heads) { case.label }
                case.finalPath?.let { check(confirmed?.uri?.path == it) { case.label } }
                val before = baseline?.invoke(url, case.mainFrame)?.let { " beforeMatch=$it" }.orEmpty()
                println("${case.label}$before candidate=${candidate != null} confirmed=${confirmed?.format ?: "none"} HEAD=${case.heads}")
            }
            check(browserGet("/playlist").contentEquals(browserGet("/playlist.m3u8")))
            check(browserGet("/hop").contentEquals(manifest))
            val query = "?url=%2Fplaylist.m3u8&type=video%2Fmp4"
            check(browserGet("/watch" + query).contentEquals(html))
            check(browserGet("/embed" + query).contentEquals(html))
            browserGet("/movie.mp4")
            browserGet("/segment.m4s")
            val mediaFetch = mapOf("Accept" to hls, "Sec-Fetch-Dest" to "empty")
            listOf(
                ProbeCase("HLS suffix", "/playlist.m3u8", true, PlaybackSniffFormat.HLS, 1),
                ProbeCase("HLS extensionless", "/playlist", true, PlaybackSniffFormat.HLS, 1, headers = mediaFetch),
                ProbeCase("302 to HLS", "/hop", true, PlaybackSniffFormat.HLS, 2, "/playlist", headers = mediaFetch),
                ProbeCase("MP4", "/movie.mp4", true, PlaybackSniffFormat.MP4, 1),
                ProbeCase("HTML main frame", "/watch" + query, false, null, 0, mainFrame = true),
                ProbeCase("HTML child frame", "/embed" + query, false, null, 0, headers = mapOf("Sec-Fetch-Dest" to "iframe")),
                ProbeCase("HTML media suffix", "/embed.mp4", true, null, 1),
                ProbeCase("Isolated segment", "/segment.m4s", false, null, 0, headers = mapOf("Sec-Fetch-Dest" to "video")),
                ProbeCase("Cross-origin redirect", "/hop-away", true, null, 1, headers = mediaFetch),
                ProbeCase("HTTP error with media MIME", "/failed.mp4", true, null, 1),
                ProbeCase("Generic extensionless fetch", "/playlist", false, null, 0),
            ).forEach(::verify)
            val nominated = sniffCandidate("$base/movie.mp4", "GET", false, mapOf(
                "Cookie" to "synthetic", "Authorization" to "synthetic", "X-Private" to "synthetic",
                "User-Agent" to "synthetic", "Referer" to "$base/", "Origin" to base, "Range" to "bytes=0-",
            )) ?: error("Media request not nominated")
            val heads = headCounts()
            check(confirmSniffCandidate(nominated) { false } == null && headCounts() == heads)
            val confirmed = confirmSniffCandidate(nominated) { true } ?: error("Media was not confirmed")
            check(confirmed.headers.keys == setOf("User-Agent", "Referer", "Origin"))
            check(leakedContext.get() == 0 && escaped.get() == 0)
            val referer = "$base/page?q=1"
            val page = URI(referer)
            fun scoped(path: String) = checkNotNull(sniffCandidate(base + path, "GET", false,
                mapOf("referer" to referer), page) { "synthetic" })
            check(confirmSniffCandidate(scoped("/partial.mp4")) { true }?.format == PlaybackSniffFormat.MP4)
            val range = checkNotNull(confirmSniffCandidate(scoped("/range.mp4")) { true })
            check(range.format == PlaybackSniffFormat.MP4 && range.headers["Referer"] == referer)
            check(range.headers["Cookie"] == "synthetic" && "Range" !in range.headers)
            check(confirmSniffCandidate(scoped("/range.m3u8")) { true }?.format == PlaybackSniffFormat.HLS)
            for (path in listOf("/html.mp4", "/json.mp4", "/fragment.mp4")) {
                check(confirmSniffCandidate(scoped(path)) { true } == null)
            }
            check(received.get() == 10)
            val foreign = sniffCandidate("${otherOrigin.base}/movie.mp4", "GET", false,
                mapOf("Cookie" to "synthetic", "Referer" to referer, "Origin" to base), page) { error("cross-origin") }
            check(foreign != null && foreign.headers.isEmpty() && escaped.get() == 0)
            println("Cancellation and request scope passed")
        } finally {
            server.close()
            otherOrigin.close()
        }
    }

    private class ProbeCase(
        val label: String,
        val path: String,
        val candidate: Boolean,
        val format: PlaybackSniffFormat?,
        val heads: Int,
        val finalPath: String? = null,
        val mainFrame: Boolean = false,
        val headers: Map<String, String> = emptyMap(),
    )

    private class LoopbackServer {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${socket.localPort}"
        val routes = mutableMapOf<String, (String, Map<String, String>, OutputStream) -> Unit>()
        private lateinit var worker: Thread

        fun start() {
            worker = thread(isDaemon = true, name = "sniff-loopback") {
                while (!socket.isClosed) {
                    val connection = try {
                        socket.accept()
                    } catch (error: SocketException) {
                        if (socket.isClosed) return@thread
                        error("Synthetic listener failed")
                    }
                    connection.use {
                        it.soTimeout = 1_500
                        val reader = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        val request = reader.readLine()?.split(' ') ?: return@use
                        val path = request[1].substringBefore('?')
                        val headers = generateSequence(reader::readLine).takeWhile(String::isNotEmpty)
                            .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
                        val route = routes[path] ?: error("Unexpected synthetic route")
                        route(request[0], headers, it.getOutputStream())
                    }
                }
            }
        }

        fun close() {
            socket.close()
            worker.join(2_000)
            check(!worker.isAlive) { "Synthetic listener did not close" }
        }
    }
}
