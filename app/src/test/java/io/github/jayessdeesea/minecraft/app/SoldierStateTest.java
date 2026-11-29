package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    private final RecordedEvents events = new RecordedEvents();
    private final ForceJournal journal = new ForceJournal(events, () -> Optional.of(new TimeOfDay(6_000, true)));
    private final SoldierState state = new SoldierState("Alice");

    private List<Activity> spans() {
        return events.of(Activity.class);
    }

    @Test
    void theFirstReadingClosesNothingAndTheMinuteIsCountedFromIt() {
        state.observe(journal, 5_000, "Alpha", MOVING, FREE);
        state.observe(journal, 64_999, "Alpha", MOVING, FREE);
        assertEquals(List.of(), spans(), "the first reading opens the span, and a minute hasn't passed");
        state.observe(journal, 65_000, "Alpha", MOVING, FREE);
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
        state.observe(journal, 0, "Alpha", MOVING, FREE);
        state.observe(journal, 60_000, "Alpha", MOVING, FREE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 75_000, "Alpha", MINING, MINER);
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
        state.observe(journal, 0, "Alpha", MINING, FREE);
        state.tasked = Optional.empty();
        state.observe(journal, 50_000, "Alpha", MOVING, FREE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 53_000, "Alpha", MINING, FREE);
        Activity back = spans().getLast();
        assertTrue(back.returned(), "back to the mine after 3 s");
        assertEquals(50_000, back.from());
        assertEquals(50_000, back.started());
        state.observe(journal, 113_000, "Alpha", MINING, FREE);
        assertEquals(53_000, spans().getLast().from(), "the next span from the change");
        assertEquals(53_000, spans().getLast().started());
    }

    /** A span is stamped with the tasking it began under: a tasking given mid-span is the next span's. */
    @Test
    void aSpanCarriesTheTaskingItBeganUnder() {
        state.observe(journal, 0, "Alpha", MOVING, FREE);
        state.tasked = Optional.of(MINE);
        state.observe(journal, 5_000, "Alpha", MINING, FREE);
        assertEquals("", spans().getLast().stamp().orderId(), "the span of no task began under none");
        state.observe(journal, 65_000, "Alpha", MINING, FREE);
        assertEquals("S-7", spans().getLast().stamp().orderId(), "the mine's span, under its tasking");
        state.tasked = Optional.empty();
        state.observe(journal, 70_000, "Alpha", MOVING, FREE);
        assertEquals("S-7", spans().getLast().stamp().orderId(), "closed off its task: still the span it began under");
        state.observe(journal, 130_000, "Alpha", MOVING, FREE);
        assertEquals("", spans().getLast().stamp().orderId());
    }

    /** A fight taking a soldier off its task interrupts its tasking, named by its id; one with no task interrupts nothing. */
    @Test
    void aFightInterruptsTheTaskingTheSoldierWasOnAndNoneWithoutOne() {
        state.observe(journal, 0, "Alpha", MOVING, FREE);
        state.observe(journal, 2_000, "Alpha", FIGHTING, FREE);
        assertEquals(List.of(), events.of(OrderEvent.class), "fighting from no task interrupts nothing");
        state.observe(journal, 4_000, "Alpha", MOVING, FREE);

        state.tasked = Optional.of(MINE);
        state.observe(journal, 10_000, "Alpha", MINING, FREE);
        state.observe(journal, 12_000, "Alpha", FIGHTING, FREE);

        List<OrderEvent> interrupted = events.of(OrderEvent.class);
        assertEquals(1, interrupted.size(), interrupted.toString());
        OrderEvent e = interrupted.getFirst();
        assertEquals(OrderEvent.Event.INTERRUPTED, e.event());
        assertEquals(OrderEvent.Level.TASKING, e.level());
        assertEquals(new Stamp(12_000, -1, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"), e.stamp());
        assertEquals("cut the mine", e.kind());
        assertEquals("fighting", e.reason());
        assertEquals(12_000, e.ageMillis(), "since the tasking was given");
        state.observe(journal, 14_000, "Alpha", MINING, FREE);
        assertEquals(1, events.of(OrderEvent.class).size(), "back on it interrupts nothing");
    }

    /** The work back after its tasking was done is a new tasking on the same task: a fight then interrupts the new one, held now. */
    @Test
    void aFightInterruptsTheTaskingHeldNowNotTheOneTheSpanBeganUnder() {
        state.tasked = Optional.of(MINE);
        state.observe(journal, 0, "Alpha", MINING, FREE);
        state.tasked = Optional.of(new TaskRegister.Tasking("S-8", "Alice", "cut the mine", 5_000, TaskRegister.State.UNDER_WAY,
                new Report.Mining(1, 9), OptionalInt.empty(), 5_000));
        state.observe(journal, 5_000, "Alpha", MINING, FREE);
        state.observe(journal, 8_000, "Alpha", FIGHTING, FREE);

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
        state.observe(journal, 0, "Alpha", MINING, FREE);
        state.tasked = Optional.empty();
        state.observe(journal, 2_000, "Alpha", FIGHTING, FREE);
        state.observe(journal, 4_000, "Alpha", MOVING, FREE);
        assertEquals(List.of(), events.of(OrderEvent.class), "taken off: nothing held to interrupt");

        state.tasked = Optional.of(MINE);
        state.observe(journal, 6_000, "Alpha", MINING, FREE);
        state.tasked = Optional.of(new TaskRegister.Tasking("S-9", "Alice", "wall the camp", 7_000, TaskRegister.State.UNDER_WAY,
                new Report.Fortifying(), OptionalInt.empty(), 7_000));
        state.observe(journal, 7_000, "Alpha", FIGHTING, FREE);
        assertEquals(List.of(), events.of(OrderEvent.class), "moved to the wall: the mine it was taken off is not the wall's tasking");
    }

    @Test
    void aStalledTickClosesOneSpanOverTheStall() {
        state.observe(journal, 0, "Alpha", MOVING, FREE);
        state.observe(journal, 200_000, "Alpha", MOVING, FREE);
        assertEquals(1, spans().size());
        assertEquals(0, spans().getFirst().from());
        assertEquals(200_000, spans().getFirst().stamp().ts());
    }
}
