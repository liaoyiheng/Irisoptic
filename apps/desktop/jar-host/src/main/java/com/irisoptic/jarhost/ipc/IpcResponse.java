package com.irisoptic.jarhost.ipc;

import org.json.JSONObject;

/**
 * NDJSON IPC response serializer.
 */
public record IpcResponse(
        Object id,
        boolean ok,
        String data,
        String errorCode,
        String error
) {
    public static IpcResponse success(Object id, String data) {
        return new IpcResponse(id, true, data, null, null);
    }

    public static IpcResponse failure(Object id, String errorCode, String error) {
        return new IpcResponse(id, false, null, errorCode, error);
    }

    public String toJsonLine() {
        JSONObject obj = new JSONObject();
        obj.put("id", id == null ? JSONObject.NULL : id);
        obj.put("ok", ok);
        obj.put("data", data == null ? JSONObject.NULL : data);
        obj.put("error_code", errorCode == null ? JSONObject.NULL : errorCode);
        obj.put("error", error == null ? JSONObject.NULL : error);
        return obj.toString();
    }
}
