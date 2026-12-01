package com.irisoptic.jarhost.desktop;

import android.content.SharedPreferences;
import android.util.Log;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Thread-safe JSON-backed implementation of {@link SharedPreferences}.
 */
public final class DesktopSharedPreferences implements SharedPreferences {
    private static final String TAG = "DesktopPrefs";

    private final Path storageFile;
    private final Map<String, Object> values = new ConcurrentHashMap<>();

    public DesktopSharedPreferences(Path storageFile) {
        this.storageFile = storageFile;
        loadFromDisk();
    }

    private void loadFromDisk() {
        if (storageFile == null || !Files.isRegularFile(storageFile)) {
            return;
        }
        try {
            String raw = Files.readString(storageFile, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return;
            }
            JSONObject obj = new JSONObject(raw);
            for (String key : obj.keySet()) {
                Object val = obj.get(key);
                if (val instanceof JSONArray arr) {
                    Set<String> set = new LinkedHashSet<>();
                    for (int i = 0; i < arr.length(); i++) {
                        set.add(arr.optString(i, ""));
                    }
                    values.put(key, set);
                } else if (val != JSONObject.NULL) {
                    values.put(key, val);
                }
            }
        } catch (Exception ex) {
            Log.w(TAG, "Failed to load shared preferences from " + storageFile, ex);
        }
    }

    private synchronized boolean persistToDisk() {
        if (storageFile == null) {
            return true;
        }
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                Object val = entry.getValue();
                if (val instanceof Set<?> set) {
                    JSONArray arr = new JSONArray();
                    for (Object item : set) {
                        arr.put(String.valueOf(item));
                    }
                    obj.put(entry.getKey(), arr);
                } else {
                    obj.put(entry.getKey(), val);
                }
            }
            Files.createDirectories(storageFile.getParent());
            Files.writeString(storageFile, obj.toString(), StandardCharsets.UTF_8);
            return true;
        } catch (IOException ex) {
            Log.e(TAG, "Failed to persist shared preferences to " + storageFile, ex);
            return false;
        }
    }

    @Override
    public Map<String, ?> getAll() {
        return Collections.unmodifiableMap(new HashMap<>(values));
    }

    @Override
    public String getString(String key, String defValue) {
        Object val = values.get(key);
        return val instanceof String s ? s : defValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defValues) {
        Object val = values.get(key);
        return val instanceof Set<?> ? new LinkedHashSet<>((Set<String>) val) : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        Object val = values.get(key);
        return val instanceof Number n ? n.intValue() : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        Object val = values.get(key);
        return val instanceof Number n ? n.longValue() : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        Object val = values.get(key);
        return val instanceof Number n ? n.floatValue() : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        Object val = values.get(key);
        return val instanceof Boolean b ? b : defValue;
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new EditorImpl();
    }

    private final class EditorImpl implements Editor {
        private final Map<String, Object> staged = new HashMap<>();
        private final Set<String> removed = new LinkedHashSet<>();
        private boolean clearRequested = false;

        @Override
        public Editor putString(String key, String value) {
            return stage(key, value);
        }

        @Override
        public Editor putStringSet(String key, Set<String> value) {
            return stage(key, value == null ? null : new LinkedHashSet<>(value));
        }

        @Override
        public Editor putInt(String key, int value) {
            return stage(key, value);
        }

        @Override
        public Editor putLong(String key, long value) {
            return stage(key, value);
        }

        @Override
        public Editor putFloat(String key, float value) {
            return stage(key, value);
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
            return stage(key, value);
        }

        private Editor stage(String key, Object value) {
            if (value == null) {
                removed.add(key);
                staged.remove(key);
            } else {
                staged.put(key, value);
                removed.remove(key);
            }
            return this;
        }

        @Override
        public Editor remove(String key) {
            removed.add(key);
            staged.remove(key);
            return this;
        }

        @Override
        public Editor clear() {
            clearRequested = true;
            staged.clear();
            removed.clear();
            return this;
        }

        @Override
        public boolean commit() {
            synchronized (DesktopSharedPreferences.this) {
                if (clearRequested) {
                    values.clear();
                }
                for (String key : removed) {
                    values.remove(key);
                }
                values.putAll(staged);
                return persistToDisk();
            }
        }

        @Override
        public void apply() {
            commit();
        }
    }
}
