package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.command.WorkStop;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Why the stairs stopped, typed: what a squad does about a stop is read from the kind, never from the words.
 * Of the kinds only FLOODED, water or lava, closes the shaft for every cutter - the keep's mine moves on as from one
 * dried up, as it does from a danger area, which is no stop of these; a step over a cave waits at the head and is the
 * squad's to tell.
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

    /**
     * What the crew's stairs say to their squad: nothing while the shaft is closed - by a stop that closes it, or
     * {@code closed} otherwise (a danger area) - since its own path says that; else the first stop in crew order, as the
     * soldier says it, over a cutter waiting behind; else the furthest step cut to, stairs cut to the bottom as
     * {@link Integer#MAX_VALUE}; else nothing (nobody on them).
     */
    public static WorkStop.Word word(List<Miner.Progress> crew, boolean closed) {
        if (closed || closing(crew).isPresent()) {
            return new WorkStop.Word.None();
        }
        Optional<Miner.Progress.Stopped> stop = crew.stream().filter(p -> p instanceof Miner.Progress.Stopped).map(p -> (Miner.Progress.Stopped) p)
                .findFirst();
        if (stop.isPresent()) {
            return new WorkStop.Word.Stopped(stop.get().step(), said(stop.get().why()));
        }
        OptionalInt furthest = crew.stream()
                .mapToInt(p -> p instanceof Miner.Progress.Working w ? w.step() : p instanceof Miner.Progress.Done ? Integer.MAX_VALUE : -1)
                .filter(step -> step >= 0).max();
        return furthest.isPresent() ? new WorkStop.Word.CutTo(furthest.getAsInt()) : new WorkStop.Word.None();
    }
}
