package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.flat;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A dig's break and a placement confirmed by the server's answer (backlog/confirmed-acts.md, G7), with the simulated
 * server answering block acts late or never ({@link SimAnswers}): late, the work is done slower and the overruns said;
 * never, the step fails loud at its deadline, never silently and never by a timer alone.
 */
@Tag("slow")
class ConfirmedActsSimulationTest {

    @TempDir
    Path state;
    private String scenario;

    @BeforeEach
    void nameTheScenario(TestInfo test) {
        scenario = test.getTestMethod().map(Method::getName).orElse("unnamed");
        ThreadContext.put("scenario", scenario);
    }

    @AfterEach
    void endTheScenario() {
        ThreadContext.remove("scenario");
    }

    /** Alpha, four soldiers with stone pickaxes, on MINE at x=4 z=4 on flat ground, block acts answered {@code when}, for {@code minutes}. */
    private SimServer mine(SimAnswers.When when, int minutes) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000); // morning
        SimSquad.of(clock, server, new Roster("Alpha:Alice,Bob,Carol,Dana"))
                .orders(s -> new Objective("Cut the mine down to the iron", new Position(4, 16, 4),
                        "Stone and iron for the camp", new Objective.Task.Mine())).leaderAt(new Position(4, GROUND + 1, 4)).home("")
                .kit(List.of(new int[]{36, SimServer.ITEM_STONE_PICKAXE, 1}, new int[]{37, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .answers(SimAnswers.Kind.BLOCK, when)
                .build(state).runner.run();
        clock.advance(minutes * 60_000L);
        return server;
    }

    /** Alpha, four soldiers carrying dirt, putting a patrol base up on flat ground, block acts answered {@code when}, for {@code minutes}. */
    private SoldierRunner hut(SimAnswers.When when, int minutes) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        Position site = new Position(0, GROUND + 1, 0);
        SimSquad sim = SimSquad.of(clock, server, new Roster("Alpha:Alice,Bob,Carol,Dana"))
                .orders(s -> new Objective("Build a patrol base here", site, "Squad safe from monsters until dawn",
                        new Objective.Task.PatrolBase())).leaderAt(site).home("")
                .connector(new PlayerPosition(0.5, GROUND + 1, 0.5), List.of(new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{37, SimServer.ITEM_BREAD, 16}, new int[]{38, SimServer.ITEM_DIRT, 64}))
                .answers(SimAnswers.Kind.BLOCK, when)
                .build(state);
        sim.runner.run();
        clock.advance(minutes * 60_000L);
        return sim.runner;
    }

    /** The scenario's log, as the simulation wrote it. */
    private List<String> log() throws IOException {
        return Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
    }

    /** The scenario's step act rows for {@code act}: each timed act, its answer and both times. */
    private List<JsonNode> steps(List<String> log, String act) throws IOException {
        List<JsonNode> rows = new ArrayList<>();
        for (String line : log) {
            if (line.contains("[Event] {\"table\":\"act\"")) {
                JsonNode row = new ObjectMapper().readTree(line.substring(line.indexOf('{'))).get("row");
                if (row.get("kind").asText().equals("step") && row.get("item").asText().equals(act)) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    private static String said(List<JsonNode> rows) {
        return rows.stream().limit(5).map(r -> r.get("unit").asText() + " " + r.get("expected_ticks").asInt() + "/" + r.get("ticks").asInt()
                + " " + r.get("answer").asText()).toList() + " of " + rows.size();
    }

    /**
     * Every block act answered 4 server ticks late - over 1.25 x the 3 expected; 3 late is answered in its time: the mine
     * is still cut to the iron, slower, and its digs' overruns are said.
     */
    @Test
    void aMineIsCutWithBlockActsAnsweredLateAndTheOverrunsSaid() throws IOException {
        SimServer server = mine(new SimAnswers.Late(4), 20);

        MineSimulationTest.assertMinedToTheIron(server);
        List<String> log = log();
        List<JsonNode> digs = steps(log, "dig");
        assertTrue(digs.stream().anyMatch(r -> r.get("overrun").asInt() == 1), "a dig's overrun in its act rows: " + said(digs));
        assertTrue(log.stream().anyMatch(l -> l.contains("[Overrun]") && l.contains("'s dig took")), "a dig's [Overrun] line");
    }

    /**
     * Block acts never answered: a dig's start is never acknowledged, so its step fails at its deadline, 40 ticks, loud -
     * the step's failure logged, its act row unanswered - and its finish is never sent. A finish unanswered is
     * DiggerTest's to show: the simulated server holds every act behind one it never answers, a start's as a finish's.
     */
    @Test
    void aMinesDigStartNeverAnsweredFailsAtItsDeadline() throws IOException {
        mine(new SimAnswers.Never(), 3);

        List<String> log = log();
        List<JsonNode> unanswered = steps(log, "dig start").stream()
                .filter(r -> r.get("answer").asText().equals("unanswered") && r.get("ticks").asInt() == 40).toList();
        boolean failed = log.stream().anyMatch(l -> l.contains("failed - expected the dig at") && l.contains("begun within 40 ticks; it didn't come"));
        KnownFailure.eval("confirmed-acts/mine-dig-start-never-answered", failed && !unanswered.isEmpty(), false,
                "a dig's start failed at its deadline: " + failed + "; dig starts unanswered at 40 " + said(unanswered));
    }

    /**
     * Every block act answered 4 server ticks late, over 1.25 x the 3 expected: the patrol base still goes up and seals
     * the squad in, and its placements' overruns are said.
     */
    @Test
    void aPatrolBaseGoesUpWithPlacementsAnsweredLateAndTheOverrunsSaid() throws IOException {
        SoldierRunner runner = hut(new SimAnswers.Late(4), 5);

        SoldierRunner.BaseReport base = runner.baseReport("Alpha").orElseThrow(() -> new AssertionError("no patrol base"));
        assertTrue(base.allInside() && base.sealed(), "the base: " + base);
        List<String> log = log();
        List<JsonNode> placements = steps(log, "place");
        assertTrue(placements.stream().anyMatch(r -> r.get("overrun").asInt() == 1), "a placement's overrun in its act rows: " + said(placements));
        assertTrue(log.stream().anyMatch(l -> l.contains("[Overrun]") && l.contains("'s place took")), "a placement's [Overrun] line");
    }

    /** Block acts never answered: a placement fails at its deadline, loud - its step failed, its act row unanswered. */
    @Test
    void aPatrolBasesPlacementNeverAnsweredFailsAtItsDeadline() throws IOException {
        hut(new SimAnswers.Never(), 3);

        List<String> log = log();
        List<JsonNode> unanswered = steps(log, "place").stream().filter(r -> r.get("answer").asText().equals("unanswered")).toList();
        boolean failed = log.stream().anyMatch(l -> l.contains("step 'place a block at") && l.contains("within 40 ticks; it didn't come"));
        KnownFailure.eval("confirmed-acts/placement-never-answered", failed && !unanswered.isEmpty(), false,
                "a placement failed at its 40-tick deadline: " + failed + "; unanswered placements " + said(unanswered));
    }
}
