package android.content.res;

import android.util.DisplayMetrics;

/**
 * Desktop host shim for {@code android.content.res.Resources}.
 */
public class Resources {
    private static final Resources SYSTEM = new Resources();
    private final DisplayMetrics displayMetrics = new DisplayMetrics();

    public static Resources getSystem() {
        return SYSTEM;
    }

    public DisplayMetrics getDisplayMetrics() {
        return displayMetrics;
    }

    public String getString(int id) {
        return "";
    }
}
