package com.irisoptic.jarhost.desktop;

import android.app.Application;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Concrete desktop implementation of {@link android.app.Application} / {@link android.content.Context}.
 */
public final class DesktopContext extends Application {
    private static final String DEFAULT_PACKAGE = "com.irisoptic.desktop.jarhost";

    private final String packageName;
    private final Path baseDir;
    private final Path filesDir;
    private final Path cacheDir;
    private final Path prefsDir;
    private final ConcurrentMap<String, DesktopSharedPreferences> prefsMap = new ConcurrentHashMap<>();

    public DesktopContext(Path baseDir) {
        this(DEFAULT_PACKAGE, baseDir);
    }

    public DesktopContext(String packageName, Path baseDir) {
        this.packageName = (packageName == null || packageName.isBlank()) ? DEFAULT_PACKAGE : packageName;
        this.baseDir = baseDir.toAbsolutePath().normalize();
        this.filesDir = this.baseDir.resolve("files");
        this.cacheDir = this.baseDir.resolve("cache");
        this.prefsDir = this.baseDir.resolve("shared_prefs");
        ensureDir(this.filesDir);
        ensureDir(this.cacheDir);
        ensureDir(this.prefsDir);
    }

    public static DesktopContext createDefault() {
        String customDir = System.getenv("IRIS_JAR_HOST_DATA_DIR");
        Path root = (customDir != null && !customDir.isBlank())
                ? Path.of(customDir)
                : Path.of(System.getProperty("java.io.tmpdir"), "irisoptic-jar-host");
        return new DesktopContext(root);
    }

    private static void ensureDir(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to create host directory: " + dir, ex);
        }
    }

    @Override
    public String getPackageName() {
        return packageName;
    }

    @Override
    public File getFilesDir() {
        return filesDir.toFile();
    }

    @Override
    public File getCacheDir() {
        return cacheDir.toFile();
    }

    @Override
    public File getExternalFilesDir(String type) {
        Path target = (type == null || type.isBlank()) ? filesDir : filesDir.resolve(type);
        ensureDir(target);
        return target.toFile();
    }

    @Override
    public File getExternalCacheDir() {
        return cacheDir.toFile();
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        String safeName = (name == null || name.isBlank()) ? "default" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        return prefsMap.computeIfAbsent(safeName, key -> new DesktopSharedPreferences(prefsDir.resolve(key + ".json")));
    }

    public Path getBaseDir() {
        return baseDir;
    }
}
