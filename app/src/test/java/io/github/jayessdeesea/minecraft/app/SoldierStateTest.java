package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;
import io.github.jayessdeesea.minecraft.protocol.HealthUpdate;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A soldier's activity, a span at a time, to the force's journal. */
class SoldierStateTest {

    private static final Position AT = new Position(1.5, 64, -2.5);
    private static final SoldierStatus MOVING = new SoldierStatus("Alice", AT, new Order.Idle(), new Report.Moving(), Optional.empty());
    private static final SoldierStatus MINING = new SoldierStatus("Alice", AT, new Order.Idle(), new Report.Mining(1, 9), Optional.empty());
    private static final Optional<Hands.Routine> FREE = Optional.empty(), MINER = Optional.of(Hands.Routine.MINER);
    private static final SoldierStatus FIGHTING = new SoldierStatus("Alice", AT, new Order.Idle(), new Report.InContact(1), Optional.empty());
    /** Alice's tasking on the mine, as her squad's register gave it at 0. */
    private static final TaskRegister.Tasking MINE = new TaskRegister.Tasking("S-7", "Alice", "cut the mine", 0, TaskRegister.State.UNDER_WAY,
            new Report.Mining(1, 9), OptionalInt.empty(), 0);

    /** No contact this tick. */
    private static final List<Incident.Note> NONE = List.of();

    private final RecordedEvents events = new RecordedEvents();
    private final ForceJournal journal = new ForceJournal(events, () -> Optional.of(new TimeOfDay(6_000, true)));
    private final SoldierState state = new SoldierState("Alice", "Alpha");

    private List<Activity> spans() {
        return events.of(Activity.class);
    }

    @Test
    void theFirstReadingClosesNothingAndTheMinuteIsCountedFromIt() {
        state.observe(journal, 5_000, MOVING, FREE, NONE);
        state.observe(journal, 64_999, MOVING, FREE, NONE);
        assertEquals(List.of(), spans(), "the first reading opens the span, and a minute hasn't passed");
        state.observe(journal, 65_000, MOVING, FREE, NONE);
        Activity segment = spans().getFirst();
        assertEquals(5_000, segment.from());
        assertEquals(5_000, segment.started());
        assertEquals(Activity.EndedBy.SEGMENT, segment.endedBy());
        assertEquals("no task", segment.activity());
        assertEquals("", segment.next());
    }

    @Test
    void aChangeClosesTheSpanOfTheActivityLeftAndSaysWhatFor() {
        journal.heard(123_456);
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.observe(journal, 60_000, MOVING, FREE, NONE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 75_000, MINING, MINER, NONE);
        assertEquals(2, spans().size(), "the segment, then the change");
        Activity change = spans().getLast();
        assertEquals(new Stamp(75_000, 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", ""), change.stamp());
        assertEquals(Activity.Kind.TASK, change.kind());
        assertEquals("no task", change.activity());
        assertEquals(0, change.started(), "the spell began at the first reading");
        assertEquals(60_000, change.from(), "this span at the segment's end");
        assertEquals(Activity.EndedBy.CHANGE, change.endedBy());
        assertEquals("cut the mine", change.next());
        assertFalse(change.returned());
        assertEquals("Mining", change.report(), "the report, the hands and the place at the span's end");
        assertEquals("miner", change.hands());
        assertEquals(AT, change.at());
        assertEquals("Idle", change.orderKind());
        assertEquals("Mining[step=1, steps=9]", change.detail().get("report"));
        assertEquals(GarrisonStatus.inWords(new Order.Idle()), change.detail().get("order"));
    }

    @Test
    void backWithinTenSecondsIsAReturnAndTheSpanAfterStartsAtTheChange() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, FREE, NONE);
        state.tasked = Optional.empty();
        state.observe(journal, 50_000, MOVING, FREE, NONE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 53_000, MINING, FREE, NONE);
        Activity back = spans().getLast();
        assertTrue(back.returned(), "back to the mine after 3 s");
        assertEquals(50_000, back.from());
        assertEquals(50_000, back.started());
        state.observe(journal, 113_000, MINING, FREE, NONE);
        assertEquals(53_000, spans().getLast().from(), "the next span from the change");
        assertEquals(53_000, spans().getLast().started());
    }

