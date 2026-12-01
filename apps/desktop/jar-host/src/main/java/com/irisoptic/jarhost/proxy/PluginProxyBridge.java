package com.irisoptic.jarhost.proxy;

import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
import com.irisoptic.jarhost.loader.LoadedSpider;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * Bridges plugin-bundled {@code com.github.catvod.spider.Proxy} classes, loaded {@link Spider}
 * instances, and {@code playerContent} URL rewriting with {@link OnDemandLocalProxyServer}.
 */
public final class PluginProxyBridge {
    private static final String PLUGIN_PROXY_CLASS = "com.github.catvod.spider.Proxy";

    private final Map<Path, Class<?>> pluginProxyClasses = new ConcurrentHashMap<>();

    public void registerJar(Path jarPath, ClassLoader loader, int activePort) {
        try {
            Class<?> proxyClass = loader.loadClass(PLUGIN_PROXY_CLASS);
            if (proxyClass.getClassLoader() != loader) {
                return;
            }
            pluginProxyClasses.put(jarPath, proxyClass);
            if (activePort > 0) {
                injectPort(proxyClass, activePort);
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
        Proxy.setPort(port);
        for (Class<?> proxyClass : pluginProxyClasses.values()) {
            injectPort(proxyClass, port);
        }
    }

    public Object[] route(Map<String, String> params, Collection<LoadedSpider> loadedSpiders) throws Exception {
        String doParam = params.get("do");
        if (doParam != null && !doParam.isBlank()) {
            for (LoadedSpider loaded : loadedSpiders) {
                if (!matchesDoParam(loaded, doParam)) {
                    continue;
                }
                Object[] result = loaded.spider().proxy(params);
                if (result != null) {
                    return result;
                }
            }
        }
        for (Class<?> proxyClass : pluginProxyClasses.values()) {
            Object[] result = invokePluginStaticProxy(proxyClass, params);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public String rewritePlayUrls(String playJson, IntSupplier portSupplier) {
        if (playJson == null || playJson.isEmpty()) {
            return "";
        }
        boolean hasDeadPort = playJson.contains("127.0.0.1:-1/proxy") || playJson.contains("127.0.0.1:-1\\/proxy");
        boolean hasProxyScheme = playJson.contains("proxy://") || playJson.contains("proxy:\\/\\/");
        if (!hasDeadPort && !hasProxyScheme) {
            return playJson;
        }
        int port = portSupplier.getAsInt();
        String rewritten = playJson;
        if (hasDeadPort) {
            rewritten = rewritten.replace("127.0.0.1:-1/proxy", "127.0.0.1:" + port + "/proxy");
            rewritten = rewritten.replace("127.0.0.1:-1\\/proxy", "127.0.0.1:" + port + "\\/proxy");
        }
        if (hasProxyScheme) {
            rewritten = rewritten.replace("proxy://?", "http://127.0.0.1:" + port + "/proxy?");
            rewritten = rewritten.replace("proxy://", "http://127.0.0.1:" + port + "/proxy?");
            rewritten = rewritten.replace("proxy:\\/\\/?", "http:\\/\\/127.0.0.1:" + port + "\\/proxy?");
            rewritten = rewritten.replace("proxy:\\/\\/", "http:\\/\\/127.0.0.1:" + port + "\\/proxy?");
        }
        return rewritten;
    }

    public void clear() {
        pluginProxyClasses.clear();
    }

    private static void injectPort(Class<?> proxyClass, int port) {
        for (String methodName : List.of("setPort", "set")) {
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
