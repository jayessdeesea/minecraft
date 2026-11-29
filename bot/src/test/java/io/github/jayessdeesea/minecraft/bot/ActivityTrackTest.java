package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActivityTrackTest {

    private static final Optional<String> THE_MINE = Optional.of("cut the mine"), NO_TASK = Optional.empty();
    private static final SoldierActivity UNASSIGNED = SoldierActivity.of(new Report.Moving(), NO_TASK);
    private static final SoldierActivity MINING = SoldierActivity.of(new Report.Mining(3, 20), THE_MINE);
    private static final SoldierActivity FIGHTING = SoldierActivity.of(new Report.InContact(2), THE_MINE);
    private static final Optional<Hands.Routine> FREE = Optional.empty(), MINER = Optional.of(Hands.Routine.MINER);

    @Test
    void anActivityIsTheFightTheRecoveryTheTaskOrNone() {
        assertEquals(new SoldierActivity.Fighting(), FIGHTING);
        assertEquals(new SoldierActivity.Recovering(), SoldierActivity.of(new Report.Recovering(), THE_MINE));
        assertEquals(new SoldierActivity.OnTask("cut the mine"), MINING);
        assertEquals("cut the mine", MINING.label());
        assertEquals("no task", UNASSIGNED.label());
    }

    @Test
    void theSameTaskUnderAnotherReportIsNoChange() {
        ActivityTrack track = new ActivityTrack();
        assertTrue(track.observe(0, MINING, FREE).isEmpty(), "the first reading is no change");
        assertTrue(track.observe(50, SoldierActivity.of(new Report.Moving(), THE_MINE), FREE).isEmpty(), "walking to the next step");
        assertTrue(track.observe(100, SoldierActivity.of(new Report.InPosition(), THE_MINE), FREE).isEmpty());
        assertEquals(0, track.now().orElseThrow().changes());
    }

    @Test
    void aRoutineTakingTheHandsIsAStepOfTheTaskNotAChange() {
        ActivityTrack track = new ActivityTrack();
        track.observe(0, MINING, FREE);
        assertTrue(track.observe(4_000, MINING, MINER).isEmpty());
        assertEquals(new ActivityTrack.Now(MINING, MINER, 0, 0, 0), track.now().orElseThrow(), "its hands are the miner's, its task since the start");
        assertTrue(track.observe(5_000, MINING, FREE).isEmpty());
        assertEquals(FREE, track.now().orElseThrow().hands());
    }

    @Test
    void aChangeSaysWhatWasLeftAfterHowLong() {
        ActivityTrack track = new ActivityTrack();
        track.observe(1_000, UNASSIGNED, FREE);
        ActivityTrack.Change change = track.observe(13_000, MINING, MINER).orElseThrow();
        assertEquals(UNASSIGNED, change.from());
        assertEquals(MINING, change.to());
        assertEquals(12_000, change.heldMillis());
        assertFalse(change.returned());
        assertEquals("no task -> cut the mine after 12 s", change.describe());
        assertEquals(new ActivityTrack.Now(MINING, MINER, 13_000, 1, 0), track.now().orElseThrow());
    }

    @Test
    void backToTheActivityJustLeftWithinTenSecondsIsAReturn() {
        ActivityTrack track = new ActivityTrack();
        track.observe(0, MINING, FREE);
        track.observe(60_000, UNASSIGNED, FREE);
        ActivityTrack.Change back = track.observe(63_000, MINING, FREE).orElseThrow();
        assertTrue(back.returned());
        assertEquals("no task -> cut the mine after 3 s (back again)", back.describe());
        assertEquals(1, track.now().orElseThrow().returns());
    }

    /** A change at {@code held} into the activity, from no task to the mine - a return where {@code returned}. */
    private static Optional<ActivityTrack.Change> changeAfter(long held, boolean returned) {
        return Optional.of(new ActivityTrack.Change(UNASSIGNED, MINING, held, returned, returned ? 1 : 0));
    }

    /** The spans: closed at each change, and at least every minute while the activity holds (operator, 2026-11-27). */
    @Test
    void aSpanClosesAtEachChangeAndAtLeastEveryMinute() {
        assertEquals(Optional.empty(), ActivityTrack.span(0, 30_000, Optional.empty()), "under a minute, no change: nothing yet");
        assertEquals(Optional.of(new ActivityTrack.Span(0, 60_000, Activity.EndedBy.SEGMENT)), ActivityTrack.span(0, 60_000, Optional.empty()),
                "a minute held: a segment");
        assertEquals(Optional.of(new ActivityTrack.Span(60_000, 75_000, Activity.EndedBy.CHANGE)), ActivityTrack.span(60_000, 75_000, changeAfter(75_000, false)),
                "a change after a segment: from the segment's end");
        assertEquals(Optional.of(new ActivityTrack.Span(0, 3_000, Activity.EndedBy.CHANGE)), ActivityTrack.span(0, 3_000, changeAfter(3_000, true)),
                "a return closes its span like any change");
        assertEquals(Optional.of(new ActivityTrack.Span(0, 200_000, Activity.EndedBy.SEGMENT)), ActivityTrack.span(0, 200_000, Optional.empty()),
                "a stalled tick: one span over the stall, not one a minute");
    }

    private static boolean interrupts(SoldierActivity from, SoldierActivity to) {
        return new ActivityTrack.Change(from, to, 1_000, false, 0).interrupts();
    }

    /** A task is interrupted by a fight or a recovery taking the soldier off it - not by its leaving it, nor between the two. */
    @Test
    void aFightOrARecoveryInterruptsATaskAndNothingElseDoes() {
        SoldierActivity recovering = new SoldierActivity.Recovering(), walling = new SoldierActivity.OnTask("wall the camp");
        assertTrue(interrupts(MINING, FIGHTING), "on task, then fighting");
        assertTrue(interrupts(MINING, recovering), "on task, then recovering");
        assertFalse(interrupts(MINING, UNASSIGNED), "taken off its task");
        assertFalse(interrupts(MINING, walling), "on to another task");
        assertFalse(interrupts(FIGHTING, recovering), "no task to interrupt");
        assertFalse(interrupts(UNASSIGNED, FIGHTING), "no task to interrupt");
        assertFalse(interrupts(FIGHTING, MINING), "back to it");
    }

    @Test
    void backAfterTheActivityBetweenWasHeldTenSecondsIsNoReturn() {
        ActivityTrack track = new ActivityTrack();
        track.observe(0, MINING, FREE);
        track.observe(60_000, FIGHTING, FREE);
        assertFalse(track.observe(60_000 + ActivityTrack.RETURN_MILLIS, MINING, FREE).orElseThrow().returned());
        assertEquals(0, track.now().orElseThrow().returns());
    }
}
