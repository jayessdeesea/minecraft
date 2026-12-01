package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Formation;
import io.github.jayessdeesea.minecraft.command.Interval;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Progress;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Risk;
import io.github.jayessdeesea.minecraft.command.SquadOrder;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which order each row of an order's life names, and which squad: a row each. */
class OrderEventsTest {

    private static final Objective WALL = new Objective("Wall the camp", new Position(0, 64, 0), "keep them out", new Objective.Task.Fortify());
    private static final Objective MINE = new Objective("Cut the mine", new Position(8, 40, 8), "stone", new Objective.Task.Mine());
    private static final Optional<Progress> DONE = Optional.of(new Progress(Progress.State.DONE, "the wall's up"));

    private final RecordedEvents events = new RecordedEvents();
    private final ForceJournal journal = new ForceJournal(events, Optional::empty);
    private final OrderEvents orders = new OrderEvents(journal);

    private List<String> rows() {
        return events.of(OrderEvent.class).stream().map(e -> e.event() + " " + e.level() + " " + e.stamp().orderId() + " " + e.stamp().unit()
                + " squad=" + e.stamp().squad() + " from=" + e.fromUnit() + " parent=" + e.parentId() + " reason=" + e.reason()).toList();
    }

    private static TaskRegister.Tasking tasking(String id, String who) {
        return new TaskRegister.Tasking(id, who, "cut the mine", 0, TaskRegister.State.UNDER_WAY, new Report.Mining(1, 9), OptionalInt.empty(), 0);
    }

    private static SquadOrder move(String intent) {
        return new SquadOrder(new Position(1, 64, 1), Formation.values()[0], Interval.values()[0], 3, Risk.LOW, intent);
    }

    @Test
    void aDetachmentsTaskingIsIssuedUnderItsSquadsTaskAndIsTheSquads() {
        orders.task("Alpha", MINE, Optional.of("OP-1"), 0);
        orders.taskings("Alpha/miner", List.of(new TaskRegister.Change.Given(tasking("S-1", "Eli"))), 1_000);

        assertEquals("ISSUED TASKING S-1 Eli squad=Alpha from=Alpha/miner parent=T-1 reason=", rows().getLast());
    }

    @Test
    void aUnitStoodDownTakesItsOpenTaskingsOff() {
        orders.stoodDown("Alpha/miner", List.of(tasking("S-1", "Eli"), tasking("S-2", "Fran")), 5_000);

        assertEquals(List.of("TAKEN_OFF TASKING S-1 Eli squad=Alpha from=Alpha/miner parent= reason=unit stood down",
                "TAKEN_OFF TASKING S-2 Fran squad=Alpha from=Alpha/miner parent= reason=unit stood down"), rows());
    }

    @Test
    void progressMeasuredTowardAnotherTasksObjectiveMovesNoTask() {
        orders.task("Alpha", WALL, Optional.empty(), 0);
        orders.task("Alpha", MINE, Optional.empty(), 1_000); // given between the SITREP's measurement and its reading

        orders.progressed("Alpha", Optional.of(WALL), DONE, 2_000);
        assertEquals(List.of(), events.of(OrderEvent.class).stream().filter(e -> e.event() == OrderEvent.Event.DONE).toList(),
                "the wall's done is not the mine's");
        orders.progressed("Alpha", Optional.of(MINE), DONE, 3_000);
        assertEquals("DONE TASK T-2 Alpha squad=Alpha from= parent= reason=", rows().getLast());
    }

    @Test
    void aTaskDoneIsNotSupersededByTheNext() {
        orders.task("Alpha", WALL, Optional.empty(), 0);
        orders.progressed("Alpha", Optional.of(WALL), DONE, 1_000);
        orders.task("Alpha", MINE, Optional.empty(), 2_000);

        assertEquals(List.of("ISSUED TASK T-1 Alpha squad=Alpha from=PL parent= reason=", "DONE TASK T-1 Alpha squad=Alpha from= parent= reason=",
                "ISSUED TASK T-2 Alpha squad=Alpha from=PL parent= reason="), rows());
    }

    @Test
    void anEscortsSquadHasNoTaskProgressAndIsUnderNoMissionOnceReleased() {
        orders.task("Alpha", WALL, Optional.empty(), 0);
        orders.direct("Alpha", "OP-3", 1_000);
        orders.progressed("Alpha", Optional.of(WALL), DONE, 2_000);
        orders.frago("Alpha", move("guard Pat"), 3_000);
        assertEquals(List.of("ISSUED TASK T-1 Alpha squad=Alpha from=PL parent= reason=", "SUPERSEDED TASK T-1 Alpha squad=Alpha from= parent= reason=",
                "ISSUED FRAGO F-1 Alpha squad=Alpha from=Alpha parent=OP-3 reason="), rows(), "no task's progress against the operator's order");

        orders.released("Alpha");
        orders.frago("Alpha", move("back to it"), 4_000);
        assertEquals("ISSUED FRAGO F-2 Alpha squad=Alpha from=Alpha parent= reason=", rows().getLast(), "its escort ended: under no mission");
    }

    /** A relief is a row on its tasking: stalled or cantco, how many times running, why, and what's left at its best. */
    @Test
    void aReliefIsARowOnItsTasking() {
        TaskRegister.Tasking stalled = new TaskRegister.Tasking("S-1", "Ivy", "dig the camp's ground", 0, TaskRegister.State.STALLED,
                new Report.Working("dig", 4), OptionalInt.of(4), 0);
        TaskRegister.Tasking cantco = new TaskRegister.Tasking("S-2", "Kate", "wall the camp", 0, TaskRegister.State.CANTCO,
                new Report.Cantco("no route"), OptionalInt.of(20), 0);

        orders.relieved("Alpha", new TaskRegister.Relief(stalled, "stalled: the world shows no progress"), 1, 120_000);
        orders.relieved("Alpha", new TaskRegister.Relief(cantco, "no route"), 4, 120_000);

        assertEquals(List.of("RELIEVED TASKING S-1 Ivy squad=Alpha from=Alpha parent= reason=stalled",
                "RELIEVED TASKING S-2 Kate squad=Alpha from=Alpha parent= reason=cantco"), rows());
        OrderEvent row = events.of(OrderEvent.class).getLast();
        assertEquals("wall the camp", row.kind());
        assertEquals(120_000, row.ageMillis());
        assertEquals(Map.of("left", 20, "times", 4, "why", "no route"), row.params());
    }
}
