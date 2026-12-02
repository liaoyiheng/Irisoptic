package com.github.catvod.crawler;

import com.github.catvod.Proxy;
import com.github.catvod.net.OkHttp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntSupplier;

/**
 * Standard CatVod / TVBoxOS {@code SpiderApi} shim injected into {@link Spider#initApi(SpiderApi)}.
 */
public class SpiderApi {
    private final IntSupplier portProvider;

    public SpiderApi() {
        this(Proxy::getPort);
    }

    public SpiderApi(IntSupplier portProvider) {
        this.portProvider = portProvider == null ? Proxy::getPort : portProvider;
    }

    public int getPort() {
        return portProvider.getAsInt();
    }

    public String getAddress() {
        return getAddress(true);
    }

    public String getAddress(boolean local) {
        return "http://127.0.0.1:" + getPort();
    }

    public String getAddress(String path) {
        if (path == null || path.isEmpty()) {
            return getAddress(true);
        }
        return path.startsWith("/") ? getAddress(true) + path : getAddress(true) + "/" + path;
    }

    public void log(String msg) {
        SpiderDebug.log(msg);
    }

    public String multiReq(String url) {
        return OkHttp.string(url);
    }

    public String multiReq(String url, Map<String, String> headers) {
        return OkHttp.string(url, headers);
    }

    public String multiReq(String url, Map<String, String> params, Map<String, String> headers) {
        return OkHttp.string(url, params, headers);
    }

    public List<String> multiReq(List<String> urls) {
        return multiReq(urls, null);
    }

    public List<String> multiReq(List<String> urls, Map<String, String> headers) {
        if (urls == null || urls.isEmpty()) {
            return Collections.emptyList();
        }
        if (urls.size() == 1) {
            return List.of(OkHttp.string(urls.get(0), headers));
        }
        List<CompletableFuture<String>> futures = new ArrayList<>(urls.size());
        for (String url : urls) {
            futures.add(CompletableFuture.supplyAsync(() -> OkHttp.string(url, headers)));
        }
        List<String> results = new ArrayList<>(urls.size());
        for (CompletableFuture<String> future : futures) {
            results.add(future.join());
        }
        return results;
    }
}
