package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.command.CrossLevel;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Against a fake server that answers as the real one does: a throw with a stale state id is answered
 * a tick later by the whole inventory - unless it's silent.
 */
class HandoverTest {

    private static final Position RECEIVER = new Position(0, 64, 0);
    private static final Position CLOSE = new Position(2, 64, 0);

    /** Slots thrown from, one entry per item; any other call fails the test. */
    private final List<Integer> thrown = new ArrayList<>();
    private final List<Integer> unanswered = new ArrayList<>();
    private boolean silent;
    private Inventory inventory;

    private final PlaySession session = FakeSession.proxy((proxy, method, args) -> {
                if (!method.getName().equals("throwOne")) {
                    throw new AssertionError("unexpected " + method.getName());
                }
                thrown.add((Integer) args[2]);
                unanswered.add((Integer) args[2]);
                return null;
            });

    private Inventory carrying(int... slotAndCount) {
        inventory = new Inventory();
        int log = IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(ItemClass.LOG))).findFirst().orElseThrow();
        for (int i = 0; i < slotAndCount.length; i += 2) {
            inventory.setSlot(slotAndCount[i], new int[]{log, slotAndCount[i + 1]});
        }
        return inventory;
    }

    private static Optional<Handover.Delivery> toAlice(int logs) {
        return Optional.of(new Handover.Delivery("Alice", RECEIVER, logs));
    }

    /** One server tick - the inventory resent for the throws since the last - then one soldier tick. */
    private Optional<Position> tick(Handover handover, Position soldier, Optional<Handover.Delivery> delivery) {
        if (!silent) {
            for (int slot : unanswered) {
                int left = inventory.countAt(slot) - 1;
                inventory.setSlot(slot, left == 0 ? null : new int[]{inventory.itemAt(slot), left});
            }
        }
        unanswered.clear();
        return handover.tick(soldier, delivery);
    }

    @Test
    void walksUpThrowsWhatWasAskedFacingTheReceiverThenBacksOff() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));
        Position far = new Position(10, 64, 0);

        tick(handover, far, toAlice(3));
        assertTrue(handover.active());
        assertEquals(Optional.of(new Report.CrossLeveling("Alice", CrossLevel.Item.LOGS, 3)), handover.report());
        assertEquals(Optional.of(new Position(Handover.STAND_OFF, 64, 0)), handover.standAt());

        assertEquals(Optional.of(RECEIVER), tick(handover, CLOSE, toAlice(3)), "within a throw: turns to the receiver first");
        assertEquals(List.of(), thrown);
        tick(handover, CLOSE, toAlice(3)); // the facing has gone out
        assertEquals(List.of(36, 36, 36), thrown);

        tick(handover, CLOSE, Optional.empty()); // the server's answer; the receiver no longer asks
        tick(handover, CLOSE, Optional.empty());
        Position backTo = handover.standAt().orElseThrow();
        assertTrue(backTo.x() >= CLOSE.x() + Handover.BACK_OFF - 1e-9, "backs away from the receiver: " + backTo);
        for (int i = 0; i < Handover.PICKUP_DELAY_TICKS; i++) {
            tick(handover, backTo, Optional.empty());
        }
        assertFalse(handover.active());
        assertEquals(13, inventory.countAt(36));
    }

    /**
     * The facing goes out on the tick the walk is confirmed - with that tick's position report, which the runner sends
     * after the routine's tick - and the first throw on the next: a throw flies the way the server last heard the
     * soldier face.
     */
    @Test
    void theFacingGoesOutOnTheTickTheWalkIsConfirmedAndTheFirstThrowOnTheNext() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));
        List<String> wire = new ArrayList<>(); // what each tick sends, in order
        Position soldier = new Position(10, 64, 0);
        for (int t = 0; t < 4; t++) {
            List<String> sent = new ArrayList<>();
            int throwsBefore = thrown.size();
            Optional<Position> facing = tick(handover, soldier, toAlice(3));
            thrown.subList(throwsBefore, thrown.size()).forEach(slot -> sent.add("throw"));
            facing.ifPresent(at -> sent.add("face")); // the runner's lookAt, sent with this tick's position
            wire.add(String.join(" ", sent));
            soldier = CLOSE; // within a throw from the second tick: the walk is confirmed on it
        }
        assertEquals(List.of("", "face", "throw throw throw face", "face"), wire,
                "a tick at a time: the walk starts, the facing as it is confirmed, then the throws");
    }

    /** No step confirmed by nothing: once the walk is confirmed, the very next tick throws. */
    @Test
    void noStepStandsBetweenTheWalkConfirmedAndTheFirstThrow() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));
        tick(handover, new Position(10, 64, 0), toAlice(3)); // the walk starts
        tick(handover, CLOSE, toAlice(3)); // the walk is confirmed
        assertEquals(List.of(), thrown);
        tick(handover, CLOSE, toAlice(3));
        assertEquals(List.of(36, 36, 36), thrown, "the throw follows the walk's confirmation at once");
    }

    @Test
    void aGiverThatPicksItsOwnLogsBackUpFailsLoudly() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));
        for (int i = 0; i < 5; i++) { // walk, walk confirmed and facing out, throw, answer, back off
            tick(handover, CLOSE, toAlice(3));
        }
        assertTrue(handover.active());

        inventory.setSlot(36, new int[]{inventory.itemAt(36), 16}); // nowhere to go: it walked over them
        tick(handover, CLOSE, toAlice(3));

        assertFalse(handover.active());
    }

    /** A receiver it couldn't walk up to isn't walked at again for a while, whatever it's asked. */
    @Test
    void aReceiverItCouldntGetToIsntWalkedAtAgainForAWhile() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));
        Position stuck = new Position(40, 64, 0);
        for (int t = 0; t < 2000 && (t == 0 || handover.active()); t++) {
            tick(handover, stuck, toAlice(3));
        }
        assertFalse(handover.active(), "the walk up failed");
        for (int t = 0; t < Handover.COOLDOWN_TICKS + 100; t++) {
            tick(handover, stuck, toAlice(3));
        }
        assertFalse(handover.active(), "not walked at again past its cooldown");
        assertTrue(handover.barred("Alice"));
    }

    @Test
    void aDeliveryWithdrawnOnTheWayIsDropped() {
        Handover handover = new Handover("Bob", session, carrying(36, 16));

        tick(handover, new Position(10, 64, 0), toAlice(3));
        tick(handover, new Position(9, 64, 0), Optional.empty());

        assertFalse(handover.active());
        assertEquals(List.of(), thrown);
    }

    @Test
    void logsSpreadOverSlotsAreThrownSlotBySlotEachOnTheServersCount() {
        Handover handover = new Handover("Bob", session, carrying(9, 2, 36, 16));

        for (int i = 0; i < 3; i++) { // walk, walk confirmed and facing out, throw
            tick(handover, CLOSE, toAlice(3));
        }
        assertEquals(List.of(9, 9), thrown);
        tick(handover, CLOSE, toAlice(3)); // the server answers: slot 9 is empty now
        assertEquals(List.of(9, 9), thrown, "nothing more until the answer is read");
        tick(handover, CLOSE, toAlice(3));
        assertEquals(List.of(9, 9, 36), thrown);
    }

    @Test
    void aThrowTheServerNeverAnswersFailsLoudly() {
        silent = true;
        Handover handover = new Handover("Bob", session, carrying(36, 16));

        for (int i = 0; i < 4 + Handover.ANSWER_TICKS; i++) { // walk, walk confirmed, throw, then its answer's deadline
            tick(handover, CLOSE, toAlice(3));
        }

        assertFalse(handover.active());
        assertEquals(List.of(36, 36, 36), thrown);
    }
}
