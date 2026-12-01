package org.slf4j;

import java.io.Serializable;
import java.util.Iterator;

/**
 * Minimal zero-dependency SLF4J {@code Marker} shim for desktop jar-host plugins.
 */
public interface Marker extends Serializable {
    String ANY_MARKER = "*";
    String ANY_NON_NULL_MARKER = "+";

    String getName();

    void add(Marker reference);

    boolean remove(Marker reference);

    @Deprecated
    boolean hasChildren();

    boolean hasReferences();

    Iterator<Marker> iterator();

    boolean contains(Marker other);

    boolean contains(String name);

    @Override
    boolean equals(Object o);

    @Override
    int hashCode();
}
