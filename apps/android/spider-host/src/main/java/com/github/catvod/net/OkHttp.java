package com.github.catvod.net;

import androidx.collection.ArrayMap;

import com.github.catvod.crawler.SpiderDebug;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * CatVod host HTTP client facade backed by OkHttp 4.x.
 */
public class OkHttp {

    private static final long TIMEOUT_MS = TimeUnit.SECONDS.toMillis(30);
    private static final MediaType MEDIA_TYPE_JSON = MediaType.get("application/json; charset=utf-8");

    private static OkDns dns;
    private static OkHttpClient client;

    public static synchronized OkDns dns() {
        if (dns == null) {
            dns = new OkDns();
        }
        return dns;
    }

    public static synchronized OkHttpClient client() {
        if (client != null) {
            return client;
        }
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .dns(dns())
                .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        configureTrustAllSsl(builder);
        client = builder.build();
        return client;
    }

    public static OkHttpClient player() {
        return client();
    }

    public static OkHttpClient client(long timeoutMs) {
        return client().newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build();
    }

    public static OkHttpClient noRedirect() {
        return noRedirect(TIMEOUT_MS);
    }

    public static OkHttpClient noRedirect(long timeoutMs) {
        return client(timeoutMs).newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    public static OkHttpClient client(boolean redirect, long timeoutMs) {
        return redirect ? client(timeoutMs) : noRedirect(timeoutMs);
    }

    public static synchronized void reset() {
        client = null;
        dns = null;
    }

    public static synchronized void resetClient() {
        client = null;
    }

    public static String string(String url) {
        return string(url, (Map<String, String>) null);
    }

    public static String string(String url, long timeoutMs) {
        if (!isHttpUrl(url)) {
            return "";
        }
        try (Response response = newCall(client(timeoutMs), url).execute()) {
            return readBody(response);
        } catch (Exception e) {
            SpiderDebug.log(e);
            return "";
        }
    }

    public static String string(String url, Map<String, String> headers) {
        if (!isHttpUrl(url)) {
            return "";
        }
        try (Response response = newCall(url, headers).execute()) {
            return readBody(response);
        } catch (Exception e) {
            SpiderDebug.log(e);
            return "";
        }
    }

    public static String string(String url, Map<String, String> params, Map<String, String> headers) {
        if (!isHttpUrl(url)) {
            return "";
        }
        try (Response response = newCall(url, headers, params).execute()) {
            return readBody(response);
        } catch (Exception e) {
            SpiderDebug.log(e);
            return "";
        }
    }

    public static String post(String url, Map<String, String> params) {
        return post(url, params, null);
    }

    public static String post(String url, Map<String, String> params, Map<String, String> headers) {
        if (!isHttpUrl(url)) {
            return "";
        }
        try (Response response = newCall(url, headers, toBody(params)).execute()) {
            return readBody(response);
        } catch (Exception e) {
            SpiderDebug.log(e);
            return "";
        }
    }

    public static String post(String url, String json) {
        return post(url, json, null);
    }

    public static String post(String url, String json, Map<String, String> headers) {
        if (!isHttpUrl(url)) {
            return "";
        }
        String payload = json == null ? "" : json;
        RequestBody body = RequestBody.create(payload.getBytes(StandardCharsets.UTF_8), MEDIA_TYPE_JSON);
        try (Response response = newCall(url, headers, body).execute()) {
            return readBody(response);
        } catch (Exception e) {
            SpiderDebug.log(e);
            return "";
        }
    }

    public static Call newCall(String url) {
        return client().newCall(new Request.Builder().url(url).build());
    }

    public static Call newCall(String url, String tag) {
        return client().newCall(new Request.Builder().url(url).tag(tag).build());
    }

    public static Call newCall(OkHttpClient customClient, String url) {
        return customClient.newCall(new Request.Builder().url(url).build());
    }

    public static Call newCall(OkHttpClient customClient, String url, String tag) {
        return customClient.newCall(new Request.Builder().url(url).tag(tag).build());
    }

    public static Call newCall(String url, Map<String, String> headers) {
        return client().newCall(new Request.Builder().url(url).headers(buildHeaders(headers)).build());
    }

    public static Call newCall(String url, Map<String, String> headers, Map<String, String> params) {
        return client().newCall(
                new Request.Builder()
                        .url(buildUrl(url, params))
                        .headers(buildHeaders(headers))
                        .build()
        );
    }

    public static Call newCall(String url, Map<String, String> headers, ArrayMap<String, String> params) {
        return newCall(url, headers, (Map<String, String>) params);
    }

    public static Call newCall(String url, Map<String, String> headers, RequestBody body) {
        return client().newCall(
                new Request.Builder()
                        .url(url)
                        .headers(buildHeaders(headers))
                        .post(body)
                        .build()
        );
    }

    public static Call newCall(String url, RequestBody body, String tag) {
        return client().newCall(new Request.Builder().url(url).post(body).tag(tag).build());
    }

    public static Call newCall(OkHttpClient customClient, String url, RequestBody body) {
        return customClient.newCall(new Request.Builder().url(url).post(body).build());
    }

    public static void cancel(String tag) {
        cancel(client(), tag);
    }

    public static void cancel(OkHttpClient targetClient, String tag) {
        if (targetClient == null || tag == null) {
            return;
        }
        for (Call call : targetClient.dispatcher().queuedCalls()) {
            if (tag.equals(call.request().tag())) {
                call.cancel();
            }
        }
        for (Call call : targetClient.dispatcher().runningCalls()) {
            if (tag.equals(call.request().tag())) {
                call.cancel();
            }
        }
    }

    public static void cancelAll() {
        cancelAll(client());
    }

    public static void cancelAll(OkHttpClient targetClient) {
        if (targetClient != null) {
            targetClient.dispatcher().cancelAll();
        }
    }

    public static FormBody toBody(Map<String, String> params) {
        FormBody.Builder builder = new FormBody.Builder();
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.add(entry.getKey(), entry.getValue());
                }
            }
        }
        return builder.build();
    }

    public static FormBody toBody(ArrayMap<String, String> params) {
        return toBody((Map<String, String>) params);
    }

    private static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private static String readBody(Response response) throws Exception {
        ResponseBody body = response.body();
        return body != null ? body.string() : "";
    }

    private static Headers buildHeaders(Map<String, String> headers) {
        Headers.Builder builder = new Headers.Builder();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.add(entry.getKey(), entry.getValue());
                }
            }
        }
        return builder.build();
    }

    private static HttpUrl buildUrl(String url, Map<String, String> params) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid HTTP URL: " + url);
        }
        HttpUrl.Builder builder = parsed.newBuilder();
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.addQueryParameter(entry.getKey(), entry.getValue());
                }
            }
        }
        return builder.build();
    }

    private static void configureTrustAllSsl(OkHttpClient.Builder builder) {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{TRUST_ALL_CERT}, new SecureRandom());
            SSLSocketFactory socketFactory = sslContext.getSocketFactory();
            builder.sslSocketFactory(socketFactory, TRUST_ALL_CERT);
            builder.hostnameVerifier((hostname, session) -> true);
        } catch (Throwable ignored) {
        }
    }

    private static final X509TrustManager TRUST_ALL_CERT = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };
}
