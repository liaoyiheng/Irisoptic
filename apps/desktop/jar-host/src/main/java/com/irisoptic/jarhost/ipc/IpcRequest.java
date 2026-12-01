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
        JSONObject params
) {
    public static IpcRequest parse(String line) throws JSONException {
        JSONObject obj = new JSONObject(line);
        Object id = obj.has("id") && !obj.isNull("id") ? obj.get("id") : null;
        String op = obj.optString("op", "").trim();
        String jarPath = obj.isNull("jar_path") ? null : obj.optString("jar_path", null);
        String className = obj.isNull("class_name") ? null : obj.optString("class_name", null);
        String ext = obj.isNull("ext") ? "" : obj.optString("ext", "");
        JSONObject params = obj.optJSONObject("params");
        if (params == null) {
            params = new JSONObject();
        }
        return new IpcRequest(id, op, jarPath, className, ext, params);
    }
}
