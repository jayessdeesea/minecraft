package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Acts;
import io.github.jayessdeesea.minecraft.bot.ActivityTrack;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.SoldierActivity;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;
import io.github.jayessdeesea.minecraft.protocol.HealthUpdate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * One soldier's state between ticks, built with its connection: a soldier that reconnects starts it empty. Each
 * field says who writes it; what's read across threads is one value, swapped whole. The one home of a soldier's
 * stamp ({@link #stamp}): its events - its activity's spans, what befalls it, what it does, its SITREP - are stamped here.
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

    private static final Logger LOG = LogManager.getLogger(SoldierState.class);

    private final String name;
    private final String squad;
    /** Each routine's timed acts, by its name: the connection's making adds one a routine, its tick takes what they hold. */
    private final Map<String, Timings.Kept> timings = new ConcurrentHashMap<>();
    /** The timed acts of its route's own work - a step cut on its way - which no routine holds the hands for. */
    static final String ROUTE = "ROUTE";
    /** Where it stood at its tick's last reading, or null before the first - its tick writes, the connection's thread reads. */
    private volatile Position at;
    /** When it died, for its tick to close the span open then, or -1 - the connection's thread sets it, its tick takes it. */
    private final AtomicLong diedAt = new AtomicLong(-1);
    /** Where the last span of its activity closed, or its first reading's time - its tick writes and reads. */
    private long emittedTo;
    /** The tasking the span of its activity open now began under - its tick writes and reads. */
    private Optional<TaskRegister.Tasking> spanOrder = Optional.empty();
    /** Stood still past the pause, and whose, at its tick's last reading of it; empty while it moves - its tick writes and reads. */
    private Optional<StoodStill.Still> still = Optional.empty();
    /** Where the last span of its standing still closed, or where it was first read - its tick writes and reads. */
    private long stillEmittedTo;
    /** The tasking the spell stood still began under, or its whose last changed under - its tick writes and reads. */
    private Optional<TaskRegister.Tasking> stillOrder = Optional.empty();
    /** The routine with its hands at its tick's last reading, and the tasking it held as that routine took them - its tick writes and reads. */
    private Optional<Hands.Routine> handsHeld = Optional.empty();
    private Optional<TaskRegister.Tasking> handsUnder = Optional.empty();
    /** When its tick first reached it - its first reading, or a spell ended before that - or none yet: its tick writes and reads. */
    private long began = Long.MIN_VALUE;
    /**
     * A spell with the hands begun this long or less before the state {@link #began} began on its first tick - the ledger
     * reads the tick before the state does, milliseconds apart; one begun earlier was begun under the connection before
     * this one, which a reconnect - the loss noticed, the join - ends seconds before.
     */
    static final long FIRST_TICK_MILLIS = 1_000;

    SoldierState(String name, String squad) {
        this.name = name;
        this.squad = squad;
    }

    /**
     * Whether a routine's report on {@code task} is its to say {@code under} the tasking its tick read: that tasking is
     * that task, or it has none yet. A stop met on the mine isn't said under another tasking - a step the police call
     * handed it, a dig - where it isn't that work's.
     */
    static boolean reportsFor(Optional<TaskRegister.Tasking> under, String task) {
        return under.map(t -> t.task().equals(task)).orElse(true);
    }

    /** Its stamp at {@code ts}: a soldier's, of its squad, under the tasking it holds now. */
    Stamp stamp(ForceJournal journal, long ts) {
        return stamp(journal, ts, tasked);
    }

    private Stamp stamp(ForceJournal journal, long ts, Optional<TaskRegister.Tasking> under) {
        return journal.stamp(ts, Echelon.SOLDIER, name, squad, under.map(TaskRegister.Tasking::id).orElse(""));
    }

    /**
     * The tick's reading at {@code now}: the {@code contacts} its tick noted, stamped; its activity observed - a loop said
     * ({@link LoopReports#changed}) - and the spans of it that close, if any do, to {@code journal}
     * ({@link ActivityTrack#spans}: at a death since the last reading, at a change, at a minute), each stamped with the
     * tasking it began under; a fight or a recovery taking it off its task interrupts its tasking on that task held now
     * ({@link ActivityTrack.Change#interrupts}). Its tasking is read once, first: the squad loop writes it before it
     * records what its register changed, so a tasking taken off is interrupted only by a tick that read it before then.
     * Returns that tasking: the one the tick's report is made under.
     */
    Optional<TaskRegister.Tasking> observe(ForceJournal journal, long now, SoldierStatus status, Optional<Hands.Routine> hands, List<Incident.Note> contacts) {
        Optional<TaskRegister.Tasking> on = tasked;
        at = status.position();
        began = began == Long.MIN_VALUE ? now : began;
        if (!hands.equals(handsHeld)) { // a routine took its hands, or let them go: the tasking a spell with them began under (#hands)
            handsHeld = hands;
            handsUnder = on;
        }
        contacts.forEach(note -> journal.record(new Incident(stamp(journal, now, on), note)));
        boolean first = activity.now().isEmpty();
        long died = diedAt.getAndSet(-1);
        Optional<ActivityTrack.Change> change = activity.observe(now, SoldierActivity.of(status.report(), on.map(TaskRegister.Tasking::task)), hands);
        change.ifPresent(c -> LoopReports.changed(name, c, status.report(), GarrisonStatus.inWords(status.order())));
        if (first) {
            emittedTo = now;
            spanOrder = on;
            return on;
        }
        Optional<TaskRegister.Tasking> began = spanOrder;
        List<ActivityTrack.Span> spans = ActivityTrack.spans(emittedTo, now, change, died < 0 ? OptionalLong.empty() : OptionalLong.of(died));
        for (ActivityTrack.Span span : spans) {
            journal.record(span(journal, now, span, change, status, hands, began));
            emittedTo = span.to();
        }
        if (!spans.isEmpty()) {
            spanOrder = on;
        }
        change.filter(ActivityTrack.Change::interrupts).ifPresent(c -> on.filter(t -> t.task().equals(c.from().label())).ifPresent(t ->
                journal.record(OrderEvents.tasking(journal, OrderEvent.Event.INTERRUPTED, squad, t, c.to().label(), Map.of(), now))));
        return on;
    }

    /**
     * The span closed, as an event: the activity it held - the one left, in a tick that changed it - the tasking it
     * {@code began} under, and what it ended on; only the span the change closes says what came next.
     */
    private Activity span(ForceJournal journal, long now, ActivityTrack.Span span, Optional<ActivityTrack.Change> change,
                          SoldierStatus status, Optional<Hands.Routine> hands, Optional<TaskRegister.Tasking> began) {
        ActivityTrack.Now held = activity.now().orElseThrow();
        Optional<ActivityTrack.Change> closed = change.filter(c -> span.by() == Activity.EndedBy.CHANGE);
        Map<String, Object> detail = new HashMap<>();
        detail.put("report", status.report().toString());
        detail.put("order", GarrisonStatus.inWords(status.order()));
        detail.put("changes", held.changes());
        detail.put("returns", held.returns());
        closed.ifPresent(c -> detail.put("returns_lately", c.returnsLately()));
        return new Activity(stamp(journal, span.to(), began), Activity.Kind.TASK,
                change.map(c -> c.from().label()).orElse(held.activity().label()),
                change.map(c -> now - c.heldMillis()).orElse(held.since()), span.from(), span.by(),
                closed.map(c -> c.to().label()).orElse(""), closed.map(ActivityTrack.Change::returned).orElse(false),
                status.report().getClass().getSimpleName(), status.order().getClass().getSimpleName(),
                hands.map(h -> h.name().toLowerCase(Locale.ROOT)).orElse(""), status.position(), detail);
    }

    /**
     * Its tick's reading at {@code now} of whose its standing still {@code is} ({@link StoodStill#whose}), as spans to
     * {@code journal} ({@link ActivityTrack#spans}): a spell is opened at its first reading, and closed at least every
     * minute, at a change of whose or of its start - the change saying the next - and when it ends ({@code "ended"}: it
     * moved, rested, or its watch let it go), each span from the spell's true start, under the tasking it began under or
     * its whose last changed under, on what it ended on. The unit is the one it opened with: a change of unit alone is no
     * change. A death is no end of its own: the next reading closes it.
     */
    void still(ForceJournal journal, long now, Optional<StoodStill.Still> is, SoldierStatus status, Optional<Hands.Routine> hands) {
        Optional<StoodStill.Still> was = still;
        if (was.isEmpty()) {
            still = is;
            stillEmittedTo = now;
            stillOrder = tasked;
            return;
        }
        StoodStill.Still held = was.orElseThrow();
        boolean changed = is.map(s -> s.whose() != held.whose() || s.since() != held.since()).orElse(true);
        still = is.map(s -> s.since() == held.since() ? new StoodStill.Still(s.whose(), s.since(), held.unit()) : s);
        Optional<TaskRegister.Tasking> began = stillOrder;
        for (ActivityTrack.Span span : ActivityTrack.spans(stillEmittedTo, now, changed, OptionalLong.empty())) {
            journal.record(new Activity(stamp(journal, span.to(), began), Activity.Kind.STILL, held.whose().label, held.since(), span.from(),
                    span.by(), span.by() == Activity.EndedBy.CHANGE ? is.map(s -> s.whose().label).orElse("ended") : "", false,
                    status.report().getClass().getSimpleName(), status.order().getClass().getSimpleName(),
                    hands.map(h -> h.name().toLowerCase(Locale.ROOT)).orElse(""), status.position(), Map.of("unit", held.unit())));
            stillEmittedTo = span.to();
        }
        if (changed) {
            stillOrder = tasked;
        }
    }

    /**
     * It died at {@code now}, as the server's {@code message} says, with what led up to it: the death recorded, where its
     * tick last stood it, and its time kept for the tick to close the span open at it. The connection's thread's.
     */
    void died(ForceJournal journal, long now, String message, FlightRecorder.Casualty casualty) {
        diedAt.set(now); // first: the tick closes its span whatever building the record does
        Map<String, Object> detail = new HashMap<>(casualty.detail());
        detail.put("message", message);
        incident(journal, now, new Incident.Note(Incident.Kind.DEATH, Incident.key(message), Incident.killer(message), Optional.ofNullable(at),
                OptionalDouble.empty(), List.of(), 0, detail));
    }

    /** Its health heard at {@code now}, {@code before} the last heard: the damage, if it was hurt, where it stands. The connection's thread's. */
    void heard(ForceJournal journal, long now, Optional<HealthUpdate> before, HealthUpdate after) {
        OptionalDouble was = before.map(b -> OptionalDouble.of(b.health())).orElse(OptionalDouble.empty());
        Incident.dealt(was, after.health()).ifPresent(dealt -> incident(journal, now, new Incident.Note(Incident.Kind.DAMAGE, "hurt", "",
                Optional.ofNullable(at), OptionalDouble.of(after.health()), List.of(), 0, Map.of("before", was.getAsDouble(), "dealt", dealt))));
    }

    /**
     * {@code note}, what it did at {@code now} - a block dug or placed, a blow, an item eaten, crafted or taken - stamped as
     * its own; one with no place of its own is where its tick last stood it. Any thread's: its session's, its tick's.
     */
    void act(ForceJournal journal, long now, Act.Note note) {
        Position stood = at;
        journal.record(new Act(stamp(journal, now), stood == null ? note : note.at(stood)));
    }

    /**
     * The timed acts of {@code routine}, one a routine, handed to it at its making for its scripts to record into, and
     * taken by {@link #acted}. Made as the connection's routines are, taken on its tick.
     */
    Timings.Kept timings(Hands.Routine routine) {
        return timings(routine.name());
    }

    /** As {@link #timings(Hands.Routine)}, for {@code routine} named: {@link #ROUTE}, which holds no hands. */
    Timings.Kept timings(String routine) {
        return timings.computeIfAbsent(routine, Timings.Kept::new);
    }

    /**
     * {@code timed}, an act with an expected time and its answer at {@code now}: a {@code step} act row, every one - its
     * confirmed ones the count an overrun is a share of - and an [Overrun] line when it was confirmed past 1.25 x its
     * expected time ({@link Act.Note#overrun}); a refused or unanswered one is its step's fail line already. Its tick's.
     */
    void timed(ForceJournal journal, long now, Timed timed) {
        Act.Note note = timed.note();
        note.overrun().ifPresent(o -> LOG.warn(o.line(name)));
        act(journal, now, note);
    }

    /** The tick's take at {@code now}: each of {@code routines}' acts, then every routine's timed acts. Its tick's. */
    void acted(ForceJournal journal, long now, Stream<? extends Acts> routines) {
        routines.forEach(r -> r.takeActs().forEach(a -> act(journal, now, a)));
        timings.values().forEach(t -> t.takeTimings().forEach(o -> timed(journal, now, o)));
    }

    /** {@code note}, what an act of its was planned to take against what it took, measured at {@code now}, stamped as its own. Its tick's. */
    void predicted(ForceJournal journal, long now, Prediction.Note note) {
        journal.record(new Prediction(stamp(journal, now), note));
    }

    /** {@code note}, what befell it at {@code now} - an alert, a disconnect - stamped as its own. */
    void incident(ForceJournal journal, long now, Incident.Note note) {
        journal.record(new Incident(stamp(journal, now), note));
    }

    /**
     * {@code errand}, a spell of a routine with its hands, ended at {@code now} as {@code status} reports it: one
     * {@link Activity.Kind#HANDS} row, from the spell's start, stamped with the tasking it held when the spell began - the
     * tick ends a spell (ErrandLedger.tick) before it observes the routine that has its hands next - its walk, what it
     * moved and used up, where from and out to, and whether it paid in its detail. A spell begun before this state began -
     * open across a reconnect, the ledger outliving the connection - writes no row: its start, its walk and its tasking
     * are the last connection's, and the jump to where it rejoined. Its tick's.
     */
    void hands(ForceJournal journal, long now, ErrandLedger.Errand errand, SoldierStatus status) {
        began = began == Long.MIN_VALUE ? now : began;
        if (errand.since() < began - FIRST_TICK_MILLIS) {
            return;
        }
        Map<String, Object> detail = new HashMap<>();
        detail.put("walked", errand.walked());
        detail.put("moved", errand.moved());
        detail.put("changes", errand.changes());
        detail.put("used", errand.used());
        detail.put("from", List.of(errand.from().x(), errand.from().y(), errand.from().z()));
        detail.put("farthest", List.of(errand.farthest().x(), errand.farthest().y(), errand.farthest().z()));
        detail.put("out", errand.out());
        detail.put("unpaid", errand.unpaid());
        detail.put("transfer", errand.transfer());
        String next = errand.next().toLowerCase(Locale.ROOT);
        journal.record(new Activity(stamp(journal, now, handsUnder), Activity.Kind.HANDS, errand.routine().toLowerCase(Locale.ROOT), errand.since(),
                errand.since(), Activity.EndedBy.CHANGE, next, false, status.report().getClass().getSimpleName(),
                status.order().getClass().getSimpleName(), ErrandLedger.FREE.equals(errand.next()) ? "" : next, errand.at(), detail));
    }

    /**
     * {@code name} of {@code squad} lost its connection to {@code cause} at {@code now}: stamped by its {@code state}, or -
     * lost before its state was made, joined with no position yet - as its, under no order.
     */
    static void disconnected(ForceJournal journal, long now, Optional<SoldierState> state, String name, String squad, Throwable cause) {
        journal.record(new Incident(state.map(s -> s.stamp(journal, now)).orElseGet(() -> journal.stamp(now, Echelon.SOLDIER, name, squad)),
                disconnect(cause)));
    }

    /** A connection lost to {@code cause}: its class, and its message - the server's reason - or, with none, its class's name. */
    static Incident.Note disconnect(Throwable cause) {
        return new Incident.Note(Incident.Kind.DISCONNECT, cause.getClass().getSimpleName(), cause.getMessage() == null ? cause.getClass().getName()
                : cause.getMessage(), Optional.empty(), OptionalDouble.empty(), List.of(), 0, Map.of());
    }

    /**
     * Its SITREP at {@code now}, as {@code status} reports it - {@code blocksKnown} whether the world model has blocks where
     * it stands - with what it carries and what it's doing: the squad loop's.
     */
    void status(ForceJournal journal, long now, SoldierStatus status, boolean blocksKnown) {
        Optional<ActivityTrack.Now> doing = activity.now();
        journal.record(new Status(stamp(journal, now), status.report().toString(), status.report().getClass().getSimpleName(),
                GarrisonStatus.inWords(status.order()), status.order().getClass().getSimpleName(), status.position(), blocksKnown, status.condition(),
                doing.map(n -> n.activity().label()).orElse(""), doing.flatMap(ActivityTrack.Now::hands).map(h -> h.name().toLowerCase(Locale.ROOT)).orElse(""),
                carried));
    }
}
