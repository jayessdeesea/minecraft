package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * The force's journal: what each echelon's events are stamped with - the time, the world's ticks as last heard, whose
 * they are, the order they're under - the ids orders are issued with, and the one sink they go to (the chain of command's, injected: the store in the garrison, a test's own in
 * a test). One a chain of command; the soldiers' ticks write to it from their own threads.
 */
final class ForceJournal {

    private final EventSink sink;
    private final Supplier<Optional<TimeOfDay>> time;
    /** The server's game time as last heard, or -1 before the first time packet. */
    private volatile long worldTick = -1;
    /** The last id issued at each level of order: the operator's chat, the platoon leader's and the squads' threads each mint. */
    private final Map<OrderEvent.Level, AtomicInteger> ids = new EnumMap<>(OrderEvent.Level.class);

    /** @param time the time of day as last heard, for each event's day tick */
    ForceJournal(EventSink sink, Supplier<Optional<TimeOfDay>> time) {
        this.sink = sink;
        this.time = time;
        for (OrderEvent.Level level : OrderEvent.Level.values()) {
            ids.put(level, new AtomicInteger());
        }
    }

    /** The server's game time, from its time packet. */
    void heard(long gameTime) {
        worldTick = gameTime;
    }

    /** The stamp for an event at {@code ts} about {@code unit} of {@code squad}, under no named order. */
    Stamp stamp(long ts, Echelon echelon, String unit, String squad) {
        return stamp(ts, echelon, unit, squad, "");
    }

    /** The stamp for an event at {@code ts} about {@code unit} of {@code squad}, under the order {@code orderId}. */
    Stamp stamp(long ts, Echelon echelon, String unit, String squad, String orderId) {
        return new Stamp(ts, worldTick, time.get().map(t -> (int) t.ticks()).orElse(-1), echelon, unit, squad, orderId);
    }

    /** A new order's id at {@code level}: its prefix and the next of the run's numbers at that level - "T-12". */
    String nextId(OrderEvent.Level level) {
        return level.prefix + "-" + ids.get(level).incrementAndGet();
    }

    /** {@code event}, to the sink. */
    void record(ForceEvent event) {
        sink.accept(event);
    }

    /** What befell {@code unit} of {@code squad} at {@code ts}, as its maker noted it, stamped under no named order and recorded. */
    void incident(long ts, Echelon echelon, String unit, String squad, Incident.Note note) {
        record(new Incident(stamp(ts, echelon, unit, squad), note));
    }

    /** The sink's faults since the dawn review last asked (EventSink#faults). */
    List<String> faults() {
        return sink.faults();
    }
}
