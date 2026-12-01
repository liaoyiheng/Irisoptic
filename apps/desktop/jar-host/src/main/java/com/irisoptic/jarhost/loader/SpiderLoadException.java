package com.irisoptic.jarhost.loader;

/**
 * Thrown when inspecting, converting, loading, or instantiating a JAR Spider fails.
 */
public final class SpiderLoadException extends Exception {
    private final String errorCode;

    public SpiderLoadException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public SpiderLoadException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
