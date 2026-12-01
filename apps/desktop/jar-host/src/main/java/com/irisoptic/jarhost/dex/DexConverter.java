package com.irisoptic.jarhost.dex;

import java.nio.file.Path;

/**
 * Pluggable converter that transforms a DEX-based JAR/APK into a standard JVM JAR.
 */
@FunctionalInterface
public interface DexConverter {
    Path convert(Path dexJarPath) throws DexConversionException;
}
