package org.slf4j;

/**
 * Minimal zero-dependency SLF4J {@code ILoggerFactory} shim for desktop jar-host plugins.
 */
public interface ILoggerFactory {
    Logger getLogger(String name);
}
