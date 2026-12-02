package io.github.jayessdeesea.minecraft.app;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Map;

/**
 * When the simulated server answers each kind of act, set per scenario ({@link SimSquad.Builder#answers}): at once, as
 * by default; late by some server ticks; or never. A block act is BLOCK, unless it opens a chest, a table or a furnace
 * (WINDOW); a container click is SLOT.
 *
 * <p>The server handles a player's packets in the order they came, so each player's acts are one {@link Stream}, the
 * acts with no answer of their own - a hotbar select, a position, a close - in it too. An act of a late kind holds the
 * stream: it and everything sent after it are handled, in order, when it falls due, each reading the world as it would
 * have in order. An act of a never kind holds it for good - a server that has stopped answering: nothing after it is
 * handled or acknowledged. Acts sent before a held one are not touched, and with nothing held every act is handled at
 * once, as it is sent.
 */
final class SimAnswers {

    enum Kind { BLOCK, SLOT, WINDOW }

    sealed interface When permits AtOnce, Late, Never, DropOne {
    }

    record AtOnce() implements When {
    }

    /** Handled {@code ticks} server ticks after it was sent. */
    record Late(int ticks) implements When {

        Late {
            if (ticks < 1) {
                throw new IllegalArgumentException("late by " + ticks + " ticks: at once is AT_ONCE");
            }
        }
    }

    record Never() implements When {
    }

    /** The next act of the kind dropped unanswered - a slot the server rejects, a window it thinks open - the rest at once. */
    record DropOne() implements When {
    }

    static final When AT_ONCE = new AtOnce(), NEVER = new Never();

    private final Map<Kind, When> when = new EnumMap<>(Kind.class);
    private long tick;

    void set(Kind kind, When answer) {
        when.put(kind, answer);
    }

    /** A server tick: what each stream holds is handled by its own {@link Stream#drain}, called after. */
    void tick() {
        tick++;
    }

    /** A new connection's stream: its sequence and acknowledgement start at 0. */
    Stream stream() {
        return new Stream();
    }

    /** One player's acts, handled in the order sent, and the block acts' sequence and acknowledgement. */
    final class Stream {

        private record Held(long due, Runnable act) {
        }

        private final ArrayDeque<Held> held = new ArrayDeque<>();
        private int sequence;
        private int acked;

        /** The highest sequence acknowledged: each block act's, after it was handled - refused or not. */
        int acked() {
            return acked;
        }

        /** An act with no answer of its own: handled at once, or after the act held before it. */
        void act(Runnable act) {
            send(AT_ONCE, act);
        }

        /** An act of {@code kind} with no sequence - a container click. */
        void act(Kind kind, Runnable act) {
            When answer = when.getOrDefault(kind, AT_ONCE);
            if (answer instanceof DropOne) {
                when.put(kind, AT_ONCE); // this one dropped, unanswered: the stream goes on
                return;
            }
            send(answer, act);
        }

        /** A block act: sent under the next sequence, which is returned, and acknowledged once it is handled. */
        int blockAct(Kind kind, Runnable act) {
            int seq = ++sequence;
            act(kind, () -> {
                act.run();
                acked = Math.max(acked, seq);
            });
            return seq;
        }

        private void send(When answer, Runnable act) {
            long due = switch (answer) {
                case AtOnce a -> tick;
                case Late late -> tick + late.ticks();
                case Never n -> Long.MAX_VALUE;
                case DropOne d -> throw new IllegalStateException("a dropped act is never sent on");
            };
            if (held.isEmpty() && due == tick) {
                act.run();
            } else {
                held.add(new Held(due, act));
            }
        }

        /** What has fallen due, in order: the first act held, and everything behind it till one still held. */
        void drain() {
            while (!held.isEmpty() && held.peek().due() <= tick) {
                held.poll().act().run();
            }
        }
    }
}
