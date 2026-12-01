package android.os;

/**
 * Desktop host shim for {@code android.os.Looper}.
 */
public final class Looper {
    private static final Looper MAIN_LOOPER = new Looper();
    private static final ThreadLocal<Looper> THREAD_LOOPER = new ThreadLocal<>();

    private Looper() {
    }

    public static Looper getMainLooper() {
        return MAIN_LOOPER;
    }

    public static Looper myLooper() {
        Looper local = THREAD_LOOPER.get();
        return local != null ? local : MAIN_LOOPER;
    }

    public static void prepare() {
        if (THREAD_LOOPER.get() == null) {
            THREAD_LOOPER.set(new Looper());
        }
    }

    public static void loop() {
        // No-op on headless desktop host.
    }

    public Thread getThread() {
        return Thread.currentThread();
    }
}
