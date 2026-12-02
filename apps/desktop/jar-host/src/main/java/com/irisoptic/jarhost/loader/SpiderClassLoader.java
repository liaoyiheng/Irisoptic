package com.irisoptic.jarhost.loader;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Plugin {@link URLClassLoader} that uses child-first resolution for plugin-bundled classes
 * (including {@code com.github.catvod.net.OkHttp}, {@code com.github.catvod.Init}, utilities,
 * and spider implementations) while keeping {@code com.github.catvod.crawler.Spider},
 * {@code com.github.catvod.Proxy}, JDK, Android shims, and core host libraries parent-first
 * to avoid cross-loader cast failures and ensure on-demand local proxy bridging.
 */
final class SpiderClassLoader extends URLClassLoader {
    private static final String SPIDER_BASE_CLASS = "com.github.catvod.crawler.Spider";
    private static final String SPIDER_API_CLASS = "com.github.catvod.crawler.SpiderApi";

    SpiderClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }

            if (isParentFirst(name)) {
                return super.loadClass(name, resolve);
            }

            try {
                Class<?> child = findClass(name);
                if (resolve) {
                    resolveClass(child);
                }
                return child;
            } catch (ClassNotFoundException ignored) {
                return super.loadClass(name, resolve);
            }
        }
    }

    private static boolean isParentFirst(String name) {
        if (SPIDER_BASE_CLASS.equals(name) || SPIDER_API_CLASS.equals(name)) {
            return true;
        }
        return name.startsWith("java.")
                || name.startsWith("javax.")
                || name.startsWith("jdk.")
                || name.startsWith("sun.")
                || name.startsWith("org.xml.")
                || name.startsWith("org.w3c.")
                || name.startsWith("org.ietf.")
                || name.startsWith("android.")
                || name.startsWith("org.json.")
                || name.startsWith("com.irisoptic.jarhost.")
                || name.startsWith("okhttp3.")
                || name.startsWith("okio.")
                || name.startsWith("org.jsoup.")
                || name.startsWith("com.google.gson.");
    }
}
