package android.provider;

import android.content.ContentResolver;

/**
 * Desktop host shim for {@code android.provider.Settings}.
 */
public final class Settings {
    private Settings() {
    }

    public static final class Secure {
        public static final String ANDROID_ID = "android_id";

        private Secure() {
        }

        public static String getString(ContentResolver resolver, String name) {
            if (ANDROID_ID.equals(name)) {
                return "irisopticdesktop01";
            }
            return "";
        }
    }

    public static final class System {
        private System() {
        }

        public static String getString(ContentResolver resolver, String name) {
            return "";
        }
    }
}
