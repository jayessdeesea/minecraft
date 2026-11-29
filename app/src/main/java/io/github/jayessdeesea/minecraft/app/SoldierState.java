package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.ActivityTrack;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.SoldierActivity;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One soldier's state between ticks, built with its connection: a soldier that reconnects starts it empty. Each
 * field says who writes it; what's read across threads is one value, swapped whole.
 *
 * <p>The home the runner's maps keyed by a soldier's name move into, a routine family at a time
 * (backlog/soldier-state-machine.md); its tasking and its activity are the first of it.
 */
final class SoldierState {

    /** Its tasking in its squad's register this cycle, the task its squad leader has it on - the squad loop writes, its tick reads. */
    volatile Optional<TaskRegister.Tasking> tasked = Optional.empty();

    /** What it carries, by class of item - "cobblestone" to 64 - as its tick last counted it (ErrandLedger.carried): its tick writes. */
    volatile java.util.Map<String, Integer> carried = java.util.Map.of();
    /** What the soldier is doing, and how often that has changed - its tick writes. */
    final ActivityTrack activity = new ActivityTrack();

    private final String name;
    /** Where the last span of its activity closed, or its first reading's time - its tick writes and reads. */
    private long emittedTo;
    /** The tasking the span of its activity open now began under - its tick writes and reads. */
    private Optional<TaskRegister.Tasking> spanOrder = Optional.empty();

    SoldierState(String name) {
        this.name = name;
    }

    /**
     * The tick's reading at {@code now}: its activity observed - a loop said ({@link LoopReports#changed}) - and the
     * span of it that closes, if one does, to {@code journal} ({@link ActivityTrack#span}), stamped with the tasking it
     * began under; a fight or a recovery taking it off its task interrupts its tasking on that task held now
     * ({@link ActivityTrack.Change#interrupts}). Its tasking is read once, first: the squad loop writes it before it
     * records what its register changed, so a tasking taken off is interrupted only by a tick that read it before then.
     */
    void observe(ForceJournal journal, long now, String squad, SoldierStatus status, Optional<Hands.Routine> hands) {
        Optional<TaskRegister.Tasking> on = tasked;
        boolean first = activity.now().isEmpty();
        Optional<ActivityTrack.Change> change = activity.observe(now, SoldierActivity.of(status.report(), on.map(TaskRegister.Tasking::task)), hands);
        change.ifPresent(c -> LoopReports.changed(name, c, status.report(), GarrisonStatus.inWords(status.order())));
        if (first) {
            emittedTo = now;
            spanOrder = on;
            return;
        }
        Optional<TaskRegister.Tasking> began = spanOrder;
        ActivityTrack.span(emittedTo, now, change).ifPresent(span -> {
            journal.record(span(journal, squad, span, change, status, hands, began));
            emittedTo = span.to();
            spanOrder = on;
        });
        change.filter(ActivityTrack.Change::interrupts).ifPresent(c -> on.filter(t -> t.task().equals(c.from().label())).ifPresent(t ->
                journal.record(OrderEvents.tasking(journal, OrderEvent.Event.INTERRUPTED, squad, t, c.to().label(), Map.of(), now))));
    }

    /** The span closed, as an event: the activity it held, the tasking it {@code began} under, and what it ended on. */
    private Activity span(ForceJournal journal, String squad, ActivityTrack.Span span, Optional<ActivityTrack.Change> change,
                          SoldierStatus status, Optional<Hands.Routine> hands, Optional<TaskRegister.Tasking> began) {
        ActivityTrack.Now held = activity.now().orElseThrow();
        Map<String, Object> detail = new HashMap<>();
        detail.put("report", status.report().toString());
        detail.put("order", GarrisonStatus.inWords(status.order()));
        detail.put("changes", held.changes());
        detail.put("returns", held.returns());
        change.ifPresent(c -> detail.put("returns_lately", c.returnsLately()));
        return new Activity(journal.stamp(span.to(), Echelon.SOLDIER, name, squad, began.map(TaskRegister.Tasking::id).orElse("")), Activity.Kind.TASK,
                change.map(c -> c.from().label()).orElse(held.activity().label()),
                change.map(c -> span.to() - c.heldMillis()).orElse(held.since()), span.from(), span.by(),
                change.map(c -> c.to().label()).orElse(""), change.map(ActivityTrack.Change::returned).orElse(false),
                status.report().getClass().getSimpleName(), status.order().getClass().getSimpleName(),
                hands.map(h -> h.name().toLowerCase(Locale.ROOT)).orElse(""), status.position(), detail);
    }
}
