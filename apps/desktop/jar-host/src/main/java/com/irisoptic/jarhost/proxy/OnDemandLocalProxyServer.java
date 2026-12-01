package com.irisoptic.jarhost.proxy;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * Lightweight pure-JDK HTTP/1.1 local proxy server bound lazily on {@code 127.0.0.1:0}.
 */
public final class OnDemandLocalProxyServer implements Closeable {
    private static final int BACKLOG = 50;
    private static final int SOCKET_TIMEOUT_MS = 15_000;
    private static final int STREAM_BUFFER_SIZE = 16 * 1024;
    private static final byte[] CRLF = "\r\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] CHUNK_END = "0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final Map<Integer, String> REASONS = Map.ofEntries(
            Map.entry(200, "OK"), Map.entry(204, "No Content"), Map.entry(206, "Partial Content"),
            Map.entry(301, "Moved Permanently"), Map.entry(302, "Found"), Map.entry(304, "Not Modified"),
            Map.entry(400, "Bad Request"), Map.entry(403, "Forbidden"), Map.entry(404, "Not Found"),
            Map.entry(405, "Method Not Allowed"), Map.entry(500, "Internal Server Error")
    );

    @FunctionalInterface
    public interface ProxyHandler {
        Object[] handle(Map<String, String> params) throws Exception;
    }

    private final ProxyHandler handler;
    private final IntConsumer onStarted;
    private final Object lifecycleLock = new Object();
    private final AtomicInteger workerSeq = new AtomicInteger(1);

    private volatile boolean running;
    private volatile boolean closed;
    private volatile int port = -1;
    private ServerSocket serverSocket;
    private ExecutorService workerPool;

    public OnDemandLocalProxyServer(ProxyHandler handler) {
        this(handler, null);
    }

    public OnDemandLocalProxyServer(ProxyHandler handler, IntConsumer onStarted) {
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
        this.onStarted = onStarted;
    }

    public boolean isRunning() {
        return running && !closed && port > 0;
    }

    public int getPort() {
        return isRunning() ? port : -1;
    }

