package android.os;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Desktop host shim for {@code android.os.Handler}.
 */
public class Handler {
    private static final ScheduledExecutorService SCHEDULER = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "android-handler-worker");
        t.setDaemon(true);
        return t;
    });

    private final Looper looper;

    public Handler() {
        this(Looper.getMainLooper());
    }

    public Handler(Looper looper) {
        this.looper = looper == null ? Looper.getMainLooper() : looper;
    }

    public Looper getLooper() {
        return looper;
    }

    public boolean post(Runnable r) {
        if (r == null) {
            return false;
        }
        SCHEDULER.execute(r);
        return true;
    }

    public boolean postDelayed(Runnable r, long delayMillis) {
        if (r == null) {
            return false;
        }
        long delay = Math.max(0L, delayMillis);
        SCHEDULER.schedule(r, delay, TimeUnit.MILLISECONDS);
        return true;
    }

    public void removeCallbacks(Runnable r) {
        // Best-effort no-op on lightweight desktop shim.
    }

    public void removeCallbacksAndMessages(Object token) {
        // Best-effort no-op on lightweight desktop shim.
    }
}
