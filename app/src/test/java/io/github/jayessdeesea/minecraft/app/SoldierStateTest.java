package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A soldier's activity, a span at a time, to the force's journal. */
class SoldierStateTest {

    private static final Position AT = new Position(1.5, 64, -2.5);
    private static final SoldierStatus MOVING = new SoldierStatus("Alice", AT, new Order.Idle(), new Report.Moving(), Optional.empty());
    private static final SoldierStatus MINING = new SoldierStatus("Alice", AT, new Order.Idle(), new Report.Mining(1, 9), Optional.empty());
    private static final Optional<Hands.Routine> FREE = Optional.empty(), MINER = Optional.of(Hands.Routine.MINER);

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
        state.task = Optional.of("cut the mine");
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
        state.task = Optional.of("cut the mine");
        state.observe(journal, 0, "Alpha", MINING, FREE);
        state.task = Optional.empty();
        state.observe(journal, 50_000, "Alpha", MOVING, FREE);
        state.task = Optional.of("cut the mine");
        state.observe(journal, 53_000, "Alpha", MINING, FREE);
        Activity back = spans().getLast();
        assertTrue(back.returned(), "back to the mine after 3 s");
        assertEquals(50_000, back.from());
        assertEquals(50_000, back.started());
        state.observe(journal, 113_000, "Alpha", MINING, FREE);
        assertEquals(53_000, spans().getLast().from(), "the next span from the change");
        assertEquals(53_000, spans().getLast().started());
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
