package android.telephony;

/**
 * Desktop host shim for {@code android.telephony.TelephonyManager}.
 */
public class TelephonyManager {
    public static final int PHONE_TYPE_NONE = 0;

    public String getDeviceId() {
        return "";
    }

    public String getNetworkOperatorName() {
        return "";
    }

    public String getSimOperatorName() {
        return "";
    }

    public int getPhoneType() {
        return PHONE_TYPE_NONE;
    }
}
