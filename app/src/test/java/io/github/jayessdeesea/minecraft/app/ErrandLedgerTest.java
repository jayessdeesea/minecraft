package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each spell with the hands, as it ends, with its walk, what it moved and where it went; one that walked far for little didn't pay (operator, 2026-11-21). */
class ErrandLedgerTest {

    /** Unpaid: 40 blocks or more walked for 3 items or fewer. */
    @Test
    void aSpellThatWalkedFarForLittleDidNotPay() {
        assertTrue(ErrandLedger.unpaid(40, 3), "40 blocks for 3 items");
        assertFalse(ErrandLedger.unpaid(39.9, 0), "under 40 blocks, for nothing");
        assertFalse(ErrandLedger.unpaid(50, 4), "50 blocks for 4 items");
    }

    @Test
    void aBakeRunOfOneLoafThirtyBlocksAwayIsUnpaidWithWhereItWent() {
        ErrandLedger ledger = new ErrandLedger();
        List<ErrandLedger.Errand> ended = new ArrayList<>();
        Map<String, Integer> before = Map.of("wheat", 5, "food", 15);
        Map<String, Integer> after = Map.of("wheat", 2, "food", 16);
        long now = 0;
        ended.addAll(ledger.tick("Ned", Optional.empty(), new Position(3, 63, 95), before, now));
        // Field615: Ned from the farm at (3, 95) to the table at (28, 88) and back, for one loaf.
        for (int x = 3; x <= 28; x++, now += 250) {
            ended.addAll(ledger.tick("Ned", Optional.of("ARMOURER"), new Position(x, 63, 95), before, now));
        }
        for (int x = 28; x >= 3; x--, now += 250) {
            ended.addAll(ledger.tick("Ned", Optional.of("ARMOURER"), new Position(x, 63, 95), after, now));
        }
        ended.addAll(ledger.tick("Ned", Optional.empty(), new Position(3, 63, 95), after, now));
        assertEquals(List.of(new ErrandLedger.Errand("Ned", "ARMOURER", ErrandLedger.FREE, 0, new Position(3, 63, 95), new Position(28, 63, 95),
                new Position(3, 63, 95), 50, 3, Map.of("food", 1, "wheat", -3), Map.of("wheat", 3), false, true, Optional.empty())), ended);
        assertEquals(25, ended.getFirst().out());
        List<String> review = ledger.review();
        assertTrue(review.contains("  unpaid: Ned's ARMOURER 1 times, last out to (28, 63, 95), 25 out"), "at dawn, up the chain: " + review);
    }

    /** Every spell that ends is one back, not only those that didn't pay; a transfer's uses nothing up. */
    @Test
    void aTripThatPaysIsBackAndNotUnpaid() {
        ErrandLedger ledger = new ErrandLedger();
        List<ErrandLedger.Errand> ended = new ArrayList<>();
        long now = 0;
        for (int x = 0; x <= 50; x++, now += 250) {
            ended.addAll(ledger.tick("Kate", Optional.of("DEPOSITOR"), new Position(x, 63, 0), Map.of("cobblestone", 64), now));
        }
        ended.addAll(ledger.tick("Kate", Optional.of("FARMER"), new Position(50, 63, 0), Map.of(), now));
        assertEquals(1, ended.size(), ended.toString());
        ErrandLedger.Errand put = ended.getFirst();
        assertEquals("DEPOSITOR", put.routine());
        assertEquals("FARMER", put.next(), "its hands went to the farmer's");
        assertEquals(50, put.walked());
        assertEquals(64, put.moved(), "64 put away for 50 blocks");
        assertEquals(Map.of("cobblestone", -64), put.changes());
        assertEquals(Map.of(), put.used(), "a deposit moves its load, it doesn't use it up");
        assertTrue(put.transfer());
        assertFalse(put.unpaid());
        assertEquals(64, ErrandLedger.moved(Map.of("cobblestone", 64), Map.of()));
    }

    /** A spell held for ten minutes and more ends nothing: no summary of the routines every ten minutes. */
    @Test
    void aSpellStillGoingEndsNothingAndThereIsNoSummary() {
        ErrandLedger ledger = new ErrandLedger();
        Position at = new Position(0, 63, 0);
        assertEquals(1, ledger.tick("Ned", Optional.of("FARMER"), at, Map.of(), 0).size() + ledger.tick("Ned", Optional.of("MINER"), at, Map.of(), 50).size(),
                "the farmer's spell ends as the miner's begins");
        for (long now = 100; now <= 11 * 60_000; now += 5_000) {
            assertEquals(List.of(), ledger.tick("Ned", Optional.of("MINER"), at, Map.of(), now), "at " + now);
        }
    }

    /**
     * The ledger says nothing itself: an unpaid spell, then eleven minutes of ticks - past where the ten-minute summary
     * was due - log no line but an {@code [Outcome]}. Each spell is the soldier's {@code hands} row.
     */
    @Test
    void theLedgerLogsNoErrandOrProductivityLine() {
        try (LogLines lines = new LogLines(ErrandLedger.class)) {
            ErrandLedger ledger = new ErrandLedger();
            long now = 0;
            for (int x = 0; x <= 45; x++, now += 250) {
                ledger.tick("Kate", Optional.of("FARMER"), new Position(x, 63, 0), Map.of(), now);
            }
            assertTrue(ledger.tick("Kate", Optional.empty(), new Position(45, 63, 0), Map.of(), now).getFirst().unpaid(), "45 blocks for nothing");
            for (long end = now + 11 * 60_000; now <= end; now += 1_000) {
                ledger.tick("Kate", Optional.of("MINER"), new Position(45, 63, 0), Map.of(), now);
            }
            assertEquals(List.of(), lines.containing("").stream().filter(l -> !l.startsWith("[Outcome]")).toList());
        }
    }

