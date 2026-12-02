package io.github.jayessdeesea.minecraft.bot.script;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * A container click's answer, decided on its own answer only. Every click in the inventory's window goes with a stateId
 * the server's never is, so the server answers each with one full Contents, in order, unless it drops the click (a
 * window it holds open, a slot it rejects). The act's answer is the Contents that brings the count to {@code answerAt} -
 * the clicks sent once its last went - and the inventory as that Contents left it is kept: the act is decided on that
 * snapshot, never on the inventory as it is by the time it is read, which a later click or a Set Slot may have changed.
 * Before its answer it waits; with its snapshot no longer kept, it can't be known.
 *
 * <p>The count leaves out a Contents no click is owed - the one at login, a respawn's - and is re-aligned past a click
 * given up as never answered. A Contents for such a click arriving late, with the next act in flight, is taken for that
 * act's answer and decides it wrongly: rare, and not built for. A click the server drops unanswered in the round trip
 * before an open it sent reaches the client - the session's gate still open when it went - leaves the count one behind:
 * the next act's answer is then read one early, until an act goes falsely unanswered and its re-align brings the count
 * level. Bounded: one false unanswered act, and its hold-off, a drop.
 */
public final class SlotAnswer {

    private SlotAnswer() {
    }

    /**
     * The answer to the act answered at {@code answerAt}, with {@code counted} Contents in and {@code snapshot} the
     * inventory as its own answer left it, when still kept; {@code holds} what the act was for.
     */
    public static <S> Answered of(int answerAt, int counted, Optional<S> snapshot, Predicate<S> holds) {
        if (counted < answerAt) {
            return Answered.WAITING;
        }
        if (snapshot.isEmpty()) {
            return new Answered.Unanswered("its answer was not kept");
        }
        return holds.test(snapshot.get()) ? new Answered.Confirmed() : new Answered.Refused("the server's inventory came back without it");
    }
}
