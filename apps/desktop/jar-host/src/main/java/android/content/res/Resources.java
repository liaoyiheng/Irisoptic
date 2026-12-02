package android.content.res;

import android.util.DisplayMetrics;

/**
 * Desktop host shim for {@code android.content.res.Resources}.
 */
public class Resources {
    private static final Resources SYSTEM = new Resources();
    private final DisplayMetrics displayMetrics = new DisplayMetrics();
    private final AssetManager assets = new AssetManager();

    public static Resources getSystem() {
        return SYSTEM;
    }

    public DisplayMetrics getDisplayMetrics() {
        return displayMetrics;
    }

    public AssetManager getAssets() {
        return assets;
    }

    public String getString(int id) {
        return "";
    }

    public String getString(int id, Object... formatArgs) {
        return "";
    }

    public int getIdentifier(String name, String defType, String defPackage) {
        return 0;
    }
}
