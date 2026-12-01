package com.irisoptic.jarhost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.irisoptic.jarhost.proxy.OnDemandLocalProxyServer;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class OnDemandLocalProxyServerTest {

    @Test
    void staysIdleUntilEnsureStartedAndClosesCleanly() {
        AtomicInteger callbackCount = new AtomicInteger();
        AtomicInteger callbackPort = new AtomicInteger(-1);

        OnDemandLocalProxyServer server = new OnDemandLocalProxyServer(
                params -> null,
                p -> {
                    callbackCount.incrementAndGet();
                    callbackPort.set(p);
                }
        );

        assertFalse(server.isRunning());
        assertEquals(-1, server.getPort());
        assertEquals(0, callbackCount.get());

        int port = server.ensureStarted();
        assertTrue(port > 0);
        assertTrue(server.isRunning());
        assertEquals(port, server.getPort());
        assertEquals(1, callbackCount.get());
        assertEquals(port, callbackPort.get());

        // Second call is idempotent.
        assertEquals(port, server.ensureStarted());
        assertEquals(1, callbackCount.get());

        server.close();
        assertFalse(server.isRunning());
        assertEquals(-1, server.getPort());
        assertThrows(IllegalStateException.class, server::ensureStarted);
    }

    @Test
    void streamsChunkedAndFixedLengthResponsesWithQueryAndHeaderForwarding() throws Exception {
        AtomicReference<Map<String, String>> capturedParams = new AtomicReference<>();

        try (OnDemandLocalProxyServer server = new OnDemandLocalProxyServer(params -> {
            capturedParams.set(params);
            String mode = params.getOrDefault("mode", "chunked");
            if (mode.equals("partial")) {
                byte[] slice = "0123456789".getBytes(StandardCharsets.UTF_8);
                return new Object[]{
                        206,
                        "video/mp4",
                        new ByteArrayInputStream(slice),
                        Map.of(
                                "Content-Range", "bytes 0-9/100",
                                "Content-Length", String.valueOf(slice.length)
                        )
                };
            }
            String payload = "hello:" + params.get("name") + ":" + params.get("range");
            return new Object[]{
                    200,
                    "text/plain; charset=utf-8",
                    new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8)),
                    Map.of("X-Demo-Header", "ok-value")
            };
        })) {
            int port = server.ensureStarted();

            // 1. Chunked GET with UTF-8 query param and Range header.
            HttpURLConnection conn = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/proxy?do=demo&name=%E6%B5%8B%E8%AF%95"
            ).toURL().openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Range", "bytes=0-15");
            assertEquals(200, conn.getResponseCode());
            assertEquals("ok-value", conn.getHeaderField("X-Demo-Header"));
            String body = new String(conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals("hello:测试:bytes=0-15", body);
            assertEquals("demo", capturedParams.get().get("do"));
            conn.disconnect();

            // 2. Partial 206 GET with explicit Content-Length.
            HttpURLConnection partial = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/proxy?do=demo&mode=partial"
            ).toURL().openConnection();
            assertEquals(206, partial.getResponseCode());
            assertEquals("bytes 0-9/100", partial.getHeaderField("Content-Range"));
            String partialBody = new String(partial.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals("0123456789", partialBody);
            partial.disconnect();

            // 3. HEAD request returns headers without body.
            HttpURLConnection head = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/proxy?do=demo&name=headcheck"
            ).toURL().openConnection();
            head.setRequestMethod("HEAD");
            assertEquals(200, head.getResponseCode());
            assertEquals("ok-value", head.getHeaderField("X-Demo-Header"));
            assertEquals(0, head.getInputStream().readAllBytes().length);
            head.disconnect();
        }
    }

    @Test
    void handlesHealthCheckAndErrorStatuses() throws Exception {
        try (OnDemandLocalProxyServer server = new OnDemandLocalProxyServer(params -> null)) {
            int port = server.ensureStarted();

            HttpURLConnection ck = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/proxy?do=ck"
            ).toURL().openConnection();
            assertEquals(200, ck.getResponseCode());
            assertEquals("ok", new String(ck.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            ck.disconnect();

            HttpURLConnection notFound = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/other"
            ).toURL().openConnection();
            assertEquals(404, notFound.getResponseCode());
            notFound.disconnect();

            HttpURLConnection badMethod = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + port + "/proxy?do=ck"
            ).toURL().openConnection();
            badMethod.setRequestMethod("POST");
            assertEquals(405, badMethod.getResponseCode());
            badMethod.disconnect();
        }
    }
}
