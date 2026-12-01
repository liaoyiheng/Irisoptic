package com.github.catvod.crawler;

import android.util.Log;

/**
 * Standard CatVod {@code SpiderDebug} logger shim for desktop JAR spider host.
 */
public final class SpiderDebug {
    private static final String TAG = "SpiderDebug";

    private SpiderDebug() {
    }

    public static void log(String msg) {
        Log.d(TAG, msg == null ? "" : msg);
    }

    public static void log(Throwable th) {
        if (th != null) {
            Log.e(TAG, th.getMessage() == null ? th.getClass().getSimpleName() : th.getMessage(), th);
        }
    }
}
