package app.irisoptic.uimobile.player

import app.irisoptic.featurestate.PlaybackSniffFormat
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

internal class SniffCandidate(val uri: URI, val headers: Map<String, String>)

internal class ConfirmedSniffMedia(
    val uri: URI,
    val format: PlaybackSniffFormat,
    val headers: Map<String, String>,
)

private val nonMediaPath =
    Regex("""\.(html?|php|png|jpe?g|gif|webp|svg|css|js|mjs|ico|woff2?|ttf|m4s|cmfv|cmfa|ts)(?:$|[/;])""")
private val tracking =
    Regex("""(?:^|[./_-])(?:ad[sx]?|adserver|adservice|advertising|analytics|beacon|doubleclick|googlesyndication|googletagmanager|tracking|tracker|pixel|pre-?roll)(?:$|[./_-])""")
private val mediaPath = Regex("""\.(m3u8|mp4)(?:$|[/;])""")
private val byteRange = Regex("""bytes=\d+-\d*""")
private val mediaContextHeaders = listOf("Accept", "User-Agent", "Origin", "Referer")

internal fun sniffHttpUri(url: String): URI? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    return uri.takeIf {
        it.scheme?.lowercase(Locale.ROOT) in setOf("https", "http") &&
            !it.host.isNullOrBlank() && it.userInfo == null && it.fragment == null
    }
}

internal fun sniffCandidate(
    url: String,
    method: String,
    mainFrame: Boolean,
    requestHeaders: Map<String, String>,
    page: URI? = null,
    cookie: (String) -> String? = { null },
): SniffCandidate? {
    if (method != "GET" || mainFrame) return null
    val uri = sniffHttpUri(url) ?: return null
    if (uri.excludedFromProbe()) return null
    fun header(name: String) = requestHeaders.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    val destination = header("Sec-Fetch-Dest")?.lowercase(Locale.ROOT).orEmpty()
    val accepts = header("Accept").orEmpty().split(',').map { it.substringBefore(';').trim().lowercase(Locale.ROOT) }
    if (destination !in setOf("", "empty", "video") || accepts.any { it == "text/html" || it == "application/xhtml+xml" }) return null
    val mediaHint = destination == "video" || accepts.any { mediaFormat(it) != null || it == "video/*" } ||
        header("Range")?.matches(byteRange) == true || mediaPath.containsMatchIn(uri.path.lowercase(Locale.ROOT))
    if (!mediaHint) return null
    val samePage = page?.sameOrigin(uri) == true
    val context = mediaContextHeaders.mapNotNull { name ->
        val value = header(name)?.safeHeader() ?: return@mapNotNull null
        if (name == "Origin" || name == "Referer") {
            val source = sniffHttpUri(value) ?: return@mapNotNull null
            if (!uri.sameOrigin(source) || (page != null && !samePage)) return@mapNotNull null
            if (name == "Origin" && (source.query != null || source.path !in listOf("", "/"))) return@mapNotNull null
        }
        name to value
    }.toMap().toMutableMap()
    if (samePage && listOfNotNull(header("Origin"), header("Referer")).all {
            sniffHttpUri(it)?.sameOrigin(uri) == true
        }) {
        (cookie(url) ?: header("Cookie"))?.safeHeader()?.let { context["Cookie"] = it }
    }
    return SniffCandidate(uri, context)
}

private fun URI.excludedFromProbe(): Boolean {
    val path = path.orEmpty().lowercase(Locale.ROOT)
    return nonMediaPath.containsMatchIn(path) || tracking.containsMatchIn(host.lowercase(Locale.ROOT) + path)
}

private fun mediaFormat(mime: String): PlaybackSniffFormat? = when (mime) {
    "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl" -> PlaybackSniffFormat.HLS
    "video/mp4" -> PlaybackSniffFormat.MP4
    else -> null
}

private fun String.safeHeader() = takeIf {
    isNotBlank() && length <= 8192 && all { ch -> ch in ' '..'~' }
}

// Only read a bounded prefix if HEAD cannot positively identify a supported container.
private fun HttpURLConnection.probePrefix(mime: String, isActive: () -> Boolean): PlaybackSniffFormat? {
    if (mime !in setOf("", "application/octet-stream", "binary/octet-stream", "text/plain") &&
        mediaFormat(mime) == null) return null
    val prefix = ByteArray(512)
    var size = 0
    inputStream.use { input ->
        while (size < prefix.size && isActive()) {
            val read = input.read(prefix, size, prefix.size - size)
            if (read <= 0) break
            size += read
        }
    }
    if (!isActive() || size == 0) return null
    val text = String(prefix, 0, size, Charsets.UTF_8).trimStart { it == '\uFEFF' || it.isWhitespace() }
    return when {
        text.lineSequence().first().trimEnd() == "#EXTM3U" -> PlaybackSniffFormat.HLS
        mime != "text/plain" && size >= 8 && prefix[0] == 0.toByte() &&
            String(prefix, 4, 4, Charsets.US_ASCII) == "ftyp" -> PlaybackSniffFormat.MP4
        else -> null
    }
}
internal fun confirmSniffCandidate(candidate: SniffCandidate, isActive: () -> Boolean): ConfirmedSniffMedia? {
    var uri = candidate.uri
    var ranged = false
    repeat(5) {
        if (!isActive()) return null
        val connection = try {
            uri.toURL().openConnection() as HttpURLConnection
        } catch (_: IOException) {
            return null
        }
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = if (ranged) "GET" else "HEAD"
            if (ranged) connection.setRequestProperty("Range", "bytes=0-511")
            connection.useCaches = false
            connection.connectTimeout = 1_500
            connection.readTimeout = 1_500
            candidate.headers.forEach(connection::setRequestProperty)
            if (!isActive()) return null
            val status = connection.responseCode
            if (!isActive()) return null
            when (status) {
                200, 206 -> {
                    val mime = connection.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    if (!ranged && mime in setOf("", "application/octet-stream", "binary/octet-stream", "text/plain")) {
                        ranged = true
                        return@repeat
                    }
                    val format = if (ranged) connection.probePrefix(mime, isActive) else mediaFormat(mime)
                    return format?.takeIf { isActive() }?.let { ConfirmedSniffMedia(uri, it, candidate.headers) }
                }
                400, 403, 405, 501 -> if (!ranged) ranged = true else return null
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location") ?: return null
                    val next = runCatching { uri.resolve(location).toString() }.getOrNull()
                        ?.let(::sniffHttpUri) ?: return null
                    if (!candidate.uri.sameOrigin(next) || next.excludedFromProbe() || next == uri) return null
                    uri = next
                }
                else -> return null
            }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } finally {
            connection.disconnect()
        }
    }
    return null
}

private fun URI.sameOrigin(other: URI): Boolean =
    scheme.equals(other.scheme, ignoreCase = true) && host.equals(other.host, ignoreCase = true) &&
        effectivePort() == other.effectivePort()

private fun URI.effectivePort(): Int = if (port != -1) port else if (scheme.equals("https", true)) 443 else 80
