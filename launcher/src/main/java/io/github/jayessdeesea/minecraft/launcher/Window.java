package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * What one pass reads to {@code at}: each query {@code (since, at]}, its {@code since} its own watermark in
 * {@code read}, or {@code from} for a query with none; and whether it runs the whole set or the PAGEs alone.
 */
public record Window(Instant from, Map<String, Instant> read, Instant at, boolean fullSet) {

    public Window {
        read = Collections.unmodifiableSortedMap(new TreeMap<>(read));
    }

    public Instant since(String query) {
        return read.getOrDefault(query, from);
    }
}
