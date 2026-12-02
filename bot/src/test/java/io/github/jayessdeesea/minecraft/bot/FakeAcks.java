package io.github.jayessdeesea.minecraft.bot;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * A fake server's block acts, answered as vanilla answers them: each sent under the next sequence, its change made and
 * then its acknowledgement, a tick after it was sent - or as the test sets: late by some ticks, never, or refused
 * (acknowledged, nothing changed). Answered in the order sent, as the server handles a player's packets: one held late
 * holds those behind it, and one never answered holds them all. A test's handler sends each block act through it and
 * answers {@code acknowledged} with {@link #acked}, in a session made by {@link FakeSession#acknowledging}; its loop
 * calls {@link #tick} where the server's answers for the tick arrive, before the routine's tick. One test's.
 */
public final class FakeAcks {

    public enum When { AT_ONCE, LATE, NEVER, REFUSED }

    private record Held(int due, int seq, Runnable change) {
    }

    private final List<Held> held = new ArrayList<>();
    private When when = When.AT_ONCE;
    private int lateBy;
    private int tick;
    private int sequence;
    private int acked;
    /** Whether an act was sent that is never answered: nothing behind it is. */
    private boolean stopped;

    /** The acts sent through {@link #send} from now on are answered {@code when}. */
    public void answer(When when) {
        answer(when, 0);
    }

    /** As {@link #answer(When)}, a LATE one {@code lateBy} ticks after it was sent. */
    public void answer(When when, int lateBy) {
        if (when == When.LATE && lateBy < 2) {
            throw new IllegalArgumentException("late by " + lateBy + " ticks: a tick is at once");
        }
        this.when = when;
        this.lateBy = lateBy;
    }

    /** A block act sent now, making {@code change} when it is answered as set: its sequence. */
    public int send(Runnable change) {
        return send(when, change);
    }

    /** A block act answered a tick later whatever is set: one whose answer the test isn't about - a dig's start. */
    public int sendAtOnce(Runnable change) {
        return send(When.AT_ONCE, change);
    }

    private int send(When answer, Runnable change) {
        int seq = ++sequence;
        int behind = held.isEmpty() ? 0 : held.getLast().due();
        switch (answer) {
            case AT_ONCE -> hold(Math.max(tick + 1, behind), seq, change);
            case LATE -> hold(Math.max(tick + lateBy, behind), seq, change);
            case REFUSED -> hold(Math.max(tick + 1, behind), seq, () -> {
            });
            case NEVER -> stopped = true;
        }
        return seq;
    }

    private void hold(int due, int seq, Runnable change) {
        if (!stopped) {
            held.add(new Held(due, seq, change));
        }
    }

    /** The highest sequence acknowledged. */
    public int acked() {
        return acked;
    }

    /** A tick: what falls due made, then acknowledged, in the order sent. */
    public void tick() {
        tick++;
        for (Iterator<Held> it = held.iterator(); it.hasNext(); ) {
            Held next = it.next();
            if (next.due() <= tick) {
                next.change().run();
                acked = Math.max(acked, next.seq());
                it.remove();
            }
        }
    }
}
