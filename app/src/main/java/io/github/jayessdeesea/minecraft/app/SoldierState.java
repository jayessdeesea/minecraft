package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.ActivityTrack;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.SoldierActivity;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One soldier's state between ticks, built with its connection: a soldier that reconnects starts it empty. Each
 * field says who writes it; what's read across threads is one value, swapped whole.
 *
 * <p>The home the runner's maps keyed by a soldier's name move into, a routine family at a time
 * (backlog/soldier-state-machine.md); its task and its activity are the first of it.
 */
final class SoldierState {

    /** The task its squad leader has it on this cycle, as the squad's register names it - the squad loop writes, its tick reads. */
    volatile Optional<String> task = Optional.empty();

    /** What it carries, by class of item - "cobblestone" to 64 - as its tick last counted it (ErrandLedger.carried): its tick writes. */
    volatile java.util.Map<String, Integer> carried = java.util.Map.of();
    /** What the soldier is doing, and how often that has changed - its tick writes. */
    final ActivityTrack activity = new ActivityTrack();

    private final String name;
    /** Where the last span of its activity closed, or its first reading's time - its tick writes and reads. */
    private long emittedTo;

    SoldierState(String name) {
        this.name = name;
    }

    /**
     * The tick's reading at {@code now}: its activity observed - a loop said ({@link LoopReports#changed}) - and the
     * span of it that closes, if one does, to {@code journal} ({@link ActivityTrack#span}).
     */
    void observe(ForceJournal journal, long now, String squad, SoldierStatus status, Optional<Hands.Routine> hands) {
        boolean first = activity.now().isEmpty();
        Optional<ActivityTrack.Change> change = activity.observe(now, SoldierActivity.of(status.report(), task), hands);
        change.ifPresent(c -> LoopReports.changed(name, c, status.report(), GarrisonStatus.inWords(status.order())));
        if (first) {
            emittedTo = now;
            return;
        }
        ActivityTrack.span(emittedTo, now, change).ifPresent(span -> {
            journal.record(span(journal, squad, span, change, status, hands));
            emittedTo = span.to();
        });
    }

    /** The span closed, as an event: the activity it held, and what it ended on. */
    private Activity span(ForceJournal journal, String squad, ActivityTrack.Span span, Optional<ActivityTrack.Change> change,
                          SoldierStatus status, Optional<Hands.Routine> hands) {
        ActivityTrack.Now held = activity.now().orElseThrow();
        Map<String, Object> detail = new HashMap<>();
        detail.put("report", status.report().toString());
        detail.put("order", GarrisonStatus.inWords(status.order()));
        detail.put("changes", held.changes());
        detail.put("returns", held.returns());
        change.ifPresent(c -> detail.put("returns_lately", c.returnsLately()));
        return new Activity(journal.stamp(span.to(), Echelon.SOLDIER, name, squad), Activity.Kind.TASK,
                change.map(c -> c.from().label()).orElse(held.activity().label()),
                change.map(c -> span.to() - c.heldMillis()).orElse(held.since()), span.from(), span.by(),
                change.map(c -> c.to().label()).orElse(""), change.map(ActivityTrack.Change::returned).orElse(false),
                status.report().getClass().getSimpleName(), status.order().getClass().getSimpleName(),
                hands.map(h -> h.name().toLowerCase(Locale.ROOT)).orElse(""), status.position(), detail);
    }
}
