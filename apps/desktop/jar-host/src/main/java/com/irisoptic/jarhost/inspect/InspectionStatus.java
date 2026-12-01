package com.irisoptic.jarhost.inspect;

/**
 * Classification result of inspecting a plugin JAR/ZIP archive.
 */
public enum InspectionStatus {
    READY_JVM,
    NEEDS_DEX2JAR,
    UNSUPPORTED_NATIVE_LIB,
    INVALID_ARCHIVE
}
