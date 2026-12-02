package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.supply.Pack;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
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
import java.util.List;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A container click confirmed by the server's answer, never by a wait (backlog/confirmed-acts.md, G3): the pack's swap,
 * merge and throw and the scout's swap of its food into the hotbar, against a server that answers late - each act
 * waited for, once, its late answer an [Overrun] - or never - the act failed at its deadline, loud.
 */
@Tag("slow")
class SlotAnswerSimulationTest {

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

    private static final Position CAMP = new Position(0.5, GROUND + 1, 0.5);

    /** A soldier alone at the camp with five stacks of seeds and its bread out of the food's slot: a swap, then three throws. */
    private SimServer packing(SimAnswers.When slot, LoggedEvents events, Path dir) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        int seeds = SimServer.itemOf(ItemClass.SEEDS);
        SimSquad.of(clock, server, new Roster("Alpha:Alice"))
                .orders(s -> new Objective("Hold the camp", CAMP, "A foothold", new Objective.Task.None())).leaderAt(CAMP).home("")
                .answers(SimAnswers.Kind.SLOT, slot).events(events)
                .kit(List.of(new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1}, new int[]{37, SimServer.ITEM_BREAD, 16},
                        new int[]{9, seeds, 64}, new int[]{10, seeds, 64}, new int[]{11, seeds, 64},
                        new int[]{12, seeds, 64}, new int[]{13, seeds, 64}))
                .start(dir);
        clock.advance(20_000);
        server.dumpLog(String.valueOf(ThreadContext.get("scenario")));
        return server;
    }

    private static List<String> log(String scenario) throws IOException {
        return Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
    }

    /** The step rows of {@code routine}'s slot acts answered {@code answer}. */
    private static List<Act.Note> slotRows(LoggedEvents events, String routine, String answer) {
        return events.recorded().of(Act.class).stream().map(Act::note)
                .filter(n -> n.kind() == Act.Kind.STEP && n.item().equals("slot") && n.routine().equals(routine) && n.answer().equals(answer))
                .toList();
    }

    /**
     * The server four ticks late with every click: the pack waits for each answer - one swap of the bread into the
     * food's slot, as at once, never sent again on the stale inventory - throws its surplus seeds all the same, and
     * says each late answer as an [Overrun] and a step row.
     */
    @Test
    void aPackAnsweredLateWaitsForEachAnswerAndSaysItsOverruns() throws IOException {
        SimServer atOnce = packing(SimAnswers.AT_ONCE, new LoggedEvents("simulation"), state.resolve("at-once"));
        LoggedEvents events = new LoggedEvents("simulation");
        SimServer late = packing(new SimAnswers.Late(4), events, state.resolve("late"));

        List<String> log = log("aPackAnsweredLateWaitsForEachAnswerAndSaysItsOverruns");
        String said = "; last server events: " + late.log.subList(Math.max(0, late.log.size() - 10), late.log.size());
        assertEquals(Pack.SEEDS_KEPT, late.count("Alice", ItemClass.SEEDS), "the surplus thrown" + said);
        assertEquals(atOnce.swaps("Alice"), late.swaps("Alice"), "a swap a swap intended, none sent again" + said);
        assertTrue(log.stream().anyMatch(l -> l.contains("[Overrun] Alice's slot took")), "the late answers said" + said);
        assertTrue(slotRows(events, "RATIONS", "confirmed").size() >= 4, "a row for the swap and each throw: " + slotRows(events, "RATIONS", "confirmed"));
    }

    /** The server answering no click: the pack's first, its swap, fails at its deadline, loud, and isn't sent again. */
    @Test
    void aPackNeverAnsweredFailsItsSwapAtTheDeadline() throws IOException {
        LoggedEvents events = new LoggedEvents("simulation");
        packing(SimAnswers.NEVER, events, state);

        List<String> log = log("aPackNeverAnsweredFailsItsSwapAtTheDeadline");
        List<String> failed = log.stream().filter(l -> l.contains("Alice: step 'swap' failed") && l.contains("within 40 ticks")).toList();
        List<Act.Note> rows = slotRows(events, "RATIONS", "unanswered");
        KnownFailure.eval("confirmed-acts/pack-never-answered", !failed.isEmpty() && !rows.isEmpty(), false,
                failed.size() + " failure line(s), " + rows.size() + " unanswered row(s)");
    }

    /** The scout mission of ScoutMissionSimulationTest - two sheep, wheat in the pack - under {@code slot}'s answers, for 12 minutes. */
    private SimServer scouting(SimAnswers.When slot, LoggedEvents events, Path dir) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        SimSquad sim = SimSquad.of(clock, server, new Roster("Alpha:Alice,Bob"))
                .orders(s -> new Objective("Hold the camp", CAMP, "Nothing else to do")).leaderAt(CAMP)
                .answers(SimAnswers.Kind.SLOT, slot).events(events)
                .kit(List.of(new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1}, new int[]{40, SimServer.ITEM_BREAD, 64},
                        new int[]{9, SimServer.itemOf(ItemClass.WHEAT), 2}))
                .build(dir);
        sim.run();
        clock.advance(20_000);
        server.spawnSheep(30.5, GROUND + 1, 20.5);
        server.spawnSheep(55.5, GROUND + 1, -4.5);
        new ChatCommands(sim.chain).giveScoutMission("sheep", 40, 8, 4, 4);
        clock.advance(12 * 60_000);
        server.dumpLog(String.valueOf(ThreadContext.get("scenario")));
        return server;
    }

    /**
     * The server four ticks late with every click: each scout swaps its wheat into the hotbar once, as at once, waiting
     * for the answer rather than sending it again; the sheep are brought in all the same, the late answers said.
     */
    @Test
    void aScoutAnsweredLateSwapsItsWheatInOnce() throws IOException {
        SimServer atOnce = scouting(SimAnswers.AT_ONCE, new LoggedEvents("simulation"), state.resolve("at-once"));
        LoggedEvents events = new LoggedEvents("simulation");
        SimServer late = scouting(new SimAnswers.Late(4), events, state.resolve("late"));

        List<String> log = log("aScoutAnsweredLateSwapsItsWheatInOnce");
        String said = "; the scouting: " + log.stream().filter(l -> l.contains("[Mission]") || l.contains("[Outcome]") || l.contains("step 'swap'")).toList();
        assertTrue(log.stream().anyMatch(l -> l.contains("[Mission] scout for sheep") && l.contains("ACCOMPLISHED")), "the mission closed" + said);
        assertEquals(atOnce.swaps("Alice") + atOnce.swaps("Bob"), late.swaps("Alice") + late.swaps("Bob"), "a swap a swap intended" + said);
        assertTrue(!slotRows(events, "HERDER", "confirmed").isEmpty(), "the scouts' swaps timed: " + slotRows(events, "HERDER", "confirmed"));
        assertTrue(log.stream().anyMatch(l -> l.contains("[Overrun] Alice's slot took") || l.contains("[Overrun] Bob's slot took")), "the late answers said" + said);
    }

    /**
     * One click the server drops unanswered - a slot it rejects, a window it thinks open - costs that one act: it fails at
     * its deadline, the count is re-aligned past it, and every act after is answered by its own Contents.
     */
    @Test
    void aClickDroppedUnansweredCostsThatOneAct() throws IOException {
        LoggedEvents events = new LoggedEvents("simulation");
        SimServer server = packing(new SimAnswers.DropOne(), events, state);

        String said = "; last server events: " + server.log.subList(Math.max(0, server.log.size() - 10), server.log.size());
        assertEquals(1, slotRows(events, "RATIONS", "unanswered").size(), "the dropped one" + said);
        assertEquals(0, slotRows(events, "RATIONS", "refused").size(), "none refused" + said);
        assertEquals(Pack.SEEDS_KEPT, server.count("Alice", ItemClass.SEEDS), "the surplus thrown all the same" + said);
    }
}
