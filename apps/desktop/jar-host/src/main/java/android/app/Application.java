package android.app;

import android.content.Context;

/**
 * Desktop host shim for {@code android.app.Application}.
 */
public abstract class Application extends Context {
    public void onCreate() {
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    public interface ActivityLifecycleCallbacks {
        default void onActivityCreated(Activity activity, Object savedInstanceState) {
        }

        default void onActivityStarted(Activity activity) {
        }

        default void onActivityResumed(Activity activity) {
        }

        default void onActivityPaused(Activity activity) {
        }

        default void onActivityStopped(Activity activity) {
        }

        default void onActivityDestroyed(Activity activity) {
        }
    }
}
