package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Resource;
import io.github.jayessdeesea.minecraft.command.Role;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.SquadLeader;
import io.github.jayessdeesea.minecraft.command.DrillSquadLeader;
import io.github.jayessdeesea.minecraft.command.TerrainSurvey;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquadCommandTest {

    private final SquadCommand squad = new SquadCommand("Alpha", (SquadLeader) Proxy.newProxyInstance(SquadLeader.class.getClassLoader(),
            new Class<?>[]{SquadLeader.class}, (proxy, method, args) -> method.getName().equals("report") ? new Report.Idle() : null),
            line -> { }, new ModelCalls());

    private static List<SoldierStatus> soldiers(Report alice) {
        return List.of(new SoldierStatus("Alice", new Position(0, 64, 0), new Order.Idle(), alice, Optional.empty()),
                new SoldierStatus("Bob", new Position(2, 64, 0), new Order.Idle(), new Report.Moving(), Optional.empty()));
    }

    @Test
    void aSquadEveryOneOfWhoseSoldiersHasAnotherJobHasNobodyFreeForItsTask() {
        List<Role> detached = List.of(Role.MINER, Role.FARMER, Role.SENTRY);
        assertTrue(SquadCommand.noneFree(detached, new Objective.Task.Fortify()));
        // A soldier on the task's own job does it; a rifleman goes with the squad.
        assertFalse(SquadCommand.noneFree(List.of(Role.MINER, Role.MASON), new Objective.Task.Fortify()));
        assertFalse(SquadCommand.noneFree(List.of(Role.MINER, Role.RIFLEMAN), new Objective.Task.Fortify()));
        assertFalse(SquadCommand.noneFree(List.of(Role.FARMER, Role.QUARRYMAN), new Objective.Task.Gather(Resource.STONE)));
        assertTrue(SquadCommand.noneFree(List.of(Role.FARMER, Role.QUARRYMAN), new Objective.Task.Gather(Resource.WOOD)));
        // Everyone comes in for the night, and a plain move takes the squad's leader there.
        assertFalse(SquadCommand.noneFree(detached, new Objective.Task.PatrolBase()));
        assertFalse(SquadCommand.noneFree(detached, new Objective.Task.None()));
        assertFalse(SquadCommand.noneFree(List.of(), new Objective.Task.Fortify()));
    }

    @Test
    void theCantcoNamesEachSoldiersJob() {
        Objective wall = new Objective("Wall the camp in", new Position(0, 64, 0), "Nothing walks in", new Objective.Task.Fortify());
        assertEquals(new Report.Cantco("no soldier free for \"Wall the camp in\": every soldier has a standing job of its own "
                        + "(Bob farmer, Dana miner)"),
                SquadCommand.noneFree(Map.of("Dana", Role.MINER, "Bob", Role.FARMER), wall));
    }

    /**
     * When a squad leader's decision is a row (SquadCommand.decisionRow): an order given is issued; under an order that
     * stands, a CANTCO raised or cleared holds; an order that stands with its CANTCO as it was is no row.
     */
    @Test
    void anOrderGivenIsIssuedWhateverItsCantco() {
        assertEquals(Optional.of(Decision.Outcome.ISSUED), SquadCommand.decisionRow(false, false, false));
        assertEquals(Optional.of(Decision.Outcome.ISSUED), SquadCommand.decisionRow(false, false, true));
        assertEquals(Optional.of(Decision.Outcome.ISSUED), SquadCommand.decisionRow(false, true, false));
        assertEquals(Optional.of(Decision.Outcome.ISSUED), SquadCommand.decisionRow(false, true, true));
    }

    @Test
    void underAnOrderThatStandsACantcoRaisedOrClearedHolds() {
        assertEquals(Optional.of(Decision.Outcome.HOLDS), SquadCommand.decisionRow(true, true, false), "raised");
        assertEquals(Optional.of(Decision.Outcome.HOLDS), SquadCommand.decisionRow(true, false, true), "cleared");
    }

    /**
     * The trigger is the decision's own read: an objective that lands after the SITREP found a contact - between onSitrep
     * and decide - is answered, and the row says so.
     */
    @Test
    void anObjectiveThatLandsBeforeTheDecisionIsItsTrigger() {
        SimClock clock = new SimClock();
        RecordedEvents events = new RecordedEvents();
        SquadCommand alpha = new SquadCommand("Alpha", new DrillSquadLeader("Alpha"), line -> { }, new ModelCalls(), clock, new Faults(clock::millis),
                new OrderEvents(new ForceJournal(events, Optional::empty)));
        alpha.receiveObjective(new Objective("Hold the crossing", new Position(8.5, 64, 8.5), "Nothing crosses"));
        TerrainSurvey flat = new TerrainSurvey(0, 0, 8, 8, List.of(new TerrainSurvey.Sample(0, 0, TerrainSurvey.Ground.LAND, 64, true)));

        alpha.decide(soldiers(new Report.InContact(1)), () -> flat, "contact", clock.millis());

        List<Decision> rows = events.of(Decision.class);
        assertEquals(1, rows.size(), rows.toString());
        assertEquals("objective", rows.getFirst().trigger());
    }

    @Test
    void anOrderThatStandsWithItsCantcoAsItWasIsNoRow() {
        assertEquals(Optional.empty(), SquadCommand.decisionRow(true, true, true), "the CANTCO already said");
        assertEquals(Optional.empty(), SquadCommand.decisionRow(true, false, false), "nothing changed");
    }
}
