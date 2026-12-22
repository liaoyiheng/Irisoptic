package app.irisoptic.player.exo

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.TreeMap

/** HTTP/1.1 transport restricted to the in-process media proxy's literal loopback endpoint. */
@OptIn(UnstableApi::class)
class LoopbackHttpDataSource private constructor(private val factory: Factory) : BaseDataSource(true) {
    private var request: DataSpec? = null
    private var transport: LoopbackHttpTransport? = null
    private var open = false

    override fun getUri(): Uri? = request?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = transport?.headers.orEmpty()

    override fun open(dataSpec: DataSpec): Long {
        request = dataSpec
        transferInitializing(dataSpec)
        try {
            val method = when (dataSpec.httpMethod) {
                DataSpec.HTTP_METHOD_GET -> "GET"
                DataSpec.HTTP_METHOD_HEAD -> "HEAD"
                else -> null
            }
            val connection = LoopbackHttpTransport(
                dataSpec.uri.toString(), method, dataSpec.position, dataSpec.length,
                factory.headers, dataSpec.httpRequestHeaders,
            )
            transport = connection
            factory.register(connection.socket)
            return connection.open(factory.connectTimeoutMs, factory.readTimeoutMs) {
                factory.recordResponse(connection.headers)
                open = true
                transferStarted(dataSpec)
            }
        } catch (error: IOException) {
            val failure = if (error is LoopbackHttpTransport.InvalidResponse) {
                InvalidResponseCodeException(error.code, error.reason, null, getResponseHeaders(), dataSpec, ByteArray(0))
            } else error
            try {
                close()
            } catch (closeError: IOException) {
                failure.addSuppressed(closeError)
            }
            throw if (failure is HttpDataSourceException) failure
            else HttpDataSourceException.createForIOException(failure, dataSpec, HttpDataSourceException.TYPE_OPEN)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val spec = checkNotNull(request)
        try {
            val count = checkNotNull(transport).read(buffer, offset, length)
            if (count > 0) bytesTransferred(count)
            return count
        } catch (error: IOException) {
            throw HttpDataSourceException.createForIOException(error, spec, HttpDataSourceException.TYPE_READ)
        }
    }

    override fun close() {
        val connection = transport
        val spec = request
        transport = null
        request = null
        try {
            connection?.close()
        } catch (error: IOException) {
            if (spec != null) throw HttpDataSourceException.createForIOException(error, spec, HttpDataSourceException.TYPE_CLOSE)
        } finally {
            if (connection != null) factory.unregister(connection.socket)
            if (open) {
                open = false
                transferEnded()
            }
        }
    }

    class Factory(
        internal val headers: Map<String, String> = emptyMap(),
        internal val connectTimeoutMs: Int = 15_000,
        internal val readTimeoutMs: Int = 90_000,
    ) : DataSource.Factory {
        @Volatile
        internal var detectedHls = false
            private set

        internal fun recordResponse(headers: Map<String, List<String>>) {
            detectedHls = headers.any { (name, values) ->
                when {
                    name.equals("X-Iris-Detected-Format", true) -> values.any { it.trim().equals("hls", true) }
                    name.equals("Content-Type", true) -> values.any { it.contains("mpegurl", true) }
                    else -> false
                }
            }
        }

        private val active = mutableSetOf<Socket>()
        private var retired = false

        override fun createDataSource(): DataSource = LoopbackHttpDataSource(this)

        @Synchronized
        internal fun register(socket: Socket) {
            if (retired) socket.close()
            active.add(socket)
        }

        @Synchronized
        internal fun unregister(socket: Socket) { active.remove(socket) }

        @Synchronized
        internal fun pendingReadCancellation(): () -> Unit {
            val sockets = active.toList()
            return { sockets.forEach { runCatching { it.close() } } }
        }

        @Synchronized
        fun retire() {
            retired = true
            pendingReadCancellation().invoke()
        }
    }

    internal companion object {
        const val MAX_DISCARD_BYTES = 4L * 1024 * 1024
    }
}

internal class LoopbackHttpTransport(
    address: String,
    method: String?,
    private val position: Long,
    private val requestedLength: Long,
    factoryHeaders: Map<String, String>,
    requestHeaders: Map<String, String>,
) : AutoCloseable {
    private val target = parseTarget(address)
    private val head = method == "HEAD"
    private val message = buildRequest(checkMethod(method), factoryHeaders, requestHeaders)
    val socket = Socket()
    var headers: Map<String, List<String>> = emptyMap()
        private set
    private lateinit var input: BufferedInputStream
    private var remaining = LENGTH_UNSET
    private var chunked = false
    private var chunkBytes = 0L
    private var chunkStarted = false
    private var chunkEnded = false

    fun open(connectTimeoutMs: Int, readTimeoutMs: Int, onStarted: () -> Unit): Long {
        socket.soTimeout = readTimeoutMs
        socket.connect(InetSocketAddress(target.host, target.port), connectTimeoutMs)
        socket.getOutputStream().write(message)
        input = BufferedInputStream(socket.getInputStream())
        val status = readLine().split(' ', limit = 3)
        val code = status.getOrNull(1)?.toIntOrNull()?.takeIf { status[0].startsWith("HTTP/1.") }
            ?: throw IOException("Invalid loopback HTTP response")
        headers = readHeaders()
        val atEnd = code == 416 && position == documentSize()
        if (!atEnd && code != 200 && code != 206) throw InvalidResponse(code, status.getOrNull(2).orEmpty())
        chunked = headers["Transfer-Encoding"].orEmpty().any { it.equals("chunked", true) }
        val skip = if (code == 200 && !head) position else 0L
        if (skip > LoopbackHttpDataSource.MAX_DISCARD_BYTES) {
            throw IOException("Loopback server ignored byte range")
        }
        val length = responseLength(code, skip)
        remaining = if (atEnd || head) 0L else length
        onStarted()
        discard(skip)
        return remaining
    }

    private fun parseTarget(address: String): URI {
        val parsed = try { URI(address) } catch (error: java.net.URISyntaxException) {
            throw IOException("Invalid loopback media address", error)
        }
        val host = when (parsed.host?.lowercase()) {
            "127.0.0.1", "localhost" -> "127.0.0.1"
            "[::1]", "::1" -> "[::1]"
            else -> throw IOException("Invalid loopback media address")
        }
        if (parsed.scheme != "http" || parsed.port !in 1..65535 || parsed.rawUserInfo != null) {
            throw IOException("Invalid loopback media address")
        }
        val query = parsed.rawQuery?.let { "?$it" }.orEmpty()
        return URI.create("http://$host:${parsed.port}${parsed.rawPath.ifEmpty { "/" }}$query")
    }

    private fun checkMethod(method: String?): String =
        method ?: throw IOException("Unsupported loopback HTTP method")

    private fun buildRequest(
        method: String,
        factoryHeaders: Map<String, String>,
        requestHeaders: Map<String, String>,
    ): ByteArray {
        val fields = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        fields.putAll(factoryHeaders)
        fields.putAll(requestHeaders)
        fields.remove("Content-Length")
        fields.remove("Transfer-Encoding")
        fields.remove("Range")
        if (position != 0L || requestedLength != LENGTH_UNSET) {
            val end = if (requestedLength == LENGTH_UNSET) "" else (position + requestedLength - 1).toString()
            fields["Range"] = "bytes=$position-$end"
        }
        fields["Host"] = target.rawAuthority
        fields["Connection"] = "close"
        fields["Accept-Encoding"] = "identity"
        val encodedTarget = URI.create(target.toASCIIString())
        val path = encodedTarget.rawPath + (encodedTarget.rawQuery?.let { "?$it" } ?: "")
        return buildString {
            append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            for ((name, value) in fields) {
                if (!HEADER_NAME.matches(name) || value.any { it == '\r' || it == '\n' }) throw IOException("Invalid HTTP header")
                append(name).append(": ").append(value).append("\r\n")
            }
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1)
    }

    private fun documentSize(): Long {
        val header = headers["Content-Range"]?.firstOrNull() ?: return LENGTH_UNSET
        return DOCUMENT_SIZE.matchEntire(header)?.groupValues?.get(1)?.toLongOrNull() ?: LENGTH_UNSET
    }

    private fun responseLength(code: Int, skip: Long): Long {
        val contentLength = headers["Content-Length"]?.firstOrNull()?.toLongOrNull()?.takeIf { it >= 0 }
        val bodyLength = if (code == 206) {
            val range = headers["Content-Range"]?.firstOrNull()?.let(CONTENT_RANGE::matchEntire)
            val start = range?.groupValues?.get(1)?.toLongOrNull()
            val end = range?.groupValues?.get(2)?.toLongOrNull()
            if (start == null || start != position || end == null || end < start || end - start == Long.MAX_VALUE) {
                throw IOException("Invalid loopback HTTP range")
            }
            val rangeLength = end - start + 1
            if (!chunked && contentLength != null && contentLength != rangeLength) throw IOException("Mismatched HTTP range length")
            rangeLength
        } else if (chunked) null else contentLength
        val available = bodyLength?.let { (it - skip).coerceAtLeast(0) }
        return when {
            available != null && requestedLength >= 0 -> minOf(available, requestedLength)
            available != null -> available
            else -> requestedLength
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return END_OF_INPUT
        val limit = if (remaining < 0) length else minOf(remaining, length.toLong()).toInt()
        val count = readBody(buffer, offset, limit)
        if (count == END_OF_INPUT && remaining > 0) throw IOException("Truncated loopback response")
        if (remaining > 0) remaining -= count
        return count
    }

    private fun readBody(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return input.read(buffer, offset, length)
        if (chunkEnded) return END_OF_INPUT
        if (chunkBytes == 0L) {
            if (chunkStarted && readLine().isNotEmpty()) throw IOException("Invalid HTTP chunk ending")
            chunkBytes = readLine().substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 }
                ?: throw IOException("Invalid HTTP chunk size")
            if (chunkBytes == 0L) {
                readHeaders()
                chunkEnded = true
                return END_OF_INPUT
            }
            chunkStarted = true
        }
        val count = input.read(buffer, offset, minOf(length.toLong(), chunkBytes).toInt())
        if (count < 0) throw IOException("Truncated HTTP chunk")
        chunkBytes -= count
        return count
    }

    private fun discard(bytes: Long) {
        if (bytes <= 0L) return
        val scratch = ByteArray(4096)
        var pending = bytes
        while (pending > 0L) {
            val count = readBody(scratch, 0, minOf(pending, scratch.size.toLong()).toInt())
            if (count < 0) throw IOException("Requested position lies past the response body")
            pending -= count
        }
    }

    private fun readHeaders(): Map<String, List<String>> {
        val result = TreeMap<String, MutableList<String>>(String.CASE_INSENSITIVE_ORDER)
        repeat(128) {
            val line = readLine()
            if (line.isEmpty()) return result
            val colon = line.indexOf(':')
            if (colon <= 0) throw IOException("Invalid HTTP response header")
            result.getOrPut(line.substring(0, colon)) { mutableListOf() }.add(line.substring(colon + 1).trim())
        }
        throw IOException("Too many HTTP response headers")
    }

    private fun readLine(): String = buildString {
        repeat(8192) {
            when (val value = input.read()) {
                -1 -> throw IOException("Truncated HTTP response headers")
                '\r'.code -> {
                    if (input.read() != '\n'.code) throw IOException("Invalid HTTP line ending")
                    return toString()
                }
                else -> append(value.toChar())
            }
        }
        throw IOException("HTTP response line too long")
    }

    override fun close() = socket.close()

    class InvalidResponse(val code: Int, val reason: String) : IOException()

    private companion object {
        const val LENGTH_UNSET = -1L
        const val END_OF_INPUT = -1
        val DOCUMENT_SIZE = Regex("bytes (?:\\d+-\\d+|\\*)/(\\d+)")
        val HEADER_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
        val CONTENT_RANGE = Regex("bytes ([0-9]+)-([0-9]+)/(?:[0-9]+|\\*)", RegexOption.IGNORE_CASE)
    }
}
