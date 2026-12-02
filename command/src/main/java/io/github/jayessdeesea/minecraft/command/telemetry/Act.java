package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Overrun;
import io.github.jayessdeesea.minecraft.command.Position;

import java.util.Map;
import java.util.Optional;

/**
 * What a soldier did with its hands: a block dug or placed, a blow struck or an arrow loosed, an item eaten, crafted or
 * taken. Made as a {@link Note} by whatever saw it - the session every action goes through, the routine that did it -
 * with nothing of whose or when; the shell stamps it. A dig, a placing or a blow is an action as sent, not as the
 * server confirmed it: one it refused is an act all the same. A {@link Kind#STEP} is a script's act with an expected
 * time, and the server's answer to it.
 */
public record Act(Stamp stamp, Note note) implements ForceEvent {

    /** What it did. */
    public enum Kind {
        DIG, PLACE, ATTACK, EAT, CRAFT, TAKE, STEP
    }

    /** A step's answer when what it waited for came. */
    public static final String CONFIRMED = "confirmed";

    /**
     * An act as its maker saw it.
     *
     * @param item          the block dug or placed, the item eaten, crafted or taken, by its registry name; a step's act;
     *                      empty for a blow
     * @param tool          what was in hand - an item's registry name, or "hand" with nothing; empty for a placing (the
     *                      block is its item), for an item eaten, crafted or taken, and for a step
     * @param target        the kind of entity struck; empty for the rest, and for an arrow loosed
     * @param count         how many: a dig, a placing, a blow or a step one, a craft or a take what it yielded
     * @param at            the cell dug or placed; empty for the rest, where the shell gives the soldier's place
     * @param routine       the routine holding its hands - a {@code Hands.Routine}'s name - "route step" or "none"
     * @param detail        the rest, scalars or lists by name: a route step's {@code why}, a block's {@code class}, the
     *                      {@code food} after, a step's {@code step}
     * @param expectedTicks a step's expected time; 0 for the rest
     * @param ticks         a step's ticks from its act to its answer; 0 for the rest
     * @param answer        a step's answer - "confirmed", "refused", "unanswered"; empty for the rest
     */
    public record Note(Kind kind, String item, String tool, String target, int count, Optional<Position> at,
                       String routine, Map<String, Object> detail, int expectedTicks, int ticks, String answer) {
        public Note {
            detail = Map.copyOf(detail);
        }

        /** An act that is no step: no expected time, no answer. */
        public Note(Kind kind, String item, String tool, String target, int count, Optional<Position> at, String routine,
                    Map<String, Object> detail) {
            this(kind, item, tool, target, count, at, routine, detail, 0, 0, "");
        }

        /**
         * Its overrun, for a step: an answer confirmed past 1.25 x its expected time ({@link Overrun}). A refused or
         * unanswered step is none - its step's fail line says so - and neither is any other act.
         */
        public Optional<Overrun> overrun() {
            return kind == Kind.STEP && CONFIRMED.equals(answer) ? Overrun.of(item, expectedTicks, ticks) : Optional.empty();
        }

        /** This, at {@code where} if it says nowhere. */
        public Note at(Position where) {
            return at.isPresent() ? this : new Note(kind, item, tool, target, count, Optional.of(where), routine, detail, expectedTicks, ticks, answer);
        }
    }
}
