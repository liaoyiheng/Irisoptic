package com.irisoptic.jarhost.dex;

import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * {@link DexConverter} implementation that delegates to a local {@code d2j-dex2jar} tool
 * and caches converted JVM JARs by input SHA-256 hash.
 */
public final class ExternalDex2JarConverter implements DexConverter {
    private static final String TAG = "Dex2Jar";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

    private final Path toolPath;
    private final Path cacheDir;
    private final Duration timeout;

    public ExternalDex2JarConverter(Path toolPath, Path cacheDir) {
        this(toolPath, cacheDir, DEFAULT_TIMEOUT);
    }

    public ExternalDex2JarConverter(Path toolPath, Path cacheDir, Duration timeout) {
        this.toolPath = toolPath;
        this.cacheDir = cacheDir.toAbsolutePath().normalize();
        this.timeout = timeout == null ? DEFAULT_TIMEOUT : timeout;
    }

    public static ExternalDex2JarConverter fromEnvironment(Path cacheDir) {
        String envPath = System.getenv("IRIS_DEX2JAR_PATH");
        Path tool = (envPath == null || envPath.isBlank()) ? null : Path.of(envPath);
        return new ExternalDex2JarConverter(tool, cacheDir);
    }

    @Override
    public Path convert(Path dexJarPath) throws DexConversionException {
        if (dexJarPath == null || !Files.isRegularFile(dexJarPath)) {
            throw new DexConversionException("INVALID_ARCHIVE", "DEX archive does not exist: " + dexJarPath);
        }

        String sha256 = computeSha256(dexJarPath);
        Path cachedJar = cacheDir.resolve(sha256 + ".jar");
        try {
            if (Files.isRegularFile(cachedJar) && Files.size(cachedJar) > 0) {
                return cachedJar;
            }
        } catch (IOException ex) {
            Log.w(TAG, "Unable to inspect dex2jar cache file " + cachedJar, ex);
        }

        if (toolPath == null || !Files.isRegularFile(toolPath)) {
            throw new DexConversionException(
                    "DEX2JAR_NOT_CONFIGURED",
                    "Plugin requires dex2jar conversion, but d2j-dex2jar tool is not configured (set IRIS_DEX2JAR_PATH)"
            );
        }

        try {
            Files.createDirectories(cacheDir);
        } catch (IOException ex) {
            throw new DexConversionException("DEX2JAR_IO_ERROR", "Failed to create dex2jar cache directory", ex);
        }

        Path tempOut = cacheDir.resolve(sha256 + ".tmp.jar");
        try {
            ProcessBuilder pb = buildProcess(dexJarPath, tempOut);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new DexConversionException("DEX2JAR_TIMEOUT", "d2j-dex2jar timed out after " + timeout);
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(tempOut)) {
                throw new DexConversionException(
                        "DEX2JAR_FAILED",
                        "d2j-dex2jar exited with code " + process.exitValue() + ": " + output.trim()
                );
            }
            Files.move(tempOut, cachedJar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return cachedJar;
        } catch (DexConversionException ex) {
            deleteQuietly(tempOut);
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            deleteQuietly(tempOut);
            throw new DexConversionException("DEX2JAR_INTERRUPTED", "d2j-dex2jar interrupted", ex);
        } catch (IOException ex) {
            deleteQuietly(tempOut);
            throw new DexConversionException("DEX2JAR_IO_ERROR", "Failed to execute d2j-dex2jar: " + ex.getMessage(), ex);
        }
    }

    private ProcessBuilder buildProcess(Path input, Path output) {
        String toolName = toolPath.toString().toLowerCase();
        if (toolName.endsWith(".bat") || toolName.endsWith(".cmd")) {
            return new ProcessBuilder(
                    "cmd.exe", "/c", toolPath.toString(),
                    "-f", "-o", output.toString(), input.toString()
            );
        }
        return new ProcessBuilder(
                toolPath.toString(),
                "-f", "-o", output.toString(), input.toString()
        );
    }

    public static String computeSha256(Path file) throws DexConversionException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) != -1) {
                md.update(buf, 0, read);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new DexConversionException("DEX2JAR_HASH_ERROR", "Failed to hash input archive", ex);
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
