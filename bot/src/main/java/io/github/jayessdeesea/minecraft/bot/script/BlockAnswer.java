package io.github.jayessdeesea.minecraft.bot.script;

/**
 * A block act's answer, from the server's acknowledgement and the cell. The ack follows on the wire the Block Updates
 * its acts caused, so the cell holding what was wanted confirms the act, ack or not, and acknowledged with the cell not
 * holding it is refused at once. Two in flight are each decided by their own sequence.
 */
public final class BlockAnswer {

    private BlockAnswer() {
    }

    public static Answered of(BlockAct act, int ackedUpTo, int stateNow) {
        if (act.wanted().test(stateNow)) {
            return new Answered.Confirmed();
        }
        return ackedUpTo >= act.seq() ? new Answered.Refused("processed, and the cell holds " + stateNow) : Answered.WAITING;
    }
}
