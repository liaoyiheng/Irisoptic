package android.content;

import android.app.ActivityManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.telephony.TelephonyManager;
import android.view.WindowManager;
import java.io.File;

/**
 * Desktop host shim for {@code android.content.Context}.
 */
public abstract class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String WINDOW_SERVICE = "window";
    public static final String CONNECTIVITY_SERVICE = "connectivity";
    public static final String WIFI_SERVICE = "wifi";
    public static final String TELEPHONY_SERVICE = "phone";
    public static final String ACTIVITY_SERVICE = "activity";
    public static final String CLIPBOARD_SERVICE = "clipboard";
    public static final String POWER_SERVICE = "power";
    public static final String ALARM_SERVICE = "alarm";
    public static final String NOTIFICATION_SERVICE = "notification";
    public static final String AUDIO_SERVICE = "audio";

    private final ContentResolver contentResolver = new ContentResolver();
    private final Resources resources = new Resources();
    private final WindowManager windowManager = new WindowManager();
    private final ConnectivityManager connectivityManager = new ConnectivityManager();
    private final WifiManager wifiManager = new WifiManager();
    private final TelephonyManager telephonyManager = new TelephonyManager();
    private final ActivityManager activityManager = new ActivityManager();
    private final ClipboardManager clipboardManager = new ClipboardManager();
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
        if (name == null) {
            return null;
        }
        return switch (name) {
            case WINDOW_SERVICE -> windowManager;
            case CONNECTIVITY_SERVICE -> connectivityManager;
            case WIFI_SERVICE -> wifiManager;
            case TELEPHONY_SERVICE -> telephonyManager;
            case ACTIVITY_SERVICE -> activityManager;
            case CLIPBOARD_SERVICE -> clipboardManager;
            default -> null;
        };
    }

    public <T> T getSystemService(Class<T> serviceClass) {
        if (serviceClass == null) {
            return null;
        }
        if (serviceClass == WindowManager.class) {
            return serviceClass.cast(windowManager);
        }
        if (serviceClass == ConnectivityManager.class) {
            return serviceClass.cast(connectivityManager);
        }
        if (serviceClass == WifiManager.class) {
            return serviceClass.cast(wifiManager);
        }
        if (serviceClass == TelephonyManager.class) {
            return serviceClass.cast(telephonyManager);
        }
        if (serviceClass == ActivityManager.class) {
            return serviceClass.cast(activityManager);
        }
        if (serviceClass == ClipboardManager.class) {
            return serviceClass.cast(clipboardManager);
        }
        return null;
    }

    public ContentResolver getContentResolver() {
        return contentResolver;
    }

    public Resources getResources() {
        return resources;
    }

    public AssetManager getAssets() {
        return resources.getAssets();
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
