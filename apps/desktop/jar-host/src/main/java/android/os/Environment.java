package android.os;

import android.content.Context;
import com.github.catvod.Init;
import java.io.File;

/**
 * Desktop host shim for {@code android.os.Environment}.
 */
public final class Environment {
    public static final String MEDIA_MOUNTED = "mounted";
    public static final String DIRECTORY_DOWNLOADS = "Download";
    public static final String DIRECTORY_MOVIES = "Movies";
    public static final String DIRECTORY_PICTURES = "Pictures";
    public static final String DIRECTORY_DOCUMENTS = "Documents";

    private Environment() {
    }

    public static String getExternalStorageState() {
        return MEDIA_MOUNTED;
    }

    public static File getExternalStorageDirectory() {
        Context ctx = Init.context();
        File root = ctx != null
                ? new File(ctx.getFilesDir(), "external")
                : new File(System.getProperty("java.io.tmpdir"), "irisoptic-jar-host-external");
        root.mkdirs();
        return root;
    }

    public static File getExternalStoragePublicDirectory(String type) {
        File dir = (type == null || type.isBlank())
                ? getExternalStorageDirectory()
                : new File(getExternalStorageDirectory(), type);
        dir.mkdirs();
        return dir;
    }

    public static boolean isExternalStorageManager() {
        return true;
    }
}
