package android.content.pm;

import android.content.Context;

/**
 * Desktop host shim for {@code android.content.pm.PackageManager}.
 */
public class PackageManager {
    public static final int PERMISSION_GRANTED = 0;
    public static final int PERMISSION_DENIED = -1;
    public static final int GET_META_DATA = 0x00000080;
    public static final int GET_SIGNATURES = 0x00000040;

    private final Context context;

    public PackageManager(Context context) {
        this.context = context;
    }

    public PackageInfo getPackageInfo(String packageName, int flags) throws NameNotFoundException {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName != null ? packageName : (context != null ? context.getPackageName() : "");
        info.applicationInfo = getApplicationInfo(info.packageName, flags);
        return info;
    }

    public ApplicationInfo getApplicationInfo(String packageName, int flags) throws NameNotFoundException {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = packageName != null ? packageName : (context != null ? context.getPackageName() : "");
        if (context != null && context.getFilesDir() != null) {
            info.dataDir = context.getFilesDir().getAbsolutePath();
        }
        return info;
    }

    public int checkPermission(String permName, String pkgName) {
        return PERMISSION_GRANTED;
    }

    public static class NameNotFoundException extends Exception {
        public NameNotFoundException() {
            super();
        }

        public NameNotFoundException(String name) {
            super(name);
        }
    }
}
