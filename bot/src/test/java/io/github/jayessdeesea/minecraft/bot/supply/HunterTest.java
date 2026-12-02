package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A hungry soldier and a cow: chase, strike when charged, and wait where it fell till the pickup is answered. */
class HunterTest {

    private static final int COW = 30;
    /** Raw beef, a ration: what a cow drops. */
    private static final int BEEF = 1260;

    private final Inventory inventory = new Inventory();
    private final Timings.Kept timings = new Timings.Kept(Hands.Routine.HUNTER);

    private final List<TrackedEntity> game = new ArrayList<>();
    /** Where the force keeps the animals it brought in: within 16 of it one is stock. */
    private final List<Position> stockKept = new ArrayList<>();
    /** Dropped items lying about. */
    private final List<Position> items = new ArrayList<>();

    private final WorldView field = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            return y < 64;
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public List<TrackedEntity> gameNear(Position center, double radius) {
            return game.stream().filter(e -> Math.hypot(e.position().x() - center.x(), e.position().z() - center.z()) <= radius).toList();
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }

        @Override
        public List<Position> itemsNear(Position center, double radius) {
            return items.stream().filter(p -> Math.hypot(p.x() - center.x(), p.z() - center.z()) <= radius).toList();
        }

        @Override
        public boolean stockAt(Position at) {
            return stockKept.stream().anyMatch(p -> Math.hypot(p.x() - at.x(), p.z() - at.z()) <= 16);
        }
    };

    /**
     * An animal the force brought in is stock, not game (operator, 2026-11-25: scouting brings animals back): in the
     * squad simulation a squad led two sheep to its camp and, the mission over, killed both for wool. Starving or
     * not, it isn't seen as game and isn't chased; one off that ground still is.
     */
    private Hunter hunter(String name) {
        return new Hunter(name, new java.util.concurrent.ConcurrentHashMap<>(), inventory, timings);
    }

    @Test
    void anAnimalTheForceBroughtInIsStockAndNeverHunted() {
        game.add(new TrackedEntity(7, COW, new Position(5.5, 64, 0.5)));
        stockKept.add(new Position(8.5, 64, 4.5));
        Position camp = new Position(0.5, 64, 0.5);
        Hunter hunter = hunter("Alice");

        assertFalse(Hunter.gameInSight(field, camp, Hunter.STARVING_FOOD, kind -> true), "no game in sight");
        hunter.tick(camp, camp, Hunter.STARVING_RADIUS, kind -> true, field, true, 10);
        assertFalse(hunter.active(), "not chased");

        game.add(new TrackedEntity(8, COW, new Position(-20.5, 64, 0.5)));
        assertTrue(Hunter.gameInSight(field, camp, Hunter.STARVING_FOOD, kind -> true), "one off the stock's ground is game");
        hunter.tick(camp, camp, Hunter.STARVING_RADIUS, kind -> true, field, true, 10);
        assertEquals(java.util.Optional.of(new Position(-20.5, 64, 0.5)), hunter.standAt(), "and it's the one chased");
    }

    @Test
    void aStarvingSoldierLooksTwiceAsFarFromItsHuntingGround() {
        game.add(new TrackedEntity(7, COW, new Position(70.5, 64, 0.5)));
        Position camp = new Position(0.5, 64, 0.5);

        assertFalse(Hunter.gameInSight(field, camp, 10, kind -> true), "hungry: the camp's ground is hunted out");
        assertTrue(Hunter.gameInSight(field, camp, Hunter.STARVING_FOOD, kind -> true), "starving: further out");
        assertFalse(Hunter.gameInSight(field, camp, Hunter.STARVING_FOOD, kind -> kind != COW), "only the kinds wanted");
    }

    @Test
    void anAnimalInACaveUnderTheGroundIsNoGame() {
        game.add(new TrackedEntity(7, COW, new Position(5.5, 21, 0.5)));
        Position camp = new Position(0.5, 56, 0.5);
        Hunter hunter = hunter("Alice");

        assertFalse(Hunter.gameInSight(field, camp, Hunter.STARVING_FOOD, kind -> true));
        hunter.tick(camp, camp, Hunter.STARVING_RADIUS, kind -> true, field, true, 10);
        assertFalse(hunter.active(), "not chased");
    }

    /**
     * One animal, one hunter (docs/echelons/tenets.md, "work in parallel"): live, eight soldiers chased
     * one animal and built steps toward it. Two sharing claims, one cow - one hunts it; with a second
     * cow, the other hunts that one.
     */
    @Test
    void oneAnimalIsOneHuntersAndTheNextGoesToTheNext() {
        game.add(new TrackedEntity(7, COW, new Position(10.5, 64, 0.5)));
        java.util.Map<Integer, String> claims = new java.util.concurrent.ConcurrentHashMap<>();
        Hunter alice = new Hunter("Alice", claims, inventory, timings), bob = new Hunter("Bob", claims, new Inventory(), timings);
        Position at = new Position(0.5, 64, 0.5);

        alice.tick(at, at, Hunter.SEARCH_RADIUS, kind -> true, field, true, 10);
        bob.tick(at, at, Hunter.SEARCH_RADIUS, kind -> true, field, true, 10);

        assertTrue(alice.active(), "Alice has the cow");
        assertFalse(bob.active(), "Bob leaves it to her");
        game.add(new TrackedEntity(8, COW, new Position(-10.5, 64, 0.5)));
        bob.tick(at, at, Hunter.SEARCH_RADIUS, kind -> true, field, true, 10);
        assertTrue(bob.active(), "the second cow is Bob's");
    }

    @Test
    void aChaseGivenUpLeavesThatAnimalForAWhile() {
        game.add(new TrackedEntity(7, COW, new Position(10.5, 64, 0.5)));
        Hunter hunter = hunter("Alice");
        Position stuck = new Position(0.5, 64, 0.5); // never gets closer

        for (int tick = 0; tick <= Hunter.HUNT_TICKS + 1; tick++) {
            hunter.tick(stuck, stuck, Hunter.SEARCH_RADIUS, kind -> true, field, true, 10);
        }
        assertFalse(hunter.active(), "gave up");
        hunter.tick(stuck, stuck, Hunter.SEARCH_RADIUS, kind -> true, field, true, 10);
        assertFalse(hunter.active(), "and doesn't take it up again at once");
    }

    @Test
    void chasesStrikesWhenChargedAndStandsWhereItFell() {
        game.add(new TrackedEntity(7, COW, new Position(10.5, 64, 0.5)));
        Hunter hunter = hunter("Alice");
        Position soldier = new Position(0.5, 64, 0.5);

        assertEquals(OptionalInt.empty(), hunter.tick(soldier, field, true, 12), "out of reach: walk to it first");
        assertEquals(new Position(10.5, 64, 0.5), hunter.standAt().orElseThrow());

        soldier = new Position(9, 64, 0.5);
        assertEquals(OptionalInt.of(7), hunter.tick(soldier, field, true, 12));
        assertEquals(OptionalInt.empty(), hunter.tick(soldier, field, true, 12), "not charged again yet");

        items.add(new Position(10.5, 64.2, 0.5));
        game.clear(); // killed, its meat on the ground
        hunter.tick(soldier, field, true, 12);
        assertTrue(hunter.active(), "stands where it fell, for the meat");
        assertEquals(new Position(10.5, 64, 0.5), hunter.standAt().orElseThrow());
        items.clear();
        inventory.setSlot(36, new int[]{BEEF, 2}); // walked onto
        hunter.tick(soldier, field, true, 12);
        assertFalse(hunter.active());
    }

    @Test
    void aSoldierNotFreeToHuntLetsItGo() {
        game.add(new TrackedEntity(7, COW, new Position(2.5, 64, 0.5)));
        Hunter hunter = hunter("Alice");
        hunter.tick(new Position(0.5, 64, 0.5), field, true, 12);

        assertEquals(OptionalInt.empty(), hunter.tick(new Position(0.5, 64, 0.5), field, false, 12));
        assertFalse(hunter.active());
    }

    /** A cow at 10.5 struck from 9 and killed - gone from the tracker - on the tick after; {@code dropped} beef in hand by then. */
    private Position kill(Hunter hunter, int dropped) {
        game.add(new TrackedEntity(7, COW, new Position(10.5, 64, 0.5)));
        Position soldier = new Position(9, 64, 0.5);
        assertEquals(OptionalInt.of(7), hunter.tick(soldier, field, true, 12), "struck");
        game.clear();
        if (dropped > 0) {
            inventory.setSlot(36, new int[]{BEEF, dropped}); // picked up before the hunter sees it gone
        }
        hunter.tick(soldier, field, true, 12);
        return soldier;
    }

    /** Row: the count of what game drops up since the strike - confirmed, on the tick the kill is seen. */
    @Test
    void pickupCountUpIsConfirmed() {
        items.add(new Position(11.2, 64, 1.3)); // the rest of its drops, another's to pick up
        Hunter hunter = hunter("Alice");
        kill(hunter, 2);
        assertFalse(hunter.active(), "the meat in hand: the pickup is confirmed, the hunter free");
        assertEquals(List.of(new Timed("HUNTER", "pickup", "pickup", 25, 0, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** Row: the quarry removed and nothing near where it fell - confirmed at once: none dropped, or another took it. */
    @Test
    void pickupRemovedWithNoneNearIsConfirmedAtOnce() {
        Hunter hunter = hunter("Alice");
        kill(hunter, 0);
        assertFalse(hunter.active(), "nothing to pick up: confirmed at once");
        assertEquals(List.of(new Timed("HUNTER", "pickup", "pickup", 25, 0, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** Row: the quarry removed with its drops near - waiting, stood on them, nothing timed yet; their count up confirms it. */
    @Test
    void pickupRemovedWithDropsNearWaitsAtTheDrop() {
        items.add(new Position(11.2, 64.3, 1.3));
        Hunter hunter = hunter("Alice");
        Position soldier = kill(hunter, 0);
        for (int tick = 0; tick < 60; tick++) {
            hunter.tick(soldier, field, true, 12);
        }
        assertTrue(hunter.active(), "still waiting for the drops");
        assertEquals(new Position(11.2, 64, 1.3), hunter.standAt().orElseThrow(), "standing on them");
        assertEquals(List.of(), timings.takeTimings(), "no answer yet");

        inventory.setSlot(36, new int[]{BEEF, 1});
        hunter.tick(soldier, field, true, 12);
        assertFalse(hunter.active());
        assertEquals(List.of(new Timed("HUNTER", "pickup", "pickup", 25, 61, Timed.Outcome.CONFIRMED)), timings.takeTimings(),
                "confirmed late: an overrun for the shell to say");
    }

    /** Row: drops near that never come - unanswered at 100 ticks, timed so, and the hunter goes on to the next animal. */
    @Test
    void pickupUnansweredFailsAtItsDeadline() {
        items.add(new Position(11.2, 64, 1.3));
        Hunter hunter = hunter("Alice");
        Position soldier = kill(hunter, 0);
        for (int tick = 1; tick < 100; tick++) {
            hunter.tick(soldier, field, true, 12);
        }
        assertTrue(hunter.active(), "waiting till its deadline");
        hunter.tick(soldier, field, true, 12);
        assertFalse(hunter.active(), "unanswered at 100 ticks: failed, and the hunter goes on");
        assertEquals(List.of(new Timed("HUNTER", "pickup", "pickup", 25, 100, Timed.Outcome.UNANSWERED)), timings.takeTimings());

        game.add(new TrackedEntity(8, COW, new Position(12.5, 64, 0.5)));
        hunter.tick(soldier, field, true, 12);
        assertEquals(java.util.Optional.of(new Position(12.5, 64, 0.5)), hunter.standAt(), "the next animal hunted, not the same wait again");
    }

    /** A cow at 10.5 taken from 20 - out of reach, no strike - and gone from the tracker as the soldier reaches 9. */
    private void goneUnstruck(Hunter hunter) {
        game.add(new TrackedEntity(8, COW, new Position(10.5, 64, 0.5)));
        assertEquals(OptionalInt.empty(), hunter.tick(new Position(20, 64, 0.5), field, true, 12), "taken, out of reach");
        game.clear();
        hunter.tick(new Position(9, 64, 0.5), field, true, 12);
    }

    /** Row: the last hunt struck and killed; this one struck nothing - the animal gone is not its kill: no pickup, nothing timed. */
    @Test
    void anAnimalGoneWithNoStrikeThisHuntIsNoPickup() {
        Hunter hunter = hunter("Alice");
        kill(hunter, 2);
        timings.takeTimings(); // the first hunt's pickup, confirmed
        goneUnstruck(hunter);
        assertFalse(hunter.active(), "no pickup to wait for");
        assertEquals(List.of(), timings.takeTimings(), "nothing timed: no kill of its own");
    }

    /** Row: the first hunt, no strike, wool already in the pack - the pack's count is no kill's: no pickup, nothing timed. */
    @Test
    void theFirstHuntsAnimalGoneUnstruckIsNoPickupWhateverThePackHolds() {
        inventory.setSlot(9, new int[]{io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.idOf("white_wool").orElseThrow(), 3});
        Hunter hunter = hunter("Alice");
        goneUnstruck(hunter);
        assertFalse(hunter.active());
        assertEquals(List.of(), timings.takeTimings(), "no confirmed pickup from the wool it carried");
    }

    /**
     * Row: the drop is picked up between the pickup's reads of the world and of the count - the world first, so the drop
     * is seen near and then its count risen: confirmed plainly, never "none dropped".
     */
    @Test
    void aDropPickedUpBetweenTheReadsIsConfirmedNotNoneDropped() {
        Position fell = new Position(10.5, 64, 0.5);
        boolean[] picked = {false};
        int[] reads = {0};
        WorldView racing = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < 64;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> gameNear(Position center, double radius) {
                return read(List.of());
            }

            @Override
            public List<Position> itemsNear(Position center, double radius) {
                return read(picked[0] ? List.of() : List.of(fell));
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }

            /** The world as it was at the read; the drop walked onto just after the first. */
            private <T> T read(T seen) {
                if (reads[0]++ == 0) {
                    picked[0] = true;
                    inventory.setSlot(36, new int[]{BEEF, 2});
                }
                return seen;
            }
        };

        io.github.jayessdeesea.minecraft.bot.script.Answered answer = Hunter.answered(new Hunter.Pickup(0, 7, fell, 0), racing,
                () -> Hunter.DROPS.stream().mapToInt(inventory::count).sum());

        assertEquals(new io.github.jayessdeesea.minecraft.bot.script.Answered.Confirmed(), answer);
    }
}
