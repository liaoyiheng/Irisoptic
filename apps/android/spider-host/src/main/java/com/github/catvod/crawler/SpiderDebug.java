package com.github.catvod.crawler;

import android.util.Log;

/**
 * Host logging helper referenced by CatVod JAR spiders.
 */
public class SpiderDebug {

    private static final String TAG = "SpiderLog";

    public static void log(Throwable th) {
        if (th == null) {
            return;
        }
        try {
            Log.d(TAG, th.getMessage(), th);
        } catch (Throwable ignored) {
        }
    }

    public static void log(String msg) {
        if (msg == null) {
            return;
        }
        try {
            Log.d(TAG, msg);
        } catch (Throwable ignored) {
        }
    }

    public static String ec(int i) {
        return "";
    }
}
