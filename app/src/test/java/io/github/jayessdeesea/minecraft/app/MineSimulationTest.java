package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.supply.Staircase;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.Foothold;
import io.github.jayessdeesea.minecraft.command.Keep;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.ai.SquadLeaderPrompts;
import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.flat;
import static io.github.jayessdeesea.minecraft.app.SimSquad.scripted;
import static io.github.jayessdeesea.minecraft.app.SimSquad.squadLeader;
import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.pitInCamp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mine in the squad simulation: cut to the iron, kept across restarts, worked by night, its landing and its shaft. */
@Tag("slow")
class MineSimulationTest {

    @TempDir
    Path state;

    @BeforeEach
    void nameTheScenario(TestInfo test) {
        ThreadContext.put("scenario", test.getTestMethod().map(Method::getName).orElse("unnamed"));
    }

    @AfterEach
    void endTheScenario() {
        ThreadContext.remove("scenario");
    }

    /** Runs Alpha, four soldiers with stone pickaxes, on MINE at x=4 z=4 for 15 simulated minutes. */
    private SimServer mine(SimServer.Terrain ground) {
        return mine(ground, List.of(
                new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                new int[]{38, SimServer.ITEM_BREAD, 16}));
    }

    /** As {@link #mine(SimServer.Terrain)}, each soldier carrying {@code kit}: [slot, item, count] each. */
    private SimServer mine(SimServer.Terrain ground, List<int[]> kit) {
        return mine(ground, kit, Integer.MAX_VALUE);
    }

    /** As {@link #mine(SimServer.Terrain, List)}, each pickaxe carried worn down to {@code usesLeft}. */
    private SimServer mine(SimServer.Terrain ground, List<int[]> kit, int usesLeft) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, ground, 1000); // morning
        Position head = new Position(4, 16, 4);
        Roster roster = new Roster("Alpha:Alice,Bob,Carol,Dana");
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", head,
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4)).home("")
                .kit(kit)
                .build(state);
        sim.runner.run();
        if (usesLeft != Integer.MAX_VALUE) {
            clock.advance(1_000); // joined
            ALPHA.forEach(n -> server.wear(n, usesLeft));
        }
        clock.advance(15 * 60_000);
        return server;
    }

    static final List<String> ALPHA = List.of("Alice", "Bob", "Carol", "Dana");

