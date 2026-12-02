package com.irisoptic.jarhost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.irisoptic.jarhost.inspect.InspectionResult;
import com.irisoptic.jarhost.inspect.InspectionStatus;
import com.irisoptic.jarhost.inspect.PluginInspector;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PluginInspectorTest {
    private final PluginInspector inspector = new PluginInspector();

    @Test
    void detectsArm64NativeLibraryAsUnsupported(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("arm-plugin.jar"),
                List.of("classes.dex", "lib/arm64-v8a/libnative.so")
        );

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.UNSUPPORTED_NATIVE_LIB, result.status());
        assertEquals(List.of("lib/arm64-v8a/libnative.so"), result.nativeLibs());
    }

    @Test
    void detectsArmeabiNativeLibraryAsUnsupported(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("armeabi-plugin.jar"),
                List.of("com/example/Foo.class", "lib/armeabi-v7a/libcrypto.so")
        );

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.UNSUPPORTED_NATIVE_LIB, result.status());
        assertFalse(result.nativeLibs().isEmpty());
    }

    @Test
    void detectsDexOnlyArchiveAsNeedsDex2Jar(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("dex-plugin.jar"),
                List.of("classes.dex", "META-INF/MANIFEST.MF")
        );

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.NEEDS_DEX2JAR, result.status());
        assertEquals(0, result.classCount());
        assertEquals(List.of("classes.dex"), result.dexEntries());
    }

    @Test
    void detectsStandardJvmClassesAsReady(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSampleSpiderJar(tempDir);

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.READY_JVM, result.status());
        assertTrue(result.classCount() > 0);
        assertTrue(result.nativeLibs().isEmpty());
    }

    @Test
    void allowsArchiveWithOptionalNativeLibWhenSpiderClassesExist(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("hybrid-spider.jar"),
                List.of("com/github/catvod/spider/Duboku.class", "lib/arm64-v8a/libhelper.so")
        );

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.READY_JVM, result.status());
        assertEquals(List.of("lib/arm64-v8a/libhelper.so"), result.nativeLibs());
    }

    @Test
    void detectsHardenedWexGuardPackerShellAsUnsupported(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("wexguard-shell.jar"),
                List.of("classes.dex", "assets/wexguard_arm64.so", "assets/spider.guard")
        );

        InspectionResult result = inspector.inspect(jar);

        assertEquals(InspectionStatus.UNSUPPORTED_NATIVE_LIB, result.status());
        assertTrue(result.message().contains("wexguard"));
        assertTrue(result.message().contains("Android ARM"));
    }

    @Test
    void rejectsMissingSpiderClassInsideHybridPackerArchive(@TempDir Path tempDir) throws Exception {
        Path jar = TestJarBuilder.buildSyntheticJar(
                tempDir.resolve("hybrid-guard.jar"),
                List.of("com/github/catvod/spider/PlainSpider.class", "assets/wexguard_v8a.so", "assets/core.guard")
        );

        assertEquals(InspectionStatus.READY_JVM, inspector.inspect(jar, "csp_PlainSpider").status());
        assertEquals(InspectionStatus.UNSUPPORTED_NATIVE_LIB, inspector.inspect(jar, "csp_GuardedOnly").status());
    }
}
