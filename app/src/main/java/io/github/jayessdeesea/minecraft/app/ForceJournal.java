package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The force's journal: what each echelon's events are stamped with - the time, the world's ticks as last heard, whose
 * they are - and the one sink they go to (the chain of command's, injected: the store in the garrison, a test's own in
 * a test). One a chain of command; the soldiers' ticks write to it from their own threads.
 */
final class ForceJournal {

    private final EventSink sink;
    private final Supplier<Optional<TimeOfDay>> time;
    /** The server's game time as last heard, or -1 before the first time packet. */
    private volatile long worldTick = -1;

    /** @param time the time of day as last heard, for each event's day tick */
    ForceJournal(EventSink sink, Supplier<Optional<TimeOfDay>> time) {
        this.sink = sink;
        this.time = time;
    }

    /** The server's game time, from its time packet. */
    void heard(long gameTime) {
        worldTick = gameTime;
    }

    /** The stamp for an event at {@code ts} about {@code unit} of {@code squad}; under no named order yet. */
    Stamp stamp(long ts, Echelon echelon, String unit, String squad) {
        return new Stamp(ts, worldTick, time.get().map(t -> (int) t.ticks()).orElse(-1), echelon, unit, squad, "");
    }

    /** {@code event}, to the sink. */
    void record(ForceEvent event) {
        sink.accept(event);
    }

    /** The sink's faults since the dawn review last asked (EventSink#faults). */
    List<String> faults() {
        return sink.faults();
    }
}