    /** What a crafting spell uses up is consumed; what a deposit carries off isn't (field641: deposits read as burn). */
    @Test
    void whatACraftUsesIsConsumedAndADepositIsNot() {
        ErrandLedger ledger = new ErrandLedger();
        Position at = new Position(0, 63, 0);
        ledger.tick("Ned", Optional.of("ARMOURER"), at, Map.of("log", 5), 0);
        assertEquals(Map.of("log", 3), ledger.tick("Ned", Optional.empty(), at, Map.of("log", 2, "planks", 12), 50).getFirst().used());
        ledger.tick("Ned", Optional.of("DEPOSITOR"), at, Map.of("log", 2, "planks", 12), 100);
        assertEquals(Map.of(), ledger.tick("Ned", Optional.empty(), at, Map.of(), 150).getFirst().used());
        assertEquals(3, ledger.consumed("log"), "three logs crafted into planks; the rest put away, not burnt");
        assertEquals(0, ledger.consumed("planks"));
    }

    /** Rations eaten with hands free are used up too; a routine's spell isn't counted twice (field644: burn 2 a day). */
    @Test
    void rationsEatenBetweenRoutinesAreUsedUp() {
        ErrandLedger ledger = new ErrandLedger();
        Position at = new Position(0, 63, 0);
        ledger.tick("Ned", Optional.empty(), at, Map.of("food", 10), 0);
        ledger.tick("Ned", Optional.empty(), at, Map.of("food", 9), 50);
        ledger.tick("Ned", Optional.of("FARMER"), at, Map.of("food", 9), 100);
        ledger.tick("Ned", Optional.empty(), at, Map.of("food", 8), 150);
        ledger.tick("Ned", Optional.empty(), at, Map.of("food", 7), 200);
        assertEquals(3, ledger.consumed("food"), "one eaten free, one in the farmer's spell, one free after it");
    }

    /**
     * What a routine makes is counted as it comes, tick by tick - a duty's yield (command.ShareWatch) - put to the routine
     * whose its hands were; a draw's or a deposit's isn't made, and the time its hands were each routine's is kept.
     */
    @Test
    void whatARoutineMakesIsCountedAsItComesAndATransferIsNot() {
        ErrandLedger ledger = new ErrandLedger();
        Position at = new Position(0, 63, 0);
        ledger.tick("Dana", Optional.of("DEPOSITOR"), at, Map.of("food", 64), 0);
        ledger.tick("Dana", Optional.of("ARMOURER"), at, Map.of("food", 64, "wheat", 48), 50);
        ledger.tick("Dana", Optional.of("ARMOURER"), at, Map.of("food", 72, "wheat", 24), 100);
        assertEquals(0, ledger.made("Dana", "DEPOSITOR", "wheat"), "drawn, not made");
        assertEquals(8, ledger.made("Dana", "ARMOURER", "food"), "counted mid-spell, not at its end");
        assertEquals(24, ledger.spent("Dana", "ARMOURER", "wheat"));
        ledger.tick("Dana", Optional.empty(), at, Map.of("food", 80), 150);
        ledger.tick("Dana", Optional.empty(), at, Map.of("food", 90), 100 + ErrandLedger.PICKUP_MILLIS + 1);
        assertEquals(16, ledger.made("Dana", "ARMOURER", "food"), "picked up just after its hands came free is the routine's; free a while, nobody's");
        assertEquals(100, ledger.held("Dana", "ARMOURER"));
        assertEquals(ErrandLedger.PICKUP_MILLIS + 1 - 50, ledger.held("Dana", ErrandLedger.FREE));
    }

    /**
     * Trip after trip for nothing is a loop, said once (field693, Kate: farm to chest and back every 20 s, the farmer's
     * walk and the depositor's by turns, nothing moved): the fourth running says so; a trip that pays between starts the
     * count again.
     */
    @Test
    void fourTripsRunningForNothingAreALoop() {
        ErrandLedger ledger = new ErrandLedger();
        List<ErrandLedger.Errand> ended = new ArrayList<>();
        Map<String, Integer> pack = Map.of("food", 112, "cobblestone", 25);
        long now = 0;
        for (int trip = 0; trip < 5; trip++) {
            String routine = trip % 2 == 0 ? "DEPOSITOR" : "FARMER";
            for (int x = 0; x <= 45; x++, now += 250) {
                ended.addAll(ledger.tick("Kate", Optional.of(routine), new Position(trip % 2 == 0 ? x : 45 - x, 63, 0), pack, now));
            }
        }
        ended.addAll(ledger.tick("Kate", Optional.empty(), new Position(45, 63, 0), pack, now));
        assertEquals(List.of(false, false, false, true, false), ended.stream().map(e -> e.loop().isPresent()).toList(), "the fourth trip running: " + ended);
        assertTrue(ended.get(3).loop().orElseThrow().startsWith("loop: Kate has walked 4 trips running for nothing"), ended.get(3).loop().orElseThrow());
        assertTrue(ended.stream().allMatch(ErrandLedger.Errand::unpaid));
        assertEquals(1, ledger.loops());

        ErrandLedger paying = new ErrandLedger();
        now = 0;
        for (int trip = 0; trip < 8; trip++) {
            Map<String, Integer> carried = trip % 3 == 2 ? Map.of("cobblestone", 64) : pack;
            for (int x = 0; x <= 45; x++, now += 250) {
                paying.tick("Kate", Optional.of(trip % 2 == 0 ? "DEPOSITOR" : "FARMER"), new Position(x, 63, 0), x < 45 ? carried : pack, now);
            }
        }
        assertEquals(0, paying.loops(), "a trip that pays every third: no loop");
    }
}
