package android.widget;

import android.content.Context;
import android.util.Log;

/**
 * Desktop host shim for {@code android.widget.Toast}.
 */
public class Toast {
    public static final int LENGTH_SHORT = 0;
    public static final int LENGTH_LONG = 1;

    private CharSequence text;

    public Toast(Context context) {
        this.text = "";
    }

    public static Toast makeText(Context context, CharSequence text, int duration) {
        Toast toast = new Toast(context);
        toast.text = text == null ? "" : text;
        return toast;
    }

    public static Toast makeText(Context context, int resId, int duration) {
        return makeText(context, "res#" + resId, duration);
    }

    public void setText(CharSequence s) {
        this.text = s == null ? "" : s;
    }

    public void show() {
        Log.i("Toast", text == null ? "" : text.toString());
    }

    public void cancel() {
    }
}
