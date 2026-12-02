package com.irisoptic.jarhost.loader;

import android.util.Log;
import com.github.catvod.Init;
import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderApi;
import com.irisoptic.jarhost.desktop.DesktopContext;
import com.irisoptic.jarhost.dex.DexConversionException;
import com.irisoptic.jarhost.dex.DexConverter;
import com.irisoptic.jarhost.dex.InProcessDex2JarConverter;
import com.irisoptic.jarhost.inspect.InspectionResult;
import com.irisoptic.jarhost.inspect.InspectionStatus;
import com.irisoptic.jarhost.inspect.PluginInspector;
import com.irisoptic.jarhost.proxy.OnDemandLocalProxyServer;
import com.irisoptic.jarhost.proxy.PluginProxyBridge;
import java.io.Closeable;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntSupplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Local desktop host that inspects, loads, caches, and executes CatVod {@link Spider} JAR plugins.
 */
public final class JarSpiderHost implements Closeable {
    private static final String TAG = "JarSpiderHost";
    private static final String DEFAULT_SPIDER_PACKAGE = "com.github.catvod.spider.";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private final DesktopContext context;
    private final PluginInspector inspector;
    private final DexConverter dexConverter;
    private final Duration callTimeout;
    private final Map<Path, SpiderClassLoader> jarClassLoaders = new ConcurrentHashMap<>();
    private final Map<SpiderKey, LoadedSpider> loadedSpiders = new ConcurrentHashMap<>();
    private final PluginProxyBridge proxyBridge = new PluginProxyBridge();
    private final OnDemandLocalProxyServer proxyServer;
    private final IntSupplier proxyPortProvider;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "jar-spider-exec");
        t.setDaemon(true);
        return t;
    });

    public JarSpiderHost(DesktopContext context) {
        this(
                context,
                new PluginInspector(),
                new InProcessDex2JarConverter(context.getCacheDir().toPath().resolve("dex2jar")),
                DEFAULT_TIMEOUT
        );
    }

    public JarSpiderHost(
            DesktopContext context,
            PluginInspector inspector,
            DexConverter dexConverter,
            Duration callTimeout
    ) {
        this.context = Objects.requireNonNull(context, "context must not be null");
        this.inspector = Objects.requireNonNull(inspector, "inspector must not be null");
        this.dexConverter = Objects.requireNonNull(dexConverter, "dexConverter must not be null");
        this.callTimeout = callTimeout == null ? DEFAULT_TIMEOUT : callTimeout;
        this.proxyServer = new OnDemandLocalProxyServer(
                params -> proxyBridge.route(params, loadedSpiders.values()),
                proxyBridge::syncPort
        );
        this.proxyPortProvider = this.proxyServer::ensureStarted;
        Proxy.bindPortProvider(this.proxyPortProvider);
        Init.init(this.context);
    }

    public boolean isProxyRunning() {
        return proxyServer.isRunning();
    }

    public int getProxyPort() {
        return proxyServer.getPort();
    }

    public ClassLoader getJarClassLoader(Path jarPath) {
        if (jarPath == null) {
            return null;
        }
        return jarClassLoaders.get(jarPath.toAbsolutePath().normalize());
    }

    public InspectionResult inspect(Path jarPath) {
        return inspector.inspect(jarPath);
    }

    public String home(Path jarPath, String className, String ext, boolean filter) throws Exception {
        return home(jarPath, className, ext, null, filter);
    }

    public String home(Path jarPath, String className, String ext, String siteKey, boolean filter) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext, siteKey);
        return runWithTimeout(() -> {
            String homeJson = nonNull(loaded.spider().homeContent(filter));
            String merged = mergeHomeVideoFallback(loaded.spider(), homeJson);
            return proxyBridge.rewriteUrls(merged, effectiveSiteKey(loaded), proxyPortProvider);
        });
    }

    public String list(
            Path jarPath,
            String className,
            String ext,
            String tid,
            String pg,
            boolean filter,
            HashMap<String, String> extend
    ) throws Exception {
        return list(jarPath, className, ext, null, tid, pg, filter, extend);
    }

    public String list(
            Path jarPath,
            String className,
            String ext,
            String siteKey,
            String tid,
            String pg,
            boolean filter,
            HashMap<String, String> extend
    ) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext, siteKey);
        HashMap<String, String> safeExtend = extend == null ? new HashMap<>() : new HashMap<>(extend);
        String page = (pg == null || pg.isBlank()) ? "1" : pg;
        return runWithTimeout(() -> proxyBridge.rewriteUrls(
                nonNull(loaded.spider().categoryContent(tid, page, filter, safeExtend)),
                effectiveSiteKey(loaded),
                proxyPortProvider
        ));
    }

    public String search(
            Path jarPath,
            String className,
            String ext,
            String key,
            boolean quick,
            String pg
    ) throws Exception {
        return search(jarPath, className, ext, null, key, quick, pg);
    }

    public String search(
            Path jarPath,
            String className,
            String ext,
            String siteKey,
            String key,
            boolean quick,
            String pg
    ) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext, siteKey);
        return runWithTimeout(() -> {
            String raw = (pg != null && !pg.isBlank())
                    ? nonNull(loaded.spider().searchContent(key, quick, pg))
                    : nonNull(loaded.spider().searchContent(key, quick));
            return proxyBridge.rewriteUrls(raw, effectiveSiteKey(loaded), proxyPortProvider);
        });
    }

    public String detail(Path jarPath, String className, String ext, List<String> ids) throws Exception {
        return detail(jarPath, className, ext, null, ids);
    }

    public String detail(Path jarPath, String className, String ext, String siteKey, List<String> ids)
            throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext, siteKey);
        List<String> safeIds = ids == null ? Collections.emptyList() : List.copyOf(ids);
        return runWithTimeout(() -> proxyBridge.rewriteUrls(
                nonNull(loaded.spider().detailContent(safeIds)),
                effectiveSiteKey(loaded),
                proxyPortProvider
        ));
    }

    public String play(
            Path jarPath,
            String className,
            String ext,
            String flag,
            String id,
            List<String> vipFlags
    ) throws Exception {
        return play(jarPath, className, ext, null, flag, id, vipFlags);
    }

    public String play(
            Path jarPath,
            String className,
            String ext,
            String siteKey,
            String flag,
            String id,
            List<String> vipFlags
    ) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext, siteKey);
        List<String> safeVip = vipFlags == null ? Collections.emptyList() : List.copyOf(vipFlags);
        return runWithTimeout(() -> proxyBridge.rewriteUrls(
                nonNull(loaded.spider().playerContent(flag, id, safeVip)),
                effectiveSiteKey(loaded),
                proxyPortProvider
        ));
    }

    private LoadedSpider getOrLoad(Path jarPath, String className, String ext, String siteKey)
            throws SpiderLoadException {
        if (jarPath == null) {
            throw new SpiderLoadException("INVALID_REQUEST", "jar_path is required");
        }
        if (className == null || className.isBlank()) {
            throw new SpiderLoadException("INVALID_REQUEST", "class_name is required");
        }
        Path normalized = jarPath.toAbsolutePath().normalize();
        String trimmedClass = className.trim();
        String safeExt = ext == null ? "" : ext;
        String resolvedSiteKey = (siteKey == null || siteKey.isBlank())
                ? deriveSiteKey(trimmedClass)
                : siteKey.trim();
        SpiderKey key = new SpiderKey(normalized, trimmedClass, safeExt, resolvedSiteKey);

        LoadedSpider existing = loadedSpiders.get(key);
        if (existing != null) {
            return existing;
        }

        synchronized (this) {
            existing = loadedSpiders.get(key);
            if (existing != null) {
                return existing;
            }
            LoadedSpider created = loadNew(normalized, trimmedClass, safeExt, resolvedSiteKey);
            loadedSpiders.put(key, created);
            return created;
        }
    }

    private SpiderClassLoader getOrCreateJarClassLoader(Path normalizedJarPath) throws SpiderLoadException {
        SpiderClassLoader existing = jarClassLoaders.get(normalizedJarPath);
        if (existing != null) {
            return existing;
        }
        InspectionResult inspection = inspector.inspect(normalizedJarPath);
        Path runnableJar = resolveRunnableJar(inspection);
        SpiderClassLoader created = null;
        try {
            URL jarUrl = runnableJar.toUri().toURL();
            created = new SpiderClassLoader(new URL[]{jarUrl}, JarSpiderHost.class.getClassLoader());
            Init.init(context);
            initPluginInitClass(created, "com.github.catvod.Init");
            initPluginInitClass(created, "com.github.catvod.spider.Init");
            proxyBridge.registerJar(normalizedJarPath, created, proxyServer.getPort());
            jarClassLoaders.put(normalizedJarPath, created);
            return created;
        } catch (Throwable ex) {
            closeQuietly(created);
            Throwable root = unwrapRootCause(ex);
            if (root instanceof UnsatisfiedLinkError) {
                throw new SpiderLoadException("UNSUPPORTED_NATIVE_LIB", buildRuntimeNativeError(root), ex);
            }
            throw new SpiderLoadException(
                    "SPIDER_INIT_FAILED",
                    formatThrowable("Failed to initialize plugin class loader", ex),
                    ex
            );
        }
    }

    private LoadedSpider loadNew(Path jarPath, String className, String ext, String siteKey)
            throws SpiderLoadException {
        SpiderClassLoader classLoader = getOrCreateJarClassLoader(jarPath);
        try {
            Class<?> rawClass = loadSpiderClass(classLoader, className);
            if (!Spider.class.isAssignableFrom(rawClass)) {
                throw new SpiderLoadException(
                        "INVALID_SPIDER_CLASS",
                        "Class does not extend com.github.catvod.crawler.Spider: " + rawClass.getName()
                );
            }
            Spider spider = (Spider) rawClass.getDeclaredConstructor().newInstance();
            spider.siteKey = siteKey;
            spider.initApi(new SpiderApi(proxyPortProvider));
            spider.init(context, ext);
            return new LoadedSpider(spider, classLoader, className);
        } catch (SpiderLoadException ex) {
            throw ex;
        } catch (ClassNotFoundException ex) {
            InspectionResult recheck = inspector.inspect(jarPath, className);
            if (recheck.status() == InspectionStatus.UNSUPPORTED_NATIVE_LIB) {
                throw new SpiderLoadException("UNSUPPORTED_NATIVE_LIB", recheck.message(), ex);
            }
            throw new SpiderLoadException("CLASS_NOT_FOUND", "Spider class not found: " + className, ex);
        } catch (Throwable ex) {
            Throwable root = unwrapRootCause(ex);
            if (root instanceof UnsatisfiedLinkError) {
                throw new SpiderLoadException("UNSUPPORTED_NATIVE_LIB", buildRuntimeNativeError(root), ex);
            }
            throw new SpiderLoadException(
                    "SPIDER_INIT_FAILED",
                    formatThrowable("Failed to initialize spider", ex),
                    ex
            );
        }
    }

    private void initPluginInitClass(ClassLoader loader, String initClassName) {
        try {
            Class<?> initClass = loader.loadClass(initClassName);
            if (initClass == Init.class) {
                return;
            }
            Method initMethod = initClass.getMethod("init", android.content.Context.class);
            initMethod.invoke(null, context);
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            // Optional plugin-bundled Init class.
        } catch (Throwable ex) {
            // Best-effort plugin Init (e.g. Linux chmod calls on Windows); log and continue.
            Log.w(TAG, formatThrowable("Non-fatal error in " + initClassName + ".init(Context)", ex));
        }
    }

    private static String mergeHomeVideoFallback(Spider spider, String homeJson) {
        if (homeJson.isBlank()) {
            try {
                return nonNull(spider.homeVideoContent());
            } catch (Throwable ignored) {
                return homeJson;
            }
        }
        try {
            JSONObject homeObj = new JSONObject(homeJson);
            JSONArray existingList = homeObj.optJSONArray("list");
            if (existingList != null && !existingList.isEmpty()) {
                return homeJson;
            }
            String videoJson = nonNull(spider.homeVideoContent());
            if (videoJson.isBlank()) {
                return homeJson;
            }
            JSONObject videoObj = new JSONObject(videoJson);
            JSONArray videoList = videoObj.optJSONArray("list");
            if (videoList != null && !videoList.isEmpty()) {
                homeObj.put("list", videoList);
                return homeObj.toString();
            }
            return homeJson;
        } catch (JSONException ignored) {
            return homeJson;
        } catch (Throwable ignored) {
            return homeJson;
        }
    }

    public static Throwable unwrapRootCause(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 16) {
            Throwable next = null;
            if (current instanceof InvocationTargetException ite) {
                next = ite.getTargetException();
            } else if (current instanceof ExceptionInInitializerError eiie) {
                next = eiie.getException();
            } else if (current instanceof ExecutionException ee) {
                next = ee.getCause();
            } else if (current.getCause() != null && current.getCause() != current) {
                next = current.getCause();
            }
            if (next == null) {
                break;
            }
            current = next;
            depth++;
        }
        return current == null ? throwable : current;
    }

    public static String formatThrowable(String prefix, Throwable throwable) {
        Throwable root = unwrapRootCause(throwable);
        if (root == null) {
            return prefix;
        }
        String className = root.getClass().getName();
        String msg = root.getMessage();
        StringBuilder sb = new StringBuilder();
        if (prefix != null && !prefix.isBlank()) {
            sb.append(prefix).append(": ");
        }
        sb.append(className);
        if (msg != null && !msg.isBlank()) {
            sb.append(": ").append(msg);
        }
        StackTraceElement[] trace = root.getStackTrace();
        if (trace != null && trace.length > 0) {
            sb.append(" [at ").append(trace[0]).append("]");
        }
        return sb.toString();
    }

    private Path resolveRunnableJar(InspectionResult inspection) throws SpiderLoadException {
        InspectionStatus status = inspection.status();
        return switch (status) {
            case READY_JVM -> inspection.jarPath();
            case UNSUPPORTED_NATIVE_LIB -> throw new SpiderLoadException(
                    "UNSUPPORTED_NATIVE_LIB",
                    inspection.message()
            );
            case INVALID_ARCHIVE -> throw new SpiderLoadException(
                    "INVALID_ARCHIVE",
                    inspection.message()
            );
            case NEEDS_DEX2JAR -> {
                try {
                    yield dexConverter.convert(inspection.jarPath());
                } catch (DexConversionException ex) {
                    throw new SpiderLoadException(ex.getErrorCode(), ex.getMessage(), ex);
                }
            }
        };
    }

    private static Class<?> loadSpiderClass(ClassLoader loader, String className) throws ClassNotFoundException {
        if (className.contains(".")) {
            return loader.loadClass(className);
        }

        List<String> candidates;
        if (className.startsWith("csp_") && className.length() > 4) {
            String shortName = className.substring(4);
            candidates = List.of(
                    DEFAULT_SPIDER_PACKAGE + shortName,
                    DEFAULT_SPIDER_PACKAGE + className,
                    shortName,
                    className
            );
        } else {
            candidates = List.of(
                    className,
                    DEFAULT_SPIDER_PACKAGE + className
            );
        }

        ClassNotFoundException last = null;
        for (String candidate : candidates) {
            try {
                return loader.loadClass(candidate);
            } catch (ClassNotFoundException ex) {
                last = ex;
            }
        }
        throw last != null ? last : new ClassNotFoundException(className);
    }

    private <T> T runWithTimeout(Callable<T> task) throws Exception {
        Future<T> future = executor.submit(task);
        try {
            return future.get(callTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw ex;
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            Throwable root = unwrapRootCause(cause);
            if (root instanceof UnsatisfiedLinkError) {
                throw new SpiderLoadException("UNSUPPORTED_NATIVE_LIB", buildRuntimeNativeError(root), cause);
            }
            if (cause instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(cause);
        }
    }

    public static String deriveSiteKey(String className) {
        if (className == null || className.isBlank()) {
            return "";
        }
        String trimmed = className.trim();
        int dot = trimmed.lastIndexOf('.');
        return (dot >= 0 && dot + 1 < trimmed.length()) ? trimmed.substring(dot + 1) : trimmed;
    }

    private static String effectiveSiteKey(LoadedSpider loaded) {
        String key = loaded.spider().siteKey;
        if (key != null && !key.isBlank()) {
            return key.trim();
        }
        return deriveSiteKey(loaded.className());
    }

    private static String buildRuntimeNativeError(Throwable root) {
        String detail = root != null && root.getMessage() != null && !root.getMessage().isBlank()
                ? root.getMessage()
                : "native library";
        return "该站源依赖 Android ARM 原生库（" + detail + "），Windows 桌面端无法直接运行，请在 Android 手机/TV 端使用";
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static void closeQuietly(URLClassLoader loader) {
        if (loader != null) {
            try {
                loader.close();
            } catch (IOException ignored) {
                // Best-effort cleanup on load failure.
            }
        }
    }

    @Override
    public void close() {
        Proxy.unbindPortProvider(proxyPortProvider);
        proxyServer.close();
        for (LoadedSpider loaded : loadedSpiders.values()) {
            loaded.close();
        }
        loadedSpiders.clear();
        proxyBridge.clear();
        for (SpiderClassLoader loader : jarClassLoaders.values()) {
            closeQuietly(loader);
        }
        jarClassLoaders.clear();
        executor.shutdownNow();
    }

    private record SpiderKey(Path jarPath, String className, String ext, String siteKey) {
    }
}
