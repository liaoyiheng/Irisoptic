package com.irisoptic.jarhost.inspect;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Inspects a plugin JAR/ZIP archive before attempting to load it on the desktop JVM.
 */
public final class PluginInspector {
    public InspectionResult inspect(Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return new InspectionResult(
                    InspectionStatus.INVALID_ARCHIVE,
                    jarPath == null ? Path.of("") : jarPath,
                    0,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    "Archive file does not exist"
            );
        }

        int classCount = 0;
        List<String> dexEntries = new ArrayList<>();
        List<String> nativeLibs = new ArrayList<>();

        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".so")) {
                    nativeLibs.add(name);
                } else if (lower.endsWith(".class")) {
                    classCount++;
                } else if (lower.equals("classes.dex") || lower.matches("^classes\\d+\\.dex$")) {
                    dexEntries.add(name);
                }
            }
        } catch (IOException ex) {
            return new InspectionResult(
                    InspectionStatus.INVALID_ARCHIVE,
                    jarPath,
                    0,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    "Failed to open ZIP/JAR archive: " + ex.getMessage()
            );
        }

        if (!nativeLibs.isEmpty()) {
            return new InspectionResult(
                    InspectionStatus.UNSUPPORTED_NATIVE_LIB,
                    jarPath,
                    classCount,
                    Collections.unmodifiableList(dexEntries),
                    Collections.unmodifiableList(nativeLibs),
                    "Plugin contains ARM native libraries that cannot run on Windows desktop JVM: "
                            + String.join(", ", nativeLibs)
            );
        }

        if (classCount > 0) {
            return new InspectionResult(
                    InspectionStatus.READY_JVM,
                    jarPath,
                    classCount,
                    Collections.unmodifiableList(dexEntries),
                    Collections.emptyList(),
                    "Standard JVM bytecode classes detected"
            );
        }

        if (!dexEntries.isEmpty()) {
            return new InspectionResult(
                    InspectionStatus.NEEDS_DEX2JAR,
                    jarPath,
                    0,
                    Collections.unmodifiableList(dexEntries),
                    Collections.emptyList(),
                    "Archive contains DEX bytecode without JVM .class files; dex2jar conversion required"
            );
        }

        return new InspectionResult(
                InspectionStatus.INVALID_ARCHIVE,
                jarPath,
                0,
                Collections.emptyList(),
                Collections.emptyList(),
                "Archive contains neither .class nor .dex bytecode entries"
        );
    }
}
