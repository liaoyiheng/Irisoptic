package android.content.res;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Null-safe desktop host shim for {@code android.content.res.AssetManager}.
 */
public class AssetManager {
    public static final int ACCESS_UNKNOWN = 0;
    public static final int ACCESS_RANDOM = 1;
    public static final int ACCESS_STREAMING = 2;
    public static final int ACCESS_BUFFER = 3;

    public InputStream open(String fileName) throws IOException {
        throw new FileNotFoundException("Asset not available in desktop host: " + fileName);
    }

    public InputStream open(String fileName, int accessMode) throws IOException {
        return open(fileName);
    }

    public String[] list(String path) throws IOException {
        return new String[0];
    }

    public void close() {
    }
}
