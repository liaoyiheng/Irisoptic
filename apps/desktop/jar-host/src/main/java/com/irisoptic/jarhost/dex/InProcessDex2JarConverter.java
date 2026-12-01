package com.irisoptic.jarhost.dex;

import android.util.Log;
import com.googlecode.d2j.dex.Dex2jar;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * In-process {@link DexConverter} powered by {@code de.femtopedia.dex2jar:dex-translator},
 * caching converted JVM JARs by input SHA-256 hash.
 */
public final class InProcessDex2JarConverter implements DexConverter {
    private static final String TAG = "InProcessDex2Jar";

    private final Path cacheDir;

    public InProcessDex2JarConverter(Path cacheDir) {
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir must not be null")
                .toAbsolutePath()
                .normalize();
    }

    @Override
    public Path convert(Path dexJarPath) throws DexConversionException {
        if (dexJarPath == null || !Files.isRegularFile(dexJarPath)) {
            throw new DexConversionException("INVALID_ARCHIVE", "DEX archive does not exist: " + dexJarPath);
        }

        String sha256 = ExternalDex2JarConverter.computeSha256(dexJarPath);
        Path cachedJar = cacheDir.resolve(sha256 + ".v2.jar");
        try {
            if (Files.isRegularFile(cachedJar) && Files.size(cachedJar) > 0) {
                return cachedJar;
            }
        } catch (IOException ex) {
            Log.w(TAG, "Unable to inspect dex2jar cache file " + cachedJar, ex);
        }

        try {
            Files.createDirectories(cacheDir);
        } catch (IOException ex) {
            throw new DexConversionException("DEX2JAR_IO_ERROR", "Failed to create dex2jar cache directory", ex);
        }

        Path tempOut = cacheDir.resolve(sha256 + "." + System.nanoTime() + ".tmp.jar");
        try {
            byte[] dexBytes = Files.readAllBytes(dexJarPath);
            try {
                Dex2jar.from(dexBytes).computeFrames(true).to(tempOut);
            } catch (Throwable computeEx) {
                Log.w(TAG, "dex2jar computeFrames failed, retrying without computeFrames: " + computeEx.getMessage());
                deleteQuietly(tempOut);
                Dex2jar.from(dexBytes).to(tempOut);
            }
            if (!Files.isRegularFile(tempOut) || Files.size(tempOut) == 0) {
                throw new DexConversionException(
                        "DEX2JAR_FAILED",
                        "In-process dex2jar produced an empty output JAR for " + dexJarPath.getFileName()
                );
            }
            moveAtomicallyOrReplace(tempOut, cachedJar);
            return cachedJar;
        } catch (DexConversionException ex) {
            deleteQuietly(tempOut);
            throw ex;
        } catch (Exception ex) {
            deleteQuietly(tempOut);
            throw new DexConversionException(
                    "DEX2JAR_FAILED",
                    "In-process dex2jar failed for " + dexJarPath.getFileName() + ": " + ex.getMessage(),
                    ex
            );
        }
    }

    private static void moveAtomicallyOrReplace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort cleanup of temp file.
        }
    }
}
