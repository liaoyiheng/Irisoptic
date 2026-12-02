package com.irisoptic.jarhost.ipc;

import com.irisoptic.jarhost.inspect.InspectionResult;
import com.irisoptic.jarhost.loader.JarSpiderHost;
import com.irisoptic.jarhost.loader.SpiderLoadException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Line-delimited JSON (NDJSON) stdio IPC loop for {@link JarSpiderHost}.
 *
 * <p>Requests are dispatched concurrently onto a daemon worker pool while responses are written
 * atomically to {@code out} under a shared write lock.
 */
public final class IpcServer {
    private static final long SHUTDOWN_DRAIN_MS = 1_500L;

    private final JarSpiderHost host;

    public IpcServer(JarSpiderHost host) {
        this.host = host;
    }

    public void serve(InputStream in, OutputStream out) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        Object writeLock = new Object();
        AtomicInteger workerSeq = new AtomicInteger(1);
        ExecutorService executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "jar-ipc-worker-" + workerSeq.getAndIncrement());
            t.setDaemon(true);
            return t;
        });

        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }

                IpcRequest req;
                try {
                    req = IpcRequest.parse(line);
                } catch (JSONException ex) {
                    writeResponse(
                            writer,
                            writeLock,
                            IpcResponse.failure(null, "INVALID_JSON", "Malformed JSON request: " + ex.getMessage())
                    );
                    continue;
                }

                String op = req.op().toLowerCase(Locale.ROOT);
                if (op.equals("shutdown")) {
                    drainExecutor(executor);
                    writeResponse(writer, writeLock, IpcResponse.success(req.id(), "bye"));
                    break;
                }
                if (op.equals("ping")) {
                    writeResponse(writer, writeLock, IpcResponse.success(req.id(), "pong"));
                    continue;
                }

                final String requestLine = line;
                executor.submit(() -> {
                    DispatchResult result = handleLine(requestLine);
                    try {
                        writeResponse(writer, writeLock, result.response());
                    } catch (IOException ignored) {
                        // Output stream closed by peer; stop silently.
                    }
                });
            }
        } finally {
            drainExecutor(executor);
        }
    }

    private static void writeResponse(BufferedWriter writer, Object writeLock, IpcResponse response)
            throws IOException {
        synchronized (writeLock) {
            writer.write(response.toJsonLine());
            writer.write('\n');
            writer.flush();
        }
    }

    private static void drainExecutor(ExecutorService executor) {
        if (executor.isTerminated()) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_DRAIN_MS, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    DispatchResult handleLine(String line) {
        IpcRequest req;
        try {
            req = IpcRequest.parse(line);
        } catch (JSONException ex) {
            return new DispatchResult(
                    IpcResponse.failure(null, "INVALID_JSON", "Malformed JSON request: " + ex.getMessage()),
                    false
            );
        }

        String op = req.op().toLowerCase(Locale.ROOT);
        if (op.equals("shutdown")) {
            return new DispatchResult(IpcResponse.success(req.id(), "bye"), true);
        }

        try {
            String data = dispatch(op, req);
            return new DispatchResult(IpcResponse.success(req.id(), data), false);
        } catch (SpiderLoadException ex) {
            return new DispatchResult(IpcResponse.failure(req.id(), ex.getErrorCode(), ex.getMessage()), false);
        } catch (IllegalArgumentException ex) {
            return new DispatchResult(IpcResponse.failure(req.id(), "INVALID_REQUEST", ex.getMessage()), false);
        } catch (TimeoutException ex) {
            return new DispatchResult(IpcResponse.failure(req.id(), "TIMEOUT", "Spider operation timed out"), false);
        } catch (Throwable ex) {
            String msg = JarSpiderHost.formatThrowable("Execution failed", ex);
            return new DispatchResult(IpcResponse.failure(req.id(), "EXECUTION_ERROR", msg), false);
        }
    }

    private String dispatch(String op, IpcRequest req) throws Exception {
        JSONObject params = req.params();
        return switch (op) {
            case "ping" -> "pong";
            case "inspect" -> {
                Path jarPath = requireJarPath(req);
                InspectionResult res = host.inspect(jarPath);
                yield res.toJson().toString();
            }
            case "home" -> {
                Path jarPath = requireJarPath(req);
                boolean filter = params.optBoolean("filter", true);
                yield host.home(jarPath, req.className(), req.ext(), resolveSiteKey(req), filter);
            }
            case "list" -> {
                Path jarPath = requireJarPath(req);
                String tid = params.optString("tid", "");
                String pg = params.optString("pg", "1");
                boolean filter = params.optBoolean("filter", true);
                HashMap<String, String> extend = toStringMap(params.optJSONObject("extend"));
                yield host.list(jarPath, req.className(), req.ext(), resolveSiteKey(req), tid, pg, filter, extend);
            }
            case "search" -> {
                Path jarPath = requireJarPath(req);
                String key = params.optString("key", "");
                boolean quick = params.optBoolean("quick", false);
                String pg = params.isNull("pg") ? null : params.optString("pg", null);
                yield host.search(jarPath, req.className(), req.ext(), resolveSiteKey(req), key, quick, pg);
            }
            case "detail" -> {
                Path jarPath = requireJarPath(req);
                List<String> ids = extractIds(params);
                yield host.detail(jarPath, req.className(), req.ext(), resolveSiteKey(req), ids);
            }
            case "play" -> {
                Path jarPath = requireJarPath(req);
                String flag = params.optString("flag", "");
                String id = params.optString("id", "");
                JSONArray vipArr = params.optJSONArray("vipFlags");
                if (vipArr == null) {
                    vipArr = params.optJSONArray("vip_flags");
                }
                List<String> vipFlags = toStringList(vipArr);
                yield host.play(jarPath, req.className(), req.ext(), resolveSiteKey(req), flag, id, vipFlags);
            }
            default -> throw new SpiderLoadException("UNKNOWN_OP", "Unsupported operation: " + req.op());
        };
    }

    private static String resolveSiteKey(IpcRequest req) {
        if (req.siteKey() != null && !req.siteKey().isBlank()) {
            return req.siteKey();
        }
        return JarSpiderHost.deriveSiteKey(req.className());
    }

    private static Path requireJarPath(IpcRequest req) {
        if (req.jarPath() == null || req.jarPath().isBlank()) {
            throw new IllegalArgumentException("jar_path is required");
        }
        return Path.of(req.jarPath());
    }

    private static List<String> extractIds(JSONObject params) {
        JSONArray arr = params.optJSONArray("ids");
        if (arr != null) {
            return toStringList(arr);
        }
        String single = params.optString("id", "");
        if (!single.isEmpty()) {
            return List.of(single);
        }
        return List.of();
    }

    private static List<String> toStringList(JSONArray arr) {
        if (arr == null) {
            return List.of();
        }
        List<String> list = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            list.add(arr.optString(i, ""));
        }
        return list;
    }

    private static HashMap<String, String> toStringMap(JSONObject obj) {
        HashMap<String, String> map = new HashMap<>();
        if (obj == null) {
            return map;
        }
        for (String key : obj.keySet()) {
            Object val = obj.opt(key);
            if (val != null && val != JSONObject.NULL) {
                map.put(key, String.valueOf(val));
            }
        }
        return map;
    }

    record DispatchResult(IpcResponse response, boolean shouldShutdown) {
    }
}
