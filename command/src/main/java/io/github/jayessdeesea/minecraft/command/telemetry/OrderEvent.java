package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Progress;

import java.util.Map;
import java.util.Optional;

/**
 * A transition in the life of one order: issued, then what became of it. The stamp's {@code orderId} is the order the
 * event is about, its unit the one the order is to. An order is the operator's mission to the platoon leader, the
 * platoon leader's task to a squad, a squad leader's FRAGO to its squad, or a soldier's tasking in its squad's register
 * ({@link Level}); each has an id where it is issued, kept with the work it names.
 *
 * @param event     what happened to the order
 * @param level     which kind of order it is
 * @param fromUnit  who gave it: on an issued row, and on every row of a tasking
 * @param kind      what it is of - a mission's kind, a task's name, "move", a tasking's task: on an issued row, and on
 *                  every row of a tasking
 * @param parentId  the order it was issued under, on an issued row; empty otherwise, and where none is named
 * @param reason    why, where one is given: a CANTCO's, what interrupted a tasking, how a tasking stood when taken off or
 *                  relieved
 * @param intent    the order's intent, on an issued row
 * @param ageMillis how long since it was issued; 0 on the issued row
 * @param params    the rest, scalars by name
 */
public record OrderEvent(Stamp stamp, Event event, Level level, String fromUnit, String kind, String parentId,
                         String reason, String intent, long ageMillis, Map<String, Object> params) implements ForceEvent {

    /** What happened to an order. */
    public enum Event {
        ISSUED, CANTCO, STALLED, RESUMED, INTERRUPTED, DONE, TAKEN_OFF, SUPERSEDED, RELIEVED
    }

    /** Which echelon's order it is, and its ids' prefix. */
    public enum Level {
        MISSION("OP"), TASK("T"), FRAGO("F"), TASKING("S");

        public final String prefix;

        Level(String prefix) {
            this.prefix = prefix;
        }
    }

    public OrderEvent {
        params = Map.copyOf(params);
    }

    /**
     * The transition a task's measured progress makes from {@code was} to {@code now}, if any: done, stalled, or
     * resumed - under way again after either. A SITREP with nothing measured is no transition, and leaves {@code was}
     * as it stood.
     */
    public static Optional<Event> standing(Optional<Progress.State> was, Optional<Progress.State> now) {
        if (now.isEmpty() || now.equals(was)) {
            return Optional.empty();
        }
        return switch (now.get()) {
            case UNDER_WAY -> was.map(w -> Event.RESUMED);
            case DONE -> Optional.of(Event.DONE);
            case STALLED -> Optional.of(Event.STALLED);
        };
    }
}