    public int ensureStarted() {
        if (isRunning()) {
            return port;
        }
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("Local proxy server has been closed");
            }
            if (running && port > 0) {
                return port;
            }
            try {
                ServerSocket ss = new ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"));
                int boundPort = ss.getLocalPort();
                this.serverSocket = ss;
                this.port = boundPort;
                this.workerPool = Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "jar-local-proxy-worker-" + workerSeq.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                });
                this.running = true;
                Thread acceptThread = new Thread(() -> acceptLoop(ss), "jar-local-proxy-accept-" + boundPort);
                acceptThread.setDaemon(true);
                acceptThread.start();
                if (onStarted != null) {
                    onStarted.accept(boundPort);
                }
                return boundPort;
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to bind local proxy server", ex);
            }
        }
    }

    private void acceptLoop(ServerSocket ss) {
        while (running && !closed && !ss.isClosed()) {
            try {
                Socket client = ss.accept();
                ExecutorService pool = this.workerPool;
                if (pool == null || pool.isShutdown()) {
                    closeQuietly(client);
                    return;
                }
                pool.execute(() -> handleConnection(client));
            } catch (IOException ex) {
                if (!running || closed || ss.isClosed()) {
                    return;
                }
            }
        }
    }

    private void handleConnection(Socket socket) {
        try (Socket client = socket) {
            client.setSoTimeout(SOCKET_TIMEOUT_MS);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1));
            OutputStream out = new BufferedOutputStream(client.getOutputStream());

            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isBlank()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                writeSimpleResponse(out, 400, "Bad Request", false);
                return;
            }
            String method = parts[0].toUpperCase(Locale.ROOT);
            Map<String, String> headers = readHeaders(reader);
            if (!method.equals("GET") && !method.equals("HEAD")) {
                writeSimpleResponse(out, 405, "Method Not Allowed", false);
                return;
            }
            boolean headOnly = method.equals("HEAD");
            int qIdx = parts[1].indexOf('?');
            String path = qIdx >= 0 ? parts[1].substring(0, qIdx) : parts[1];
            String rawQuery = qIdx >= 0 ? parts[1].substring(qIdx + 1) : "";
            if (!path.equals("/proxy") && !path.startsWith("/proxy/")) {
                writeSimpleResponse(out, 404, "Not Found", headOnly);
                return;
            }
            Map<String, String> params = new HashMap<>(headers);
            parseQueryParams(rawQuery, params);
            dispatchAndWrite(out, params, headOnly);
        } catch (IOException ignored) {
            // Peer closed connection or timed out.
        }
    }

    private void dispatchAndWrite(OutputStream out, Map<String, String> params, boolean headOnly) throws IOException {
        Object[] result;
        try {
            result = handler.handle(params);
        } catch (Throwable ex) {
            String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            writeSimpleResponse(out, 500, "Proxy Error: " + msg, headOnly);
            return;
        }
        if (result == null || result.length < 3) {
            boolean isCheck = "ck".equalsIgnoreCase(params.get("do"));
            writeSimpleResponse(out, isCheck ? 200 : 404, isCheck ? "ok" : "Not Found", headOnly);
            return;
        }
        int status = result[0] instanceof Number n ? n.intValue() : 200;
        String mime = (result[1] instanceof String s && !s.isBlank()) ? s : "application/octet-stream";
        InputStream bodyStream = toInputStream(result[2]);
        Map<?, ?> customHeaders = (result.length >= 4 && result[3] instanceof Map<?, ?> m) ? m : null;
        writeProxyResponse(out, status, mime, bodyStream, customHeaders, headOnly);
    }

    private static void writeProxyResponse(
            OutputStream out, int status, String mime, InputStream bodyStream, Map<?, ?> customHeaders, boolean headOnly
    ) throws IOException {
        try {
            boolean hasType = false, hasLen = false, hasTransfer = false;
            StringBuilder hdr = new StringBuilder(256)
                    .append("HTTP/1.1 ").append(status).append(' ').append(REASONS.getOrDefault(status, "OK")).append("\r\n");
            if (customHeaders != null) {
                for (Map.Entry<?, ?> entry : customHeaders.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) continue;
                    String name = sanitizeHeader(String.valueOf(entry.getKey()));
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (name.isEmpty() || lower.equals("connection")) continue;
                    hasType |= lower.equals("content-type");
                    hasLen |= lower.equals("content-length");
                    hasTransfer |= lower.equals("transfer-encoding");
                    hdr.append(name).append(": ").append(sanitizeHeader(String.valueOf(entry.getValue()))).append("\r\n");
                }
            }
            if (!hasType) hdr.append("Content-Type: ").append(sanitizeHeader(mime)).append("\r\n");
            boolean noBody = headOnly || status == 204 || status == 304 || (status >= 100 && status < 200);
            boolean useChunked = !noBody && bodyStream != null && !hasLen && !hasTransfer;
            if (!noBody && bodyStream == null && !hasLen) hdr.append("Content-Length: 0\r\n");
            if (useChunked) hdr.append("Transfer-Encoding: chunked\r\n");
            hdr.append("Connection: close\r\n\r\n");
            out.write(hdr.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            if (!noBody && bodyStream != null) {
                streamBody(bodyStream, out, useChunked);
            }
        } finally {
            closeQuietly(bodyStream);
        }
    }

    private static void streamBody(InputStream in, OutputStream out, boolean chunked) throws IOException {
        byte[] buf = new byte[STREAM_BUFFER_SIZE];
        int read;
        while ((read = in.read(buf)) != -1) {
            if (read == 0) continue;
            if (chunked) {
                out.write(Integer.toHexString(read).getBytes(StandardCharsets.ISO_8859_1));
                out.write(CRLF);
                out.write(buf, 0, read);
                out.write(CRLF);
                out.flush();
            } else {
                out.write(buf, 0, read);
            }
        }
        if (chunked) out.write(CHUNK_END);
        out.flush();
    }

    private static void writeSimpleResponse(OutputStream out, int status, String body, boolean headOnly) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String hdr = "HTTP/1.1 " + status + " " + REASONS.getOrDefault(status, "OK") + "\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly) out.write(bytes);
        out.flush();
    }

    private static Map<String, String> readHeaders(BufferedReader reader) throws IOException {
        Map<String, String> headers = new HashMap<>();
        for (String line = reader.readLine(); line != null && !line.isEmpty(); line = reader.readLine()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static void parseQueryParams(String rawQuery, Map<String, String> target) {
        if (rawQuery == null || rawQuery.isEmpty()) return;
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = decodeUrl(eq >= 0 ? pair.substring(0, eq) : pair);
            if (!key.isEmpty()) {
                target.put(key, eq >= 0 ? decodeUrl(pair.substring(eq + 1)) : "");
            }
        }
    }

    private static String decodeUrl(String raw) {
        try { return URLDecoder.decode(raw, StandardCharsets.UTF_8); } catch (IllegalArgumentException ex) { return raw; }
    }

    private static InputStream toInputStream(Object body) {
        if (body == null) return null;
        if (body instanceof InputStream is) return is;
        if (body instanceof byte[] bytes) return new ByteArrayInputStream(bytes);
        return new ByteArrayInputStream(String.valueOf(body).getBytes(StandardCharsets.UTF_8));
    }

    private static String sanitizeHeader(String value) {
        return value.replace("\r", "").replace("\n", "").trim();
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try { closeable.close(); } catch (IOException ignored) { }
        }
    }

    @Override
    public void close() {
        ServerSocket ss;
        ExecutorService pool;
        synchronized (lifecycleLock) {
            if (closed) return;
            closed = true;
            running = false;
            port = -1;
            ss = this.serverSocket;
            this.serverSocket = null;
            pool = this.workerPool;
            this.workerPool = null;
        }
        closeQuietly(ss);
        if (pool != null) pool.shutdownNow();
    }
}