static void assertMinedToTheIron(SimServer server) {
        int iron = ALPHA.stream().mapToInt(n -> server.count(n, SimServer.ITEM_RAW_IRON)).sum();
        int cobblestone = ALPHA.stream().mapToInt(n -> server.count(n, SimServer.ITEM_COBBLESTONE)).sum();
        assertTrue(iron > 0, "raw iron carried: " + iron + "; last server events: "
                + server.log.subList(Math.max(0, server.log.size() - 10), server.log.size()));
        assertTrue(cobblestone > 0, "cobblestone carried: " + cobblestone);
    }

    /** Flat, with a shaft 6 deep down the 3x3 columns round the camp's mine head, (4, -4) from its centre. */
    static int shaftAtTheMineHead(int x, int y, int z) {
        return x >= 3 && x <= 5 && z >= -5 && z <= -3 && y > GROUND - 6 && y <= GROUND ? SimServer.AIR : flat(x, y, z);
    }

    /**
     * A mining squad's soldier sealed in a pocket away from the mine digs the drill's stair up out of it: the mine's orders
     * stand over the drill's for its miners in their galleries, not for one cut off elsewhere. Live (field671-676), Eli in
     * a pocket at y=33, 60 blocks from Bravo's mine, had a stair up of 94 blocks laid out at every restart and never cut
     * a block of it - each turn given the mine's walk instead, at LOW, "no route" - three hours where he stood.
     */
    @Test
    void aMinerSealedInAPocketAwayFromTheMineDigsItsStairUp() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, (x, y, z) -> x >= 40 && x <= 45 && z == 40 && y >= GROUND - 25 && y <= GROUND - 24
                ? SimServer.AIR : flat(x, y, z), 1000);
        Position head = new Position(4, 16, 4);
        Roster roster = new Roster("Alpha:Alice,Bob,Carol,Dana");
        SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", head,
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4)).home("")
                .connector(n -> n.equals("Dana") ? new PlayerPosition(40.5, GROUND - 25, 40.5) : new PlayerPosition(0.5, GROUND + 1, 0.5),
                        n -> List.of(new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                                new int[]{38, SimServer.ITEM_BREAD, 16}))
                .start(state);

        clock.advance(15 * 60_000);

        List<String> log = Files.readAllLines(Path.of("target", "sim", "aMinerSealedInAPocketAwayFromTheMineDigsItsStairUp.log"));
        // Out, then down the mine with its squad: where it ends is the mine's, so the drill's own word for it.
        assertTrue(log.stream().anyMatch(l -> l.contains("RECOVERY: the stair up for Dana is dug")), "Dana's stair up dug: "
                + server.log.stream().filter(e -> e.contains("Dana")).limit(12).toList() + "; at " + server.position("Dana"));
        assertTrue(server.log.stream().anyMatch(e -> e.startsWith("Dana dug") && e.endsWith(",40") && e.matches(".* at -?\\d+,6[0-3],40")),
                "its top cut at the surface: " + server.log.stream().filter(e -> e.startsWith("Dana dug")).reduce((x, y) -> y).orElse("none"));
    }

    /** The mine's stairs the sim sites at x=4 z=4 on flat ground, and the step they stop over a hollow at. */
    static final Staircase STOPPED = Staircase.well(0, 0, GROUND + 1, 16);
    static final int STOP = 20;

    /**
     * Flat, with a hollow under step {@link #STOP} of the mine's stairs too wide for anything to bridge, sealed in the
     * rock, and an open pocket at the level's bottom where branch 2 starts.
     */
    static int stoppedOverAHollow(int x, int y, int z) {
        int floor = STOPPED.step(STOP).y() - 1;
        BlockPos root = STOPPED.cuts().stream().filter(c -> c.tunnel() == 2).findFirst().orElseThrow().stand();
        boolean hollow = x >= 2 && x <= 13 && z >= 2 && z <= 13 && y <= floor && y > floor - 10;
        boolean pocket = x == root.x() && z == root.z() && y >= root.y() && y <= root.y() + 1;
        return hollow || pocket ? SimServer.AIR : flat(x, y, z);
    }

    /**
     * Four with pickaxes on MINE, two to a level, the stairs stopped over a hollow nothing bridges and branch 2's stand
     * open below: the level's second cutter (Bob: a level's places go by name, Alice and Bob the first level's) is sent
     * to no tunnel past the stop, waits on the stairs above it, and nobody reports "no route".
     */
    @Test
    void aBranchCrewAboveStairsThatStopShortWaitsOnThem() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, MineSimulationTest::stoppedOverAHollow, 1000);
        SimSquad.of(clock, server, new Roster("Alpha:Alice,Bob,Carol,Dana"))
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4)).home("")
                .kit(List.of(new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .build(state).runner.run();

        clock.advance(10 * 60_000);

        List<JsonNode> statuses = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("target", "sim", "aBranchCrewAboveStairsThatStopShortWaitsOnThem.log"))) {
            if (line.contains("[Event] {\"table\":\"status\"")) {
                statuses.add(new ObjectMapper().readTree(line.substring(line.indexOf('{'))).get("row"));
            }
        }
        int stop = STOPPED.step(STOP).y();
        List<String> noRoute = statuses.stream().filter(r -> r.get("report").asText().startsWith("Cantco[reason=no route"))
                .map(r -> r.get("unit").asText()).toList();
        assertEquals(List.of(), noRoute, "nobody's \"no route\"");
        List<JsonNode> bob = statuses.stream().filter(r -> r.get("unit").asText().equals("Bob")).toList();
        List<String> below = bob.stream().map(r -> r.get("order_said").asText()).filter(o -> o.matches("MoveTo \\(-?\\d+, -?\\d+, -?\\d+\\)")
                && Integer.parseInt(o.split("[(), ]+")[2]) < stop).distinct().toList();
        assertEquals(List.of(), below, "Bob never ordered below the stop at y=" + stop);
        assertEquals(List.of(), bob.stream().map(r -> r.get("report").asText()).filter(r -> r.startsWith("Cantco")).distinct().toList(),
                "Bob raises no CANTCO: the stop is Alice's to say");
        // Alice stopped, Bob - place 1 of the first level - waits on its first step, as StairsWalk.atTheHead has it.
        PlayerPosition at = server.position("Bob");
        BlockPos first = STOPPED.step(0);
        assertTrue(Math.floor(at.x()) == first.x() && Math.floor(at.z()) == first.z() && Math.abs(at.y() - first.y()) < 1,
                "Bob on the stairs' first step " + first + ", not at " + at);
    }

    @Test
    void aSquadWithPickaxesCutsTheMineDownToTheIron() {
        assertMinedToTheIron(mine(SquadSimulationTest::flat));
    }

    /**
     * As at the camp, live: the objective's x and z beside a pond. The stairs can't be cut next to
     * water, so the mine has to go where they can.
     */
    @Test
    void aMineObjectiveBesideAPondIsCutClearOfTheWater() {
        assertMinedToTheIron(mine((x, y, z) -> x >= 5 && x <= 9 && z >= 0 && z <= 8 && y >= 60 && y <= GROUND
                ? SimServer.WATER : flat(x, y, z)));
    }

    /** Flat, with a cavern six deep under the whole site at y=46..51: wider and deeper than a stair's bridge reaches. */
    static int hollowUnderTheStairs(int x, int y, int z) {
        return x >= -24 && x <= 32 && z >= -24 && z <= 32 && y >= GROUND - 17 && y <= GROUND - 12 ? SimServer.AIR : flat(x, y, z);
    }

    /** Not fixed yet: a squad whose stairs stopped over a hollow says nothing up the chain. Commit 2 of backlog/cantco-register.md. */
    private static final boolean HOLLOW_SQUAD_CANTCO_KNOWN = true;
    /** Not fixed yet: the cutter's CANTCO isn't counted, so no [Retry] is said. Commit 4 of backlog/cantco-register.md. */
    private static final boolean HOLLOW_RETRY_KNOWN = true;

    /**
     * A stair stopped over a hollow it can't floor, cobblestone carried (operator, 2026-11-28, decision 1): the squad waits
     * at the head and says so up the chain - its CANTCO reaches the platoon leader - and the cutter's CANTCO is counted
     * with [Retry], which takes the reliefs at 5, 10 and 20 min, so 50 minutes are run. Live (field749), two cutters stood
     * on one such stop for 11 hours, said to nobody. That no task but the mine is CANTCO'd on the stairs' reason is
     * vacuous here: no camp, so no police call hands a cutter a dig and no other task is given - the misfiling is
     * TaskRegisterTest's rows.
     */
    @Test
    void aStairStoppedOverAHollowItCantFloorWaitsAtTheHeadAndSaysSo() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, MineSimulationTest::hollowUnderTheStairs, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob,Carol,Dana");
        ChainOfCommand chain = new ChainOfCommand(scripted(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())), squadLeader(new Position(4, GROUND + 1, 4)),
                SquadLeaderPrompts.read(new ClassPathResource("prompts/squad-leader-system-prompt.md"),
                        new ClassPathResource("prompts/squad-leader-user-prompt.md")), roster, false, clock);
        new SoldierRunner(chain, new OperatorOrders(""), "", roster, false, "", state.toString())
                .simulated(clock, server.connector(new PlayerPosition(0.5, GROUND + 1, 0.5), List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}, new int[]{9, SimServer.ITEM_COBBLESTONE, 64})))
                .run();

        clock.advance(50 * 60_000);

        List<String> log = Files.readAllLines(Path.of("target", "sim", "aStairStoppedOverAHollowItCantFloorWaitsAtTheHeadAndSaysSo.log"));
        String stop = "can't cut the staircase further: no floor under step 12";
        List<String> cantcos = log.stream().filter(l -> l.contains("\"table\":\"order_event\"") && l.contains("\"event\":\"cantco\"")).toList();
        assertTrue(cantcos.stream().anyMatch(l -> l.contains("\"unit\":\"Alice\"") && l.contains("\"kind\":\"cut the mine\"")
                && l.contains("\"reason\":\"" + stop) && l.contains("nothing solid")), "the stairs stopped over the hollow: " + cantcos);
        assertEquals(GROUND + 1, server.position("Alice").y(), 0.5, "the cutter waits at the head");
        assertEquals(List.of(), cantcos.stream().filter(l -> l.contains("\"echelon\":\"soldier\"") && !l.contains("\"kind\":\"cut the mine\"")
                && l.contains("can't cut the staircase")).toList(), "no task CANTCO'd on the stairs' reason");
        List<String> upTheChain = log.stream().filter(l -> l.contains("[Alpha -> PL] CANTCO") && l.contains("can't cut the staircase")).toList();
        KnownFailure.eval("mine/hollow-squad-cantco", !upTheChain.isEmpty(), HOLLOW_SQUAD_CANTCO_KNOWN,
                upTheChain.size() + " CANTCO(s) on the stop from Alpha to the platoon leader");
        List<String> retries = log.stream().filter(l -> l.contains("[Retry]") && l.contains("can't cut the staircase")).toList();
        KnownFailure.eval("mine/hollow-retry", !retries.isEmpty(), HOLLOW_RETRY_KNOWN, retries.size() + " [Retry] line(s) on the stop");
    }

    /** As live: nobody carries a pickaxe. Each has logs to make one, and the squad has to before it can mine. */
    @Test
    void aSquadWithNoPickaxeMakesOneAndCutsTheMine() {
        assertMinedToTheIron(mine(SquadSimulationTest::flat, List.of(
                new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                new int[]{37, SimServer.ITEM_BREAD, 16},
                new int[]{9, SimServer.ITEM_OAK_LOG, 8})));
    }

    /**
     * As live: the cutter's pickaxe wore out halfway down, and with no room on the stairs for a
     * table, a soldier with cobblestone, sticks and a table couldn't make another. Every pickaxe
     * here is a stone one with a few blocks left in it, and nobody carries logs: the squad goes
     * through all four before the bottom, and makes the next from the stairs' own cobblestone.
     */
    @Test
    void pickaxesWornOutOnTheWayDownAreMadeAgainFromTheStairsOwnStone() {
        SimServer server = mine(SquadSimulationTest::flat, List.of(
                new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                new int[]{37, SimServer.ITEM_BREAD, 16},
                new int[]{38, SimServer.ITEM_WOODEN_SWORD, 1},
                new int[]{9, SimServer.itemOf(ItemClassRegistry.ItemClass.CRAFTING_TABLE), 1},
                new int[]{10, SimServer.itemOf(ItemClassRegistry.ItemClass.STICK), 8}), 12);
        assertTrue(server.log.stream().filter(l -> l.endsWith("'s pickaxe broke")).count() >= 4,
                "every pickaxe wore out: " + server.log.stream().filter(l -> l.endsWith("'s pickaxe broke")).toList());
        assertMinedToTheIron(server);
    }

    /**
     * The operator's night rule with two squads: dusk falls, Alpha holds the camp and Bravo goes down
     * the camp's mine (docs/echelons/platoon-leader/operator-rules.md). In the dark nobody of Bravo stands at the top.
     */
    @Test
    void atNightTheSecondSquadWorksTheCampsMineBelowGround() {
        new PhaseBook(new WallStore(state, "chests")).keep(io.github.jayessdeesea.minecraft.command.Phase.BUILDUP, 0); // the night shift mines
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 11_000); // an hour before dusk
        Roster roster = new Roster("Alpha:Alice,Bob;Bravo:Carol,Dana");
        Position camp = new Position(0, GROUND + 1, 0);
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())).leaderAt(camp).shelterAtNight(true)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        new int[]{9, SimServer.ITEM_OAK_LOG, 16},
                        new int[]{10, SimServer.ITEM_DIRT, 64}))
                .build(state);
        sim.runner.run();

        // To midnight: dusk is at tick 13178, an hour of game time is 1000 ticks.
        clock.advance((18_000 - 11_000) * 50L);

        List<String> atTheTop = List.of("Carol", "Dana").stream()
                .filter(n -> server.position(n).y() >= GROUND).toList();
        assertTrue(atTheTop.isEmpty(), "Bravo at the top at midnight: " + atTheTop + " - "
                + List.of("Carol", "Dana").stream().map(n -> n + " at " + server.position(n)).toList());
    }

    /**
     * The camp's mine is the camp's, whatever the squads' tasks: a squad keeping the camp with no
     * MINE order leaves the shaft open. Without it, the camp's fill would have poured dirt down it.
     */
    @Test
    void theCampsMineIsLeftOpenByAnIdleSquadKeepingTheCamp() {
        List<BlockPos> shaft = new ArrayList<>();
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                for (int y = GROUND - 5; y <= GROUND; y++) {
                    shaft.add(new BlockPos(x, y, z));
                }
            }
        }
        Staircase kept = new Staircase(
                new BlockPos(4, GROUND + 1, 4), GROUND - 5);
        new WallStore(state, "stairs").save("0,0", List.of(kept.head(), kept.step(kept.steps() - 1)));
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::pitInCamp, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob");
        Position camp = new Position(0, GROUND + 1, 0);
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())).leaderAt(camp)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        new int[]{10, SimServer.ITEM_DIRT, 64}))
                .build(state);
        sim.runner.run();

        clock.advance(4 * 60_000);

        long filled = shaft.stream().filter(c -> server.block(c.x(), c.y(), c.z()) != SimServer.AIR).count();
        assertEquals(0, filled, "cells of the mine filled in");
    }

    /**
     * After a restart the camp's mine is the staircase kept on disk, cut on down: live, sited again
     * from the ground as it then read, a new one was started over the old each time - until none
     * could be.
     */
    @Test
    void aRestartCutsTheCampsKeptStaircaseOnDown() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsCut, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob");
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4))
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .build(state);
        sim.runner.run();

        clock.advance(10 * 60_000);

        for (int k = 6; k < 16; k++) {
            for (BlockPos c : KeptStairs.KEPT.cells(k)) {
                assertEquals(SimServer.AIR, server.block(c.x(), c.y(), c.z()), "step " + (k + 1) + " of the kept staircase at " + c
                        + "; last server events: " + server.log.subList(Math.max(0, server.log.size() - 10), server.log.size()));
            }
        }
    }

    /**
     * A mine ordered anywhere near the camp is the camp's: live, the platoon leader moved its order to the
     * camp's centre, 13 blocks from the mine already cut, and a new staircase was started inside the
     * wall and kept in the cut one's place.
     */
    @Test
    void aMineOrderedElsewhereNearTheCampIsTheCampsKeptStaircase() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsCut, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob");
        // 16 blocks from the kept head each way - beyond where a staircase is sited round a point.
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut a mine shaft near the camp", new Position(-12, 16, -12),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4))
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .build(state);
        sim.runner.run();

        clock.advance(60_000);

        assertEquals(Optional.of(List.of(KeptStairs.KEPT.head(), KeptStairs.KEPT.step(KeptStairs.KEPT.steps() - 1))), new WallStore(state, "stairs").load("0,0"),
                "the camp's staircase still the one kept");
    }

    /**
     * By night, with the camp's mine cut to the bottom and nothing left in it to cut, the squad
     * waits at the landing, under the ground. Live, it stood all night at the head, under the sky.
     */
    @Test
    void byNightASquadWithItsMineCutWaitsAtTheLanding() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsAllCut, 14_000); // an hour after dusk
        Roster roster = new Roster("Alpha:Alice,Bob");
        LoggedEvents events = new LoggedEvents("simulation");
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4)).events(events)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        // Spares: a pickaxe worn out by the day's dig leaves one up top by night (no pickaxe, no mine).
                        new int[]{39, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{40, SimServer.ITEM_STONE_PICKAXE, 1}))
                .build(state);
        sim.runner.run();

        clock.advance(4 * 60_000);

        for (String name : List.of("Alice", "Bob")) {
            PlayerPosition at = server.position(name);
            assertTrue(at.y() < KeptStairs.KEPT.head().y() - 24, name + " under the ground by night, not at " + at);
        }
        // Waiting the night out down the mine is hiding, not a soldier stuck: no alert for it.
        assertEquals(List.of(), events.recorded().of(io.github.jayessdeesea.minecraft.command.telemetry.Incident.class).stream()
                .filter(i -> i.note().kind() == io.github.jayessdeesea.minecraft.command.telemetry.Incident.Kind.ALERT && i.note().what().equals("stationary"))
                .toList());
    }

    /**
     * By night, in a lit camp with ground work to do, the squad down the mine stays down: the camp's
     * upkeep is for those at the camp, and a soldier at the landing 48 blocks under it isn't. Live, one
     * at the landing was handed the camp's dig, wall and lights, out of reach, all night - each
     * stalled or taken back within seconds.
     */
    @Test
    void byNightASquadDownTheMineIsntSentUpToKeepALitCamp() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsAllCutInALitCamp, 14_000); // an hour after dusk
        Roster roster = new Roster("Alpha:Alice,Bob");
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4))
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        // Spares: a pickaxe worn out by the day's dig leaves one up top by night (no pickaxe, no mine).
                        new int[]{39, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{40, SimServer.ITEM_STONE_PICKAXE, 1}))
                .build(state);
        sim.runner.run();

        clock.advance(6 * 60_000);

        // Handed the camp's dig on the surface, as they joined, is fair; held on to down the mine isn't.
        List<String> held = sim.runner.taskings("Alpha").stream().filter(t -> t.task().equals("dig the camp's ground"))
                .map(t -> t.line(0)).toList();
        assertEquals(List.of(), held, "the camp's dig held by soldiers down the mine");
        for (String name : List.of("Alice", "Bob")) {
            assertTrue(server.position(name).y() < KeptStairs.KEPT.head().y() - 24, name + " under the ground by night, not at " + server.position(name));
        }
    }

    /**
     * The camp's mine cut to the bottom before a restart, and no squad told to MINE after it: the
     * standard still says the mine is there. Live, after a restart it read "no mine yet" - only a
     * cutter at work that run counted the steps.
     */
    @Test
    void aMineCutBeforeARestartStillCountsAfterIt() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsAllCut, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob");
        Position camp = new Position(0.5, GROUND + 1, 0.5);
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())).leaderAt(camp)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .start(state);
        clock.advance(2 * 60_000);

        Foothold.Standard mined = sim.chain.foothold().orElseThrow().standards().stream()
                .filter(s -> s.name().equals("stone and iron")).findFirst().orElseThrow();
        assertTrue(mined.met(), "the camp's mine: " + mined.status());
    }

    /**
     * As live: the landing's stand lost its floor, and the cutter, held by night to exactly that spot,
     * stood in the hole under it reporting no route - stranded, to the recovery drill. With nothing
     * to cut, it waits there as loosely as the rest of the squad.
     */
    @Test
    void byNightTheCutterWaitsAtALandingWhoseStandLostItsFloor() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsCutLandingHoled, 14_000); // an hour after dusk
        Roster roster = new Roster("Alpha:Alice,Bob");
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4))
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        // Spares: a pickaxe worn out by the day's dig leaves one up top by night (no pickaxe, no mine).
                        new int[]{39, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{40, SimServer.ITEM_STONE_PICKAXE, 1}))
                .build(state);
        sim.runner.run();

        clock.advance(5 * 60_000);

        List<String> stranded;
        try {
            stranded = Files.readAllLines(Path.of("target/sim/byNightTheCutterWaitsAtALandingWhoseStandLostItsFloor.log")).stream()
                    .filter(l -> l.contains("RECOVERY") && l.contains("is stranded")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertEquals(List.of(), stranded);
        for (String name : List.of("Alice", "Bob")) {
            assertTrue(server.position(name).y() < KeptStairs.KEPT.head().y() - 24, name + " under the ground by night, not at " + server.position(name));
        }
    }

    /**
     * A keep's mine kept on disk whose well is dead - found dried up before a restart - moves on as the
     * runner starts, and the runner starts: live (field383, field384), the move at start-up read a field
     * the constructor hadn't set, and the garrison failed to start.
     */
    @Test
    void aKeptMineWhoseWellIsDeadMovesOnAtStartUp() {
        WallStore chests = new WallStore(state, "chests");
        chests.save("keepmine", List.of(new BlockPos(-26, 16, -24)));
        chests.save("deadwells", List.of(new BlockPos(-26, 70, -24)));
        SimClock clock = new SimClock();
        Roster roster = new Roster("Alpha:Alice");
        ChainOfCommand chain = new ChainOfCommand(scripted(s -> new Objective("Build the keep", Keep.CENTRE, "The main base's keep",
                new Objective.Task.Keep())), squadLeader(Keep.CENTRE),
                SquadLeaderPrompts.read(new ClassPathResource("prompts/squad-leader-system-prompt.md"),
                        new ClassPathResource("prompts/squad-leader-user-prompt.md")), roster, false, clock);

        new SoldierRunner(chain, new OperatorOrders(""), "", roster, false, "", state.toString());

        assertNotEquals(new Position(-26, 16, -24), chain.keepMine(), "moved off the dead well");
        assertNotEquals(List.of(new BlockPos(-26, 16, -24)), chests.load("keepmine").orElseThrow(), "and kept on disk moved");
    }

    /**
     * By night, the camp's mine cut out is run on where it is - a mine never stops for want of a use (operator, 2026-11-22:
     * stockpile all the iron that can be had), though the force holds iron and every soldier wears a full set - and its
     * order is given once, not each minute. Live (field663), every squad was given the same order for the cut-out mine
     * each minute all night, DONE within a second each time, and the night's mining yielded nothing.
     */
    @Test
    void byNightTheCampsMineCutOutIsRunOnNotLeft() {
        KeptStairs.keptInTheBuildup(state);
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, KeptStairs::keptStairsAllCut, 14_000); // an hour after dusk
        Roster roster = new Roster("Alpha:Alice,Bob");
        Position camp = new Position(0, GROUND + 1, 0);
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())).leaderAt(camp).shelterAtNight(true)
                .kit(List.of(
                        new int[]{36, SimServer.itemNamedOrMinus("iron_pickaxe"), 1},
                        new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}, new int[]{9, SimServer.itemNamedOrMinus("iron_ingot"), 64},
                        new int[]{5, SimServer.itemNamedOrMinus("iron_helmet"), 1},
                        new int[]{6, SimServer.itemNamedOrMinus("iron_chestplate"), 1},
                        new int[]{7, SimServer.itemNamedOrMinus("iron_leggings"), 1},
                        new int[]{8, SimServer.itemNamedOrMinus("iron_boots"), 1}))
                .build(state);
        sim.runner.run();
        Position first = new Position(ChainOfCommand.MINE_HEAD_DX, ChainOfCommand.MINE_DEPTH, ChainOfCommand.MINE_HEAD_DZ);

        clock.advance(6 * 60_000);

        String mission = "Cut the camp's mine down to the iron through the night";
        List<io.github.jayessdeesea.minecraft.command.ObjectiveRecord> given = sim.chain.objectiveBook.orElseThrow().registers().objectives().stream()
                .filter(r -> r.mission().equals(mission)).toList();
        long atFirst = given.stream().filter(r -> r.chunkX() == Math.floorDiv(ChainOfCommand.MINE_HEAD_DX, 16)
                && r.chunkZ() == Math.floorDiv(ChainOfCommand.MINE_HEAD_DZ, 16)).count();
        assertTrue(atFirst <= 1, "the night's mining given for the cut-out mine " + atFirst + " times: " + given);
        assertEquals(first, sim.chain.campMines.site(camp), "the camp's mine run on where it is, not left");
    }

    /** The camp's mine as it stands, and the sites it has left, are read back at start-up: not sent back to the first. */
    @Test
    void theCampsMineMovedOnIsKeptAcrossARestart() {
        WallStore chests = new WallStore(state, "chests");
        chests.save("campmine", List.of(new BlockPos(-40, 16, -8)));
        chests.save("campminestried", List.of(new BlockPos(4, 16, -4)));
        Roster roster = new Roster("Alpha:Alice");
        Position camp = new Position(0, GROUND + 1, 0);
        ChainOfCommand chain = new ChainOfCommand(scripted(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())), squadLeader(camp),
                SquadLeaderPrompts.read(new ClassPathResource("prompts/squad-leader-system-prompt.md"),
                        new ClassPathResource("prompts/squad-leader-user-prompt.md")), roster, true, new SimClock());

        new SoldierRunner(chain, new OperatorOrders(""), "", roster, false, "0,0", state.toString());

        assertEquals(new Position(-40, 16, -8), chain.campMines.site(camp));
        assertEquals(java.util.Set.of(new Position(4, 16, -4)), chain.campMines.tried());
    }

    /** With nothing on disk - no squad on MINE since a restart - the mine head's shaft is still nobody's fill. */
    @Test
    void theShaftAtTheCampsMineHeadIsLeftOpenWithNothingOnDisk() {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, MineSimulationTest::shaftAtTheMineHead, 1000);
        Roster roster = new Roster("Alpha:Alice,Bob");
        Position camp = new Position(0, GROUND + 1, 0);
        SimSquad sim = SimSquad.of(clock, server, roster)
                .orders(s -> new Objective("Hold the camp", camp, "A foothold",
                new Objective.Task.None())).leaderAt(camp)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16},
                        new int[]{10, SimServer.ITEM_DIRT, 64}))
                .build(state);
        sim.runner.run();

        clock.advance(4 * 60_000);

        long filled = 0;
        for (int x = 3; x <= 5; x++) {
            for (int z = -5; z <= -3; z++) {
                for (int y = GROUND - 5; y <= GROUND; y++) {
                    filled += server.block(x, y, z) != SimServer.AIR ? 1 : 0;
                }
            }
        }
        assertEquals(0, filled, "cells of the shaft filled in");
    }
}
