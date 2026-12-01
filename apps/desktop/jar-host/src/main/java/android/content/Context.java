package android.content;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import java.io.File;

/**
 * Desktop host shim for {@code android.content.Context}.
 */
public abstract class Context {
    public static final int MODE_PRIVATE = 0;

    private final ContentResolver contentResolver = new ContentResolver();
    private final Resources resources = new Resources();
    private PackageManager packageManager;

    public abstract String getPackageName();

    public abstract File getFilesDir();

    public abstract File getCacheDir();

    public abstract File getExternalFilesDir(String type);

    public abstract File getExternalCacheDir();

    public abstract SharedPreferences getSharedPreferences(String name, int mode);

    public Context getApplicationContext() {
        return this;
    }

    public ClassLoader getClassLoader() {
        return getClass().getClassLoader();
    }

    public File getDir(String name, int mode) {
        File dir = new File(getFilesDir(), "app_" + (name == null ? "default" : name));
        dir.mkdirs();
        return dir;
    }

    public File getDatabasePath(String name) {
        File dir = new File(getFilesDir(), "databases");
        dir.mkdirs();
        return new File(dir, name == null ? "default.db" : name);
    }

    public int checkSelfPermission(String permission) {
        return PackageManager.PERMISSION_GRANTED;
    }

    public Object getSystemService(String name) {
        return null;
    }

    public ContentResolver getContentResolver() {
        return contentResolver;
    }

    public Resources getResources() {
        return resources;
    }

    public synchronized PackageManager getPackageManager() {
        if (packageManager == null) {
            packageManager = new PackageManager(this);
        }
        return packageManager;
    }

    public ApplicationInfo getApplicationInfo() {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = getPackageName();
        File files = getFilesDir();
        if (files != null) {
            info.dataDir = files.getAbsolutePath();
        }
        return info;
    }
}
