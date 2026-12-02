package android.content.pm;

/**
 * Desktop host shim for {@code android.content.pm.PackageInfo}.
 */
public class PackageInfo {
    public String packageName = "";
    public String versionName = "1.0.0";
    public int versionCode = 1;
    public ApplicationInfo applicationInfo = new ApplicationInfo();
    public Signature[] signatures = new Signature[]{new Signature("irisoptic-desktop-stub-signature")};

    public long getLongVersionCode() {
        return versionCode;
    }
}
