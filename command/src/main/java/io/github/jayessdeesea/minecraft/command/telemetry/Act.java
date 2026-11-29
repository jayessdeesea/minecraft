package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.Map;
import java.util.Optional;

/**
 * What a soldier did with its hands: a block dug or placed, a blow struck or an arrow loosed, an item eaten, crafted or
 * taken. Made as a {@link Note} by whatever saw it - the session every action goes through, the routine that did it -
 * with nothing of whose or when; the shell stamps it. A dig, a placing or a blow is an action as sent, not as the
 * server confirmed it: one it refused is an act all the same.
 */
public record Act(Stamp stamp, Note note) implements ForceEvent {

    /** What it did. */
    public enum Kind {
        DIG, PLACE, ATTACK, EAT, CRAFT, TAKE
    }

    /**
     * An act as its maker saw it.
     *
     * @param item    the block dug or placed, the item eaten, crafted or taken, by its registry name; empty for a blow
     * @param tool    what was in hand - an item's registry name, or "hand" with nothing; empty for a placing (the block
     *                is its item) and for an item eaten, crafted or taken
     * @param target  the kind of entity struck; empty for the rest, and for an arrow loosed
     * @param count   how many: a dig, a placing or a blow one, a craft or a take what it yielded
     * @param at      the cell dug or placed; empty for the rest, where the shell gives the soldier's place
     * @param routine the routine holding its hands - a {@code Hands.Routine}'s name - "route step" or "none"
     * @param detail  the rest, scalars or lists by name: a route step's {@code why}, a block's {@code class}, the {@code food} after
     */
    public record Note(Kind kind, String item, String tool, String target, int count, Optional<Position> at,
                       String routine, Map<String, Object> detail) {
        public Note {
            detail = Map.copyOf(detail);
        }

        /** This, at {@code where} if it says nowhere. */
        public Note at(Position where) {
            return at.isPresent() ? this : new Note(kind, item, tool, target, count, Optional.of(where), routine, detail);
        }
    }
}
