package android.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

/**
 * Minimal desktop host shim for {@code android.app.Activity}.
 */
public abstract class Activity extends Context {
    private Context base;

    protected Activity() {
    }

    protected Activity(Context base) {
        this.base = base;
    }

    public void runOnUiThread(Runnable action) {
        if (action != null) {
            action.run();
        }
    }

    public boolean isFinishing() {
        return false;
    }

    public boolean isDestroyed() {
        return false;
    }

    @Override
    public String getPackageName() {
        return base != null ? base.getPackageName() : "";
    }

    @Override
    public File getFilesDir() {
        return base != null ? base.getFilesDir() : new File(System.getProperty("java.io.tmpdir"));
    }

    @Override
    public File getCacheDir() {
        return base != null ? base.getCacheDir() : new File(System.getProperty("java.io.tmpdir"));
    }

    @Override
    public File getExternalFilesDir(String type) {
        return base != null ? base.getExternalFilesDir(type) : getFilesDir();
    }

    @Override
    public File getExternalCacheDir() {
        return base != null ? base.getExternalCacheDir() : getCacheDir();
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return base != null ? base.getSharedPreferences(name, mode) : null;
    }
}
