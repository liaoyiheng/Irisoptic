package app.irisoptic.featurestate

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import uniffi.iris_ffi.FfiPlayerErrorKind

internal const val SETTING_PLAYBACK_PREFS = "iris_playback_prefs_v1"
internal const val SETTING_CUSTOM_LIVES = "iris_custom_lives_v1"
internal const val SETTING_SEARCH_HISTORY = "iris_search_history_v1"
internal const val SETTING_USER_MOUNTS = "iris_mounts_v1"
internal const val SETTING_CONFIG_LIVES_PREFIX = "iris_config_lives_v1::"

data class IrisPlaybackPrefs(
    val engineName: String = ENGINE_EXO,
    val softDecodePreferred: Boolean = false,
    val skipIntroOutro: Boolean = true,
    val autoEnterPip: Boolean = false,
    val danmakuEnabled: Boolean = true,
    val incognitoMode: Boolean = false,
    val autoFallbackLine: Boolean = true,
) {
    fun normalized(): IrisPlaybackPrefs {
        val cleanEngine = when (engineName.trim().uppercase()) {
            ENGINE_MPV -> ENGINE_MPV
            else -> ENGINE_EXO
        }
        return if (cleanEngine == engineName) this else copy(engineName = cleanEngine)
    }

    companion object {
        const val ENGINE_EXO = "EXO"
        const val ENGINE_MPV = "MPV"
    }
}

data class IrisLiveSourceEntry(
    val name: String,
    val url: String,
    val epg: String? = null,
)

data class IrisCustomLiveChannel(
    val name: String,
    val url: String,
    val group: String = DEFAULT_GROUP,
) {
    companion object {
        const val DEFAULT_GROUP = "自定义频道"
    }
}

data class IrisMountEntry(
    val id: String,
    val name: String,
    val protocol: String = "webdav",
    val url: String,
    val username: String = "",
    val password: String = "",
    val enabled: Boolean = true,
)

data class CandidateKey(
    val siteKey: String,
    val itemId: String,
    val lineKey: String,
    val episodeKey: String,
)

fun encodeCandidateId(
    siteKey: String,
    itemId: String,
    lineKey: String,
    episodeKey: String,
): String? {
    val parts = listOf(siteKey, itemId, lineKey, episodeKey)
    if (parts.any { it.isBlank() }) return null
    return parts.joinToString("/") { encodeCandidateSegment(it) }
}

fun decodeCandidateKey(candidateId: String?): CandidateKey? {
    if (candidateId == null) return null
    val rawParts = candidateId.split('/')
    if (rawParts.size != 4) return null
    val decoded = rawParts.map { decodeCandidateSegment(it) }
    if (decoded.any { it.isBlank() }) return null
    return CandidateKey(
        siteKey = decoded[0],
        itemId = decoded[1],
        lineKey = decoded[2],
        episodeKey = decoded[3],
    )
}

private fun encodeCandidateSegment(segment: String): String = buildString(segment.length) {
    for (ch in segment) {
        when (ch) {
            '%' -> append("%25")
            '/' -> append("%2F")
            else -> append(ch)
        }
    }
}

private fun decodeCandidateSegment(segment: String): String = buildString(segment.length) {
    var i = 0
    while (i < segment.length) {
        val ch = segment[i]
        if (ch == '%' && i + 2 < segment.length) {
            val h1 = segment[i + 1]
            val h2 = segment[i + 2]
            when {
                h1 == '2' && h2 == '5' -> {
                    append('%')
                    i += 3
                    continue
                }
                h1 == '2' && (h2 == 'F' || h2 == 'f') -> {
                    append('/')
                    i += 3
                    continue
                }
            }
        }
        append(ch)
        i++
    }
}

private val HTTP_STATUS_REGEX = Regex("http\\s*(\\d{3})", RegexOption.IGNORE_CASE)

internal fun classifyPlayerErrorKind(errorDetail: String): FfiPlayerErrorKind {
    val lower = errorDetail.trim().lowercase()
    if (lower.isEmpty()) return FfiPlayerErrorKind.Unknown
    if ("drm" in lower || "widevine" in lower || "clearkey" in lower) {
        return FfiPlayerErrorKind.Drm
    }
    if ("unauthorized" in lower || "http 401" in lower || "401 unauthorized" in lower) {
        return FfiPlayerErrorKind.Unauthorized
    }
    HTTP_STATUS_REGEX.find(errorDetail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { code ->
        if (code == 401) return FfiPlayerErrorKind.Unauthorized
        if (code in 100..599) return FfiPlayerErrorKind.Http(code.toUShort())
    }
    if ("decode" in lower || "codec" in lower || "mediacodec" in lower || "renderer" in lower) {
        return FfiPlayerErrorKind.Decode
    }
    if ("format" in lower || "unrecognized" in lower || "malformed" in lower || "parser" in lower) {
        return FfiPlayerErrorKind.Format
    }
    if (
        "timeout" in lower || "network" in lower || "tls" in lower || "ssl" in lower ||
        "connect" in lower || "socket" in lower || "host" in lower || "eof" in lower ||
        "io" in lower || "handshake" in lower
    ) {
        return FfiPlayerErrorKind.Network
    }
    return FfiPlayerErrorKind.Unknown
}

fun detectLocalLanIpv4Address(): String = runCatching {
    val interfaces = NetworkInterface.getNetworkInterfaces() ?: return ""
    var fallbackIp: String? = null
    while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val addrs = iface.inetAddresses
        while (addrs.hasMoreElements()) {
            val addr = addrs.nextElement()
            if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                val host = addr.hostAddress.orEmpty()
                if (host.isBlank()) continue
                if (addr.isSiteLocalAddress) {
                    return host
                }
                if (fallbackIp == null) {
                    fallbackIp = host
                }
            }
        }
    }
    fallbackIp.orEmpty()
}.getOrDefault("")

