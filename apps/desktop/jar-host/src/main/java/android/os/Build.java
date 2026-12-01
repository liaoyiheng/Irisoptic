package android.os;

/**
 * Desktop host shim for {@code android.os.Build}.
 */
public final class Build {
    public static final String UNKNOWN = "unknown";
    public static final String BOARD = "desktop";
    public static final String BRAND = "Irisoptic";
    public static final String DEVICE = "desktop";
    public static final String DISPLAY = "Irisoptic-Desktop";
    public static final String FINGERPRINT = "Irisoptic/desktop/desktop:13/TQ3A.230901.001/1:user/release-keys";
    public static final String HARDWARE = "desktop";
    public static final String HOST = "localhost";
    public static final String ID = "TQ3A.230901.001";
    public static final String MANUFACTURER = "Irisoptic";
    public static final String MODEL = "Irisoptic Desktop";
    public static final String PRODUCT = "irisoptic_desktop";
    public static final String SERIAL = UNKNOWN;
    public static final String TAGS = "release-keys";
    public static final String TYPE = "user";
    public static final String USER = "desktop";
    public static final String CPU_ABI = "arm64-v8a";
    public static final String CPU_ABI2 = "armeabi-v7a";
    public static final String[] SUPPORTED_ABIS = new String[]{"arm64-v8a", "armeabi-v7a", "x86_64"};
    public static final String[] SUPPORTED_32_BIT_ABIS = new String[]{"armeabi-v7a", "x86"};
    public static final String[] SUPPORTED_64_BIT_ABIS = new String[]{"arm64-v8a", "x86_64"};

    private Build() {
    }

    public static String getSerial() {
        return SERIAL;
    }

    public static final class VERSION {
        public static final String BASE_OS = "";
        public static final String CODENAME = "REL";
        public static final String INCREMENTAL = "1";
        public static final String RELEASE = "13";
        public static final String SDK = "33";
        public static final int SDK_INT = 33;
        public static final int PREVIEW_SDK_INT = 0;
        public static final String SECURITY_PATCH = "2024-01-01";

        private VERSION() {
        }
    }

    public static final class VERSION_CODES {
        public static final int LOLLIPOP = 21;
        public static final int M = 23;
        public static final int N = 24;
        public static final int O = 26;
        public static final int P = 28;
        public static final int Q = 29;
        public static final int R = 30;
        public static final int S = 31;
        public static final int TIRAMISU = 33;
        public static final int UPSIDE_DOWN_CAKE = 34;

        private VERSION_CODES() {
        }
    }
}
