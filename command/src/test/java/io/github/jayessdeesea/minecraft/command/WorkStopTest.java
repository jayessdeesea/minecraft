package io.github.jayessdeesea.minecraft.command;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A squad's work stopped (backlog/cantco-register.md, commit 2b): said once, held till the stairs pass the step or another objective. */
class WorkStopTest {
    private static final Objective MINE = new Objective("Cut the mine down to the iron", new Position(4, 16, 4), "Stone and iron for the camp",
            new Objective.Task.Mine());
    private static final Objective WALL = new Objective("Wall the camp in", new Position(0, 64, 0), "Nothing walks in", new Objective.Task.Fortify());
    private static final String R = "can't cut the staircase further: no floor under step 12 - not floored: 24 blocks put under it already";
    private static final Optional<WorkStop> HELD = Optional.of(new WorkStop(MINE, 11, R));

    private static Optional<WorkStop> next(Optional<WorkStop> held, Objective current, Objective on, WorkStop.Word word) {
        return WorkStop.next(held, current, on, word);
    }

    @Test
    void row1AStopWithNothingHeldIsHeldAndSaid() {
        Optional<WorkStop> next = next(Optional.empty(), MINE, MINE, new WorkStop.Word.Stopped(11, R));
        assertEquals(HELD, next);
        assertTrue(WorkStop.said(Optional.empty(), next));
    }

    @Test
    void row2TheSameStopAgainIsHeldSilent() {
        Optional<WorkStop> next = next(HELD, MINE, MINE, new WorkStop.Word.Stopped(11, R));
        assertEquals(HELD, next);
        assertFalse(WorkStop.said(HELD, next));
    }

    @Test
    void row3TheWordsCountChangedIsTheStopHeldSilent() {
        Optional<WorkStop> next = next(HELD, MINE, MINE, new WorkStop.Word.Stopped(11, R.replace("24 blocks", "25 blocks")));
        assertEquals(HELD, next);
        assertFalse(WorkStop.said(HELD, next));
    }

    @Test
    void row4AMinerWaitingBehindHoldsIt() {
        assertEquals(HELD, next(HELD, MINE, MINE, new WorkStop.Word.CutTo(0)));
    }

    @Test
    void row5CutToTheStepHoldsIt() {
        assertEquals(HELD, next(HELD, MINE, MINE, new WorkStop.Word.CutTo(11)));
    }

    @Test
    void row6CutPastTheStepClearsIt() {
        assertEquals(Optional.empty(), next(HELD, MINE, MINE, new WorkStop.Word.CutTo(12)));
        assertEquals(Optional.empty(), next(HELD, MINE, MINE, new WorkStop.Word.CutTo(Integer.MAX_VALUE)), "cut to the bottom");
    }

    @Test
    void row7NobodyOnTheStairsHoldsIt() {
        assertEquals(HELD, next(HELD, MINE, MINE, new WorkStop.Word.None()));
    }

    @Test
    void row8AStaleCycleOnTheObjectiveBeforeHoldsNothing() {
        Optional<WorkStop> next = next(HELD, WALL, MINE, new WorkStop.Word.Stopped(11, R));
        assertEquals(Optional.empty(), next);
        assertFalse(WorkStop.said(HELD, next));
    }

    @Test
    void row9AWordOnAnotherObjectiveThanTheCurrentIsNotHeld() {
        Optional<WorkStop> next = next(Optional.empty(), WALL, MINE, new WorkStop.Word.Stopped(11, R));
        assertEquals(Optional.empty(), next);
        assertFalse(WorkStop.said(Optional.empty(), next));
    }

    @Test
    void row10AStopOnTheNewObjectiveIsANewStopSaid() {
        Optional<WorkStop> next = next(HELD, WALL, WALL, new WorkStop.Word.Stopped(3, "R3"));
        assertEquals(Optional.of(new WorkStop(WALL, 3, "R3")), next);
        assertTrue(WorkStop.said(HELD, next));
    }

    @Test
    void row11AStopAfterTheStairsWentOnIsNewAndSaid() {
        Optional<WorkStop> cleared = next(HELD, MINE, MINE, new WorkStop.Word.CutTo(12));
        Optional<WorkStop> next = next(cleared, MINE, MINE, new WorkStop.Word.Stopped(20, "R20"));
        assertEquals(Optional.of(new WorkStop(MINE, 20, "R20")), next);
        assertTrue(WorkStop.said(cleared, next));
    }
}
