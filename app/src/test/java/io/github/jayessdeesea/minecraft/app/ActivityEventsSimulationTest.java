package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.ActivityTrack;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Resource;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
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
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each soldier's activity as the force's telemetry has it, in the squad simulation: a span after a span with no gap,
 * each change saying what came next - and in the scenario's log as events, never as lines of their own.
 */
@Tag("slow")
class ActivityEventsSimulationTest {

    /** How long a span may run: a minute, and a tick of the soldier's loop over it. */
    private static final long MOST_MILLIS = ActivityTrack.SEGMENT_MILLIS + 1_000;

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

    /** Four sent for wood for six minutes: each span of each one's activity follows the one before it, end to start. */
    @Test
    void eachSoldiersSpansFollowOneAnotherAndAChangeSaysWhatCameNext() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, WoodDutiesSimulationTest::wood, 24_000);
        List<String> squad = List.of("Alice", "Bob", "Carl", "Dana");
        Roster roster = new Roster("Alpha:" + String.join(",", squad));
        Position camp = new Position(0.5, GROUND + 1, 0.5);
        Objective forWood = new Objective("Cut wood", camp, "Logs for the depot", new Objective.Task.Gather(Resource.WOOD));
        LoggedEvents events = new LoggedEvents("simulation");
        SimSquad.of(clock, server, roster).orders(s -> forWood).leaderAt(camp).events(events)
                .kit(List.of(
                        new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1},
                        new int[]{37, SimServer.itemOf(ItemClassRegistry.ItemClass.SHOVEL), 1},
                        new int[]{38, SimServer.ITEM_BREAD, 16}))
                .start(state);

        clock.advance(6 * 60_000);

        Map<String, List<Activity>> bySoldier = events.recorded().of(Activity.class).stream().collect(Collectors.groupingBy(a -> a.stamp().unit()));
        assertEquals(Set.copyOf(squad), bySoldier.keySet(), "every soldier's spans");
        long changes = 0;
        for (Map.Entry<String, List<Activity>> soldier : bySoldier.entrySet()) {
            List<Activity> spans = soldier.getValue();
            assertTrue(spans.size() >= 5, soldier.getKey() + " closes a span at least once a minute: " + spans.size());
            for (int i = 0; i < spans.size(); i++) {
                Activity span = spans.get(i);
                assertEquals("Alpha", span.stamp().squad());
                assertTrue(span.stamp().ts() - span.from() <= MOST_MILLIS, soldier.getKey() + "'s span " + i + " held past its minute: " + span);
                if (i == 0) {
                    continue;
                }
                Activity before = spans.get(i - 1);
                assertEquals(before.stamp().ts(), span.from(), soldier.getKey() + "'s span " + i + " starts where the one before ended");
                if (before.endedBy() == Activity.EndedBy.CHANGE) {
                    changes++;
                    assertEquals(before.next(), span.activity(), soldier.getKey() + "'s change at " + i + " said what came next");
                    assertEquals(span.from(), span.started(), "a spell begins at its change");
                } else {
                    assertEquals(before.activity(), span.activity(), soldier.getKey() + "'s segment at " + i + " goes on with the same activity");
                    assertEquals(before.started(), span.started(), "and the same spell");
                }
            }
        }
        assertTrue(changes > 0, "the squad changed activity at least once: " + bySoldier);

        List<String> log = Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
        assertFalse(log.stream().anyMatch(l -> l.contains("[State]")), "a change of activity is an event, not a line of its own");
        assertEquals(events.recorded().of(Activity.class).size(), log.stream().filter(l -> l.contains("[Event] {\"table\":\"activity\"")).count(),
                "each span a JSON line in the scenario's log");
        assertEquals(events.recorded().all().size(), log.stream().filter(l -> l.contains("[Event] {\"table\":")).count(),
                "and each event of any kind");
        assertFalse(log.stream().anyMatch(l -> l.contains("[Register]") || l.contains("[Verify]")), "a tasking's life is events, not lines");
        Set<String> spanOrders = bySoldier.values().stream().flatMap(List::stream).map(a -> a.stamp().orderId()).filter(id -> !id.isEmpty())
                .collect(Collectors.toSet());
        Set<String> taskings = events.recorded().of(OrderEvent.class).stream().filter(e -> e.event() == OrderEvent.Event.ISSUED
                && e.level() == OrderEvent.Level.TASKING).map(e -> e.stamp().orderId()).collect(Collectors.toSet());
        assertTrue(!spanOrders.isEmpty() && taskings.containsAll(spanOrders), "each span on a task under a tasking issued: " + spanOrders + " of " + taskings);
    }
}
