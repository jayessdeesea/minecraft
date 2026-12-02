package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.supply.Pack;
import io.github.jayessdeesea.minecraft.bot.world.EntityTracker;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.FarmMission;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.ScoutMission;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A scout's swap of its kind's food into the hotbar, done when the server's inventory shows it, never after a wait
 * (backlog/confirmed-acts.md, G3): confirmed, refused at once, late and never answered.
 */
class ScoutMissionsTest {

    private static final double Y = FarmMission.SEA_LEVEL + 1;
    private static final Position AT = new Position(40.5, Y, 8.5);
    private static final ScoutMission MISSION = new ScoutMission(ScoutMission.Animal.SHEEP, AT, new Position(4.5, Y, 4.5));

    /** Flat ground and a sheep two blocks off: the scout's herder wants its wheat in hand at once. */
    private static final WorldView WORLD = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            return y < Y;
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isWater(int x, int y, int z) {
            return false;
        }

        @Override
        public List<TrackedEntity> gameNear(Position center, double radius) {
            return List.of(new TrackedEntity(7, EntityTracker.SHEEP_TYPE_ID, new Position(AT.x() + 2, Y, AT.z())));
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }
    };

    /**
     * Alice on the mission, its wheat in the pack, and what its session was sent: each swap, by the tick it went - every
     * one the inventory's own (window 0), counted as the session counts them.
     */
    private static final class Scouting {
        final Inventory inventory = new Inventory();
        final Timings.Kept timings = new Timings.Kept(Hands.Routine.HERDER);
        final List<String> swaps = new ArrayList<>();
        int hotbar = -1;
        int tick;
        final PlaySession session = FakeSession.proxy((proxy, method, args) -> {
            if (method.getName().equals("swapWithHotbar")) {
                swaps.add(tick + " " + args[2] + " " + args[3]);
                hotbar = (Integer) args[3];
            }
            return method.getName().equals("clicksSent") ? swaps.size() : null;
        });
        final io.github.jayessdeesea.minecraft.bot.Hands.Turn turn;

        Scouting() {
            ScoutMissions missions = new ScoutMissions(why -> { }, line -> { }, () -> 0L);
            missions.give(MISSION);
            missions.order("Alpha", 0, List.of(new SoldierStatus("Alice", AT, new Order.Idle(), new Report.InPosition(), Optional.empty())),
                    Optional.of(MISSION.objective()), WORLD, false, new HashSet<>());
            inventory.setSlot(Inventory.MAIN_FIRST, new int[]{SimServer.itemOf(ItemClass.WHEAT), 2});
            turn = missions.turn("Alice", "Alpha", session, inventory, AT, WORLD, false, timings);
        }

        void tickTo(int last) {
            while (tick < last) {
                tick++;
                turn.tick(true);
            }
        }

        /** The server's answer to the swap: the wheat in the hotbar slot, then the full Contents counted. */
        void swapped() {
            inventory.setSlot(Inventory.HOTBAR_FIRST + hotbar, new int[]{inventory.itemAt(Inventory.MAIN_FIRST), 2});
            inventory.setSlot(Inventory.MAIN_FIRST, null);
            inventory.contentsAnswered();
        }
    }

    @Test
    void aSwapConfirmedIsTimedAndTheWheatHeld() {
        Scouting alice = new Scouting();

        alice.tickTo(1);
        alice.swapped();
        alice.tickTo(2);

        assertEquals(1, alice.swaps.size(), alice.swaps.toString());
        assertEquals(alice.hotbar, alice.inventory.heldHotbarSlot(), "the wheat in hand");
        assertEquals(List.of(new Timed("HERDER", "swap", "slot", 3, 1, Timed.Outcome.CONFIRMED)), alice.timings.takeTimings());
    }

    @Test
    void aSwapRefusedFailsAtOnceAndIsntSentAgainAtOnce() {
        Scouting alice = new Scouting();

        alice.tickTo(1);
        alice.inventory.contentsAnswered(); // a full Contents, the wheat where it was
        alice.tickTo(41);

        assertEquals(1, alice.swaps.size(), alice.swaps.toString());
        assertEquals(List.of(new Timed("HERDER", "swap", "slot", 3, 1, Timed.Outcome.REFUSED)), alice.timings.takeTimings());
    }

    @Test
    void aSwapAnsweredLateIsWaitedForAndAnOverrun() {
        Scouting alice = new Scouting();

        alice.tickTo(5);
        alice.swapped();
        alice.tickTo(6);

        assertEquals(1, alice.swaps.size(), alice.swaps.toString());
        List<Timed> timed = alice.timings.takeTimings();
        assertEquals(List.of(new Timed("HERDER", "swap", "slot", 3, 5, Timed.Outcome.CONFIRMED)), timed);
        assertTrue(timed.getFirst().note().overrun().isPresent(), "5 ticks is over 1.25 x 3");
    }

    @Test
    void aSwapNeverAnsweredFailsAtItsDeadlineAndIsntSentAgainAtOnce() {
        Scouting alice = new Scouting();

        alice.tickTo(80);

        assertEquals(1, alice.swaps.size(), "one swap in flight, then held off: " + alice.swaps);
        assertEquals(List.of(new Timed("HERDER", "swap", "slot", 3, 40, Timed.Outcome.UNANSWERED)), alice.timings.takeTimings());
    }

    /**
     * The pack's swap and the scout's go out in one tick, each answered by a Contents of its own, in order: the pack's
     * answer confirms the pack's and leaves the scout's waiting - never refused by an answer that isn't its own.
     */
    @Test
    void thePacksSwapAndTheScoutsInOneTickAreEachConfirmedByTheirOwn() {
        Scouting alice = new Scouting();
        int sword = SimServer.itemNamedOrMinus("stone_sword");
        alice.inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{sword, 1});
        Timings.Kept packed = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", alice.session, alice.inventory, packed);

        alice.tick = 1;
        pack.tick(true);
        alice.turn.tick(true);
        assertEquals(2, alice.swaps.size(), "both sent in the tick: " + alice.swaps);
        alice.inventory.setSlot(Inventory.HOTBAR_FIRST, new int[]{sword, 1}); // the pack's answer: the sword in the weapon's slot
        alice.inventory.setSlot(Inventory.MAIN_FIRST + 1, null);
        alice.inventory.contentsAnswered();
        alice.tick = 2;
        pack.tick(true);
        alice.turn.tick(true);
        assertEquals(List.of(), alice.timings.takeTimings(), "the scout's swap still waits for its own answer");
        alice.swapped();
        alice.tick = 3;
        pack.tick(true);
        alice.turn.tick(true);

        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 1, Timed.Outcome.CONFIRMED)), packed.takeTimings());
        assertEquals(List.of(new Timed("HERDER", "swap", "slot", 3, 2, Timed.Outcome.CONFIRMED)), alice.timings.takeTimings());
    }
}
