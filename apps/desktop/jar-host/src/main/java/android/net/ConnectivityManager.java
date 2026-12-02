package android.net;

/**
 * Desktop host shim for {@code android.net.ConnectivityManager}.
 */
public class ConnectivityManager {
    public static final int TYPE_MOBILE = 0;
    public static final int TYPE_WIFI = 1;

    private final NetworkInfo activeInfo = new NetworkInfo(TYPE_WIFI, "WIFI", true);

    public NetworkInfo getActiveNetworkInfo() {
        return activeInfo;
    }

    public NetworkInfo getNetworkInfo(int networkType) {
        return networkType == TYPE_WIFI ? activeInfo : new NetworkInfo(networkType, "OTHER", false);
    }

    public static class NetworkInfo {
        private final int type;
        private final String typeName;
        private final boolean connected;

        public NetworkInfo(int type, String typeName, boolean connected) {
            this.type = type;
            this.typeName = typeName;
            this.connected = connected;
        }

        public boolean isConnected() {
            return connected;
        }

        public boolean isConnectedOrConnecting() {
            return connected;
        }

        public boolean isAvailable() {
            return connected;
        }

        public int getType() {
            return type;
        }

        public String getTypeName() {
            return typeName;
        }
    }
}
