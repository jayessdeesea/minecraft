package io.github.jayessdeesea.minecraft.bot.script;

/**
 * A container click's answer. Every click goes with stateId 0, so the server answers it with a new full Contents: the
 * outcome holding confirms it; a new Contents since it was sent, without the outcome, refuses it. A reader takes
 * {@code contentsNow} before it reads the outcome: the count rises only after a Contents' last slot is in, so read in
 * that order a new count never comes with a half-applied inventory.
 */
public final class SlotAnswer {

    private SlotAnswer() {
    }

    public static Answered of(int contentsAtSend, int contentsNow, boolean outcomeHolds) {
        if (outcomeHolds) {
            return new Answered.Confirmed();
        }
        return contentsNow > contentsAtSend ? new Answered.Refused("the server's inventory came back without it") : Answered.WAITING;
    }
}
