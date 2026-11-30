package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.Map;

/**
 * A span of one unit's activity, emitted closed: from {@code from} to the stamp's time. A spell of one activity is
 * its spans grouped by unit and {@code started}; a span of a task or of standing still ends at a change of activity,
 * at least once a minute while the activity holds, and - a task's - at death, so a spell still going is rows already.
 * A spell with the hands is one row, at its end ({@link Kind#HANDS}): from its start, ended by the change to what took
 * the hands next, or {@code free}.
 *
 * <p>What a span ends on - its report, the routine holding the hands, where the unit stands - is as it was at its
 * end.
 *
 * @param kind      what the activity is of: the task the unit is on, the routine with its hands, or standing still
 * @param activity  the activity held through the span, in words
 * @param started   when the spell of it began, milliseconds since the epoch
 * @param from      when this span of it began
 * @param endedBy   what closed the span
 * @param next      the activity it changed to, on a change; empty otherwise
 * @param returned  a change back to the activity held just before, within ten seconds of leaving it
 * @param report    the kind of report the unit gave at the span's end
 * @param orderKind the kind of order it was under at the span's end
 * @param hands     the routine holding its hands at the span's end; empty while free
 * @param detail    the rest, by name: scalars, lists and maps
 */
public record Activity(Stamp stamp, Kind kind, String activity, long started, long from, EndedBy endedBy, String next,
                       boolean returned, String report, String orderKind, String hands, Position at,
                       Map<String, Object> detail) implements ForceEvent {

    /** What the activity is of. */
    public enum Kind {
        TASK, HANDS, STILL
    }

    /** What closed a span. */
    public enum EndedBy {
        CHANGE, SEGMENT, DEATH
    }

    public Activity {
        detail = Map.copyOf(detail);
    }
}
