package app.irisoptic.player

import app.irisoptic.player.exo.LoopbackHttpDataSource
import app.irisoptic.player.exo.LoopbackHttpTransport
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LoopbackHttpDataSourceTest {
    @Test
    fun defaultsAllowTheUpstreamReadToFinishBeforeTimingOut() {
        val factory = LoopbackHttpDataSource.Factory()
        assertEquals(15_000, factory.connectTimeoutMs)
        assertEquals(90_000, factory.readTimeoutMs)
    }
    @Test
    fun readsShortPartialResponseAndEndsAtTheReturnedRange() {
        withLoopback({ socket, request ->
            assertTrue(request.none { it.startsWith("Range:", ignoreCase = true) })
            socket.respond("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/10\r\nContent-Length: 4\r\n\r\nabcd")
        }) { address ->
            transport(address, position = 0L).use { source ->
                assertEquals(4L, source.open(TIMEOUT_MS, TIMEOUT_MS) {})
                assertBody(source, "abcd")
            }
        }
    }

    @Test
    fun readsFormatEvidenceFromActualProxyHeadersBeforeBody() {
        val factory = LoopbackHttpDataSource.Factory()
        for ((header, expected) in listOf("X-Iris-Detected-Format: hls" to true,
            "Content-Type: application/vnd.apple.mpegurl" to true, "Content-Type: video/mp4" to false)) {
            withLoopback({ socket, _ ->
                socket.respond("HTTP/1.1 200 OK\r\n$header\r\nContent-Length: 4\r\n\r\nabcd")
            }) { address ->
                transport(address, 0L).use { source ->
                    source.open(TIMEOUT_MS, TIMEOUT_MS) { factory.recordResponse(source.headers) }
                    assertEquals(expected, factory.detectedHls)
                    assertBody(source, "abcd")
                }
            }
        }
    }

    @Test
    fun discardsSmallOffsetWhenServerReturnsFullResponse() {
        withLoopback({ socket, request ->
            assertTrue("Range: bytes=4-" in request)
            socket.respond("HTTP/1.1 200 OK\r\nContent-Length: 8\r\n\r\nabcdefgh")
        }) { address ->
            transport(address, position = 4L).use { source ->
                assertEquals(4L, source.open(TIMEOUT_MS, TIMEOUT_MS) {})
                assertBody(source, "efgh")
            }
        }
    }

    @Test
    fun rejectsLargeOffsetBeforeWaitingForResponseBody() {
        val position = 5L * 1024 * 1024
        withLoopback({ socket, request ->
            assertTrue("Range: bytes=$position-" in request)
            socket.respond("HTTP/1.1 200 OK\r\nContent-Length: ${position + 4}\r\n\r\n")
            assertEquals(-1, socket.getInputStream().read())
        }) { address ->
            transport(address, position).use { source ->
                val error = assertThrows(IOException::class.java) {
                    source.open(TIMEOUT_MS, TIMEOUT_MS) { fail("Transfer started for an ignored large range") }
                }
                assertEquals("Loopback server ignored byte range", error.message)
            }
        }
    }

    private fun transport(address: String, position: Long): LoopbackHttpTransport =
        LoopbackHttpTransport(address, "GET", position, -1L, emptyMap(), emptyMap())

    private fun assertBody(source: LoopbackHttpTransport, expected: String) {
        val buffer = ByteArray(expected.length)
        var offset = 0
        while (offset < buffer.size) {
            val count = source.read(buffer, offset, buffer.size - offset)
            assertTrue("Expected more response bytes, received $count", count > 0)
            offset += count
        }
        assertEquals(expected, buffer.toString(Charsets.ISO_8859_1))
        assertEquals(-1, source.read(buffer, 0, buffer.size))
    }

    private fun withLoopback(respond: (Socket, List<String>) -> Unit, exercise: (String) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = TIMEOUT_MS
            val exchange = FutureTask {
                server.accept().use { socket ->
                    socket.soTimeout = TIMEOUT_MS
                    val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val request = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    respond(socket, request)
                }
            }
            thread(isDaemon = true, name = "loopback-test-server") { exchange.run() }
            exercise("http://127.0.0.1:${server.localPort}/media")
            exchange.get(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        }
    }

    private fun Socket.respond(response: String) {
        getOutputStream().write(response.toByteArray(Charsets.ISO_8859_1))
        getOutputStream().flush()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000
    }
}
