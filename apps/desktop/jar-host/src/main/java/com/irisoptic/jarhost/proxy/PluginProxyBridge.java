package com.irisoptic.jarhost.proxy;

import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
import com.irisoptic.jarhost.loader.LoadedSpider;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bridges plugin-bundled {@code Proxy} classes ({@code com.github.catvod.spider.Proxy} and
 * {@code com.github.catvod.Proxy}), loaded {@link Spider} instances, and response URL rewriting
 * with {@link OnDemandLocalProxyServer}.
 */
public final class PluginProxyBridge {
    private static final String PLUGIN_SPIDER_PROXY_CLASS = "com.github.catvod.spider.Proxy";
    private static final String PLUGIN_CATVOD_PROXY_CLASS = "com.github.catvod.Proxy";
    private static final Pattern HAS_SITE_KEY_PATTERN = Pattern.compile("(?:^|[?&])siteKey=");

    private final Map<Path, Class<?>> spiderProxyClasses = new ConcurrentHashMap<>();
    private final Map<Path, Class<?>> catvodProxyClasses = new ConcurrentHashMap<>();
    private final Map<ClassLoader, Class<?>> spiderProxyByLoader = new ConcurrentHashMap<>();
    private volatile int activePort = -1;

    public void registerJar(Path jarPath, ClassLoader loader, int activePort) {
        if (activePort > 0) {
            this.activePort = activePort;
        }
        registerProxyClass(jarPath, loader, PLUGIN_SPIDER_PROXY_CLASS, spiderProxyClasses, true, activePort);
        registerProxyClass(jarPath, loader, PLUGIN_CATVOD_PROXY_CLASS, catvodProxyClasses, false, activePort);
    }

    private void registerProxyClass(
            Path jarPath,
            ClassLoader loader,
            String className,
            Map<Path, Class<?>> registry,
            boolean trackByLoader,
            int port
    ) {
        try {
            Class<?> proxyClass = loader.loadClass(className);
            if (proxyClass.getClassLoader() != loader) {
                return;
            }
            registry.put(jarPath, proxyClass);
            if (trackByLoader) {
                spiderProxyByLoader.put(loader, proxyClass);
            }
            if (port > 0) {
                injectPort(proxyClass, port);
            }
        } catch (ClassNotFoundException ignored) {
            // Optional plugin-bundled Proxy class.
        } catch (Throwable ignored) {
            // Best-effort plugin Proxy discovery.
        }
    }

    public void syncPort(int port) {
        if (port <= 0) {
            return;
        }
        this.activePort = port;
        Proxy.setPort(port);
        for (Class<?> proxyClass : spiderProxyClasses.values()) {
            injectPort(proxyClass, port);
        }
        for (Class<?> proxyClass : catvodProxyClasses.values()) {
            injectPort(proxyClass, port);
        }
    }

