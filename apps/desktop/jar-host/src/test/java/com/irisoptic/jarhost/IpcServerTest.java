package com.irisoptic.jarhost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.irisoptic.jarhost.desktop.DesktopContext;
import com.irisoptic.jarhost.ipc.IpcServer;
import com.irisoptic.jarhost.loader.JarSpiderHost;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class IpcServerTest {

    @Test
    void handlesPingHomeAndShutdownOverNdjson(@TempDir Path tempDir) throws Exception {
        Path jarPath = TestJarBuilder.buildSampleSpiderJar(tempDir.resolve("build"));
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        String pingReq = new JSONObject()
                .put("id", 1)
                .put("op", "ping")
                .toString();
        String homeReq = new JSONObject()
                .put("id", 2)
                .put("op", "home")
                .put("jar_path", jarPath.toString())
                .put("class_name", TestJarBuilder.SAMPLE_SPIDER_CLASS)
                .put("ext", "ipc-ext")
                .put("params", new JSONObject().put("filter", true))
                .toString();
        String shutdownReq = new JSONObject()
                .put("id", 3)
                .put("op", "shutdown")
                .toString();
        String ignoredAfterShutdown = new JSONObject()
                .put("id", 4)
                .put("op", "ping")
                .toString();

        String inputPayload = String.join("\n", pingReq, homeReq, shutdownReq, ignoredAfterShutdown) + "\n";
        ByteArrayInputStream in = new ByteArrayInputStream(inputPayload.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            IpcServer server = new IpcServer(host);
            server.serve(in, out);
        }

        String[] lines = out.toString(StandardCharsets.UTF_8).trim().split("\\R");
        assertEquals(3, lines.length, "Server must emit exactly 3 NDJSON responses and stop on shutdown");

        JSONObject r1 = new JSONObject(lines[0]);
        assertEquals(1, r1.getInt("id"));
        assertTrue(r1.getBoolean("ok"));
        assertEquals("pong", r1.getString("data"));
        assertTrue(r1.isNull("error_code"));

        JSONObject r2 = new JSONObject(lines[1]);
        assertEquals(2, r2.getInt("id"));
        assertTrue(r2.getBoolean("ok"));
        JSONObject homeData = new JSONObject(r2.getString("data"));
        assertEquals("Movies", homeData.getJSONArray("class").getJSONObject(0).getString("type_name"));
        assertEquals("ipc-ext", homeData.getString("ext"));

        JSONObject r3 = new JSONObject(lines[2]);
        assertEquals(3, r3.getInt("id"));
        assertTrue(r3.getBoolean("ok"));
        assertEquals("bye", r3.getString("data"));
    }

    @Test
    void reportsErrorForMalformedJsonAndContinues(@TempDir Path tempDir) throws Exception {
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));
        String inputPayload = "{not valid json\n{\"id\":9,\"op\":\"shutdown\"}\n";

        ByteArrayInputStream in = new ByteArrayInputStream(inputPayload.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            new IpcServer(host).serve(in, out);
        }

        String[] lines = out.toString(StandardCharsets.UTF_8).trim().split("\\R");
        assertEquals(2, lines.length);

        JSONObject r1 = new JSONObject(lines[0]);
        assertFalse(r1.getBoolean("ok"));
        assertEquals("INVALID_JSON", r1.getString("error_code"));

        JSONObject r2 = new JSONObject(lines[1]);
        assertEquals(9, r2.getInt("id"));
        assertTrue(r2.getBoolean("ok"));
    }

    @Test
    void dispatchesSlowRequestsConcurrently(@TempDir Path tempDir) throws Exception {
        String slowClass = "com.github.catvod.spider.SlowConcurrentSpider";
        Path jarPath = buildSlowSpiderJar(tempDir.resolve("slow-build"));
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        String req1 = new JSONObject()
                .put("id", 101)
                .put("op", "search")
                .put("jar_path", jarPath.toString())
                .put("class_name", slowClass)
                .put("params", new JSONObject().put("key", "alpha").put("quick", false))
                .toString();
        String req2 = new JSONObject()
                .put("id", 102)
                .put("op", "search")
                .put("jar_path", jarPath.toString())
                .put("class_name", slowClass)
                .put("params", new JSONObject().put("key", "beta").put("quick", false))
                .toString();
        String shutdownReq = new JSONObject()
                .put("id", 103)
                .put("op", "shutdown")
                .toString();

        String inputPayload = String.join("\n", req1, req2, shutdownReq) + "\n";
        ByteArrayInputStream in = new ByteArrayInputStream(inputPayload.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        long elapsedMs;
        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            // Warm up class loading so timing reflects request dispatch concurrency.
            host.search(jarPath, slowClass, "", "warmup", false, null);

            long startNanos = System.nanoTime();
            new IpcServer(host).serve(in, out);
            elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        }

        assertTrue(
                elapsedMs < 850L,
                "Two 500ms requests should execute concurrently in <850ms, took " + elapsedMs + "ms"
        );

        String[] lines = out.toString(StandardCharsets.UTF_8).trim().split("\\R");
        assertEquals(3, lines.length, "Expected 2 search responses plus shutdown response");

        Map<Integer, JSONObject> byId = new HashMap<>();
        for (String line : lines) {
            JSONObject obj = new JSONObject(line);
            byId.put(obj.getInt("id"), obj);
        }

        assertTrue(byId.get(101).getBoolean("ok"));
        assertTrue(byId.get(101).getString("data").contains("alpha"));
        assertTrue(byId.get(102).getBoolean("ok"));
        assertTrue(byId.get(102).getString("data").contains("beta"));
        assertTrue(byId.get(103).getBoolean("ok"));
        assertEquals("bye", byId.get(103).getString("data"));
    }

    @Test
    void forwardsCamelCaseAndSnakeCaseVipFlagsAndSiteKeyInIpcRequests(@TempDir Path tempDir) throws Exception {
        Path jarPath = TestJarBuilder.buildSampleSpiderJar(tempDir.resolve("ipc-vip-build"));
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        String playCamel = new JSONObject()
                .put("id", 1)
                .put("op", "play")
                .put("jar_path", jarPath.toString())
                .put("class_name", TestJarBuilder.SAMPLE_SPIDER_CLASS)
                .put("site_key", "custom_ipc_key")
                .put("params", new JSONObject()
                        .put("flag", "qq")
                        .put("id", "ep1")
                        .put("vipFlags", List.of("qq", "iqiyi", "youku")))
                .toString();
        String playSnake = new JSONObject()
                .put("id", 2)
                .put("op", "play")
                .put("jar_path", jarPath.toString())
                .put("class_name", TestJarBuilder.SAMPLE_SPIDER_CLASS)
                .put("params", new JSONObject()
                        .put("flag", "mgtv")
                        .put("id", "ep2")
                        .put("vip_flags", List.of("mgtv", "bilibili")))
                .toString();
        String shutdown = new JSONObject().put("id", 3).put("op", "shutdown").toString();

        String payload = String.join("\n", playCamel, playSnake, shutdown) + "\n";
        ByteArrayInputStream in = new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            new IpcServer(host).serve(in, out);
        }

        String[] lines = out.toString(StandardCharsets.UTF_8).trim().split("\\R");
        assertEquals(3, lines.length);

        Map<Integer, JSONObject> byId = new HashMap<>();
        for (String line : lines) {
            JSONObject obj = new JSONObject(line);
            byId.put(obj.getInt("id"), obj);
        }

        JSONObject r1Data = new JSONObject(byId.get(1).getString("data"));
        assertEquals(3, r1Data.getInt("vip_count"));

        JSONObject r2Data = new JSONObject(byId.get(2).getString("data"));
        assertEquals(2, r2Data.getInt("vip_count"));
    }

    private static Path buildSlowSpiderJar(Path workDir) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("System JavaCompiler is unavailable (JDK required)");
        }

        Path srcDir = workDir.resolve("src");
        Path outDir = workDir.resolve("classes");
        Files.createDirectories(srcDir.resolve("com/github/catvod/spider"));
        Files.createDirectories(outDir);

        String source = """
                package com.github.catvod.spider;

                import com.github.catvod.crawler.Spider;
                import org.json.JSONArray;
                import org.json.JSONObject;

                public class SlowConcurrentSpider extends Spider {
                    @Override
                    public String searchContent(String key, boolean quick) {
                        if (!"warmup".equals(key)) {
                            try {
                                Thread.sleep(500L);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        JSONObject root = new JSONObject();
                        JSONArray list = new JSONArray();
                        list.put(new JSONObject().put("vod_id", "slow-" + key).put("vod_name", "Result " + key));
                        root.put("list", list);
                        return root.toString();
                    }
                }
                """;

        Path javaFile = srcDir.resolve("com/github/catvod/spider/SlowConcurrentSpider.java");
        Files.writeString(javaFile, source, StandardCharsets.UTF_8);

        String classpath = System.getProperty("java.class.path");
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            Iterable<? extends javax.tools.JavaFileObject> units = fm.getJavaFileObjects(javaFile.toFile());
            List<String> options = List.of("-cp", classpath, "-d", outDir.toString());
            Boolean ok = compiler.getTask(null, fm, null, options, null, units).call();
            if (!Boolean.TRUE.equals(ok)) {
                throw new IllegalStateException("Failed to compile SlowConcurrentSpider.java");
            }
        }

        Path jarPath = workDir.resolve("slow-spider.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath));
             Stream<Path> walk = Files.walk(outDir)) {
            List<Path> classFiles = walk.filter(Files::isRegularFile).toList();
            for (Path file : classFiles) {
                String entryName = outDir.relativize(file).toString().replace('\\', '/');
                jos.putNextEntry(new JarEntry(entryName));
                jos.write(Files.readAllBytes(file));
                jos.closeEntry();
            }
        }
        return jarPath;
    }
}
