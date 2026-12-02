package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A routine's clicks with no script: one in flight, decided by its own answer's snapshot, a failure held off longer each
 * time in a row, an unanswered one re-aligning the count so the next is its own.
 */
class SlotWaitTest {

    private final Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
    private final SlotWait<Boolean> clicks = new SlotWait<>("Alice");
    /** The clicks sent, and the Contents counted. */
    private int sent, counted;
    /** Each Contents' snapshot, by its count: whether the act's outcome held in it. */
    private final Map<Integer, Boolean> answers = new HashMap<>();

    private Optional<SlotWait.Ended> tick() {
        return clicks.tick(() -> counted, i -> Optional.ofNullable(answers.get(i)), up -> counted = Math.max(counted, up), timings);
    }

    /** {@code n} clicks sent as one act, its outcome read in its answer's snapshot. */
    private void send(int n) {
        sent += n;
        clicks.sent("swap", sent, holds -> holds);
    }

    /** The next Contents in, its snapshot {@code holds} the act's outcome or not. */
    private void answer(boolean holds) {
        answers.put(++counted, holds);
    }

    /** Ticks till {@code clicks} may click again, from the tick it last failed: how long it was held off. */
    private int heldOff() {
        int ticks = 0;
        while (clicks.busy(() -> true)) {
            tick();
            ticks++;
        }
        return ticks;
    }

    /** Nothing decides it before its own answer; then its answer's snapshot does. */
    @Test
    void aClickIsDecidedByItsOwnAnswer() {
        tick();
        send(1);

        assertEquals(Optional.empty(), tick());
        assertTrue(clicks.busy(() -> true));
        answer(true);
        assertEquals(new SlotWait.Ended(new SlotAct("swap", 1, 1), Timed.Outcome.CONFIRMED), tick().orElseThrow());
        assertFalse(clicks.busy(() -> true));
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 2, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** With the inventory's window shut by another, nothing may be clicked. */
    @Test
    void busyWhileTheInventoryIsntClickable() {
        assertTrue(clicks.busy(() -> false));
        assertFalse(clicks.busy(() -> true));
    }

    /** Never two in flight: a second act sent over the first is a fault, not a click on a stale inventory. */
    @Test
    void aSecondClickInFlightIsRefusedAtItsMaking() {
        tick();
        send(1);

        assertThrows(IllegalStateException.class, () -> send(1));
    }

    /** Of three clicks, the first two's Contents decide nothing, though they hold; the third's does. */
    @Test
    void anActOfThreeClicksIsDecidedAtItsLastsAnswer() {
        tick();
        send(3);
        answer(true);
        answer(true);
        assertEquals(Optional.empty(), tick(), "the first two clicks' answers");
        answer(false);
        tick();

        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 2, Timed.Outcome.REFUSED)), timings.takeTimings());
    }

    /** Failures in a row hold the clicks off longer each time - 40, 80, 160 ticks - and a confirmation starts it over. */
    @Test
    void failuresInARowHoldTheClicksOffLongerEachTime() {
        tick();
        send(1);
        answer(false);
        tick();
        assertEquals(40, heldOff());
        send(1);
        answer(false);
        tick();
        assertEquals(80, heldOff());
        send(1); // never answered
        for (int t = 0; t < 40; t++) {
            tick();
        }
        assertEquals(160, heldOff(), "unanswered, the third in a row");
        send(1);
        answer(true);
        tick();
        send(1);
        answer(false);
        tick();

        assertEquals(40, heldOff(), "after a confirmation, the first in a row again");
        assertEquals(List.of(Timed.Outcome.REFUSED, Timed.Outcome.REFUSED, Timed.Outcome.UNANSWERED, Timed.Outcome.CONFIRMED, Timed.Outcome.REFUSED),
                timings.takeTimings().stream().map(Timed::outcome).toList());
    }

    @Test
    void theHoldOffIsAtMostFiveMinutes() {
        int off = 0;
        for (int i = 0; i < 12; i++) {
            tick();
            send(1);
            answer(false);
            tick();
            off = heldOff();
        }

        assertEquals(SlotWait.MOST_HELD_OFF, off);
    }

    /** An answer whose snapshot is gone - counted past the ring - was never known: unanswered, and the count re-aligned. */
    @Test
    void anAnswerNoLongerKeptIsUnanswered() {
        tick();
        send(1);
        counted = 9; // its Contents counted long since, its snapshot not kept
        tick();

        assertEquals(List.of(Timed.Outcome.UNANSWERED), timings.takeTimings().stream().map(Timed::outcome).toList());
    }

    /** A click never answered re-aligns the count to it at its deadline: the next act is answered by its own Contents. */
    @Test
    void anUnansweredActReAlignsTheCountAndTheNextIsConfirmed() {
        tick();
        send(1); // dropped by the server
        for (int t = 0; t < 40; t++) {
            tick();
        }
        assertEquals(1, counted, "re-aligned to the dropped click");
        heldOff();
        send(1);
        answer(true);
        tick();

        assertEquals(List.of(Timed.Outcome.UNANSWERED, Timed.Outcome.CONFIRMED), timings.takeTimings().stream().map(Timed::outcome).toList());
    }

    /** On a real inventory: re-aligned past a dropped click, a late Contents for it, with no click since, is counted for none. */
    @Test
    void aLateContentsAfterTheReAlignIsntCounted() {
        Inventory inventory = new Inventory();
        SlotWait<Inventory.Snapshot> wait = new SlotWait<>("Alice");
        wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);
        wait.sent("swap", 1, snapshot -> true);
        for (int t = 0; t < 40; t++) {
            wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);
        }
        inventory.contentsAnswered(1); // late, the one click sent already answered for

        assertEquals(1, inventory.replaced());
    }

    /**
     * The residual: re-aligned past a click thought dropped, its Contents comes after all, with the next act in flight -
     * taken for the next act's answer, it refuses it. Rare; pinned so a change to it is seen.
     */
    @Test
    void aLateContentsWithTheNextActInFlightRefusesIt() {
        Inventory inventory = new Inventory();
        SlotWait<Inventory.Snapshot> wait = new SlotWait<>("Alice");
        wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);
        wait.sent("swap", 1, snapshot -> snapshot.itemAt(Inventory.MAIN_FIRST) == 7);
        for (int t = 0; t < 40; t++) {
            wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);
        }
        while (wait.busy(() -> true)) {
            wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);
        }
        wait.sent("swap", 2, snapshot -> snapshot.itemAt(Inventory.MAIN_FIRST) == 7);
        inventory.contentsAnswered(2); // the first click's, late: the slot as it was
        wait.tick(inventory::replaced, inventory::answer, inventory::realign, timings);

        assertEquals(List.of(Timed.Outcome.UNANSWERED, Timed.Outcome.REFUSED), timings.takeTimings().stream().map(Timed::outcome).toList());
    }
}
