package io.github.jayessdeesea.minecraft.bot.supply;

import java.util.List;
import java.util.Optional;

/**
 * Why the stairs stopped, typed: what a squad does about a stop is read from the kind, never from the words.
 * Only water or lava closes the shaft for every cutter - the keep's mine moves on as from one dried up; a step
 * over a cave waits at the head for blocks or a bridge.
 */
public enum MineStop {
    /** Water or lava beside a step: the shaft goes no deeper for anyone. */
    FLOODED(true),
    /** A cave under a step that blocks were carried to floor but couldn't. */
    HOLLOW(false),
    /** A cave under a step and no more than the reserve of blocks carried. */
    UNFLOORED(false);

    private final boolean closes;

    MineStop(boolean closes) {
        this.closes = closes;
    }

    /** Whether this stop closes the shaft for the whole crew. */
    public boolean closes() {
        return closes;
    }

    /** What a soldier whose stairs stopped reports: the one home of these words. */
    public static String said(String why) {
        return "can't cut the staircase further: " + why;
    }

    /** The why of the first stop in the crew's progress, in crew order, that closes the shaft. */
    public static Optional<String> closing(List<Miner.Progress> crew) {
        return crew.stream()
                .filter(p -> p instanceof Miner.Progress.Stopped s && s.kind().closes())
                .map(p -> ((Miner.Progress.Stopped) p).why()).findFirst();
    }
}
