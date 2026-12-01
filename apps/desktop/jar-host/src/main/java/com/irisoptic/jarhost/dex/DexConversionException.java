package com.irisoptic.jarhost.dex;

/**
 * Thrown when converting a DEX plugin archive to a JVM JAR fails.
 */
public final class DexConversionException extends Exception {
    private final String errorCode;

    public DexConversionException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public DexConversionException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
