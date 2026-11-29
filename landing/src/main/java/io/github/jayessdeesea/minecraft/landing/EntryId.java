package io.github.jayessdeesea.minecraft.landing;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.time.Clock;
import java.time.Instant;
import java.util.random.RandomGenerator;

/**
 * One request to land one squashed commit, in {@link StampedId}'s form, chosen by its submitter: it names a ref
 * ({@code refs/queue/<id>}). Ids sort as their timestamps do, so the oldest request sorts first.
 */
public record EntryId(@JsonValue String value) implements Comparable<EntryId> {

    public EntryId {
        StampedId.check("an entry id", value);
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static EntryId parse(String text) {
        return new EntryId(text);
    }

    /** A new id: the clock's second, in UTC, and eight hex from the random source. */
    public static EntryId next(Clock clock, RandomGenerator random) {
        return new EntryId(StampedId.next(clock, random));
    }

    /** When its submitter made it, by the submitter's clock. */
    public Instant submitted() {
        return StampedId.stamp(value);
    }

    @Override
    public int compareTo(EntryId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
