package io.github.jayessdeesea.minecraft.bot.script;

/**
 * A kill's drops picked up: the count of what it drops risen confirms it; the quarry still there, or gone with drops
 * near to walk to, is waiting; gone with none near, there was nothing left to pick up.
 */
public final class PickupAnswer {

    private PickupAnswer() {
    }

    public static Answered of(int before, int now, boolean quarryRemoved, boolean dropsNear) {
        if (now > before) {
            return new Answered.Confirmed();
        }
        if (!quarryRemoved || dropsNear) {
            return Answered.WAITING;
        }
        return new Answered.Confirmed("none dropped, or another took it");
    }
}
