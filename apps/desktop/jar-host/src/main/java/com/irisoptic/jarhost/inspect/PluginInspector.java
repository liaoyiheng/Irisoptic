package com.irisoptic.jarhost.inspect;

import com.googlecode.d2j.reader.DexFileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Inspects a plugin JAR/ZIP archive before attempting to load it on the desktop JVM.
 *
 * <p>Distinguishes pure Android native-packed shells (e.g. WexGuard / {@code .guard} / ftyguard /
 * DexNative) from valid DEX/JVM spider archives that merely bundle optional {@code .so} libraries.
 */
public final class PluginInspector {
    private static final String SPIDER_INTERNAL_PREFIX = "com/github/catvod/spider/";

    public InspectionResult inspect(Path jarPath) {
        return inspect(jarPath, null);
    }

    public InspectionResult inspect(Path jarPath, String requestedClassName) {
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
        Set<String> classNames = new HashSet<>();
        Set<String> dexClassNames = new HashSet<>();
        List<String> dexEntries = new ArrayList<>();
        List<String> nativeLibs = new ArrayList<>();
        Set<String> packerLabels = new LinkedHashSet<>();

        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                String lower = name.toLowerCase(Locale.ROOT);
                detectPackerMarker(lower, packerLabels);

                if (lower.endsWith(".so")) {
                    nativeLibs.add(name);
                } else if (lower.endsWith(".class")) {
                    classCount++;
                    classNames.add(name.substring(0, name.length() - ".class".length()));
                } else if (lower.equals("classes.dex") || lower.matches("^classes\\d+\\.dex$")) {
                    dexEntries.add(name);
                    readDexClassNames(zip, entry, dexClassNames, packerLabels);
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

        boolean isHardenedShell = !packerLabels.isEmpty();
        boolean hasSpiderClasses = hasSpiderPackageClass(classNames) || hasSpiderPackageClass(dexClassNames);

        if (classCount == 0 && dexEntries.isEmpty()) {
            if (!nativeLibs.isEmpty() || isHardenedShell) {
                return new InspectionResult(
                        InspectionStatus.UNSUPPORTED_NATIVE_LIB,
                        jarPath,
                        0,
                        Collections.emptyList(),
                        Collections.unmodifiableList(nativeLibs),
                        buildNativeUnsupportedMessage(packerLabels, nativeLibs)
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

        if (isHardenedShell) {
            boolean blocked = (requestedClassName != null && !requestedClassName.isBlank())
                    ? !containsRequestedClass(classNames, dexClassNames, requestedClassName)
                    : !hasSpiderClasses;
            if (blocked) {
                return new InspectionResult(
                        InspectionStatus.UNSUPPORTED_NATIVE_LIB,
                        jarPath,
                        classCount,
                        Collections.unmodifiableList(dexEntries),
                        Collections.unmodifiableList(nativeLibs),
                        buildNativeUnsupportedMessage(packerLabels, nativeLibs)
                );
            }
        } else if (!nativeLibs.isEmpty() && !hasSpiderClasses) {
            return new InspectionResult(
                    InspectionStatus.UNSUPPORTED_NATIVE_LIB,
                    jarPath,
                    classCount,
                    Collections.unmodifiableList(dexEntries),
                    Collections.unmodifiableList(nativeLibs),
                    buildNativeUnsupportedMessage(packerLabels, nativeLibs)
            );
        }

        if (classCount > 0) {
            return new InspectionResult(
                    InspectionStatus.READY_JVM,
                    jarPath,
                    classCount,
                    Collections.unmodifiableList(dexEntries),
                    Collections.unmodifiableList(nativeLibs),
                    "Standard JVM bytecode classes detected"
            );
        }

        return new InspectionResult(
                InspectionStatus.NEEDS_DEX2JAR,
                jarPath,
                0,
                Collections.unmodifiableList(dexEntries),
                Collections.unmodifiableList(nativeLibs),
                "Archive contains DEX bytecode without JVM .class files; dex2jar conversion required"
        );
    }

    public static String buildNativeUnsupportedMessage(Set<String> packerLabels, List<String> nativeLibs) {
        if (packerLabels != null && !packerLabels.isEmpty()) {
            return "该站源依赖 Android ARM 原生库（如 " + String.join(" / ", packerLabels)
                    + "），Windows 桌面端无法直接运行，请在 Android 手机/TV 端使用";
        }
        if (nativeLibs != null && !nativeLibs.isEmpty()) {
            return "该站源依赖 Android ARM 原生库（" + String.join(", ", nativeLibs)
                    + "），Windows 桌面端无法直接运行，请在 Android 手机/TV 端使用";
        }
        return "该站源依赖 Android ARM 原生库，Windows 桌面端无法直接运行，请在 Android 手机/TV 端使用";
    }

    private static void detectPackerMarker(String lowerPath, Set<String> packerLabels) {
        if (lowerPath.contains("wexguard")) {
            packerLabels.add("wexguard");
        }
        if (lowerPath.endsWith(".guard")) {
            packerLabels.add(".guard");
        }
        if (lowerPath.contains("ftyguard")) {
            packerLabels.add("ftyguard");
        }
        if (lowerPath.contains("dexnative")) {
            packerLabels.add("DexNative");
        }
        if (lowerPath.contains("libjiagu")) {
            packerLabels.add("jiagu");
        }
        if (lowerPath.contains("libbangcle")) {
            packerLabels.add("bangcle");
        }
        if (lowerPath.contains("libsecneo")) {
            packerLabels.add("secneo");
        }
        if (lowerPath.contains("ijiami")) {
            packerLabels.add("ijiami");
        }
    }

    private static void readDexClassNames(
            ZipFile zip,
            ZipEntry entry,
            Set<String> dexClassNames,
            Set<String> packerLabels
    ) {
        try (InputStream is = zip.getInputStream(entry)) {
            byte[] bytes = is.readAllBytes();
            if (bytes.length < 32 || bytes[0] != 'd' || bytes[1] != 'e' || bytes[2] != 'x' || bytes[3] != '\n') {
                return;
            }
            DexFileReader reader = new DexFileReader(bytes);
            List<String> descriptors = reader.getClassNames();
            if (descriptors == null) {
                return;
            }
            for (String desc : descriptors) {
                if (desc == null || desc.isEmpty()) {
                    continue;
                }
                String internal = (desc.startsWith("L") && desc.endsWith(";") && desc.length() > 2)
                        ? desc.substring(1, desc.length() - 1)
                        : desc;
                dexClassNames.add(internal);
                String lower = internal.toLowerCase(Locale.ROOT);
                if (lower.contains("wexguard")) {
                    packerLabels.add("wexguard");
                } else if (lower.contains("ftyguard")) {
                    packerLabels.add("ftyguard");
                } else if (lower.contains("dexnative")) {
                    packerLabels.add("DexNative");
                }
            }
        } catch (Throwable ignored) {
            // Synthetic or non-standard DEX bytes; ignore safely.
        }
    }

    private static boolean hasSpiderPackageClass(Set<String> internalNames) {
        for (String name : internalNames) {
            if (name.startsWith(SPIDER_INTERNAL_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsRequestedClass(
            Set<String> classNames,
            Set<String> dexClassNames,
            String requestedClassName
    ) {
        String trimmed = requestedClassName.trim();
        List<String> candidates;
        if (trimmed.contains(".")) {
            candidates = List.of(trimmed.replace('.', '/'));
        } else if (trimmed.startsWith("csp_") && trimmed.length() > 4) {
            String shortName = trimmed.substring(4);
            candidates = List.of(
                    SPIDER_INTERNAL_PREFIX + shortName,
                    SPIDER_INTERNAL_PREFIX + trimmed,
                    shortName,
                    trimmed
            );
        } else {
            candidates = List.of(
                    trimmed,
                    SPIDER_INTERNAL_PREFIX + trimmed
            );
        }
        for (String candidate : candidates) {
            if (classNames.contains(candidate) || dexClassNames.contains(candidate)) {
                return true;
            }
        }
        return false;
    }
}
