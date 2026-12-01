package com.irisoptic.jarhost.inspect;

import java.nio.file.Path;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Immutable summary returned by {@link PluginInspector}.
 */
public record InspectionResult(
        InspectionStatus status,
        Path jarPath,
        int classCount,
        List<String> dexEntries,
        List<String> nativeLibs,
        String message
) {
    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("status", status.name());
        obj.put("jar_path", jarPath.toString());
        obj.put("class_count", classCount);
        obj.put("dex_entries", new JSONArray(dexEntries));
        obj.put("native_libs", new JSONArray(nativeLibs));
        obj.put("message", message);
        return obj;
    }
}
