package android.view;

import android.util.DisplayMetrics;

/**
 * Desktop host shim for {@code android.view.Display}.
 */
public class Display {
    public void getMetrics(DisplayMetrics outMetrics) {
        if (outMetrics != null) {
            outMetrics.widthPixels = 1920;
            outMetrics.heightPixels = 1080;
            outMetrics.density = 1.0f;
            outMetrics.densityDpi = 160;
        }
    }

    public void getRealMetrics(DisplayMetrics outMetrics) {
        getMetrics(outMetrics);
    }

    public int getWidth() {
        return 1920;
    }

    public int getHeight() {
        return 1080;
    }
}
