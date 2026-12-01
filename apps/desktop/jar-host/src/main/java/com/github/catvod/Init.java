package com.github.catvod;

import android.content.Context;
import android.util.Log;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Standard CatVod Init holder for desktop JAR spider host.
 */
public final class Init {
    private static final String TAG = "CatVodInit";
    private static volatile Context sContext;
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "catvod-init-worker");
        t.setDaemon(true);
        return t;
    });

    private Init() {
    }

    public static void init(Context context) {
        sContext = context;
    }

    public static Context context() {
        return sContext;
    }

    public static void run(Runnable runnable) {
        if (runnable != null) {
            runnable.run();
        }
    }

    public static void post(Runnable runnable) {
        if (runnable != null) {
            EXECUTOR.execute(runnable);
        }
    }

    public static void execute(Runnable runnable) {
        if (runnable != null) {
            EXECUTOR.execute(runnable);
        }
    }

    public static void show(String msg) {
        Log.i(TAG, msg == null ? "" : msg);
    }
}
