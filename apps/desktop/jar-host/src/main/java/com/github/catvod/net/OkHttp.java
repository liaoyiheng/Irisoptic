package com.github.catvod.net;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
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
 * Standard CatVod OkHttp helper backed by OkHttp3 for desktop JAR spiders.
 */
public final class OkHttp {
    private static final long DEFAULT_TIMEOUT_SECONDS = 30L;
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private static volatile OkHttpClient sClient;

    private OkHttp() {
    }

    public static OkHttpClient client() {
        OkHttpClient local = sClient;
        if (local == null) {
            synchronized (OkHttp.class) {
                local = sClient;
                if (local == null) {
                    local = new OkHttpClient.Builder()
                            .connectTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .readTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .writeTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .followRedirects(true)
                            .followSslRedirects(true)
                            .build();
                    sClient = local;
                }
            }
        }
        return local;
    }

    public static String string(String url) {
        return string(url, null, null);
    }

    public static String string(String url, Map<String, String> header) {
        return string(url, null, header);
    }

    public static String string(String url, Map<String, String> params, Map<String, String> header) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try (Response response = newCall(url, params, header)) {
            ResponseBody body = response.body();
            return body == null ? "" : body.string();
        } catch (IOException ex) {
            return "";
        }
    }

    public static byte[] bytes(String url) {
        return bytes(url, null);
    }

    public static byte[] bytes(String url, Map<String, String> header) {
        if (url == null || url.isBlank()) {
            return new byte[0];
        }
        try (Response response = newCall(url, null, header)) {
            ResponseBody body = response.body();
            return body == null ? new byte[0] : body.bytes();
        } catch (IOException ex) {
            return new byte[0];
        }
    }

    public static String post(String url, Map<String, String> params) {
        return post(url, params, null);
    }

    public static String post(String url, Map<String, String> params, Map<String, String> header) {
        if (url == null || url.isBlank()) {
            return "";
        }
        FormBody.Builder form = new FormBody.Builder();
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() != null) {
                    form.add(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
                }
            }
        }
        return executePost(url, form.build(), header);
    }

    public static String post(String url, String json, Map<String, String> header) {
        if (url == null || url.isBlank()) {
            return "";
        }
        RequestBody body = RequestBody.create(json == null ? "" : json, JSON_MEDIA_TYPE);
        return executePost(url, body, header);
    }

    public static Response newCall(String url) throws IOException {
        return newCall(url, null, null);
    }

    public static Response newCall(String url, Map<String, String> header) throws IOException {
        return newCall(url, null, header);
    }

    public static Response newCall(
            String url,
            Map<String, String> params,
            Map<String, String> header
    ) throws IOException {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) {
            throw new IOException("Invalid URL: " + url);
        }
        HttpUrl finalUrl = parsed;
        if (params != null && !params.isEmpty()) {
            HttpUrl.Builder urlBuilder = parsed.newBuilder();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() != null) {
                    urlBuilder.addQueryParameter(entry.getKey(), entry.getValue());
                }
            }
            finalUrl = urlBuilder.build();
        }
        Request.Builder req = new Request.Builder().url(finalUrl).get();
        if (header != null && !header.isEmpty()) {
            req.headers(toHeaders(header));
        }
        return client().newCall(req.build()).execute();
    }

    private static String executePost(String url, RequestBody body, Map<String, String> header) {
        Request.Builder req = new Request.Builder().url(url).post(body);
        if (header != null && !header.isEmpty()) {
            req.headers(toHeaders(header));
        }
        try (Response response = client().newCall(req.build()).execute()) {
            ResponseBody respBody = response.body();
            return respBody == null ? "" : respBody.string();
        } catch (IOException ex) {
            return "";
        }
    }

    private static Headers toHeaders(Map<String, String> header) {
        Headers.Builder builder = new Headers.Builder();
        for (Map.Entry<String, String> entry : header.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                builder.add(entry.getKey(), entry.getValue());
            }
        }
        return builder.build();
    }
}
