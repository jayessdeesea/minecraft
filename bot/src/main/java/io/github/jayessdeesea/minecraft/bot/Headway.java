package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.command.Position;

/**
 * Ground gained against a mark, a tick at a time: half a block from the mark is ground gained and a new mark, anything
 * less a tick more with none. Over a second, not within a tick: a soldier the server puts back each second tick steps
 * every other one, and gains nothing.
 */
final class Headway {

    /** How far from the mark is ground gained. */
    static final double GAINED = 0.5;

    private Position mark;
    private int stalled;

    /** This tick, from where it stands now; whether it gained ground (the first tick with no mark does). */
    boolean tick(Position at) {
        if (mark == null || Math.hypot(at.x() - mark.x(), at.z() - mark.z()) >= GAINED) {
            markAt(at);
            return true;
        }
        stalled++;
        return false;
    }

    /** A tick the server put the soldier back: no ground gained, whatever it stepped. Nothing before a mark is set. */
    void putBack() {
        if (mark != null) {
            stalled++;
        }
    }

    /** A fresh mark where it stands. */
    void markAt(Position at) {
        mark = at;
        stalled = 0;
    }

    /** Ticks since the mark with no ground gained. */
    int stalled() {
        return stalled;
    }

    void reset() {
        mark = null;
        stalled = 0;
    }
}
