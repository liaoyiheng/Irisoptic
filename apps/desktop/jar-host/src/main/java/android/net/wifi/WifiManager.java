package android.net.wifi;

/**
 * Desktop host shim for {@code android.net.wifi.WifiManager}.
 */
public class WifiManager {
    private final WifiInfo connectionInfo = new WifiInfo();
    private final DhcpInfo dhcpInfo = new DhcpInfo();

    public WifiInfo getConnectionInfo() {
        return connectionInfo;
    }

    public DhcpInfo getDhcpInfo() {
        return dhcpInfo;
    }

    public boolean isWifiEnabled() {
        return true;
    }

    public int getWifiState() {
        return 3;
    }

    public static class WifiInfo {
        public String getSSID() {
            return "\"IrisopticDesktop\"";
        }

        public String getBSSID() {
            return "00:00:00:00:00:00";
        }

        public String getMacAddress() {
            return "02:00:00:00:00:00";
        }

        public int getIpAddress() {
            return 0x0100007F;
        }
    }

    public static class DhcpInfo {
        public int ipAddress = 0x0100007F;
        public int gateway = 0x0100007F;
        public int netmask = 0x00FFFFFF;
    }
}