    public Object[] route(Map<String, String> params, Collection<LoadedSpider> loadedSpiders) throws Exception {
        String siteKeyParam = params.get("siteKey");
        String doParam = params.get("do");

        List<LoadedSpider> matchedSpiders = new ArrayList<>();
        Set<LoadedSpider> seen = CollectionsIdentitySet();
        if (siteKeyParam != null && !siteKeyParam.isBlank()) {
            for (LoadedSpider loaded : loadedSpiders) {
                if (matchesSiteKey(loaded, siteKeyParam) && seen.add(loaded)) {
                    matchedSpiders.add(loaded);
                }
            }
        }
        if (doParam != null && !doParam.isBlank()) {
            for (LoadedSpider loaded : loadedSpiders) {
                if (matchesDoParam(loaded, doParam) && seen.add(loaded)) {
                    matchedSpiders.add(loaded);
                }
            }
        }

        Set<Class<?>> triedSpiderProxies = new HashSet<>();
        for (LoadedSpider loaded : matchedSpiders) {
            Object[] result = loaded.spider().proxyLocal(params);
            if (result != null) {
                return result;
            }
            result = loaded.spider().proxy(params);
            if (result != null) {
                return result;
            }
            Class<?> jarSpiderProxy = spiderProxyByLoader.get(loaded.classLoader());
            if (jarSpiderProxy != null && triedSpiderProxies.add(jarSpiderProxy)) {
                result = invokePluginStaticProxy(jarSpiderProxy, params);
                if (result != null) {
                    return result;
                }
            }
        }

        for (Class<?> proxyClass : spiderProxyClasses.values()) {
            if (!triedSpiderProxies.add(proxyClass)) {
                continue;
            }
            Object[] result = invokePluginStaticProxy(proxyClass, params);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    private static Set<LoadedSpider> CollectionsIdentitySet() {
        return java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    }

    public String rewritePlayUrls(String playJson, IntSupplier portSupplier) {
        return rewriteUrls(playJson, "", portSupplier);
    }

    public String rewriteUrls(String content, String siteKey, IntSupplier portSupplier) {
        if (content == null || content.isEmpty()) {
            return "";
        }
        int knownPort = this.activePort;
        Pattern pattern = buildProxyUrlPattern(knownPort);
        Matcher matcher = pattern.matcher(content);
        if (!matcher.find()) {
            return content;
        }

        int port = portSupplier.getAsInt();
        this.activePort = port;
        String encodedSiteKey = encodeSiteKey(siteKey);
        StringBuilder out = new StringBuilder(content.length() + 64);

        do {
            String prefix = matcher.group("prefix");
            String tail = matcher.group("tail");
            String replacement = rewriteSingleMatch(prefix, tail, port, encodedSiteKey);
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        } while (matcher.find());

        matcher.appendTail(out);
        return out.toString();
    }

    private static Pattern buildProxyUrlPattern(int knownPort) {
        String portAlt = knownPort > 0 ? "(?:-1|9978|" + knownPort + ")" : "(?:-1|9978)";
        String regex = "(?<prefix>proxy:(?://|\\\\/\\\\/)\\??"
                + "|https?:(?://|\\\\/\\\\/)(?:127\\.0\\.0\\.1|localhost):" + portAlt + "(?:/|\\\\/)proxy)"
                + "(?<tail>(?:\\\\/|[^\\s\"'<>#$\\\\])*)";
        return Pattern.compile(regex);
    }

    private static String rewriteSingleMatch(String prefix, String tail, int port, String encodedSiteKey) {
        boolean escaped = prefix.contains("\\/");
        String sep = escaped ? "\\/" : "/";
        String base = "http:" + sep + sep + "127.0.0.1:" + port + sep + "proxy";

        String normalizedTail;
        if (prefix.startsWith("proxy:")) {
            if (prefix.endsWith("?")) {
                normalizedTail = tail.isEmpty() ? "" : "?" + tail;
            } else if (tail.isEmpty() || tail.startsWith("?") || tail.startsWith("/") || tail.startsWith("\\/")) {
                normalizedTail = tail;
            } else {
                normalizedTail = "?" + tail;
            }
        } else {
            normalizedTail = tail;
        }

        String rebuilt = base + normalizedTail;
        if (!encodedSiteKey.isEmpty() && !HAS_SITE_KEY_PATTERN.matcher(normalizedTail).find()) {
            int qIdx = rebuilt.indexOf('?');
            if (qIdx < 0) {
                rebuilt = rebuilt + "?siteKey=" + encodedSiteKey;
            } else if (rebuilt.endsWith("?") || rebuilt.endsWith("&")) {
                rebuilt = rebuilt + "siteKey=" + encodedSiteKey;
            } else {
                rebuilt = rebuilt + "&siteKey=" + encodedSiteKey;
            }
        }
        return rebuilt;
    }

    private static String encodeSiteKey(String siteKey) {
        if (siteKey == null || siteKey.isBlank()) {
            return "";
        }
        return URLEncoder.encode(siteKey.trim(), StandardCharsets.UTF_8);
    }

    public void clear() {
        spiderProxyClasses.clear();
        catvodProxyClasses.clear();
        spiderProxyByLoader.clear();
        activePort = -1;
    }

    private static void injectPort(Class<?> proxyClass, int port) {
        for (String methodName : List.of("set", "setPort")) {
            try {
                Method method = proxyClass.getDeclaredMethod(methodName, int.class);
                if (Modifier.isStatic(method.getModifiers())) {
                    method.setAccessible(true);
                    method.invoke(null, port);
                    return;
                }
            } catch (NoSuchMethodException ignored) {
                // Try next setter name.
            } catch (Throwable ignored) {
                // Best-effort injection.
            }
        }
        for (Class<?> c = proxyClass; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField("port");
                if (Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    if (field.getType() == int.class) {
                        field.setInt(null, port);
                    } else if (field.getType() == Integer.class) {
                        field.set(null, port);
                    }
                    return;
                }
            } catch (NoSuchFieldException ignored) {
                // Check superclass.
            } catch (Throwable ignored) {
                return;
            }
        }
    }

    private static boolean matchesSiteKey(LoadedSpider loaded, String siteKeyParam) {
        String normalized = stripCspPrefix(siteKeyParam);
        Spider spider = loaded.spider();
        return matchesCandidate(spider.siteKey, siteKeyParam, normalized)
                || matchesCandidate(loaded.className(), siteKeyParam, normalized);
    }

    private static boolean matchesDoParam(LoadedSpider loaded, String doParam) {
        String normalizedDo = stripCspPrefix(doParam);
        Spider spider = loaded.spider();
        return matchesCandidate(spider.siteKey, doParam, normalizedDo)
                || matchesCandidate(loaded.className(), doParam, normalizedDo)
                || matchesCandidate(spider.getClass().getSimpleName(), doParam, normalizedDo)
                || matchesCandidate(spider.getClass().getName(), doParam, normalizedDo);
    }

    private static boolean matchesCandidate(String candidate, String rawDo, String normalizedDo) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        int dot = trimmed.lastIndexOf('.');
        String simple = dot >= 0 ? trimmed.substring(dot + 1) : trimmed;
        return trimmed.equalsIgnoreCase(rawDo)
                || simple.equalsIgnoreCase(rawDo)
                || stripCspPrefix(simple).equalsIgnoreCase(normalizedDo);
    }

    private static String stripCspPrefix(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() > 4 && trimmed.substring(0, 4).equalsIgnoreCase("csp_")) {
            return trimmed.substring(4);
        }
        return trimmed;
    }

    private static Object[] invokePluginStaticProxy(Class<?> proxyClass, Map<String, String> params) throws Exception {
        Method method = findStaticProxyMethod(proxyClass);
        if (method == null) {
            return null;
        }
        Object arg = method.getParameterTypes()[0] == HashMap.class && !(params instanceof HashMap<?, ?>)
                ? new HashMap<>(params)
                : params;
        try {
            Object ret = method.invoke(null, arg);
            return ret instanceof Object[] arr ? arr : null;
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getTargetException();
            if (cause instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(cause);
        }
    }

    private static Method findStaticProxyMethod(Class<?> proxyClass) {
        for (Class<?> paramType : List.of(Map.class, HashMap.class)) {
            try {
                Method method = proxyClass.getMethod("proxy", paramType);
                if (Modifier.isStatic(method.getModifiers())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Try next signature.
            }
        }
        return null;
    }
}
