package android.webkit;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Desktop host shim for {@code android.webkit.CookieManager}.
 */
public class CookieManager {
    private static final CookieManager INSTANCE = new CookieManager();
    private final Map<String, String> cookiesByHost = new ConcurrentHashMap<>();

    protected CookieManager() {
    }

    public static CookieManager getInstance() {
        return INSTANCE;
    }

    public void setAcceptCookie(boolean accept) {
    }

    public String getCookie(String url) {
        String key = normalizeHost(url);
        return key == null ? "" : cookiesByHost.getOrDefault(key, "");
    }

    public void setCookie(String url, String value) {
        String key = normalizeHost(url);
        if (key == null) {
            return;
        }
        if (value == null) {
            cookiesByHost.remove(key);
        } else {
            cookiesByHost.put(key, value);
        }
    }

    public void removeAllCookie() {
        cookiesByHost.clear();
    }

    public void removeAllCookies(Object callback) {
        cookiesByHost.clear();
    }

    public void flush() {
    }

    private static String normalizeHost(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getHost() != null && !uri.getHost().isBlank()) {
                return uri.getHost().toLowerCase();
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to raw string key.
        }
        return url.trim().toLowerCase();
    }
}
