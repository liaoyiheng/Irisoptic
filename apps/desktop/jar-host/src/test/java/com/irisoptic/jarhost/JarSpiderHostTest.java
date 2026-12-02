package com.irisoptic.jarhost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import android.util.Base64;
import com.irisoptic.jarhost.desktop.DesktopContext;
import com.irisoptic.jarhost.dex.DexConversionException;
import com.irisoptic.jarhost.dex.DexConverter;
import com.irisoptic.jarhost.dex.InProcessDex2JarConverter;
import com.irisoptic.jarhost.inspect.InspectionResult;
import com.irisoptic.jarhost.inspect.InspectionStatus;
import com.irisoptic.jarhost.inspect.PluginInspector;
import com.irisoptic.jarhost.loader.JarSpiderHost;
import com.irisoptic.jarhost.loader.SpiderLoadException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.json.JSONObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class JarSpiderHostTest {

    @Test
    void executesAllFiveSpiderActionsEndToEnd(@TempDir Path tempDir) throws Exception {
        Path jarPath = TestJarBuilder.buildSampleSpiderJar(tempDir.resolve("build"));
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            String ext = "token=abc123";
            String cls = TestJarBuilder.SAMPLE_SPIDER_CLASS;

            JSONObject home = new JSONObject(host.home(jarPath, cls, ext, true));
            assertEquals("Movies", home.getJSONArray("class").getJSONObject(0).getString("type_name"));
            assertTrue(home.getBoolean("filter"));
            assertEquals(ext, home.getString("ext"));
            String decodedPkg = new String(
                    Base64.decode(home.getString("pkg_b64"), Base64.NO_WRAP),
                    StandardCharsets.UTF_8
            );
            assertEquals(ctx.getPackageName(), decodedPkg);

            HashMap<String, String> filters = new HashMap<>();
            filters.put("area", "US");
            JSONObject list = new JSONObject(host.list(jarPath, cls, ext, "1", "2", true, filters));
            assertEquals(2, list.getInt("page"));
            assertEquals("1", list.getString("tid"));
            assertEquals("US", list.getString("area"));
            assertEquals("vid-101", list.getJSONArray("list").getJSONObject(0).getString("vod_id"));

            JSONObject search = new JSONObject(host.search(jarPath, cls, ext, "Matrix", true, null));
            assertEquals("Matrix", search.getString("query"));
            assertTrue(search.getBoolean("quick"));
            assertEquals("Match: Matrix", search.getJSONArray("list").getJSONObject(0).getString("vod_name"));

            JSONObject detail = new JSONObject(host.detail(jarPath, cls, ext, List.of("vid-101", "vid-102")));
            assertEquals("vid-101,vid-102", detail.getJSONArray("list").getJSONObject(0).getString("vod_id"));

            JSONObject play = new JSONObject(host.play(jarPath, cls, ext, "hd", "ep1", List.of("vip1")));
            assertEquals(0, play.getInt("parse"));
            assertEquals("https://cdn.example.invalid/stream?flag=hd&id=ep1", play.getString("url"));
            assertEquals(1, play.getInt("vip_count"));
            assertFalse(host.isProxyRunning(), "Normal spider without Proxy must not open any local port");
            assertEquals(-1, host.getProxyPort());
        }
    }

    @Test
    void rejectsArmNativeLibPlugin(@TempDir Path tempDir) throws Exception {
        Path armJar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("arm.jar"),
                List.of("lib/arm64-v8a/libnative.so")
        );
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            SpiderLoadException ex = assertThrows(
                    SpiderLoadException.class,
                    () -> host.home(armJar, TestJarBuilder.SAMPLE_SPIDER_CLASS, "", true)
            );
            assertEquals("UNSUPPORTED_NATIVE_LIB", ex.getErrorCode());
        }
    }

    @Test
    void usesPluggableDexConverterForDexOnlyArchive(@TempDir Path tempDir) throws Exception {
        Path jvmJar = TestJarBuilder.buildSampleSpiderJar(tempDir.resolve("converted"));
        Path dexJar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("raw-dex.jar"),
                List.of("classes.dex")
        );
        AtomicBoolean converterCalled = new AtomicBoolean(false);
        DexConverter stubConverter = input -> {
            converterCalled.set(true);
            return jvmJar;
        };

        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));
        try (JarSpiderHost host = new JarSpiderHost(ctx, new PluginInspector(), stubConverter, Duration.ofSeconds(10))) {
            JSONObject home = new JSONObject(host.home(dexJar, TestJarBuilder.SAMPLE_SPIDER_CLASS, "", false));
            assertTrue(converterCalled.get());
            assertEquals("Movies", home.getJSONArray("class").getJSONObject(0).getString("type_name"));
        }
    }

    @Test
    void resolvesCspPrefixedClassNameToCatvodSpiderPackage(@TempDir Path tempDir) throws Exception {
        Path jarPath = TestJarBuilder.buildSampleSpiderJar(tempDir.resolve("build"));
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            JSONObject home = new JSONObject(host.home(jarPath, "csp_SampleDesktopSpider", "ext=1", true));
            assertEquals("Movies", home.getJSONArray("class").getJSONObject(0).getString("type_name"));
            assertEquals("ext=1", home.getString("ext"));
        }
    }

    @Test
    void inProcessDexConverterValidatesMissingAndCorruptInputs(@TempDir Path tempDir) throws Exception {
        InProcessDex2JarConverter converter = new InProcessDex2JarConverter(tempDir.resolve("dex-cache"));

        DexConversionException missingEx = assertThrows(
                DexConversionException.class,
                () -> converter.convert(tempDir.resolve("does-not-exist.jar"))
        );
        assertEquals("INVALID_ARCHIVE", missingEx.getErrorCode());

        Path badJar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("bad-dex.jar"),
                List.of("classes.dex")
        );
        DexConversionException corruptEx = assertThrows(
                DexConversionException.class,
                () -> converter.convert(badJar)
        );
        assertEquals("DEX2JAR_FAILED", corruptEx.getErrorCode());
    }

    @Test
    void inProcessDexConverterConvertsRealFanSampleWhenPresent(@TempDir Path tempDir) throws Exception {
        Path fanSample = Path.of("C:\\Users\\DEV-WS01\\AppData\\Local\\Temp\\irisoptic-live-test\\fan.txt");
        Assumptions.assumeTrue(Files.isRegularFile(fanSample), "Local fan.txt sample not present");

        byte[] raw = Files.readAllBytes(fanSample);
        int pkOffset = findZipHeaderOffset(raw);
        assertTrue(pkOffset >= 0, "Expected ZIP header in fan.txt sample");

        Path cleanZip = tempDir.resolve("fan-clean.jar");
        if (pkOffset > 0) {
            byte[] stripped = new byte[raw.length - pkOffset];
            System.arraycopy(raw, pkOffset, stripped, 0, stripped.length);
            Files.write(cleanZip, stripped);
        } else {
            Files.write(cleanZip, raw);
        }

        InProcessDex2JarConverter converter = new InProcessDex2JarConverter(tempDir.resolve("dex-cache"));
        Path converted = converter.convert(cleanZip);
        assertTrue(Files.isRegularFile(converted) && Files.size(converted) > 0);

        InspectionResult inspected = new PluginInspector().inspect(converted);
        assertEquals(InspectionStatus.READY_JVM, inspected.status());
        assertTrue(inspected.classCount() > 0);

        // Second call must hit SHA-256 cache directly.
        Path cached = converter.convert(cleanZip);
        assertEquals(converted, cached);
    }

    @Test
    void sharesSingleClassLoaderAndPluginInitStateAcrossSpidersInSameJar(@TempDir Path tempDir) throws Exception {
        Path jarPath = compileCustomJar(
                tempDir.resolve("shared-jar"),
                "shared.jar",
                Map.of(
                        "com/github/catvod/spider/Init.java", """
                                package com.github.catvod.spider;
                                import android.content.Context;
                                import java.util.concurrent.atomic.AtomicInteger;
                                public final class Init {
                                    public static final AtomicInteger INIT_COUNT = new AtomicInteger();
                                    public static volatile String sharedToken = "";
                                    public static void init(Context context) {
                                        INIT_COUNT.incrementAndGet();
                                    }
                                }
                                """,
                        "com/github/catvod/spider/AlphaSpider.java", """
                                package com.github.catvod.spider;
                                import com.github.catvod.crawler.Spider;
                                import org.json.JSONObject;
                                public class AlphaSpider extends Spider {
                                    @Override
                                    public String homeContent(boolean filter) {
                                        Init.sharedToken = "cookie-from-alpha";
                                        return new JSONObject()
                                                .put("init_count", Init.INIT_COUNT.get())
                                                .put("loader_id", System.identityHashCode(getClass().getClassLoader()))
                                                .toString();
                                    }
                                }
                                """,
                        "com/github/catvod/spider/BetaSpider.java", """
                                package com.github.catvod.spider;
                                import com.github.catvod.crawler.Spider;
                                import org.json.JSONObject;
                                public class BetaSpider extends Spider {
                                    @Override
                                    public String homeContent(boolean filter) {
                                        return new JSONObject()
                                                .put("init_count", Init.INIT_COUNT.get())
                                                .put("shared_token", Init.sharedToken)
                                                .put("loader_id", System.identityHashCode(getClass().getClassLoader()))
                                                .toString();
                                    }
                                }
                                """
                )
        );
        Path nonNormalized = jarPath.getParent().resolve(".").resolve(jarPath.getFileName());
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            JSONObject alpha = new JSONObject(host.home(jarPath, "csp_AlphaSpider", "", false));
            JSONObject beta = new JSONObject(host.home(nonNormalized, "csp_BetaSpider", "", false));

            assertEquals(1, alpha.getInt("init_count"));
            assertEquals(1, beta.getInt("init_count"));
            assertEquals("cookie-from-alpha", beta.getString("shared_token"));
            assertEquals(alpha.getInt("loader_id"), beta.getInt("loader_id"));
            ClassLoader cl1 = host.getJarClassLoader(jarPath);
            ClassLoader cl2 = host.getJarClassLoader(nonNormalized);
            assertNotNull(cl1);
            assertSame(cl1, cl2);
            assertFalse(host.isProxyRunning());
        }
    }

    @Test
    void lazilyStartsProxyRewritesDeadPortAndServesSpiderProxyResponse(@TempDir Path tempDir) throws Exception {
        Path jarPath = compileCustomJar(
                tempDir.resolve("proxy-jar"),
                "proxy-demo.jar",
                Map.of(
                        "com/github/catvod/spider/DemoProxySpider.java", """
                                package com.github.catvod.spider;
                                import android.content.Context;
                                import com.github.catvod.crawler.Spider;
                                import java.io.ByteArrayInputStream;
                                import java.nio.charset.StandardCharsets;
                                import java.util.List;
                                import java.util.Map;
                                import org.json.JSONObject;
                                public class DemoProxySpider extends Spider {
                                    @Override
                                    public void init(Context context) {
                                        this.siteKey = "demo";
                                    }
                                    @Override
                                    public String homeContent(boolean filter) {
                                        return new JSONObject().put("ok", true).toString();
                                    }
                                    @Override
                                    public String playerContent(String flag, String id, List<String> vipFlags) {
                                        String url = "scheme".equals(flag)
                                                ? "proxy://do=demo&id=" + id
                                                : "http://127.0.0.1:-1/proxy?do=demo&id=" + id;
                                        return new JSONObject().put("parse", 0).put("url", url).toString();
                                    }
                                    @Override
                                    public Object[] proxy(Map<String, String> params) {
                                        String body = "#EXTM3U\\n" + params.get("id") + "|" + params.get("range");
                                        return new Object[]{
                                                200,
                                                "application/vnd.apple.mpegurl",
                                                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)),
                                                Map.of("X-Proxy-Source", "demo-spider")
                                        };
                                    }
                                }
                                """
                )
        );
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            host.home(jarPath, "csp_DemoProxySpider", "", false);
            assertFalse(host.isProxyRunning(), "Proxy server must remain stopped before play() triggers it");

            JSONObject playDead = new JSONObject(host.play(jarPath, "csp_DemoProxySpider", "", "dead", "ep1", List.of()));
            assertTrue(host.isProxyRunning());
            int port = host.getProxyPort();
            assertTrue(port > 0);
            String rewrittenUrl = playDead.getString("url");
            assertEquals("http://127.0.0.1:" + port + "/proxy?do=demo&id=ep1&siteKey=demo", rewrittenUrl);

            HttpURLConnection conn = (HttpURLConnection) URI.create(rewrittenUrl).toURL().openConnection();
            conn.setRequestProperty("Range", "bytes=0-63");
            assertEquals(200, conn.getResponseCode());
            assertEquals("application/vnd.apple.mpegurl", conn.getHeaderField("Content-Type"));
            assertEquals("demo-spider", conn.getHeaderField("X-Proxy-Source"));
            assertEquals("#EXTM3U\nep1|bytes=0-63", new String(conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            conn.disconnect();

            JSONObject playScheme = new JSONObject(host.play(jarPath, "csp_DemoProxySpider", "", "scheme", "ep2", List.of()));
            String schemeUrl = playScheme.getString("url");
            assertEquals("http://127.0.0.1:" + port + "/proxy?do=demo&id=ep2&siteKey=demo", schemeUrl);
            HttpURLConnection conn2 = (HttpURLConnection) URI.create(schemeUrl).toURL().openConnection();
            assertEquals(200, conn2.getResponseCode());
            assertEquals("#EXTM3U\nep2|null", new String(conn2.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            conn2.disconnect();
        }
    }

    @Test
    void bridgesCatvodProxyShimAndPluginStaticProxyFallback(@TempDir Path tempDir) throws Exception {
        Path jarPath = compileCustomJar(
                tempDir.resolve("shim-proxy-jar"),
                "shim-proxy.jar",
                Map.of(
                        "com/github/catvod/spider/Proxy.java", """
                                package com.github.catvod.spider;
                                import java.io.ByteArrayInputStream;
                                import java.nio.charset.StandardCharsets;
                                import java.util.Map;
                                public class Proxy {
                                    public static int port = -1;
                                    public static Object[] proxy(Map<String, String> params) {
                                        String body = "plugin-proxy:" + port + ":" + params.get("token");
                                        return new Object[]{
                                                200,
                                                "text/plain; charset=utf-8",
                                                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)),
                                                Map.of("X-Handler", "plugin-static-proxy")
                                        };
                                    }
                                }
                                """,
                        "com/github/catvod/spider/ShimUserSpider.java", """
                                package com.github.catvod.spider;
                                import com.github.catvod.crawler.Spider;
                                import java.util.List;
                                import org.json.JSONObject;
                                public class ShimUserSpider extends Spider {
                                    @Override
                                    public String homeContent(boolean filter) {
                                        return new JSONObject().put("plugin_port", Proxy.port).toString();
                                    }
                                    @Override
                                    public String playerContent(String flag, String id, List<String> vipFlags) {
                                        String url = com.github.catvod.Proxy.getUrl() + "?do=staticfallback&token=" + id;
                                        return new JSONObject()
                                                .put("parse", 0)
                                                .put("url", url)
                                                .put("injected_plugin_port", Proxy.port)
                                                .toString();
                                    }
                                }
                                """
                )
        );
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            JSONObject home = new JSONObject(host.home(jarPath, "csp_ShimUserSpider", "", false));
            assertEquals(-1, home.getInt("plugin_port"));
            assertFalse(host.isProxyRunning());

            JSONObject play = new JSONObject(host.play(jarPath, "csp_ShimUserSpider", "", "raw", "xyz", List.of()));
            assertTrue(host.isProxyRunning());
            int port = host.getProxyPort();
            assertEquals(port, play.getInt("injected_plugin_port"));
            String url = play.getString("url");
            assertEquals("http://127.0.0.1:" + port + "/proxy?do=staticfallback&token=xyz&siteKey=csp_ShimUserSpider", url);

            HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            assertEquals(200, conn.getResponseCode());
            assertEquals("plugin-static-proxy", conn.getHeaderField("X-Handler"));
            assertEquals("plugin-proxy:" + port + ":xyz",
                    new String(conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            conn.disconnect();
        }
    }

    @Test
    void supportsSpiderApiProxyLocalBundledProxyNonFatalInitAndAllFiveActionRewrites(@TempDir Path tempDir)
            throws Exception {
        Path jarPath = compileCustomJar(
                tempDir.resolve("full-compat-jar"),
                "full-compat.jar",
                Map.of(
                        "com/github/catvod/spider/Init.java", """
                                package com.github.catvod.spider;
                                import android.content.Context;
                                import java.io.IOException;
                                public final class Init {
                                    public static void init(Context context) throws Exception {
                                        throw new IOException("Cannot run program \\"chmod\\": error=2");
                                    }
                                }
                                """,
                        "com/github/catvod/Proxy.java", """
                                package com.github.catvod;
                                public final class Proxy {
                                    private static volatile int port = -1;
                                    public static void set(int p) { port = p; }
                                    public static int getPort() { return port; }
                                    public static String getUrl() { return "http://127.0.0.1:" + port + "/proxy"; }
                                    public static String getUrl(boolean local) { return getUrl(); }
                                    public static String getProxyUrl() { return getUrl(); }
                                }
                                """,
                        "com/github/catvod/spider/CompatSpider.java", """
                                package com.github.catvod.spider;
                                import android.content.Context;
                                import android.content.pm.PackageInfo;
                                import android.content.pm.PackageManager;
                                import android.net.ConnectivityManager;
                                import com.github.catvod.Proxy;
                                import com.github.catvod.crawler.Spider;
                                import java.io.ByteArrayInputStream;
                                import java.nio.charset.StandardCharsets;
                                import java.util.HashMap;
                                import java.util.List;
                                import java.util.Map;
                                import org.json.JSONArray;
                                import org.json.JSONObject;
                                public class CompatSpider extends Spider {
                                    private int sigCount = 0;
                                    private boolean hasAssets = false;
                                    private boolean netConnected = false;
                                    @Override
                                    public void init(Context context, String extend) throws Exception {
                                        PackageInfo pi = context.getPackageManager().getPackageInfo(
                                                context.getPackageName(), PackageManager.GET_SIGNATURES);
                                        this.sigCount = pi.signatures.length;
                                        this.hasAssets = context.getResources().getAssets() != null;
                                        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(
                                                Context.CONNECTIVITY_SERVICE);
                                        this.netConnected = cm != null && cm.getActiveNetworkInfo().isConnected();
                                    }
                                    @Override
                                    public String homeContent(boolean filter) {
                                        return new JSONObject()
                                                .put("siteKey", this.siteKey)
                                                .put("sigCount", sigCount)
                                                .put("hasAssets", hasAssets)
                                                .put("netConnected", netConnected)
                                                .put("list", new JSONArray().put(new JSONObject()
                                                        .put("vod_id", "v1")
                                                        .put("vod_pic", "http://127.0.0.1:9978/proxy?do=img&id=1")))
                                                .toString();
                                    }
                                    @Override
                                    public String categoryContent(String tid, String pg, boolean filter,
                                            HashMap<String, String> extend) {
                                        return new JSONObject()
                                                .put("list", new JSONArray().put(new JSONObject()
                                                        .put("vod_id", "v2")
                                                        .put("vod_pic", "http://localhost:9978/proxy?do=img&siteKey=keep&id=2")))
                                                .toString();
                                    }
                                    @Override
                                    public String searchContent(String key, boolean quick) {
                                        return new JSONObject()
                                                .put("list", new JSONArray().put(new JSONObject()
                                                        .put("vod_id", "v3")
                                                        .put("vod_pic", "proxy://do=img&id=3")))
                                                .toString();
                                    }
                                    @Override
                                    public String detailContent(List<String> ids) {
                                        return new JSONObject()
                                                .put("list", new JSONArray().put(new JSONObject()
                                                        .put("vod_id", "v1")
                                                        .put("vod_play_url", "EP1$proxy://do=ep&id=1#EP2$http://127.0.0.1:-1/proxy?do=ep&id=2")))
                                                .toString();
                                    }
                                    @Override
                                    public String playerContent(String flag, String id, List<String> vipFlags) {
                                        api.log("CompatSpider play");
                                        return new JSONObject()
                                                .put("parse", 0)
                                                .put("api_addr", api.getAddress(true))
                                                .put("bundled_proxy_port", Proxy.getPort())
                                                .put("url", Proxy.getProxyUrl() + "?do=local&id=" + id)
                                                .toString();
                                    }
                                    @Override
                                    public Object[] proxyLocal(Map<String, String> params) {
                                        String body = "proxyLocal:" + params.get("siteKey") + ":" + params.get("id");
                                        return new Object[]{
                                                200,
                                                "text/plain; charset=utf-8",
                                                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)),
                                                Map.of("X-Proxy-Method", "proxyLocal")
                                        };
                                    }
                                }
                                """
                )
        );
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));

        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            JSONObject home = new JSONObject(host.home(jarPath, "csp_CompatSpider", "", "custom_site", true));
            int port = host.getProxyPort();
            assertTrue(port > 0);
            assertEquals("custom_site", home.getString("siteKey"));
            assertTrue(home.getInt("sigCount") > 0);
            assertTrue(home.getBoolean("hasAssets"));
            assertTrue(home.getBoolean("netConnected"));
            assertEquals(
                    "http://127.0.0.1:" + port + "/proxy?do=img&id=1&siteKey=custom_site",
                    home.getJSONArray("list").getJSONObject(0).getString("vod_pic")
            );

            JSONObject list = new JSONObject(host.list(jarPath, "csp_CompatSpider", "", "custom_site", "1", "1", false, null));
            assertEquals(
                    "http://127.0.0.1:" + port + "/proxy?do=img&siteKey=keep&id=2",
                    list.getJSONArray("list").getJSONObject(0).getString("vod_pic")
            );

            JSONObject search = new JSONObject(host.search(jarPath, "csp_CompatSpider", "", "custom_site", "q", false, null));
            assertEquals(
                    "http://127.0.0.1:" + port + "/proxy?do=img&id=3&siteKey=custom_site",
                    search.getJSONArray("list").getJSONObject(0).getString("vod_pic")
            );

            JSONObject detail = new JSONObject(host.detail(jarPath, "csp_CompatSpider", "", "custom_site", List.of("v1")));
            assertEquals(
                    "EP1$http://127.0.0.1:" + port + "/proxy?do=ep&id=1&siteKey=custom_site"
                            + "#EP2$http://127.0.0.1:" + port + "/proxy?do=ep&id=2&siteKey=custom_site",
                    detail.getJSONArray("list").getJSONObject(0).getString("vod_play_url")
            );

            JSONObject play = new JSONObject(host.play(jarPath, "csp_CompatSpider", "", "custom_site", "f", "ep9", List.of()));
            assertEquals("http://127.0.0.1:" + port, play.getString("api_addr"));
            assertEquals(port, play.getInt("bundled_proxy_port"));
            String playUrl = play.getString("url");
            assertEquals("http://127.0.0.1:" + port + "/proxy?do=local&id=ep9&siteKey=custom_site", playUrl);

            HttpURLConnection conn = (HttpURLConnection) URI.create(playUrl).toURL().openConnection();
            assertEquals(200, conn.getResponseCode());
            assertEquals("proxyLocal", conn.getHeaderField("X-Proxy-Method"));
            assertEquals("proxyLocal:custom_site:ep9",
                    new String(conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            conn.disconnect();
        }
    }

    @Test
    void surfacesUnsatisfiedLinkErrorAsUnsupportedNativeLib(@TempDir Path tempDir) throws Exception {
        Path jarPath = compileCustomJar(
                tempDir.resolve("native-err-jar"),
                "native-err.jar",
                Map.of(
                        "com/github/catvod/spider/NativeThrowSpider.java", """
                                package com.github.catvod.spider;
                                import com.github.catvod.crawler.Spider;
                                public class NativeThrowSpider extends Spider {
                                    @Override
                                    public String homeContent(boolean filter) {
                                        throw new UnsatisfiedLinkError("no wexguard in java.library.path");
                                    }
                                }
                                """
                )
        );
        DesktopContext ctx = new DesktopContext(tempDir.resolve("host-data"));
        try (JarSpiderHost host = new JarSpiderHost(ctx)) {
            SpiderLoadException ex = assertThrows(
                    SpiderLoadException.class,
                    () -> host.home(jarPath, "csp_NativeThrowSpider", "", false)
            );
            assertEquals("UNSUPPORTED_NATIVE_LIB", ex.getErrorCode());
            assertTrue(ex.getMessage().contains("Android ARM"));
        }
    }

    private static Path compileCustomJar(Path workDir, String jarName, Map<String, String> sources) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "System JavaCompiler is unavailable");
        Path srcDir = workDir.resolve("src");
        Path outDir = workDir.resolve("classes");
        Files.createDirectories(outDir);

        List<Path> javaFiles = new ArrayList<>();
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            Path file = srcDir.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            javaFiles.add(file);
        }

        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var units = fm.getJavaFileObjectsFromPaths(javaFiles);
            List<String> options = List.of("-cp", System.getProperty("java.class.path"), "-d", outDir.toString());
            Boolean ok = compiler.getTask(null, fm, null, options, null, units).call();
            assertTrue(Boolean.TRUE.equals(ok), "Failed to compile test jar sources: " + jarName);
        }

        Path jarPath = workDir.resolve(jarName);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath));
             Stream<Path> walk = Files.walk(outDir)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String entryName = outDir.relativize(file).toString().replace('\\', '/');
                jos.putNextEntry(new JarEntry(entryName));
                jos.write(Files.readAllBytes(file));
                jos.closeEntry();
            }
        }
        return jarPath;
    }

    private static int findZipHeaderOffset(byte[] data) {
        int limit = Math.min(data.length, 65536);
        for (int i = 0; i <= limit - 4; i++) {
            if (data[i] == 0x50 && data[i + 1] == 0x4B && data[i + 2] == 0x03 && data[i + 3] == 0x04) {
                return i;
            }
        }
        return -1;
    }
}
