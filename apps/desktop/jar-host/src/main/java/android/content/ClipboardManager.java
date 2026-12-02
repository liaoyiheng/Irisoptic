package android.content;

/**
 * Desktop host shim for {@code android.content.ClipboardManager}.
 */
public class ClipboardManager {
    private CharSequence text = "";

    public boolean hasPrimaryClip() {
        return text != null && text.length() > 0;
    }

    public CharSequence getText() {
        return text;
    }

    public void setText(CharSequence text) {
        this.text = text == null ? "" : text;
    }
}
