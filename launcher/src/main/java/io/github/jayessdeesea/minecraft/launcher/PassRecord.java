package io.github.jayessdeesea.minecraft.launcher;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * pass.json, the last pass. {@code read} is each query's watermark, its next {@code since}: the end of the last window
 * that query was answered for, moved on by its own answer alone; or, for an assertion of a pass's set not answered
 * before, the {@code since} it was, or would have been, first asked with - pinned so its set's window moving on loses
 * no row. {@code from} is the first pass's start, set then and never moved; a query with no watermark reads its set's
 * fresh start, derived from {@code from}, {@code fullSetAt} and the control's watermark ({@code Watch.window}).
 * {@code fullSetAt} is when the whole set last ran with the store answering, none before; {@code run} and
 * {@code verdict} the last pass's own.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PassRecord(Instant from, Map<String, Instant> read, String run, Instant fullSetAt, String verdict) {

    public PassRecord {
        read = read == null ? Map.of() : Collections.unmodifiableSortedMap(new TreeMap<>(read));
    }
}
