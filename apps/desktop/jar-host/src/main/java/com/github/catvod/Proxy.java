package com.github.catvod;

import java.util.function.IntSupplier;

/**
 * Lightweight CatVod {@code Proxy} shim that lazily starts the host's on-demand local proxy server
 * only when a spider actually requests proxy port/URL information.
 */
public final class Proxy {
    private static volatile IntSupplier portProvider;
    private static volatile int port = -1;

    private Proxy() {
    }

    public static void bindPortProvider(IntSupplier provider) {
        portProvider = provider;
        port = -1;
    }

    public static void unbindPortProvider(IntSupplier provider) {
        if (portProvider == provider) {
            portProvider = null;
            port = -1;
        }
    }

    public static void init() {
        getPort();
    }

    public static void adjustPort() {
        getPort();
    }

    public static void set(int port) {
        Proxy.port = port;
    }

    public static void setPort(int port) {
        Proxy.port = port;
    }

    public static int getPort() {
        if (port > 0) {
            return port;
        }
        IntSupplier provider = portProvider;
        if (provider != null) {
            int started = provider.getAsInt();
            if (started > 0) {
                port = started;
            }
        }
        return port;
    }

    public static int getPortIfStarted() {
        return port;
    }

    public static String getHostPort() {
        return "http://127.0.0.1:" + getPort();
    }

    public static String getUrl() {
        return getUrl(true);
    }

    public static String getUrl(boolean local) {
        return "http://127.0.0.1:" + getPort() + "/proxy";
    }

    public static String getProxyUrl() {
        return getUrl();
    }

    public static String getProxyUrl(boolean local) {
        return getUrl(local);
    }

    public static String getUrl(String siteKey, String param) {
        String base = getUrl() + "?do=" + (siteKey == null ? "" : siteKey);
        if (param == null || param.isEmpty()) {
            return base;
        }
        if (param.startsWith("&")) {
            return base + param;
        }
        if (param.startsWith("?")) {
            return base + "&" + param.substring(1);
        }
        return base + "&" + param;
    }
}
