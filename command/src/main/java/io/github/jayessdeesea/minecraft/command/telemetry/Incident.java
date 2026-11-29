package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What befell a unit: a death, a contact, damage, an alert, a disconnect, a fault. Made as a {@link Note} by whatever
 * saw it - a soldier's tick, a watch, a task's guard - with nothing of whose or when; the shell stamps it.
 */
public record Incident(Stamp stamp, Note note) implements ForceEvent {

    /** What kind of thing befell it. */
    public enum Kind {
        DEATH, CONTACT, DAMAGE, ALERT, DISCONNECT, FAULT
    }

    /**
     * An incident as its maker saw it.
     *
     * @param what       in its kind's terms: a death's message key; a contact's phase (begun, changed, over, hurt unseen,
     *                   off the lip); "hurt"; an alert's word (stationary, moving again, without work, crowded, room
     *                   again, unknown block, unreviewed, no way off the lip); a disconnect's exception class; a fault's
     *                   task ("Alice's tick")
     * @param cause      a death's killer; the rule that chose a contact's response, and an alert's off the lip; the
     *                   soldier crowding it; an unknown block's description; the site unreviewed; a disconnect's message;
     *                   a fault's signature
     * @param at         where; empty for a fault or a site's alert
     * @param health     its health after; empty where not known
     * @param hostiles   kinds, nearest first: a contact's, at most four, and a hurt unseen's near ones
     * @param heldMillis a contact over: how long; an alert: the spell; a fault: since its first; else 0
     * @param detail     the rest, scalars, lists and maps by name
     */
    public record Note(Kind kind, String what, String cause, Optional<Position> at, OptionalDouble health,
                       List<String> hostiles, long heldMillis, Map<String, Object> detail) {
        public Note {
            hostiles = List.copyOf(hostiles);
            detail = Map.copyOf(detail);
        }
    }

    /** A death message's key - "death.attack.arrow" of "death.attack.arrow[Hal, entity.minecraft.skeleton]" - or all of one with none. */
    public static String key(String deathMessage) {
        int open = deathMessage.indexOf('[');
        return open < 0 ? deathMessage : deathMessage.substring(0, open);
    }

    /** The killer a death message names - its second argument, the one who died its first - or empty with none. */
    public static String killer(String deathMessage) {
        int open = deathMessage.indexOf('[');
        if (open < 0 || !deathMessage.endsWith("]")) {
            return "";
        }
        List<String> args = arguments(deathMessage.substring(open + 1, deathMessage.length() - 1));
        return args.size() < 2 ? "" : args.get(1);
    }

    /** The arguments of a death message, split on the commas outside brackets: an item's name may hold its own. */
    private static List<String> arguments(String inside) {
        List<String> args = new java.util.ArrayList<>();
        int depth = 0, from = 0;
        for (int i = 0; i < inside.length(); i++) {
            char c = inside.charAt(i);
            depth += c == '[' ? 1 : c == ']' ? -1 : 0;
            if (c == ',' && depth == 0) {
                args.add(inside.substring(from, i).strip());
                from = i + 1;
            }
        }
        args.add(inside.substring(from).strip());
        return args;
    }

    /** The damage a health update says was dealt: health lost while alive - none on the first, a heal, or the blow that kills. */
    public static OptionalDouble dealt(OptionalDouble before, double after) {
        return before.isPresent() && after > 0 && before.getAsDouble() > after ? OptionalDouble.of(before.getAsDouble() - after) : OptionalDouble.empty();
    }
}
