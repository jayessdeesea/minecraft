package io.github.jayessdeesea.minecraft.bot.script;

/**
 * What answers an act, by kind, with the ticks its answer is expected in and the deadline past which it is unanswered
 * and fails the step (operator, 2026-12-01): a block's update or acknowledgement, a slot's, a window's, a kill's drops
 * picked up. A late answer is an overrun to dig into, never the act's finish.
 */
public enum Answer {
    BLOCK(3, 40), SLOT(3, 40), WINDOW(3, 40), PICKUP(25, 100);

    private final int expectedTicks;
    private final int deadlineTicks;

    Answer(int expectedTicks, int deadlineTicks) {
        this.expectedTicks = expectedTicks;
        this.deadlineTicks = deadlineTicks;
    }

    public int expectedTicks() {
        return expectedTicks;
    }

    public int deadlineTicks() {
        return deadlineTicks;
    }
}