private const val MAX_HTTP_TEXT_BYTES = 8 * 1024 * 1024

internal fun defaultHttpGetText(url: String, timeoutMs: Int): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        instanceFollowRedirects = true
        requestMethod = "GET"
        setRequestProperty("User-Agent", "Irisoptic/1.0")
        setRequestProperty("Accept", "*/*")
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) {
            throw IOException("HTTP $code")
        }
        connection.inputStream.use { input ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_HTTP_TEXT_BYTES) {
                    throw IOException("响应体过大")
                }
                out.write(buffer, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    } finally {
        connection.disconnect()
    }
}

internal fun defaultProbeUrlLatencyMs(url: String, timeoutMs: Int): Long? {
    val startedNs = System.nanoTime()
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        instanceFollowRedirects = true
        requestMethod = "GET"
        setRequestProperty("User-Agent", "Irisoptic/1.0")
    }
    return try {
        val code = connection.responseCode
        if (code in 100..499) {
            ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        } else {
            null
        }
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

// ---------------------------------------------------------------------------
// Pure-Kotlin JSON codecs for settings persistence (JVM unit test safe)
// ---------------------------------------------------------------------------

internal fun encodePlaybackPrefsJson(prefs: IrisPlaybackPrefs): String {
    val p = prefs.normalized()
    return buildString {
        append('{')
        append("\"engineName\":"); append(jsonQuote(p.engineName)); append(',')
        append("\"softDecodePreferred\":"); append(p.softDecodePreferred); append(',')
        append("\"skipIntroOutro\":"); append(p.skipIntroOutro); append(',')
        append("\"autoEnterPip\":"); append(p.autoEnterPip); append(',')
        append("\"danmakuEnabled\":"); append(p.danmakuEnabled); append(',')
        append("\"incognitoMode\":"); append(p.incognitoMode); append(',')
        append("\"autoFallbackLine\":"); append(p.autoFallbackLine)
        append('}')
    }
}

internal fun decodePlaybackPrefsJson(raw: String?): IrisPlaybackPrefs? {
    if (raw.isNullOrBlank()) return null
    val obj = runCatching { MiniJsonReader(raw).readObject() }.getOrNull() ?: return null
    val defaults = IrisPlaybackPrefs()
    return IrisPlaybackPrefs(
        engineName = (obj["engineName"] as? String) ?: defaults.engineName,
        softDecodePreferred = (obj["softDecodePreferred"] as? Boolean) ?: defaults.softDecodePreferred,
        skipIntroOutro = (obj["skipIntroOutro"] as? Boolean) ?: defaults.skipIntroOutro,
        autoEnterPip = (obj["autoEnterPip"] as? Boolean) ?: defaults.autoEnterPip,
        danmakuEnabled = (obj["danmakuEnabled"] as? Boolean) ?: defaults.danmakuEnabled,
        incognitoMode = (obj["incognitoMode"] as? Boolean) ?: defaults.incognitoMode,
        autoFallbackLine = (obj["autoFallbackLine"] as? Boolean) ?: defaults.autoFallbackLine,
    ).normalized()
}

internal fun encodeStringListJson(items: List<String>): String =
    items.joinToString(prefix = "[", postfix = "]", separator = ",") { jsonQuote(it) }

internal fun decodeStringListJson(raw: String?): List<String>? {
    if (raw.isNullOrBlank()) return null
    val list = runCatching { MiniJsonReader(raw).readArray() }.getOrNull() ?: return null
    return list.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
}

internal fun encodeCustomLiveChannelsJson(channels: List<IrisCustomLiveChannel>): String =
    channels.joinToString(prefix = "[", postfix = "]", separator = ",") { ch ->
        buildString {
            append('{')
            append("\"name\":"); append(jsonQuote(ch.name)); append(',')
            append("\"url\":"); append(jsonQuote(ch.url)); append(',')
            append("\"group\":"); append(jsonQuote(ch.group))
            append('}')
        }
    }

internal fun decodeCustomLiveChannelsJson(raw: String?): List<IrisCustomLiveChannel> {
    if (raw.isNullOrBlank()) return emptyList()
    val list = runCatching { MiniJsonReader(raw).readArray() }.getOrNull() ?: return emptyList()
    return list.mapNotNull { entry ->
        @Suppress("UNCHECKED_CAST")
        val map = entry as? Map<String, Any?> ?: return@mapNotNull null
        val name = (map["name"] as? String)?.trim().orEmpty()
        val url = (map["url"] as? String)?.trim().orEmpty()
        if (name.isEmpty() || url.isEmpty()) return@mapNotNull null
        val group = (map["group"] as? String)?.trim()?.ifEmpty { IrisCustomLiveChannel.DEFAULT_GROUP }
            ?: IrisCustomLiveChannel.DEFAULT_GROUP
        IrisCustomLiveChannel(name = name, url = url, group = group)
    }
}

internal fun encodeLiveSourcesJson(sources: List<IrisLiveSourceEntry>): String =
    sources.joinToString(prefix = "[", postfix = "]", separator = ",") { src ->
        buildString {
            append('{')
            append("\"name\":"); append(jsonQuote(src.name)); append(',')
            append("\"url\":"); append(jsonQuote(src.url)); append(',')
            append("\"epg\":"); append(if (src.epg != null) jsonQuote(src.epg) else "null")
            append('}')
        }
    }

internal fun decodeLiveSourcesJson(raw: String?): List<IrisLiveSourceEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    val list = runCatching { MiniJsonReader(raw).readArray() }.getOrNull() ?: return emptyList()
    return list.mapNotNull { entry ->
        @Suppress("UNCHECKED_CAST")
        val map = entry as? Map<String, Any?> ?: return@mapNotNull null
        val url = (map["url"] as? String)?.trim().orEmpty()
        if (url.isEmpty()) return@mapNotNull null
        val name = (map["name"] as? String)?.trim()?.ifEmpty { "直播源" } ?: "直播源"
        val epg = (map["epg"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        IrisLiveSourceEntry(name = name, url = url, epg = epg)
    }
}

internal fun encodeMountsJson(mounts: List<IrisMountEntry>): String =
    mounts.joinToString(prefix = "[", postfix = "]", separator = ",") { m ->
        buildString {
            append('{')
            append("\"id\":"); append(jsonQuote(m.id)); append(',')
            append("\"name\":"); append(jsonQuote(m.name)); append(',')
            append("\"protocol\":"); append(jsonQuote(m.protocol)); append(',')
            append("\"url\":"); append(jsonQuote(m.url)); append(',')
            append("\"username\":"); append(jsonQuote(m.username)); append(',')
            append("\"password\":"); append(jsonQuote(m.password)); append(',')
            append("\"enabled\":"); append(m.enabled)
            append('}')
        }
    }

internal fun decodeMountsJson(raw: String?): List<IrisMountEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    val list = runCatching { MiniJsonReader(raw).readArray() }.getOrNull() ?: return emptyList()
    return list.mapNotNull { entry ->
        @Suppress("UNCHECKED_CAST")
        val map = entry as? Map<String, Any?> ?: return@mapNotNull null
        val id = (map["id"] as? String)?.trim().orEmpty()
        val url = (map["url"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || url.isEmpty()) return@mapNotNull null
        IrisMountEntry(
            id = id,
            name = (map["name"] as? String)?.trim().orEmpty(),
            protocol = (map["protocol"] as? String)?.trim()?.ifEmpty { "webdav" } ?: "webdav",
            url = url,
            username = (map["username"] as? String).orEmpty(),
            password = (map["password"] as? String).orEmpty(),
            enabled = (map["enabled"] as? Boolean) ?: true,
        )
    }
}

private fun jsonQuote(value: String): String = buildString(value.length + 2) {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> {
                if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }
    append('"')
}

internal class MiniJsonReader(private val input: String) {
    private var pos = 0

    fun readObject(): Map<String, Any?> {
        skipWhitespace()
        expect('{')
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            result[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return result
                }
                else -> error("Expected ',' or '}' at $pos")
            }
        }
    }

    fun readArray(): List<Any?> {
        skipWhitespace()
        expect('[')
        val result = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return result
        }
        while (true) {
            result.add(readValue())
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return result
                }
                else -> error("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun readValue(): Any? {
        skipWhitespace()
        return when (peek()) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> {
                expectLiteral("true")
                true
            }
            'f' -> {
                expectLiteral("false")
                false
            }
            'n' -> {
                expectLiteral("null")
                null
            }
            '-', in '0'..'9' -> readNumber()
            else -> error("Unexpected token at $pos")
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) error("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) error("Invalid unicode escape")
                            val code = input.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun readNumber(): Number {
        val start = pos
        if (peek() == '-') pos++
        while (pos < input.length && input[pos] in '0'..'9') pos++
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val token = input.substring(start, pos)
        return if (isFloat) token.toDouble() else token.toLong()
    }

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            error("Expected '$expected' at $pos")
        }
        pos++
    }

    private fun expectLiteral(literal: String) {
        if (!input.startsWith(literal, pos)) {
            error("Expected '$literal' at $pos")
        }
        pos += literal.length
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] <= ' ') pos++
    }
}
