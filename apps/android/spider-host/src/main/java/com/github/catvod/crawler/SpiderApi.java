package com.github.catvod.crawler;

import android.content.pm.ActivityInfo;
import android.util.Base64;

import com.github.catvod.Proxy;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Host API object injected into {@link Spider#initApi(SpiderApi)} for CatVod JAR spiders.
 */
public class SpiderApi {

    public String getAddress(boolean local) {
        try {
            return Proxy.getHostAddress(local);
        } catch (Throwable th) {
            return "";
        }
    }

    public String getPort() {
        try {
            return String.valueOf(Proxy.getPort());
        } catch (Throwable th) {
            return "";
        }
    }

    public void log(String msg) {
        SpiderDebug.log(msg);
    }

    public int getScreenOrientation() {
        return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
    }

    public String multiReq(JsonArray array) {
        if (array == null || array.size() == 0) {
            return "";
        }
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(array.size(), 6));
        try {
            ArrayList<Future<String>> futures = new ArrayList<>();
            for (JsonElement element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                futures.add(executor.submit(() -> executeRequest(obj)));
            }
            JsonArray result = new JsonArray();
            for (Future<String> future : futures) {
                result.add(toResult(future.get()));
            }
            return result.toString();
        } catch (Throwable th) {
            SpiderDebug.log(th);
            return "";
        } finally {
            executor.shutdown();
        }
    }

    public String webParse(String url, String flag) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        try {
            byte[] bytes = url.getBytes(StandardCharsets.UTF_8);
            String encoded = encodeUrlSafeBase64(bytes);
            return "proxy://go=SuperParse&flag=" + (flag == null ? "" : flag) + "&url=" + encoded;
        } catch (Throwable th) {
            return "";
        }
    }

    private static String encodeUrlSafeBase64(byte[] bytes) {
        try {
            return Base64.encodeToString(bytes, Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP);
        } catch (Throwable ignored) {
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
    }

    private static String executeRequest(JsonObject obj) {
        try {
            String url = readString(obj, "url");
            if (url.isEmpty()) {
                return "";
            }
            String method = readString(obj, "method");
            Headers headers = buildHeaders(obj.get("headers"));
            Request.Builder builder = new Request.Builder().url(url).headers(headers);
            if ("POST".equalsIgnoreCase(method)) {
                builder.post(buildBody(obj));
            }
            OkHttpClient client = OkHttp.client();
            try (Response response = client.newCall(builder.build()).execute()) {
                return response.body() != null ? response.body().string() : "";
            }
        } catch (Throwable th) {
            return "";
        }
    }

    private static JsonElement toResult(String text) {
        if (text == null) {
            return new JsonPrimitive("");
        }
        try {
            String trimmed = text.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return JsonParser.parseString(trimmed);
            }
        } catch (Throwable ignored) {
        }
        return new JsonPrimitive(text);
    }

    private static RequestBody buildBody(JsonObject obj) {
        JsonElement data = obj.get("data");
        if (data == null || data.isJsonNull()) {
            return RequestBody.create("", null);
        }
        String postType = readString(obj, "postType");
        if ("form".equalsIgnoreCase(postType) && data.isJsonObject()) {
            FormBody.Builder builder = new FormBody.Builder();
            for (Map.Entry<String, JsonElement> entry : data.getAsJsonObject().entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isJsonNull()) {
                    builder.add(entry.getKey(), entry.getValue().getAsString());
                }
            }
            return builder.build();
        }
        String raw = data.isJsonPrimitive() ? data.getAsString() : data.toString();
        return RequestBody.create(raw, null);
    }

    private static Headers buildHeaders(JsonElement element) {
        Headers.Builder builder = new Headers.Builder();
        try {
            if (element != null && !element.isJsonNull() && element.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                    if (entry.getValue() != null && !entry.getValue().isJsonNull()) {
                        builder.add(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return builder.build();
    }

    private static String readString(JsonObject obj, String key) {
        JsonElement element = obj.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }
}
