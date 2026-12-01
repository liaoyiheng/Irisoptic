package android.webkit;

import android.content.Context;

/**
 * Desktop host shim for {@code android.webkit.WebSettings}.
 */
public class WebSettings {
    private static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13; Irisoptic Desktop) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    public static String getDefaultUserAgent(Context context) {
        return DEFAULT_UA;
    }
}
