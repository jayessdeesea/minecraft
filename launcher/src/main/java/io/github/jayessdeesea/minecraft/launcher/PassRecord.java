package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * pass.json, the last pass. {@code read} is each query's watermark - the end of the last window that query was
 * answered for, its next {@code since} - moved on by its own answer alone; {@code from} the {@code since} of a query
 * with none yet, set at the first pass. {@code fullSetAt} is when the whole set last ran with the store answering, none
 * before; {@code run} and {@code verdict} the last pass's own.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PassRecord(Instant from, Map<String, Instant> read, String run, Instant fullSetAt, String verdict) {

    public PassRecord {
        read = read == null ? Map.of() : Collections.unmodifiableSortedMap(new TreeMap<>(read));
    }
}