    /** A span is stamped with the tasking it began under: a tasking given mid-span is the next span's. */
    @Test
    void aSpanCarriesTheTaskingItBeganUnder() {
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 5_000, MINING, FREE, NONE);
        assertEquals("", spans().getLast().stamp().orderId(), "the span of no task began under none");
        state.observe(journal, 65_000, MINING, FREE, NONE);
        assertEquals("S-7", spans().getLast().stamp().orderId(), "the mine's span, under its tasking");
        state.tasked = Optional.empty();
        state.observe(journal, 70_000, MOVING, FREE, NONE);
        assertEquals("S-7", spans().getLast().stamp().orderId(), "closed off its task: still the span it began under");
        state.observe(journal, 130_000, MOVING, FREE, NONE);
        assertEquals("", spans().getLast().stamp().orderId());
    }

    /** A fight taking a soldier off its task interrupts its tasking, named by its id; one with no task interrupts nothing. */
    @Test
    void aFightInterruptsTheTaskingTheSoldierWasOnAndNoneWithoutOne() {
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.observe(journal, 2_000, FIGHTING, FREE, NONE);
        assertEquals(List.of(), events.of(OrderEvent.class), "fighting from no task interrupts nothing");
        state.observe(journal, 4_000, MOVING, FREE, NONE);

        state.tasked = Optional.of(MINE);
        state.observe(journal, 10_000, MINING, FREE, NONE);
        state.observe(journal, 12_000, FIGHTING, FREE, NONE);

        List<OrderEvent> interrupted = events.of(OrderEvent.class);
        assertEquals(1, interrupted.size(), interrupted.toString());
        OrderEvent e = interrupted.getFirst();
        assertEquals(OrderEvent.Event.INTERRUPTED, e.event());
        assertEquals(OrderEvent.Level.TASKING, e.level());
        assertEquals(new Stamp(12_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), e.stamp());
        assertEquals("cut the mine", e.kind());
        assertEquals("fighting", e.reason());
        assertEquals(12_000, e.ageMillis(), "since the tasking was given");
        state.observe(journal, 14_000, MINING, FREE, NONE);
        assertEquals(1, events.of(OrderEvent.class).size(), "back on it interrupts nothing");
    }

    /** The work back after its tasking was done is a new tasking on the same task: a fight then interrupts the new one, held now. */
    @Test
    void aFightInterruptsTheTaskingHeldNowNotTheOneTheSpanBeganUnder() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, FREE, NONE);
        state.tasked = Optional.of(new TaskRegister.Tasking("S-8", "Alice", "cut the mine", 5_000, TaskRegister.State.UNDER_WAY,
                new Report.Mining(1, 9), OptionalInt.empty(), 5_000));
        state.observe(journal, 5_000, MINING, FREE, NONE);
        state.observe(journal, 8_000, FIGHTING, FREE, NONE);

        assertEquals(List.of("S-8"), events.of(OrderEvent.class).stream().map(e -> e.stamp().orderId()).toList());
        assertEquals(3_000, events.of(OrderEvent.class).getFirst().ageMillis());
    }

    /**
     * Its squad's register took it off its task before the tick read its tasking - the tick reads it once, first, and the
     * squad loop writes it before it records what it changed - so a fight then interrupts nothing: the tasking was ended
     * already, and one on another task wasn't the task the fight took it off.
     */
    @Test
    void aTaskingTakenOffBeforeTheTickReadsItIsNotInterrupted() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, FREE, NONE);
        state.tasked = Optional.empty();
        state.observe(journal, 2_000, FIGHTING, FREE, NONE);
        state.observe(journal, 4_000, MOVING, FREE, NONE);
        assertEquals(List.of(), events.of(OrderEvent.class), "taken off: nothing held to interrupt");

        state.tasked = Optional.of(MINE);
        state.observe(journal, 6_000, MINING, FREE, NONE);
        state.tasked = Optional.of(new TaskRegister.Tasking("S-9", "Alice", "wall the camp", 7_000, TaskRegister.State.UNDER_WAY,
                new Report.Fortifying(), OptionalInt.empty(), 7_000));
        state.observe(journal, 7_000, FIGHTING, FREE, NONE);
        assertEquals(List.of(), events.of(OrderEvent.class), "moved to the wall: the mine it was taken off is not the wall's tasking");
    }

    @Test
    void aStalledTickClosesOneSpanOverTheStall() {
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.observe(journal, 200_000, MOVING, FREE, NONE);
        assertEquals(1, spans().size());
        assertEquals(0, spans().getFirst().from());
        assertEquals(200_000, spans().getFirst().stamp().ts());
    }

    /** A death closes the span open at it at its time, the tick after; the span after starts there. */
    @Test
    void aDeathClosesTheSpanOpenAtItAndTheNextStartsThere() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, MINER, NONE);
        state.died(journal, 29_950, "death.fell.accident.generic[Alice]", new FlightRecorder.Casualty(List.of(), Optional.empty()));
        Incident death = events.of(Incident.class).getFirst();
        assertEquals(new Stamp(29_950, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), death.stamp(), "under the tasking it held");
        assertEquals(Incident.Kind.DEATH, death.note().kind());
        assertEquals("death.fell.accident.generic", death.note().what());
        assertEquals("", death.note().cause());
        assertEquals(Optional.of(AT), death.note().at(), "where its tick last stood it");
        assertEquals("death.fell.accident.generic[Alice]", death.note().detail().get("message"));
        assertEquals(List.of(), spans(), "closed by the tick, not the connection's thread");
        state.tasked = Optional.empty();
        state.observe(journal, 30_000, MOVING, FREE, NONE);
        assertEquals(List.of(Activity.EndedBy.DEATH, Activity.EndedBy.CHANGE), spans().stream().map(Activity::endedBy).toList());
        Activity died = spans().getFirst(), after = spans().getLast();
        assertEquals(29_950, died.stamp().ts());
        assertEquals("cut the mine", died.activity());
        assertEquals("", died.next(), "a death says nothing of what came next");
        assertEquals(29_950, after.from(), "the span after from the death");
        assertEquals("cut the mine", after.activity(), "the same activity, to its change");
        assertEquals(0, after.started(), "and the same spell");
        assertEquals("no task", after.next());
        state.observe(journal, 89_999, MOVING, FREE, NONE);
        assertEquals(2, spans().size(), "the next minute from the change");
        state.observe(journal, 90_000, MOVING, FREE, NONE);
        assertEquals(3, spans().size());
    }

    /**
     * The race: the tick closes a minute's span to 60 000, then the connection's thread says the death it heard at 59 950.
     * The incident stands, and the next tick says the span just closed was the one open at the death: a marker there.
     */
    @Test
    void aDeathHeardAfterTheTickClosedItsSpanIsAMarkerNotDropped() {
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.observe(journal, 60_000, MOVING, FREE, NONE);
        state.died(journal, 59_950, "death.attack.mob[Alice, entity.minecraft.zombie]", new FlightRecorder.Casualty(List.of(), Optional.empty()));
        state.observe(journal, 61_000, MOVING, FREE, NONE);
        assertEquals(List.of(Activity.EndedBy.SEGMENT, Activity.EndedBy.DEATH), spans().stream().map(Activity::endedBy).toList());
        Activity marker = spans().getLast();
        assertEquals(60_000, marker.from());
        assertEquals(60_000, marker.stamp().ts(), "no length: the span before it is the one open at the death");
        assertEquals(1, events.of(Incident.class).size());
        state.observe(journal, 120_000, MOVING, FREE, NONE);
        assertEquals(60_000, spans().getLast().from(), "the next minute counts from the marker");
    }

    /** A connection lost before its soldier's state was made - joined, no position yet - is still its disconnect, stamped as its. */
    @Test
    void aDisconnectWithNoStateYetIsStillTheSoldiers() {
        SoldierState.disconnected(journal, 3_000, Optional.empty(), "Bob", "Bravo", new IOException("Timed out"));
        Incident row = events.of(Incident.class).getFirst();
        assertEquals(new Stamp(3_000, -1, 6_000, Echelon.SOLDIER, "Bob", "Bravo", ""), row.stamp());
        assertEquals("IOException", row.note().what());
        state.tasked = Optional.of(MINE);
        SoldierState.disconnected(journal, 4_000, Optional.of(state), "Alice", "Alpha", new IOException("Timed out"));
        assertEquals("S-7", events.of(Incident.class).getLast().stamp().orderId(), "with a state, under its tasking");
    }

    /** A death before the first reading closes nothing: there's no span open. */
    @Test
    void aDeathBeforeTheFirstReadingIsDropped() {
        state.died(journal, 1_000, "death.attack.mob[Alice, entity.minecraft.zombie]", new FlightRecorder.Casualty(List.of(), Optional.empty()));
        state.observe(journal, 2_000, MOVING, FREE, NONE);
        state.observe(journal, 62_000, MOVING, FREE, NONE);
        assertEquals(List.of(Activity.EndedBy.SEGMENT), spans().stream().map(Activity::endedBy).toList());
        assertEquals(Optional.empty(), events.of(Incident.class).getFirst().note().at(), "nowhere yet");
        assertEquals("entity.minecraft.zombie", events.of(Incident.class).getFirst().note().cause());
    }

    /**
     * A spell with the hands is one row at its end: the routine, from its start, what came next, its walk and pack in its
     * detail - stamped with the tasking held when the spell began, not one taken off or given since.
     */
    @Test
    void aHandsSpellIsOneRowAtItsEndUnderTheTaskingItBeganUnder() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, MINER, NONE);
        state.tasked = Optional.empty();
        state.observe(journal, 10_000, MOVING, MINER, NONE);
        ErrandLedger.Errand mined = new ErrandLedger.Errand("Alice", "MINER", ErrandLedger.FREE, 0, new Position(0, 64, 0), new Position(30, 64, 40), AT,
                102.5, 2, Map.of("cobblestone", 2), Map.of("torch", 1), false, true, Optional.empty());
        state.hands(journal, 20_000, mined, MOVING); // the tick ends the spell, then observes the hands free
        state.observe(journal, 20_000, MOVING, FREE, NONE);
        List<Activity> hands = spans().stream().filter(a -> a.kind() == Activity.Kind.HANDS).toList();
        assertEquals(1, hands.size(), hands.toString());
        Activity row = hands.getFirst();
        assertEquals(new Stamp(20_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), row.stamp(), "under the tasking it began under");
        assertEquals("miner", row.activity());
        assertEquals(0, row.started());
        assertEquals(0, row.from(), "one row the spell: from its start");
        assertEquals(Activity.EndedBy.CHANGE, row.endedBy());
        assertEquals("free", row.next());
        assertFalse(row.returned());
        assertEquals("", row.hands(), "free at its end");
        assertEquals("Moving", row.report());
        assertEquals("Idle", row.orderKind());
        assertEquals(AT, row.at());
        assertEquals(Map.of("walked", 102.5, "moved", 2, "changes", Map.of("cobblestone", 2), "used", Map.of("torch", 1), "from", List.of(0.0, 64.0, 0.0),
                "farthest", List.of(30.0, 64.0, 40.0), "out", 50.0, "unpaid", true, "transfer", false), row.detail());

        state.observe(journal, 21_000, MOVING, Optional.of(Hands.Routine.DEPOSITOR), NONE);
        state.tasked = Optional.of(MINE);
        state.hands(journal, 30_000, new ErrandLedger.Errand("Alice", "DEPOSITOR", "MINER", 21_000, AT, AT, AT, 0, 64, Map.of("cobblestone", -64), Map.of(),
                true, false, Optional.empty()), MINING);
        Activity put = spans().getLast();
        assertEquals("", put.stamp().orderId(), "begun under no tasking: given one since is the next spell's");
        assertEquals("miner", put.next());
        assertEquals("miner", put.hands(), "the routine its hands went to");
    }

    /**
     * A spell open across a reconnect is the last connection's - the ledger outlives it and ends the spell on the new state's
     * first tick, begun before the outage, its walk the jump to the rejoin - and writes no row, nor does one merged with the
     * same routine again; one the ledger began on the state's first tick, read just before the state was, does.
     */
    @Test
    void aSpellBegunBeforeThisStateBeganWritesNoRow() {
        state.hands(journal, 90_000, new ErrandLedger.Errand("Alice", "MINER", ErrandLedger.FREE, 5_000, AT, AT, AT, 300, 0, Map.of(), Map.of(),
                false, true, Optional.empty()), MOVING); // ended before the new state's first reading
        state.observe(journal, 90_000, MOVING, MINER, NONE);
        state.hands(journal, 150_000, new ErrandLedger.Errand("Alice", "MINER", ErrandLedger.FREE, 10_000, AT, AT, AT, 300, 0, Map.of(), Map.of(),
                false, true, Optional.empty()), MOVING); // the same routine before and after the outage: one spell to the ledger
        assertEquals(List.of(), spans().stream().filter(a -> a.kind() == Activity.Kind.HANDS).toList(), "neither spell is this state's");
        state.hands(journal, 160_000, new ErrandLedger.Errand("Alice", "DEPOSITOR", ErrandLedger.FREE, 89_990, AT, AT, AT, 3, 64, Map.of(), Map.of(),
                true, false, Optional.empty()), MOVING);
        assertEquals(List.of(89_990L), spans().stream().filter(a -> a.kind() == Activity.Kind.HANDS).map(Activity::started).toList(),
                "begun on its first tick: its own");
    }

    /** A blow heard is damage at where the soldier stands: what it dealt and the health before; a heal or the first reading none. */
    @Test
    void aHealthDropIsDamage() {
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.heard(journal, 1_000, Optional.empty(), new HealthUpdate(20, 20));
        state.heard(journal, 2_000, Optional.of(new HealthUpdate(20, 20)), new HealthUpdate(17, 20));
        state.heard(journal, 3_000, Optional.of(new HealthUpdate(17, 20)), new HealthUpdate(18, 20));
        List<Incident> hurt = events.of(Incident.class);
        assertEquals(1, hurt.size(), hurt.toString());
        Incident.Note note = hurt.getFirst().note();
        assertEquals(Incident.Kind.DAMAGE, note.kind());
        assertEquals("hurt", note.what());
        assertEquals(OptionalDouble.of(17), note.health());
        assertEquals(Optional.of(AT), note.at());
        assertEquals(Map.of("before", 20.0, "dealt", 3.0), note.detail());
    }

    /** A contact's note, made by the tick, is stamped as the soldier's under its tasking. */
    @Test
    void aContactTakenFromTheTickIsStampedAsTheSoldiers() {
        state.tasked = Optional.of(MINE);
        Incident.Note begun = new Incident.Note(Incident.Kind.CONTACT, "begun", "FIGHTS", Optional.of(AT), OptionalDouble.of(20), List.of("zombie"), 0, Map.of());
        state.observe(journal, 4_000, FIGHTING, FREE, List.of(begun));
        Incident contact = events.of(Incident.class).getFirst();
        assertEquals(new Stamp(4_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), contact.stamp());
        assertEquals(begun, contact.note());
    }

    /** A soldier's SITREP: where, its report and order, its condition, what it carries and its activity, under its tasking. */
    @Test
    void aStatusIsTheSoldiersSitrepUnderItsTasking() {
        state.tasked = Optional.of(MINE);
        state.carried = Map.of("cobblestone", 12);
        state.status(journal, 5_000, MINING, false);
        Status before = events.of(Status.class).getFirst();
        assertEquals("", before.activity(), "no activity before its first tick");
        assertEquals("", before.hands());
        assertFalse(before.blocksKnown());
        state.observe(journal, 6_000, MINING, MINER, NONE);
        state.status(journal, 10_000, MINING, true);
        Status status = events.of(Status.class).getLast();
        assertEquals(new Stamp(10_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), status.stamp());
        assertEquals("Mining[step=1, steps=9]", status.report());
        assertEquals("Mining", status.reportKind());
        assertEquals("Idle", status.order());
        assertEquals("Idle", status.orderKind());
        assertEquals(AT, status.at());
        assertTrue(status.blocksKnown());
        assertEquals(Optional.empty(), status.condition());
        assertEquals("cut the mine", status.activity());
        assertEquals("miner", status.hands());
        assertEquals(Map.of("cobblestone", 12), status.carried());
    }

    private List<Activity> stills() {
        return spans().stream().filter(a -> a.kind() == Activity.Kind.STILL).toList();
    }

    private static Optional<StoodStill.Still> still(StoodStill.Whose whose, long since) {
        return Optional.of(new StoodStill.Still(whose, since, "Alpha/2"));
    }

    /**
     * Stood still past the pause, a span at a time: opened at the first reading of it, closed every minute, at a change of
     * whose - the same spell going on - and when it ends; each from its true start, under the tasking it began under or
     * its whose last changed under, for the unit it opened with.
     */
    @Test
    void aSpellStoodStillIsSpansOpenedAtItsFirstReadingClosedAtAMinuteAChangeAndItsEnd() {
        state.still(journal, 5_000, Optional.empty(), MOVING, FREE);
        state.still(journal, 15_000, Optional.empty(), MOVING, FREE);
        assertEquals(List.of(), stills(), "moving: none");
        Optional<StoodStill.Still> underOrders = still(StoodStill.Whose.UNDER_ORDERS, 10_000);
        state.still(journal, 20_000, underOrders, MOVING, FREE);
        state.still(journal, 79_999, underOrders, MOVING, FREE);
        assertEquals(List.of(), stills(), "opened at 20 000, and a minute hasn't passed");

        state.tasked = Optional.of(MINE);
        state.still(journal, 80_000, underOrders, MOVING, FREE);
        assertEquals(1, stills().size(), "a minute: a segment");
        Activity segment = stills().getLast();
        assertEquals(new Stamp(80_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", ""), segment.stamp(), "under the tasking the spell began under: none");
        assertEquals(Activity.Kind.STILL, segment.kind());
        assertEquals("under orders", segment.activity());
        assertEquals(10_000, segment.started(), "the spell's true start");
        assertEquals(20_000, segment.from(), "the span from where it was first read");
        assertEquals(Activity.EndedBy.SEGMENT, segment.endedBy());
        assertEquals("", segment.next());
        assertFalse(segment.returned());
        assertEquals("Moving", segment.report());
        assertEquals("Idle", segment.orderKind());
        assertEquals("", segment.hands());
        assertEquals(AT, segment.at());
        assertEquals(Map.of("unit", "Alpha/2"), segment.detail());

        state.still(journal, 85_000, Optional.of(new StoodStill.Still(StoodStill.Whose.UNDER_ORDERS, 10_000, "Alpha")), MOVING, FREE);
        assertEquals(1, stills().size(), "its unit changed alone: no change");

        state.still(journal, 90_000, still(StoodStill.Whose.AT_WORK, 10_000), MINING, MINER);
        Activity toWork = stills().getLast();
        assertEquals("", toWork.stamp().orderId(), "still the tasking it began under");
        assertEquals(Map.of("unit", "Alpha/2"), toWork.detail(), "the unit it opened with");
        assertEquals(List.of(80_000L, 90_000L), List.of(toWork.from(), toWork.stamp().ts()));
        assertEquals("under orders", toWork.activity(), "the span of the whose left");
        assertEquals(Activity.EndedBy.CHANGE, toWork.endedBy());
        assertEquals("at work", toWork.next());
        assertEquals(10_000, toWork.started(), "the same spell");
        assertEquals("Mining", toWork.report(), "what it ended on");
        assertEquals("miner", toWork.hands());

        state.still(journal, 100_000, Optional.empty(), MOVING, FREE);
        Activity moved = stills().getLast();
        assertEquals(List.of(90_000L, 100_000L), List.of(moved.from(), moved.stamp().ts()));
        assertEquals("at work", moved.activity());
        assertEquals(10_000, moved.started());
        assertEquals("ended", moved.next(), "it moved, rested, or its watch let it go");
        assertEquals("S-7", moved.stamp().orderId(), "under the tasking its whose changed under");
        assertEquals(Map.of("unit", "Alpha/2"), moved.detail());
        assertEquals(3, stills().size());

        state.still(journal, 200_000, Optional.empty(), MOVING, FREE);
        assertEquals(3, stills().size(), "closed: nothing more while it moves");
        state.still(journal, 210_000, still(StoodStill.Whose.WITHOUT_WORK, 200_000), MOVING, FREE);
        state.still(journal, 269_999, still(StoodStill.Whose.WITHOUT_WORK, 200_000), MOVING, FREE);
        assertEquals(3, stills().size(), "a new spell opened at 210 000");
        state.still(journal, 270_000, still(StoodStill.Whose.WITHOUT_WORK, 200_000), MOVING, FREE);
        assertEquals(List.of(210_000L, 270_000L, 200_000L), List.of(stills().getLast().from(), stills().getLast().stamp().ts(), stills().getLast().started()));
        assertEquals("without work", stills().getLast().activity());
        assertEquals(List.of(), spans().stream().filter(a -> a.kind() != Activity.Kind.STILL).toList(), "no span of its task");
    }

    /** A disconnect: the exception's class, and the server's reason; with no message, its class's name. */
    @Test
    void aDisconnectIsItsClassAndItsReason() {
        Incident.Note gone = SoldierState.disconnect(new IOException("the server disconnected it: Timed out"));
        assertEquals(Incident.Kind.DISCONNECT, gone.kind());
        assertEquals("IOException", gone.what());
        assertEquals("the server disconnected it: Timed out", gone.cause());
        Incident.Note bare = SoldierState.disconnect(new IllegalStateException());
        assertEquals("IllegalStateException", bare.what());
        assertEquals("java.lang.IllegalStateException", bare.cause());
        state.observe(journal, 0, MOVING, FREE, NONE);
        state.incident(journal, 7_000, gone);
        Incident row = events.of(Incident.class).getFirst();
        assertEquals("Alice", row.stamp().unit());
        assertEquals(Optional.empty(), row.note().at(), "as noted: a disconnect is no place");
    }

    /** An act is the soldier's, under the tasking it holds; one with no place of its own is where its tick last stood it, a dig's cell kept. */
    @Test
    void anActIsTheSoldiersAndOneWithNoPlaceIsWhereItStands() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, MINING, MINER, NONE);
        Act.Note eaten = new Act.Note(Act.Kind.EAT, "bread", "", "", 1, Optional.empty(), "RATIONS", Map.of("food", 20));
        Act.Note dug = new Act.Note(Act.Kind.DIG, "stone", "stone_pickaxe", "", 1, Optional.of(new Position(3, 20, 4)), "MINER", Map.of());
        state.act(journal, 1_000, eaten);
        state.act(journal, 1_050, dug);

        List<Act> acts = events.of(Act.class);
        assertEquals(List.of(eaten.at(AT), dug), acts.stream().map(Act::note).toList());
        assertEquals(List.of(1_000L, 1_050L), acts.stream().map(a -> a.stamp().ts()).toList());
        assertTrue(acts.stream().allMatch(a -> a.stamp().unit().equals("Alice") && a.stamp().squad().equals("Alpha") && a.stamp().orderId().equals("S-7")
                && a.stamp().echelon() == Echelon.SOLDIER), acts.toString());
    }

    /** Every timed act is a step row, its answer and both times in their columns; one past 1.25 x its expected time is also an [Overrun] line. */
    @Test
    void everyTimedActIsAStepRowAndAnOverrunIsALine() {
        state.observe(journal, 0, MINING, MINER, NONE);
        Timed inTime = new Timed("BUILDER", "place the wall", "place", 4, 5, Timed.Outcome.CONFIRMED);
        Timed late = new Timed("BUILDER", "place the wall", "place", 4, 6, Timed.Outcome.CONFIRMED);
        try (LogLines lines = new LogLines(SoldierState.class)) {
            state.timed(journal, 1_000, inTime);
            assertEquals(List.of(), lines.containing("[Overrun]"), "5 is not over 1.25 x 4");
            state.timed(journal, 1_050, late);
            assertEquals(List.of("[Overrun] Alice's place took 6 ticks, over 1.25 x the 4 expected"), lines.containing("[Overrun]"));
        }
        List<Act.Note> rows = events.of(Act.class).stream().map(Act::note).toList();
        assertEquals(List.of(inTime.note().at(AT), late.note().at(AT)), rows);
        Act.Note row = rows.getLast();
        assertEquals(Act.Kind.STEP, row.kind());
        assertEquals(List.of(4, 6, "confirmed"), List.of(row.expectedTicks(), row.ticks(), row.answer()));
    }

    /** An overrun is a confirmed answer that came late: a refused or unanswered act is its step's fail line, never an overrun. */
    @Test
    void anActNeverAnsweredIsNoOverrun() {
        state.observe(journal, 0, MINING, MINER, NONE);
        try (LogLines lines = new LogLines(SoldierState.class)) {
            state.timed(journal, 1_000, new Timed("BUILDER", "place the wall", "place", 4, 40, Timed.Outcome.UNANSWERED));
            state.timed(journal, 1_050, new Timed("BUILDER", "place the wall", "place", 4, 40, Timed.Outcome.REFUSED));
            assertEquals(List.of(), lines.containing("[Overrun]"));
        }
        assertEquals(2, events.of(Act.class).size(), "each a step row all the same");
    }

    /** The tick takes each routine's acts and every routine's timed acts, each once. */
    @Test
    void theTickTakesTheRoutinesActsAndTheirTimings() {
        state.observe(journal, 0, MINING, MINER, NONE);
        io.github.jayessdeesea.minecraft.bot.Acts.Kept eating = new io.github.jayessdeesea.minecraft.bot.Acts.Kept(Hands.Routine.RATIONS);
        eating.did(Act.Kind.EAT, "bread", 1, Map.of());
        io.github.jayessdeesea.minecraft.bot.script.Timings.Kept building = state.timings(Hands.Routine.BUILDER);
        assertSame(building, state.timings(Hands.Routine.BUILDER), "one a routine");
        building.timed("place the wall", "place", 4, 3, Timed.Outcome.REFUSED);
        state.acted(journal, 1_000, Stream.of(eating));
        state.acted(journal, 1_050, Stream.of(eating));
        assertEquals(List.of(Act.Kind.EAT, Act.Kind.STEP), events.of(Act.class).stream().map(a -> a.note().kind()).toList());
        assertEquals("refused", events.of(Act.class).getLast().note().answer());
    }

    /** The stairs' stop is said only while the mine is its task (backlog/cantco-register.md, 2c): before any tasking too. */
    @Test
    void aRoutinesReportIsItsToSayOnlyUnderItsOwnTaskOrNoneYet() {
        assertTrue(SoldierState.reportsFor(Optional.empty(), "cut the mine"), "no tasking yet: the first cycle");
        assertTrue(SoldierState.reportsFor(Optional.of(MINE), "cut the mine"));
        assertFalse(SoldierState.reportsFor(Optional.of(new TaskRegister.Tasking("S-8", "Alice", "dig the camp's ground", 0, TaskRegister.State.UNDER_WAY,
                new Report.Working("dig the camp's ground", 1), OptionalInt.empty(), 0)), "cut the mine"), "a dig the police call handed it");
    }

    /** The tick's reading returns the tasking it read: the one its report is made under, first reading or not. */
    @Test
    void aReadingReturnsTheTaskingItWasMadeUnder() {
        assertEquals(Optional.empty(), state.observe(journal, 0, MOVING, FREE, NONE));
        state.tasked = Optional.of(MINE);
        assertEquals(Optional.of(MINE), state.observe(journal, 1_000, MINING, MINER, NONE));
    }
}
