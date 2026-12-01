package com.irisoptic.jarhost.loader;

import com.github.catvod.Init;
import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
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
        LoadedSpider loaded = getOrLoad(jarPath, className, ext);
        return runWithTimeout(() -> {
            String homeJson = nonNull(loaded.spider().homeContent(filter));
            return mergeHomeVideoFallback(loaded.spider(), homeJson);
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
        LoadedSpider loaded = getOrLoad(jarPath, className, ext);
        HashMap<String, String> safeExtend = extend == null ? new HashMap<>() : new HashMap<>(extend);
        String page = (pg == null || pg.isBlank()) ? "1" : pg;
        return runWithTimeout(() -> nonNull(loaded.spider().categoryContent(tid, page, filter, safeExtend)));
    }

    public String search(
            Path jarPath,
            String className,
            String ext,
            String key,
            boolean quick,
            String pg
    ) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext);
        return runWithTimeout(() -> {
            if (pg != null && !pg.isBlank()) {
                return nonNull(loaded.spider().searchContent(key, quick, pg));
            }
            return nonNull(loaded.spider().searchContent(key, quick));
        });
    }

    public String detail(Path jarPath, String className, String ext, List<String> ids) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext);
        List<String> safeIds = ids == null ? Collections.emptyList() : List.copyOf(ids);
        return runWithTimeout(() -> nonNull(loaded.spider().detailContent(safeIds)));
    }

    public String play(
            Path jarPath,
            String className,
            String ext,
            String flag,
            String id,
            List<String> vipFlags
    ) throws Exception {
        LoadedSpider loaded = getOrLoad(jarPath, className, ext);
        List<String> safeVip = vipFlags == null ? Collections.emptyList() : List.copyOf(vipFlags);
        return runWithTimeout(() -> proxyBridge.rewritePlayUrls(
                nonNull(loaded.spider().playerContent(flag, id, safeVip)),
                proxyPortProvider
        ));
    }

    private LoadedSpider getOrLoad(Path jarPath, String className, String ext) throws SpiderLoadException {
        if (jarPath == null) {
            throw new SpiderLoadException("INVALID_REQUEST", "jar_path is required");
        }
        if (className == null || className.isBlank()) {
            throw new SpiderLoadException("INVALID_REQUEST", "class_name is required");
        }
        Path normalized = jarPath.toAbsolutePath().normalize();
        String safeExt = ext == null ? "" : ext;
        SpiderKey key = new SpiderKey(normalized, className.trim(), safeExt);

        LoadedSpider existing = loadedSpiders.get(key);
        if (existing != null) {
            return existing;
        }

        synchronized (this) {
            existing = loadedSpiders.get(key);
            if (existing != null) {
                return existing;
            }
            LoadedSpider created = loadNew(normalized, className.trim(), safeExt);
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
            throw new SpiderLoadException(
                    "SPIDER_INIT_FAILED",
                    formatThrowable("Failed to initialize plugin class loader", ex),
                    ex
            );
        }
    }

    private LoadedSpider loadNew(Path jarPath, String className, String ext) throws SpiderLoadException {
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
            if (ext.isEmpty()) {
                spider.init(context);
            } else {
                spider.init(context, ext);
            }
            return new LoadedSpider(spider, classLoader, className);
        } catch (SpiderLoadException ex) {
            throw ex;
        } catch (ClassNotFoundException ex) {
            throw new SpiderLoadException("CLASS_NOT_FOUND", "Spider class not found: " + className, ex);
        } catch (Throwable ex) {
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
        } catch (Throwable ignored) {
            // Best-effort plugin Init; spider.init(...) will surface any fatal error.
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
            if (cause instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(cause);
        }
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

    private record SpiderKey(Path jarPath, String className, String ext) {
    }
}
