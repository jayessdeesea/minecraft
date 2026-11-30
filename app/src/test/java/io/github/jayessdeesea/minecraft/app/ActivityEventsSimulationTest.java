package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.ActivityTrack;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Resource;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;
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

        Map<String, List<Activity>> bySoldier = events.recorded().of(Activity.class).stream().filter(a -> a.kind() == Activity.Kind.TASK)
                .collect(Collectors.groupingBy(a -> a.stamp().unit()));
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
        Map<String, Long> still = stillSpansAreWellFormed(events);
        assertTrue(still.getOrDefault("under orders", 0L) > 0 && still.getOrDefault("at work", 0L) > 0,
                "soldiers stood still under orders and at work, so the spans were checked: " + still);
        handsSpellsAreOneWellFormedRowEach(events.recorded().of(Activity.class));

        assertEquals(0, events.unwritable(), "every event written as its line");
        List<String> log = Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
        assertFalse(log.stream().anyMatch(l -> l.contains("[State]")), "a change of activity is an event, not a line of its own");
        assertFalse(log.stream().anyMatch(l -> l.contains("[Idle]")), "standing still is spans, not a line");
        assertEquals(events.recorded().of(Activity.class).size(), log.stream().filter(l -> l.contains("[Event] {\"table\":\"activity\"")).count(),
                "each span a JSON line in the scenario's log");
        assertEquals(events.recorded().all().size(), log.stream().filter(l -> l.contains("[Event] {\"table\":")).count(),
                "and each event of any kind");
        assertFalse(log.stream().anyMatch(l -> l.contains("[Register]") || l.contains("[Verify]")), "a tasking's life is events, not lines");
        assertFalse(log.stream().anyMatch(l -> l.contains("[Errand]") || l.contains("[Productivity]")), "a spell with the hands is a row, not a line");
        Set<String> spanOrders = bySoldier.values().stream().flatMap(List::stream).map(a -> a.stamp().orderId()).filter(id -> !id.isEmpty())
                .collect(Collectors.toSet());
        Set<String> taskings = events.recorded().of(OrderEvent.class).stream().filter(e -> e.event() == OrderEvent.Event.ISSUED
                && e.level() == OrderEvent.Level.TASKING).map(e -> e.stamp().orderId()).collect(Collectors.toSet());
        assertTrue(!spanOrders.isEmpty() && taskings.containsAll(spanOrders), "each span on a task under a tasking issued: " + spanOrders + " of " + taskings);
    }

    /**
     * Each span stood still is whose it was, from within its spell to its end, a minute at most, and the unit it stood for;
     * a span after a segment or a change of whose starts where it ended. The spans, by whose.
     */
    private static Map<String, Long> stillSpansAreWellFormed(LoggedEvents events) {
        Set<String> whose = Set.of("under orders", "without work", "at work", "in contact");
        Map<String, List<Activity>> bySoldier = events.recorded().of(Activity.class).stream().filter(a -> a.kind() == Activity.Kind.STILL)
                .collect(Collectors.groupingBy(a -> a.stamp().unit()));
        for (Map.Entry<String, List<Activity>> soldier : bySoldier.entrySet()) {
            List<Activity> spans = soldier.getValue();
            for (int i = 0; i < spans.size(); i++) {
                Activity span = spans.get(i);
                assertTrue(span.started() <= span.from() && span.from() <= span.stamp().ts(), soldier.getKey() + "'s still span " + i + ": " + span);
                assertTrue(span.stamp().ts() - span.from() <= MOST_MILLIS, soldier.getKey() + "'s still span " + i + " held past its minute: " + span);
                assertTrue(whose.contains(span.activity()), span.toString());
                assertTrue(span.next().isEmpty() || span.next().equals("ended") || whose.contains(span.next()), span.toString());
                assertTrue(span.detail().get("unit") instanceof String unit && !unit.isEmpty(), "the unit it stood for: " + span);
                Activity before = i == 0 ? null : spans.get(i - 1);
                if (before == null || before.next().equals("ended")) {
                    continue;
                }
                assertEquals(before.stamp().ts(), span.from(), soldier.getKey() + "'s still span " + i + " goes on from the one before");
                assertEquals(before.endedBy() == Activity.EndedBy.SEGMENT ? before.activity() : before.next(), span.activity(), span.toString());
            }
        }
        return bySoldier.values().stream().flatMap(List::stream).collect(Collectors.groupingBy(Activity::activity, Collectors.counting()));
    }

    /**
     * Each spell with the hands is one row, at its end: from the spell's start, ended by a change to what came next - the
     * routine the next row is of, or free - its walk, its pack and whether it paid in its detail.
     */
    private static void handsSpellsAreOneWellFormedRowEach(List<Activity> all) {
        Map<String, List<Activity>> bySoldier = all.stream().filter(a -> a.kind() == Activity.Kind.HANDS).collect(Collectors.groupingBy(a -> a.stamp().unit()));
        assertFalse(bySoldier.isEmpty(), "the squad's routines' spells, a row each");
        for (List<Activity> spells : bySoldier.values()) {
            for (int i = 0; i < spells.size(); i++) {
                Activity spell = spells.get(i);
                assertEquals(spell.started(), spell.from(), "one row a spell, from its start: " + spell);
                assertTrue(spell.from() <= spell.stamp().ts(), spell.toString());
                assertEquals(Activity.EndedBy.CHANGE, spell.endedBy(), spell.toString());
                assertFalse(spell.activity().isEmpty() || spell.next().isEmpty(), spell.toString());
                assertEquals(ErrandLedger.FREE.equals(spell.next()) ? "" : spell.next(), spell.hands(), "the routine its hands went to: " + spell);
                assertEquals(Set.of("walked", "moved", "changes", "used", "from", "farthest", "out", "unpaid", "transfer"), spell.detail().keySet());
                assertEquals(ErrandLedger.unpaid(((Number) spell.detail().get("walked")).doubleValue(), ((Number) spell.detail().get("moved")).intValue()),
                        spell.detail().get("unpaid"), spell.toString());
                if (i > 0 && !ErrandLedger.FREE.equals(spells.get(i - 1).next())) {
                    assertEquals(spells.get(i - 1).next(), spell.activity(), "the spell after is of the routine the one before went to: " + spell);
                }
            }
        }
    }

    /**
     * Alice killed outright two minutes in: one death incident, its key the server's; the span open at it ends at it, the
     * next starts there; every soldier's SITREP a status row every 5 s - and none of it a line of the log.
     */
    @Test
    void aDeathIsAnIncidentClosingTheSpanOpenAtItAndEachSoldiersSitrepIsAStatusRow() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, WoodDutiesSimulationTest::wood, 24_000);
        List<String> squad = List.of("Alice", "Bob", "Carl", "Dana");
        Position camp = new Position(0.5, GROUND + 1, 0.5);
        Objective forWood = new Objective("Cut wood", camp, "Logs for the depot", new Objective.Task.Gather(Resource.WOOD));
        LoggedEvents events = new LoggedEvents("simulation");
        SimSquad.of(clock, server, new Roster("Alpha:" + String.join(",", squad))).orders(s -> forWood).leaderAt(camp).events(events)
                .kit(List.of(new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1}, new int[]{38, SimServer.ITEM_BREAD, 16}))
                .start(state);
        clock.advance(2 * 60_000);
        server.kill("Alice", "death.fell.accident.generic[Alice]");
        clock.advance(2 * 60_000);

        List<Incident> deaths = events.recorded().of(Incident.class).stream().filter(i -> i.note().kind() == Incident.Kind.DEATH).toList();
        assertEquals(1, deaths.size(), deaths + "; the server's: " + server.deaths);
        Incident death = deaths.getFirst();
        assertEquals("Alice", death.stamp().unit());
        assertEquals("death.fell.accident.generic", death.note().what());
        List<Activity> hers = events.recorded().of(Activity.class).stream().filter(a -> a.kind() == Activity.Kind.TASK && a.stamp().unit().equals("Alice")).toList();
        List<Activity> ended = hers.stream().filter(a -> a.endedBy() == Activity.EndedBy.DEATH).toList();
        assertEquals(1, ended.size(), "her span open at it ends at it: " + hers);
        assertEquals(death.stamp().ts(), ended.getFirst().stamp().ts());
        Activity after = hers.get(hers.indexOf(ended.getFirst()) + 1);
        assertEquals(death.stamp().ts(), after.from(), "the span after starts at the death");
        assertEquals(ended.getFirst().activity(), after.activity(), "and goes on with the same activity to its own end");

        Map<String, List<Status>> statuses = events.recorded().of(Status.class).stream().collect(Collectors.groupingBy(s -> s.stamp().unit()));
        assertEquals(Set.copyOf(squad), statuses.keySet(), "every soldier's SITREP");
        for (Map.Entry<String, List<Status>> soldier : statuses.entrySet()) {
            assertTrue(soldier.getValue().size() >= 4 * 60 / 5 - 2, "a row every 5 s - " + soldier.getKey() + ": " + soldier.getValue().size());
            assertEquals("Alpha", soldier.getValue().getFirst().stamp().squad());
        }

        assertEquals(0, events.unwritable(), "every event written as its line");
        List<String> log = Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
        assertFalse(log.stream().anyMatch(l -> l.contains("[Casualty]") || l.contains("is dead - respawning")), "a death is an incident, not a line");
        assertFalse(log.stream().anyMatch(l -> squad.stream().anyMatch(n -> l.startsWith("  " + n + " at ("))), "a soldier's SITREP is a row, not a line");
        assertTrue(log.stream().anyMatch(l -> l.contains("[squad -> Alpha] SITREP")), "the squad's SITREP stays a line");
    }

    /**
     * Four sent for wood: each block a soldier digs is an act in a cell the server says that soldier broke, with what was
     * in its hand, and each route walked to its goal a prediction - and no dig, placing, blow or route a line of the log.
     */
    @Test
    void eachBlockASoldierDigsIsAnActInACellItBrokeWithWhatItHeld() throws IOException {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, WoodDutiesSimulationTest::wood, 24_000);
        List<String> squad = List.of("Alice", "Bob", "Carl", "Dana");
        Position camp = new Position(0.5, GROUND + 1, 0.5);
        Objective forWood = new Objective("Cut wood", camp, "Logs for the depot", new Objective.Task.Gather(Resource.WOOD));
        LoggedEvents events = new LoggedEvents("simulation");
        SimSquad.of(clock, server, new Roster("Alpha:" + String.join(",", squad))).orders(s -> forWood).leaderAt(camp).events(events)
                .kit(List.of(new int[]{36, SimServer.ITEM_WOODEN_SWORD, 1}, new int[]{38, SimServer.ITEM_BREAD, 16}))
                .start(state);
        clock.advance(4 * 60_000);

        List<Act> digs = events.recorded().of(Act.class).stream().filter(a -> a.note().kind() == Act.Kind.DIG).toList();
        assertFalse(digs.isEmpty(), "the squad dug: " + events.recorded().of(Act.class));
        List<String> broken = List.copyOf(server.log).stream().filter(l -> l.contains(" dug ")).toList();
        for (Act dig : digs) {
            Position cell = dig.note().at().orElseThrow();
            String who = dig.stamp().unit() + " dug ", where = " at " + (int) cell.x() + "," + (int) cell.y() + "," + (int) cell.z();
            assertTrue(broken.stream().anyMatch(l -> l.startsWith(who) && l.endsWith(where)), dig + " is a cell its soldier broke: " + broken);
            assertFalse(dig.note().tool().isEmpty() || dig.note().item().isEmpty(), "what it broke and with what: " + dig);
            assertEquals("Alpha", dig.stamp().squad());
        }
        assertEquals(0, events.unwritable(), "every event written as its line");
        List<String> log = Files.readAllLines(Path.of("target", "sim", scenario + ".log"));
        assertFalse(log.stream().anyMatch(l -> l.contains("[Dig]") || l.contains("[Place]") || l.contains(" attacks entity ")),
                "a dig, a placing or a blow is an act, not a line");

        // Each route walked to its goal is a prediction: the steps planned, the ticks taken, a flat walk's beside them.
        List<Prediction> routes = events.recorded().of(Prediction.class);
        assertFalse(routes.isEmpty(), "the squad walked routes to their goals");
        for (Prediction route : routes) {
            assertEquals(new Prediction.Note("route", route.note().planned(), route.note().took(), 4.9), route.note(), "a flat walk's ticks a step");
            assertTrue(route.note().planned() > 0 && route.note().took() >= 0, "steps planned, ticks taken: " + route);
            assertTrue(squad.contains(route.stamp().unit()) && route.stamp().squad().equals("Alpha"), "stamped as its soldier's: " + route);
        }
        assertEquals(routes.size(), log.stream().filter(l -> l.contains("[Event] {\"table\":\"prediction\"")).count(), "each a JSON line in the log");
        assertFalse(log.stream().anyMatch(l -> l.contains("[Ledger]")), "a prediction is a row, not a line");
    }
}
