package android.view;

/**
 * Desktop host shim for {@code android.view.WindowManager}.
 */
public class WindowManager {
    private final Display defaultDisplay = new Display();

    public Display getDefaultDisplay() {
        return defaultDisplay;
    }
}
