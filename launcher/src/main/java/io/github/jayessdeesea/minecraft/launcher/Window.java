package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.TreeMap;

/**
 * What one pass reads to {@code at}: each query {@code (since, at]}, its {@code since} its own watermark in
 * {@code read}, or, for a query with none, {@code fresh} for its severity - the window its set last read; and whether it
 * runs the whole set or the PAGEs alone. {@code from} is pass.json's, kept as it was.
 */
public record Window(Instant from, Map<String, Instant> read, Map<Severity, Instant> fresh, Instant at, boolean fullSet) {

    public Window {
        read = Collections.unmodifiableSortedMap(new TreeMap<>(read));
        if (!fresh.keySet().containsAll(EnumSet.allOf(Severity.class))) {
            throw new IllegalArgumentException("a window's fresh start for every severity, given " + fresh.keySet());
        }
        fresh = Collections.unmodifiableMap(new EnumMap<>(fresh));
    }

    public Instant since(String query, Severity severity) {
        Instant own = read.get(query);
        return own != null ? own : fresh.get(severity);
    }
}
