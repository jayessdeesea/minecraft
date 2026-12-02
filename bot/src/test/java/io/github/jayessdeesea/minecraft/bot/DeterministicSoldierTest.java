package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.nav.FallAllowance;
import io.github.jayessdeesea.minecraft.bot.world.HostileMobRegistry;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WeaponStats;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Condition;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Risk;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises {@link DeterministicSoldier} as a black box: construct it, feed it an order and a
 * fake {@code WorldView} ({@code terrain}/{@code withHostileAt} below), tick it, observe {@code
 * status()}. No Netty, no live server, no LLM -
 * see docs/architecture.md's \"Behavior modeling\" section on why this decision core is built to allow exactly
 * this.
 */
class DeterministicSoldierTest {

    @Test
    void aSoldierOnABlocksEdgeRoutesFromTheBlockItStandsOn() {
        // Flat ground at y=63, one block on it at (9, 64, 0); the soldier on its top, overhanging x=10.
        WorldView world = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y <= 63 || x == 9 && y == 64 && z == 0;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };

        assertEquals(new BlockPos(9, 65, 0), Ballistics.standingCell(world, new Position(10.2, 65, 0.5)),
                "the block's cell, not the open one its body overhangs");
        assertEquals(new BlockPos(5, 64, 0), Ballistics.standingCell(world, new Position(5.5, 64, 0.5)), "on the ground, its own");
    }

    /**
     * On farmland - a block 15/16 high - its feet are just under the next cell: it stands in that
     * one, not in the farmland. Live, farmers planned every route from inside the block they stood
     * on, and reported "no route" to the cell they were in.
     */
    @Test
    void aSoldierOnFarmlandStandsOverIt() {
        WorldView world = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y <= 62;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };

        assertEquals(new BlockPos(5, 63, 0), Ballistics.standingCell(world, new Position(5.5, 62.9375, 0.5)));
    }

    /**
     * A goal behind a wall whose way round is beyond one cheap search: the soldier searches wider
     * once the cheap plans gain no ground, and walks round. Live, two soldiers stood a day 80 blocks
     * out, every plan ending where they stood: "no route from (-80, 64, 122)".
     */
    @Test
    void aGoalBeyondOneSearchIsReachedRoundTheLongWay() {
        WorldView walled = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y <= GROUND - 1 || z == 10 && x >= -100 && x <= 100 && y >= GROUND && y <= GROUND + 2;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        DeterministicSoldier dana = new DeterministicSoldier("Dana", new Position(0.5, GROUND, 0.5));
        dana.receiveOrder(new Order.MoveTo(0.5, GROUND, 20.5, 1.5, 2, Risk.LOW));

        for (int i = 0; i < 8000; i++) {
            dana.tick(walled);
        }

        Position at = dana.status().position();
        assertTrue(Math.hypot(at.x() - 0.5, at.z() - 20.5) <= 2, "round the wall to the goal, not at " + at + ": " + dana.status().report());
    }

    /**
     * A goal beyond even the wide search, from inside a hollow bigger than a cheap search: the soldier
     * walks the leg the wide search found - out of the hollow, toward the goal - and searches on from
     * there, not back to the hollow's wall nearest the goal. Live, Ivy stood half an hour in two runs,
     * every goal 70 to 120 blocks west (backlog/long-routes.md).
     */
    @Test
    void aGoalBeyondTheWideSearchIsWalkedInLegs() {
        WorldView hollow = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                boolean wall = y >= GROUND && y <= GROUND + 2
                        && (x == 40 && Math.abs(z) <= 40 || Math.abs(z) == 40 && x >= -40 && x <= 40);
                return y <= GROUND - 1 || wall;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        DeterministicSoldier ivy = new DeterministicSoldier("Ivy", new Position(0.5, GROUND, 0.5));
        ivy.receiveOrder(new Order.MoveTo(600.5, GROUND, 0.5, 1.5, 2, Risk.LOW));

        for (int i = 0; i < 12_000; i++) {
            ivy.tick(hollow);
        }

        Position at = ivy.status().position();
        assertTrue(at.x() > 60, "out of the hollow and on east, not at " + at + ": " + ivy.status().report() + ", " + ivy.lastPlan());
    }

    /**
     * Put back by the server every time it reaches one cell - a block the server has and the model
     * doesn't - a soldier is stuck short of that cell three plans running and reports it as a snag,
     * once; walking freely it reports none. Live, one down the camp's mine was stuck short of one
     * cell 161 times in a quarter of an hour (backlog/world-model-stale.md).
     */
    @Test
    void putBackAtTheSameCellThreeTimesASoldierReportsItAsASnag() {
        WorldView flat = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < GROUND;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        DeterministicSoldier bob = new DeterministicSoldier("Bob", new Position(0.5, GROUND, 0.5));
        bob.receiveOrder(new Order.MoveTo(12.5, GROUND, 0.5, 1, 2, Risk.LOW));
        Optional<BlockPos> snag = Optional.empty();
        int corrections = 0;
        for (int i = 0; i < 4000 && snag.isEmpty(); i++) {
            bob.tick(flat);
            if (bob.status().position().x() >= 6.0) {
                bob.correctPosition(new Position(5.9, GROUND, 0.5)); // the server's wall the model doesn't show
                corrections++;
            }
            snag = bob.takeSnag();
        }

        assertTrue(snag.isPresent() && snag.get().x() == 6 && snag.get().y() == GROUND,
                "a cell of the wall it's put back from, after " + corrections + " corrections: " + snag);
        assertTrue(corrections >= DeterministicSoldier.SNAG_TRIES, "put back " + corrections + " times");

        DeterministicSoldier free = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        free.receiveOrder(new Order.MoveTo(12.5, GROUND, 0.5, 1, 2, Risk.LOW));
        for (int i = 0; i < 400; i++) {
            free.tick(flat);
            assertEquals(Optional.empty(), free.takeSnag(), "walking freely: no snag");
        }
    }

    @Test
    void trendsTowardTargetWhenUnobstructed() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(10, 64, 10));
        alice.receiveOrder(new Order.MoveTo(0, GROUND, 0, 1, 256, Risk.LOW));

        for (int i = 0; i < 10; i++) {
            alice.tick(terrain(false));
        }

        Position position = alice.status().position();
        assertTrue(position.x() < 10, "expected to have moved toward x=0, was " + position.x());
        assertTrue(position.z() < 10, "expected to have moved toward z=0, was " + position.z());
    }

    @Test
    void stopsWhenTheNextStepIsSolid() {
        DeterministicSoldier bob = new DeterministicSoldier("Bob", new Position(5, 64, 0));
        bob.receiveOrder(new Order.MoveTo(0, GROUND, 0, 1, 256, Risk.LOW));

        bob.tick(terrain(true));

        assertEquals(new Position(5, 64, 0), bob.status().position());
    }

    @Test
    void idleOrderProducesNoMovement() {
        DeterministicSoldier idle = new DeterministicSoldier("Idle", new Position(1, 64, 1));

        idle.tick(terrain(false));

        assertEquals(new Position(1, 64, 1), idle.status().position());
    }

    @Test
    void sprintsToAFarGoalAndWalksTheLastStretch() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportKit(RATIONED);
        alice.receiveOrder(new Order.MoveTo(-29.5, GROUND, 0.5, 1, 256, Risk.LOW, true));
        alice.tick(terrain(false)); // plans
        double before = alice.status().position().x();
        alice.tick(terrain(false));
        assertEquals(MovementRates.SPRINT_STEP, before - alice.status().position().x(), 1e-6, "30 blocks out: sprint");

        DeterministicSoldier bob = new DeterministicSoldier("Bob", new Position(0.5, GROUND, 0.5));
        bob.reportKit(RATIONED);
        bob.receiveOrder(new Order.MoveTo(-4.5, GROUND, 0.5, 1, 256, Risk.LOW, true));
        bob.tick(terrain(false));
        before = bob.status().position().x();
        bob.tick(terrain(false));
        assertTrue(before - bob.status().position().x() < MovementRates.SPRINT_STEP - 1e-6, "5 blocks out: walk");
        assertTrue(alice.sprinting(), "the server is told, so it charges for it");
        assertTrue(!bob.sprinting());
    }

    /** Carrying rations: food spent sprinting can be made up. */
    static final Kit RATIONED =
            new Kit(Optional.empty(), 0, 0, 0, 0, 0, 4);

    @Test
    void aRoutineWalkIsWalkedEvenFarAndWithRations() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportKit(RATIONED);
        alice.receiveOrder(new Order.MoveTo(-29.5, GROUND, 0.5, 1, 256, Risk.LOW));
        alice.tick(terrain(false));
        alice.tick(terrain(false));

        assertTrue(!alice.sprinting(), "walking costs no food, sprinting 0.1 a metre: routine walks are walked");
    }

    @Test
    void serverCorrectionReplacesPositionOnTheNextTickInsteadOfMoving() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0, 64, 0));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0, 1, 256, Risk.LOW));

        alice.correctPosition(new Position(100, 70, 100));
        alice.tick(terrain(false));
        assertEquals(new Position(100, 70, 100), alice.status().position());

        for (int i = 0; i < 40; i++) {
            alice.tick(terrain(false)); // falls from y=70 to the ground first, then plans and walks
        }
        assertEquals(GROUND, alice.status().position().y(), 1e-9);
        assertTrue(alice.status().position().x() < 100, "should resume following the order from the corrected spot");
    }

    @Test
    void fallsWithGravityAndLandsOnTheGround() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, 70, 0.5));

        alice.tick(terrain(false));
        assertTrue(alice.status().position().y() < 70, "should start falling");
        assertTrue(!alice.onGround());

        for (int i = 0; i < 40; i++) {
            alice.tick(terrain(false));
        }
        assertEquals(GROUND, alice.status().position().y(), 1e-9);
        assertTrue(alice.onGround());
    }

    @Test
    void walksOffALedgeAndFallsToTheLowerGround() {
        // Ground at 64 for x < 2, three blocks lower beyond it (the most the route planner will drop).
        WorldView ledge = blocks((x, y, z) -> y < (x < 2 ? GROUND : 61));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(1.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 60; i++) {
            alice.tick(ledge);
        }

        assertEquals(61, alice.status().position().y(), 1e-9);
        assertTrue(alice.onGround());
    }

    @Test
    void doesNotWalkOffACliff() {
        WorldView cliff = blocks((x, y, z) -> y < (x < 2 ? GROUND : 50));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 100; i++) {
            alice.tick(cliff);
        }

        assertEquals(GROUND, alice.status().position().y(), 1e-9, "a 14-block drop isn't a route");
    }

    @Test
    void takesADamagingDropOnlyWhenTheRiskAndItsHealthAllow() {
        // A 10-block cliff (7 damage) and nothing else: the lower ground is reachable only by falling.
        WorldView cliff = blocks((x, y, z) -> y < (x < 2 ? GROUND : GROUND - 10));
        Order.MoveTo low = new Order.MoveTo(10.5, GROUND - 10, 0.5, 1, 1, Risk.LOW);
        Order.MoveTo medium = new Order.MoveTo(10.5, GROUND - 10, 0.5, 1, 1, Risk.MEDIUM);

        assertEquals(GROUND - 10, afterTicks(cliff, medium, 20, 20).y(), 1e-9, "healthy, MEDIUM: 20 - 7 leaves 13 >= 10");
        assertEquals(GROUND, afterTicks(cliff, low, 20, 20).y(), 1e-9, "LOW never spends health");
        assertEquals(GROUND, afterTicks(cliff, medium, 15, 20).y(), 1e-9, "15 - 7 would leave 8 < 10");
        assertEquals(GROUND, afterTicks(cliff, medium, -1, 0).y(), 1e-9, "unknown health: spend none");
    }

    @Test
    void aCantcoUnderLowRiskSaysWhatARiskierOrderWouldCost() {
        WorldView cliff = blocks((x, y, z) -> y < (x < 2 ? GROUND : GROUND - 10));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportHealth(20, 20);
        alice.receiveOrder(new Order.MoveTo(10.5, GROUND - 10, 0.5, 1, 1, Risk.LOW));

        for (int i = 0; i < 400; i++) {
            alice.tick(cliff);
        }

        Report.Cantco cantco = assertInstanceOf(Report.Cantco.class, alice.status().report());
        assertTrue(cantco.reason().endsWith("a route with falls costing 7 of my 20 health exists (MEDIUM risk)"), cantco.reason());
    }

    /**
     * Held up on a route with no fall in it - a squadmate in the way - the CANTCO names no riskier order: live (field577),
     * 36 a block or two from their goal said "a route with falls costing 0 of my 20 health exists (MEDIUM risk)".
     */
    @Test
    void aCantcoHeldUpOnARouteWithNoFallAsksForNoRiskierOrder() {
        WorldView flat = blocks((x, y, z) -> y < GROUND);
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportHealth(20, 20);
        alice.receiveOrder(new Order.MoveTo(3.5, GROUND, 0.5, 0.3, 0.5, Risk.LOW));
        alice.tick(flat);

        String price = alice.priceOfARiskierRoute(flat, new io.github.jayessdeesea.minecraft.bot.nav.Pathfinder.Result(List.of(), false));

        assertEquals("; a route with no fall in it exists - held up on the way, not by the risk", price);
    }

    /** Where Alice ends up after 200 ticks under {@code order}, having reported {@code health} (-1: never). */
    static Position afterTicks(WorldView world, Order order, double health, int food) {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        if (health >= 0) {
            alice.reportHealth(health, food);
        }
        alice.receiveOrder(order);
        for (int i = 0; i < 200; i++) {
            alice.tick(world);
        }
        return alice.status().position();
    }

    @Test
    void aWellFedSoldierPricesDamageAtHalf() {
        DeterministicSoldier fed = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        fed.reportHealth(20, 20);
        DeterministicSoldier hungry = new DeterministicSoldier("Bob", new Position(0.5, GROUND, 0.5));
        hungry.reportHealth(20, 6);
        Order.MoveTo high = new Order.MoveTo(10.5, GROUND, 0.5, 1, 1, Risk.HIGH);

        assertEquals(new FallAllowance(16, Risk.HIGH.costPerHealth() / 2), fed.fallAllowance(high));
        assertEquals(new FallAllowance(16, Risk.HIGH.costPerHealth()), hungry.fallAllowance(high));
    }

    @Test
    void atLowRiskOnlyAMinorFallAndNotBelowFifteen() {
        DeterministicSoldier healthy = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        healthy.reportHealth(20, 6);
        DeterministicSoldier hurt = new DeterministicSoldier("Bob", new Position(0.5, GROUND, 0.5));
        hurt.reportHealth(16, 6);
        DeterministicSoldier wounded = new DeterministicSoldier("Carol", new Position(0.5, GROUND, 0.5));
        wounded.reportHealth(15, 6);
        Order.MoveTo low = new Order.MoveTo(10.5, GROUND, 0.5, 1, 1, Risk.LOW);

        assertEquals(new FallAllowance(3, Risk.LOW.costPerHealth()), healthy.fallAllowance(low), "3 at most, though 5 would leave 15");
        assertEquals(new FallAllowance(1, Risk.LOW.costPerHealth()), hurt.fallAllowance(low));
        assertEquals(FallAllowance.NONE, wounded.fallAllowance(low), "nothing that leaves less than 15");
    }

    @Test
    void routesAroundATree() {
        // A 2-high trunk at x=3 in a 3-wide band - straight-line walking used to stop dead here.
        WorldView tree = blocks((x, y, z) -> y < GROUND || (x == 3 && z >= -1 && z <= 1 && y < GROUND + 2));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(8.5, GROUND, 0.5, 1, 1, Risk.LOW));

        for (int i = 0; i < 200; i++) {
            alice.tick(tree);
        }

        Position end = alice.status().position();
        double cellCentreDistance = Math.hypot(Math.floor(end.x()) + 0.5 - 8.5, Math.floor(end.z()) + 0.5 - 0.5);
        assertTrue(cellCentreDistance <= 1, "should stand in a cell inside the zone past the tree: " + end);
    }

    @Test
    void reportsCantcoWhenStuckInAPit() {
        // A 5-deep pit around the soldier: no one-block steps out.
        WorldView pit = blocks((x, y, z) -> y < GROUND - 5 || (y < GROUND && (Math.abs(x) > 1 || Math.abs(z) > 1)));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND - 5, 0.5));
        alice.receiveOrder(new Order.MoveTo(20.5, GROUND, 0.5, 2, 2, Risk.LOW));

        for (int i = 0; i < DeterministicSoldier.REPLAN_TICKS * (DeterministicSoldier.CANTCO_AFTER_FAILED_PLANS + 1); i++) {
            alice.tick(pit);
        }

        assertTrue(alice.status().report() instanceof Report.Cantco, "should say it can't comply: " + alice.status().report());
    }

    @Test
    void aGenuinelyNewOrderClearsCantcoButSlotDriftDoesNot() {
        WorldView pit = blocks((x, y, z) -> y < GROUND - 5 || (y < GROUND && (Math.abs(x) > 1 || Math.abs(z) > 1)));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND - 5, 0.5));
        alice.receiveOrder(new Order.MoveTo(20.5, GROUND, 0.5, 2, 2, Risk.LOW));
        for (int i = 0; i < DeterministicSoldier.REPLAN_TICKS * (DeterministicSoldier.CANTCO_AFTER_FAILED_PLANS + 1); i++) {
            alice.tick(pit);
        }
        assertTrue(alice.status().report() instanceof Report.Cantco);

        alice.receiveOrder(new Order.MoveTo(21.5, GROUND, 0.5, 2, 2, Risk.LOW)); // drifted one block - same task
        alice.tick(pit);
        assertTrue(alice.status().report() instanceof Report.Cantco, "slot drift keeps the CANTCO");

        alice.receiveOrder(new Order.MoveTo(-20.5, GROUND, 0.5, 2, 2, Risk.LOW)); // somewhere else entirely
        alice.tick(pit);
        assertEquals(new Report.Moving(), alice.status().report(), "a new task gets a fresh assessment");
    }

    @Test
    void slidesAlongAWallInsteadOfSnaggingOnIt() {
        // A wall along z = 1 (z >= 1 solid at body height). Alice hugs it, off-centre, and is sent
        // east along it; a straight step toward a slightly-south target would clip the wall.
        WorldView wall = blocks((x, y, z) -> y < GROUND || (z >= 1 && y < GROUND + 2));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.69));
        alice.receiveOrder(new Order.MoveTo(8.5, GROUND, 0.5, 1, 1, Risk.LOW));

        for (int i = 0; i < 100; i++) {
            alice.tick(wall);
        }

        assertTrue(alice.status().position().x() > 7, "should slide east along the wall: " + alice.status().position());
    }

    /**
     * Along a wall one block high, hugging it off-centre, a route on the level is walked on the level: the snagged corner
     * slid along, never jumped onto - a jump costs hunger (live, field490-494: the force's biggest burn).
     */
    @Test
    void aRouteOnTheLevelSlidesAlongALowWallAndNeverJumpsOntoIt() {
        WorldView wall = blocks((x, y, z) -> y < GROUND || (z >= 1 && y < GROUND + 1));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.69));
        alice.receiveOrder(new Order.MoveTo(8.5, GROUND, 0.5, 1, 1, Risk.LOW));

        int airborne = 0;
        for (int i = 0; i < 100; i++) {
            alice.tick(wall);
            airborne += alice.onGround() ? 0 : 1;
        }

        assertTrue(alice.status().position().x() > 7, "along the wall: " + alice.status().position());
        assertEquals(0, airborne, "never off the ground");
    }

    @Test
    void countsDeathsFromAliveButNotADeathCarriedOverFromAnEarlierRun() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        assertTrue(alice.status().condition().isEmpty(), "nothing reported yet");

        alice.reportHealth(0, 19); // joined dead
        alice.reportHealth(20, 20); // respawned
        alice.reportHealth(7, 15);
        alice.reportHealth(0, 15); // killed
        alice.reportHealth(20, 20);

        assertEquals(new Condition(20, 20, 1, Optional.empty()), alice.status().condition().orElseThrow());
    }

    @Test
    void reportsMovingThenInPosition() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(5.5, GROUND, 0.5, 1, 1, Risk.LOW));

        alice.tick(terrain(false));
        assertEquals(new Report.Moving(), alice.status().report());

        for (int i = 0; i < 100; i++) {
            alice.tick(terrain(false));
        }
        assertEquals(new Report.InPosition(), alice.status().report());
    }

    @Test
    void reportsContact() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0, 64, 0));

        alice.tick(withHostileAt(new Position(3, 64, 0), false));

        assertEquals(new Report.InContact(1), alice.status().report());
    }

    @Test
    void stopsAnywhereInsideTheToleranceZone() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(20.5, GROUND, 0.5, 10, 2, Risk.LOW));

        for (int i = 0; i < 200; i++) {
            alice.tick(terrain(false));
        }

        double x = alice.status().position().x();
        assertTrue(x >= 10 && x < 13, "should stop just inside the zone's near edge, not its centre: " + x);
    }

    @Test
    void jumpsUpAOneBlockStep() {
        // One block higher from x >= 2.
        WorldView step = blocks((x, y, z) -> y < (x < 2 ? GROUND : GROUND + 1));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(1.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 40; i++) {
            alice.tick(step);
        }

        assertTrue(alice.status().position().x() > 3, "should have climbed and kept walking");
        assertEquals(GROUND + 1, alice.status().position().y(), 1e-9);
    }

    @Test
    void swimsARiverHeadAboveWaterAndClimbsOutOnTheFarBank() {
        // A river 3 wide at x=2..4, 2 deep, its surface at GROUND-1; banks a block above it.
        WorldView river = new WorldView() {
            private boolean water(int x, int y) {
                return x >= 2 && x <= 4 && y >= GROUND - 2 && y <= GROUND - 1;
            }

            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < GROUND && !water(x, y);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return water(x, y);
            }

            @Override
            public boolean isWater(int x, int y, int z) {
                return water(x, y);
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(7.5, GROUND, 0.5, 0.5, 1, Risk.LOW));

        double lowest = GROUND;
        for (int i = 0; i < 300 && !(alice.status().report() instanceof Report.InPosition); i++) {
            alice.tick(river);
            lowest = Math.min(lowest, alice.status().position().y());
        }

        assertInstanceOf(Report.InPosition.class, alice.status().report(), "across: " + alice.status().position());
        assertEquals(GROUND, alice.status().position().y(), 1e-9, "on the far bank");
        assertTrue(lowest >= GROUND - 1, "the head stays out: the feet never sink below the top block of water, lowest " + lowest);
    }

    @Test
    void stopsAtATwoBlockWall() {
        WorldView wall = blocks((x, y, z) -> y < GROUND || (x >= 2 && y < GROUND + 2));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(1.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 40; i++) {
            alice.tick(wall);
        }

        assertTrue(alice.status().position().x() < 2, "should not pass the wall");
        assertEquals(GROUND, alice.status().position().y(), 1e-9);
    }

    @Test
    void stopsAtAHeadHeightObstacle() {
        // Clear at foot level, solid at head level from x >= 2 (e.g. an overhang).
        WorldView overhang = blocks((x, y, z) -> y < GROUND || (x >= 2 && y == GROUND + 1));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(1.5, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 20; i++) {
            alice.tick(overhang);
        }

        assertTrue(alice.status().position().x() < 2, "the body doesn't fit under the overhang");
    }

    @Test
    void theBodyIsSixTenthsWideNotAPoint() {
        // Wall at x >= 2; the centre can get no closer than x = 1.7.
        WorldView wall = blocks((x, y, z) -> y < GROUND || (x >= 2 && y < GROUND + 2));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(1.0, GROUND, 0.5));
        alice.receiveOrder(new Order.MoveTo(10, GROUND, 0.5, 1, 256, Risk.LOW));

        for (int i = 0; i < 20; i++) {
            alice.tick(wall);
        }

        assertTrue(alice.status().position().x() <= 1.7 + 1e-9, "was " + alice.status().position().x());
    }

    @Test
    void standsOnALedgeWhileAnyPartOfTheFootprintIsSupported() {
        // Ground only for x < 2; centre at 2.2 still has its x in [1.9, 2.5) over the edge block.
        WorldView ledge = blocks((x, y, z) -> x < 2 && y < GROUND);
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(2.2, GROUND, 0.5));

        alice.tick(ledge);

        assertEquals(GROUND, alice.status().position().y(), 1e-9);
    }

    /** Flat ground (solid below y=64); at and above it, every block is {@code solid} or not. No hostiles. */
    @Test
    void withCobblestoneItPillarsUpAWallTooHighToStepUp() {
        // A wall three blocks high from x=3 east, its top at y=67.
        Set<BlockPos> placed = new HashSet<>();
        WorldView cliff = blocks((x, y, z) -> y < GROUND || x >= 3 && y < GROUND + 3 || placed.contains(new BlockPos(x, y, z)));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportKit(new Kit(Optional.of("wooden_sword"), 0, 0, 0, 0, 16));
        alice.receiveOrder(new Order.MoveTo(5.5, GROUND + 3, 0.5, 0.5, 0.5, Risk.LOW));

        for (int tick = 0; tick < 400; tick++) {
            alice.tick(cliff);
            alice.takePlacement().ifPresent(placed::add); // the server takes it
        }

        assertEquals(new Report.InPosition(), alice.status().report(), "on top: " + alice.status().position());
        // Two blocks up beside the wall, then an ordinary step up onto its top.
        assertEquals(Set.of(new BlockPos(2, GROUND, 0), new BlockPos(2, GROUND + 1, 0)), placed);
    }

    @Test
    void withDirtItBuildsItsWayDownASheerDropRatherThanFall() {
        // On a tower's top at y=74, ten blocks over flat ground; the order is to the ground below.
        Set<BlockPos> placed = new HashSet<>();
        WorldView tower = blocks((x, y, z) -> y < GROUND || x <= 0 && y < GROUND + 10 || placed.contains(new BlockPos(x, y, z)));
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(-0.5, GROUND + 10, 0.5));
        alice.reportKit(new Kit(Optional.of("wooden_sword"), 0, 0, 0, 0, 0, 0, false, false, 32, false));
        alice.reportHealth(20, 20);
        alice.receiveOrder(new Order.MoveTo(8.5, GROUND, 0.5, 1, 0.5, Risk.HIGH));

        double resting = alice.status().position().y();
        double previous = resting;
        for (int tick = 0; tick < 2000; tick++) {
            alice.tick(tower);
            alice.takePlacement().ifPresent(placed::add); // the server takes it
            double y = alice.status().position().y();
            if (y == previous) {
                assertTrue(resting - y <= 3 + 1e-9, "fell from " + resting + " to " + y); // three is unhurt
                resting = y;
            }
            previous = y;
        }

        assertEquals(new Report.InPosition(), alice.status().report(), "at the bottom: " + alice.status().position());
        assertTrue(!placed.isEmpty());
    }

    @Test
    void withoutBlocksAWallTooHighToStepUpHasNoRoute() {
        WorldView cliff = blocks((x, y, z) -> y < GROUND || x >= 3 && y < GROUND + 3);
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, GROUND, 0.5));
        alice.reportKit(new Kit(Optional.of("wooden_sword"), 0, 0));
        alice.receiveOrder(new Order.MoveTo(5.5, GROUND + 3, 0.5, 0.5, 0.5, Risk.LOW));

        for (int tick = 0; tick < 400; tick++) {
            alice.tick(cliff);
            assertTrue(alice.takePlacement().isEmpty());
        }

        assertTrue(alice.status().report() instanceof Report.Cantco, "" + alice.status().report());
    }

    static WorldView terrain(boolean solid) {
        return blocks((x, y, z) -> y < GROUND || solid);
    }

    static final int GROUND = 64;

    interface Blocks {
        boolean isSolid(int x, int y, int z);
    }

    static WorldView blocks(Blocks blocks) {
        return new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return blocks.isSolid(x, y, z);
            }

            @Override

            public boolean isHazard(int x, int y, int z) {

                return false;

            }


            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
    }

    /** A fake {@link WorldView} with one hostile, honoring the radius the soldier asks for. */
    static WorldView withHostileAt(Position hostile, boolean everythingSolid) {
        return withHostileAt(hostile, (x, y, z) -> y < GROUND || everythingSolid);
    }

    /** Which cells are solid. */
    interface Solid {
        boolean at(int x, int y, int z);
    }

    static WorldView withHostileAt(Position hostile, Solid solid) {
        return new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return solid.at(x, y, z);
            }

            @Override

            public boolean isHazard(int x, int y, int z) {

                return false;

            }


            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                double distance = Math.sqrt(Math.pow(hostile.x() - center.x(), 2)
                        + Math.pow(hostile.y() - center.y(), 2) + Math.pow(hostile.z() - center.z(), 2));
                return distance <= radius ? List.of(new TrackedEntity(1, 154, hostile)) : List.of();
            }
        };
    }

    @Test
    void stopsAdvancingOnceCloseEnoughToTarget() {
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.1, 64, 0));
        alice.receiveOrder(new Order.MoveTo(0, GROUND, 0, 1, 256, Risk.LOW));

        alice.tick(terrain(false));

        assertEquals(new Position(0.1, 64, 0), alice.status().position());
    }

    /**
     * The ledger's baseline (backlog/simulator-fidelity.md): a walk of 40 blocks over flat open ground, its ticks a step
     * planned - the simulation's own rate, which the live garrison's routes are set against ({@link Trip}).
     */
    @Test
    void aFlatWalksTicksAStepIsTheLedgersBaseline() {
        WorldView flat = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < GROUND;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        DeterministicSoldier carl = new DeterministicSoldier("Carl", new Position(0.5, GROUND, 0.5));
        carl.receiveOrder(new Order.MoveTo(40.5, GROUND, 0.5, 0.5, 1, Risk.LOW));
        Optional<Trip> trip = Optional.empty();
        for (int i = 0; i < 4000 && trip.isEmpty(); i++) {
            carl.tick(flat);
            trip = carl.takeTrip();
        }

        assertTrue(trip.isPresent(), "walked: " + carl.status());
        double rate = (double) trip.get().ticks() / trip.get().planned();
        assertTrue(Math.abs(rate - Trip.FLAT_TICKS_A_STEP) <= 0.1 * Trip.FLAT_TICKS_A_STEP, rate + " ticks a step, the baseline " + Trip.FLAT_TICKS_A_STEP);
    }

    /**
     * Boxed in on a lip over a skeleton 5 below, the server putting it back to one point each second tick (operator,
     * 2026-11-28): straight away, then a walk to cover, then held with an alert that counts the set-backs - each try
     * said once, none tried again, inside about three seconds.
     */
    @Test
    void putBackOnALipItTriesTwoWaysOffThenHoldsAndAlerts() {
        Position skeleton = new Position(6.5, GROUND - 5, 0.5);
        WorldView lip = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < (x < 1 ? GROUND : GROUND - 5);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return center.distanceTo(skeleton) <= radius
                        ? List.of(new TrackedEntity(1, HostileMobRegistry.typeIdOf("skeleton"), skeleton)) : List.of();
            }
        };
        Position stand = new Position(0.5, GROUND, 0.5);
        DeterministicSoldier fran = new DeterministicSoldier("Fran", stand);
        fran.reportKit(new Kit(Optional.of("stone_sword"), 0, 0));
        double health = 20;
        fran.reportHealth(health, 20);
        int tick = 0;
        for (; tick < 100 && fran.offTheLipSaid().size() < 4; tick++) {
            if (tick % 2 == 1) {
                fran.correctPosition(stand); // the server's ground the model doesn't show
            }
            if (tick % 10 == 0) {
                fran.reportHealth(health -= 0.5, 20); // shot at where it stands
            }
            fran.tick(lip);
        }

        List<io.github.jayessdeesea.minecraft.command.telemetry.Incident.Note> said = fran.offTheLipSaid();
        assertEquals(4, said.size(), "after " + tick + " ticks: " + said);
        assertEquals(List.of("CONTACT off the lip 1", "CONTACT off the lip 2", "CONTACT off the lip 3", "ALERT no way off the lip 3"),
                said.stream().map(n -> n.kind() + " " + n.what() + " " + n.detail().getOrDefault("try", n.detail().get("tries"))).toList());
        assertTrue((int) said.get(3).detail().get("set_backs") > 0, "the server's set-backs counted: " + said.get(3));
        assertTrue(fran.takeContacts().containsAll(said), "taken with its contacts, for its state to stamp");
        assertTrue(tick <= 80, "said in " + tick + " ticks");
        for (int i = 0; i < 40; i++) {
            fran.tick(lip);
        }
        assertEquals(said, fran.offTheLipSaid(), "held: nothing tried again");
    }

    /**
     * A report keeps the tasking it was first made under while it stands: set again the same under a new tasking it keeps
     * its stamp; a changed report takes the new one.
     */
    @Test
    void aReportsStampSticksWhileTheReportStands() {
        DeterministicSoldier eve = soldier();
        eve.task(S1, NOTHING);
        eve.task(S2, NOTHING);
        assertEquals(S1, eve.reported().tasking(), "the same report under a new tasking");
        eve.task(S2, new Report.Cantco("no stone in reach"));
        assertEquals(S2, eve.reported().tasking(), "a changed report");
    }

    // The stamp rides on the report sent (backlog/cantco-register.md, Fix 1, "The stamp"): the routine's, or the Mover's.

    private static final Optional<String> S1 = Optional.of("S-1");
    private static final Optional<String> S2 = Optional.of("S-2");
    private static final Report NOTHING = new Report.Cantco("nothing left to gather");
    private static final Report NR = new Report.Cantco("no route from (0, 64, 0) to within 1 of (9, 64, 9)");

    private static DeterministicSoldier soldier() {
        return new DeterministicSoldier("Eve", new Position(0.5, GROUND, 0.5));
    }

    /** D1: nothing busy under S-1 and S-2, then the Mover's no-route CANTCO: it's sent under S-2. */
    @Test
    void theMoversCantcoWithNothingBusyTakesTheTaskingItsSentUnder() {
        DeterministicSoldier eve = soldier();
        eve.task(S1, null);
        eve.task(S2, null);
        eve.report = NR;
        assertEquals(S2, eve.reported().tasking());
    }

    /** D2: a routine's report under S-1 and S-2, then the Mover's no-route CANTCO, which outranks it: sent under S-2. */
    @Test
    void theMoversCantcoOverARoutinesReportTakesTheTaskingItsSentUnder() {
        DeterministicSoldier eve = soldier();
        eve.task(S1, new Report.Fortifying());
        eve.task(S2, new Report.Fortifying());
        eve.report = NR;
        assertEquals(S2, eve.reported().tasking());
    }

    /** D3: a CANTCO first sent under no tasking keeps none while it stands (decision 17). */
    @Test
    void aReportSentUnderNoneKeepsNoneWhileItStands() {
        DeterministicSoldier gus = soldier();
        gus.task(Optional.empty(), NOTHING);
        gus.task(S1, NOTHING);
        assertEquals(Optional.empty(), gus.reported().tasking());
    }

    /** D4: the Mover's no-route CANTCO sent under S-1 keeps S-1 while it stands. */
    @Test
    void theMoversCantcoKeepsTheTaskingItWasFirstSentUnder() {
        DeterministicSoldier eve = soldier();
        eve.report = NR;
        eve.task(S1, null);
        eve.task(S2, null);
        assertEquals(S1, eve.reported().tasking());
    }

    /** D5: a contact in between neither takes nor breaks the stamp: the CANTCO sent again keeps S-1. */
    @Test
    void aContactInBetweenNeitherTakesNorBreaksTheStamp() {
        DeterministicSoldier eve = soldier();
        eve.task(S1, NOTHING);
        eve.report = new Report.InContact(1);
        eve.task(S2, NOTHING);
        eve.report = new Report.Moving();
        eve.task(S2, NOTHING);
        assertEquals(S1, eve.reported().tasking());
    }
}
