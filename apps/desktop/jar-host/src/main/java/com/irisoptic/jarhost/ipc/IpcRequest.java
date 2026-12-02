package com.irisoptic.jarhost.ipc;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Parsed NDJSON IPC request.
 */
public record IpcRequest(
        Object id,
        String op,
        String jarPath,
        String className,
        String ext,
        String siteKey,
        JSONObject params
) {
    public IpcRequest(
            Object id,
            String op,
            String jarPath,
            String className,
            String ext,
            JSONObject params
    ) {
        this(id, op, jarPath, className, ext, null, params);
    }

    public static IpcRequest parse(String line) throws JSONException {
        JSONObject obj = new JSONObject(line);
        Object id = obj.has("id") && !obj.isNull("id") ? obj.get("id") : null;
        String op = obj.optString("op", "").trim();
        String jarPath = optNonBlank(obj, "jar_path");
        if (jarPath == null) {
            jarPath = optNonBlank(obj, "plugin_path");
        }
        String className = obj.isNull("class_name") ? null : obj.optString("class_name", null);
        String ext = obj.isNull("ext") ? "" : obj.optString("ext", "");
        JSONObject params = obj.optJSONObject("params");
        if (params == null) {
            params = new JSONObject();
        }
        String siteKey = firstNonBlank(
                optNonBlank(obj, "site_key"),
                optNonBlank(obj, "siteKey"),
                optNonBlank(params, "site_key"),
                optNonBlank(params, "siteKey")
        );
        return new IpcRequest(id, op, jarPath, className, ext, siteKey, params);
    }

    private static String optNonBlank(JSONObject obj, String key) {
        if (obj == null || obj.isNull(key)) {
            return null;
        }
        String val = obj.optString(key, null);
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
