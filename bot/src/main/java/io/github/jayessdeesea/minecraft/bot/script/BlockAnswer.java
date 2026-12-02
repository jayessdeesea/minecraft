package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.script.Script.Expect;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.util.function.IntSupplier;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A block act's answer, from the server's acknowledgement and the cell. The ack follows on the wire the Block Updates
 * its acts caused, so the cell holding what was wanted confirms the act, ack or not, and acknowledged with the cell not
 * holding it is refused at once. Two in flight are each decided by their own sequence.
 */
public final class BlockAnswer {

    private BlockAnswer() {
    }

    public static Answered of(BlockAct act, int ackedUpTo, int stateNow) {
        return of(act.seq(), ackedUpTo, act.wanted().test(stateNow), () -> String.valueOf(stateNow));
    }

    /**
     * As {@link #of(BlockAct, int, int)}, the cell read through the soldier's own world: {@code wanted}, whether it holds
     * what the act sent under {@code seq} wanted; {@code holds}, what it holds, said when the act is refused.
     */
    public static Answered of(int seq, int ackedUpTo, boolean wanted, Supplier<String> holds) {
        if (wanted) {
            return new Answered.Confirmed();
        }
        return ackedUpTo >= seq ? new Answered.Refused("processed, and the cell holds " + holds.get()) : Answered.WAITING;
    }

    /**
     * What confirms a block {@code act} - "dig" for a dig's finish, "place" - at {@code cell} on the soldier's tick: the
     * act's sequence, {@code seq}, read as the step waits (its act sets it), against the highest its {@code connection}
     * has acknowledged, and whether the cell holds what was {@code wanted} - as that connection's own server last sent it
     * ({@link PlaySession#seen}, the cell watched as the act was sent), else as the shared world holds it. The ack is read
     * first: an update read after it is one the ack followed. Once decided, the cell is unwatched. Expected in
     * {@link Answer#BLOCK}'s time; given its deadline, or {@code withinTicks} if longer.
     */
    public static Expect expect(String description, String act, int withinTicks, IntSupplier seq, PlaySession connection, BlockPos cell,
                                Supplier<WorldView> world, Predicate<WorldView> wanted) {
        return Expect.answered(description, Answer.BLOCK, act, withinTicks, () -> {
            int acked = connection.acknowledged();
            WorldView view = seenBy(connection, cell, world.get());
            Answered answer = of(seq.getAsInt(), acked, wanted.test(view), () -> view.describeAt(cell.x(), cell.y(), cell.z()));
            if (!(answer instanceof Answered.Waiting)) {
                connection.unwatch(cell.x(), cell.y(), cell.z());
            }
            return answer;
        });
    }

    /** {@code world}, with {@code cell} as {@code connection}'s own server last sent it - when it has, and the shared world holds otherwise. */
    static WorldView seenBy(PlaySession connection, BlockPos cell, WorldView world) {
        OptionalInt seen = connection.seen(cell.x(), cell.y(), cell.z());
        return seen.isEmpty() || world.stateIdAt(cell.x(), cell.y(), cell.z()).equals(seen) ? world
                : world.seeing(cell.x(), cell.y(), cell.z(), seen.getAsInt());
    }

    /**
     * What confirms a dig's start: its acknowledgement alone, a start changing no block. Timed as its own act, "dig start",
     * so a dig's overruns are its finish's answer's alone. Expected in {@link Answer#BLOCK}'s time, as {@link #expect}.
     */
    public static Expect begun(String description, int withinTicks, IntSupplier seq, IntSupplier ackedUpTo) {
        return Expect.answered(description, Answer.BLOCK, DIG_START, withinTicks,
                () -> ackedUpTo.getAsInt() >= seq.getAsInt() ? new Answered.Confirmed() : Answered.WAITING);
    }

    /** The act a dig's start is timed as. */
    public static final String DIG_START = "dig start";
}
