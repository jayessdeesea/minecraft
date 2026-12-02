package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A kill's pickup confirmed by the world (backlog/confirmed-acts.md, G4): a soldier without a bed hunts three sheep for
 * their wool, the server giving the drops late, never, or there being none. The hunter waits for its drops' count to
 * rise or for nothing to be left to pick up, never a fixed pause; a pickup late past its expected time is an overrun,
 * and one never answered fails at its deadline and the hunter goes on.
 */
@Tag("slow")
class HuntSimulationTest {

    /** A pickup's confirmation in the hunter's log: the ticks it took from the kill, and how, when not the plain answer. */
    private static final Pattern CONFIRMED = Pattern.compile("pickup confirmed (\\d+) ticks after the kill");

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

    /** Alice, with planks for a bed and none, three sheep in sight of the camp, the drops as {@code drops} says, for 90 s. */
    private SimServer hunt(SimAnimals.Drops drops) {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        server.animals.drops = drops;
        Position camp = new Position(0, SquadSimulationTest.GROUND + 1, 0);
        SimSquad.of(clock, server, new Roster("Alpha:Alice"))
                .orders(s -> new Objective("Hold the camp", camp, "A foothold", new Objective.Task.None())).leaderAt(camp).home("")
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1}, new int[]{37, SimServer.ITEM_BREAD, 64},
                        new int[]{9, SimServer.itemOf(ItemClassRegistry.ItemClass.PLANKS), 8}))
                .start(state);
        for (int i = 0; i < 3; i++) {
            server.spawnSheep(6.5 + 2 * i, SquadSimulationTest.GROUND + 1, 4.5);
        }
        clock.advance(90_000);
        return server;
    }

    private List<String> log() throws IOException {
        return Files.readAllLines(Path.of("target/sim/" + scenario + ".log"));
    }

    private static long kills(SimServer server) {
        return server.log.stream().filter(l -> l.contains(" killed sheep ")).count();
    }

    /** The ticks each pickup took to its confirmation, in order. */
    private static List<Integer> confirmed(List<String> log) {
        return log.stream().map(CONFIRMED::matcher).filter(Matcher::find).map(m -> Integer.parseInt(m.group(1))).toList();
    }

    /** The drops given 40 server ticks after the kill: each pickup waits for them, confirmed late, an overrun said; the bed is made. */
    @Test
    void aPickupAnsweredLateIsWaitedForAndSaidLate() throws IOException {
        SimServer server = hunt(new SimAnimals.Drops(true, new SimAnswers.Late(40)));
        List<String> log = log();

        assertEquals(1, server.count("Alice", ItemClassRegistry.ItemClass.BED), "a bed made; last server events: "
                + server.log.subList(Math.max(0, server.log.size() - 15), server.log.size()));
        List<Integer> ticks = confirmed(log);
        assertEquals(kills(server), ticks.size(), "each kill's pickup confirmed: " + ticks);
        assertTrue(ticks.stream().allMatch(t -> t >= 39), "each when its drops came, not before: " + ticks);
        assertTrue(log.stream().anyMatch(l -> l.contains("[Overrun] Alice's pickup took")), "a late pickup is an overrun said");
    }

    /**
     * The drops lie where the sheep fell and never come: each pickup fails loud at its deadline, and the hunter goes on
     * to the next sheep rather than wait there again.
     */
    @Test
    void aPickupNeverAnsweredFailsAtItsDeadlineAndTheHunterGoesOn() throws IOException {
        SimServer server = hunt(new SimAnimals.Drops(true, SimAnswers.NEVER));
        List<String> failed = log().stream().filter(l -> l.contains("step 'pickup' failed")).toList();

        boolean correct = kills(server) >= 2 && failed.size() == kills(server);
        KnownFailure.eval("hunt/pickup-never-answered", correct, false,
                kills(server) + " kills, " + failed.size() + " pickups failed at their deadline: " + failed);
    }

    /** The sheep drops nothing: the pickup is confirmed on the kill, nothing to wait for, and the next sheep hunted at once. */
    @Test
    void aKillThatDropsNothingIsConfirmedAtOnce() throws IOException {
        SimServer server = hunt(SimAnimals.Drops.NONE);
        List<String> log = log();

        List<Integer> ticks = confirmed(log);
        assertEquals(3, kills(server), "every sheep killed");
        assertEquals(3, ticks.size(), "each kill's pickup confirmed: " + ticks);
        assertTrue(ticks.stream().allMatch(t -> t <= 1), "at once, not after a pause: " + ticks);
        assertTrue(log.stream().filter(l -> CONFIRMED.matcher(l).find()).allMatch(l -> l.contains("none dropped, or another took it")),
                "said how: nothing to pick up");
    }
}
