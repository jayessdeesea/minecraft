package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.time.Clock;
import java.time.Instant;
import java.util.random.RandomGenerator;

/**
 * One batch the integrator formed, in {@link StampedId}'s form, chosen by the integrator when it forms the stack: it
 * names a ref ({@code refs/landing/batch/<id>}). A type of its own, so a batch is never taken for an entry.
 */
public record BatchId(@JsonValue String value) implements Comparable<BatchId> {

    public BatchId {
        StampedId.check("a batch id", value);
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static BatchId parse(String text) {
        return new BatchId(text);
    }

    /** A new id: the clock's second, in UTC, and eight hex from the random source. */
    public static BatchId next(Clock clock, RandomGenerator random) {
        return new BatchId(StampedId.next(clock, random));
    }

    /** When the integrator formed it, by its clock. */
    public Instant formed() {
        return StampedId.stamp(value);
    }

    @Override
    public int compareTo(BatchId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
