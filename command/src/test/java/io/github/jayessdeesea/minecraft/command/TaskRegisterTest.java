package io.github.jayessdeesea.minecraft.command;

import io.github.jayessdeesea.minecraft.command.TaskRegister.Change;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The register's typed changes, a row each: what a cycle's assignments change of each tasking, and the id each is given. */
class TaskRegisterTest {

    private final TaskRegister register = new TaskRegister();
    /** The ids minted, counted: the squad loop's are the journal's. */
    private int minted;
    private final Supplier<String> ids = () -> "S-" + ++minted;

    private static TaskRegister.Assignment wall(int left) {
        return new TaskRegister.Assignment("wall the camp", new Report.Fortifying(), OptionalInt.of(left));
    }

    private static TaskRegister.Assignment light(int left) {
        return new TaskRegister.Assignment("light the ground", new Report.Securing(), OptionalInt.of(left));
    }

    private List<String> update(long now, String who, TaskRegister.Assignment a) {
        return update(now, who, a, Map.of());
    }

    private List<String> update(long now, String who, TaskRegister.Assignment a, Map<String, Integer> left) {
        return said(register.update(now, Map.of(who, a), left, ids));
    }

    /** Each change as a row reads it: its kind, its tasking's id, and what it carries. */
    private static List<String> said(List<Change> changes) {
        return changes.stream().map(c -> switch (c) {
            case Change.Given g -> "Given " + g.tasking().id() + " " + g.tasking().task();
            case Change.Done d -> "Done " + d.tasking().id();
            case Change.TakenOff t -> "TakenOff " + t.tasking().id() + " " + t.tasking().state();
            case Change.Cantco k -> "Cantco " + k.tasking().id() + " " + k.reason();
            case Change.Stalled s -> "Stalled " + s.tasking().id() + " " + s.notFallenMillis();
            case Change.Resumed r -> "Resumed " + r.tasking().id();
        }).toList();
    }

    @Test
    void aTaskingIsGivenFollowedAndDone() {
        assertEquals(List.of("Given S-1 wall the camp"), update(0, "Alice", wall(50)));
        assertEquals(List.of(), update(30_000, "Alice", wall(20)), "progress is no change");
        assertEquals(List.of("Done S-1"), update(60_000, "Alice", wall(0)));
        assertEquals(TaskRegister.State.DONE, register.of("Alice").orElseThrow().state());
        assertEquals(List.of(), update(61_000, "Alice", wall(0)), "done once");

        assertEquals(List.of("    open: Alice: wall the camp DONE for 61 s, reports Fortifying[], 0 left"), register.review(61_000));
    }

    @Test
    void aTaskingGivenAtZeroIsGivenAndDone() {
        assertEquals(List.of("Given S-1 light the ground", "Done S-1"), update(0, "Gus", light(0)));
    }

    @Test
    void workThatComesBackAfterItsDoneIsANewTasking() {
        update(0, "Gus", light(0));

        assertEquals(List.of("Given S-2 light the ground"), update(5_000, "Gus", light(1)));
        assertTrue(register.review(5_000).contains("  light the ground: 1 done, 0 taken off unfinished"));
    }

    @Test
    void leavingATaskThatNowMeasuresZeroIsDoneWithIt() {
        update(0, "Dana", wall(50));
        TaskRegister.Assignment farm = new TaskRegister.Assignment("keep the farm", new Report.Farming(), OptionalInt.empty());

        assertEquals(List.of("Done S-1", "Given S-2 keep the farm"), update(10_000, "Dana", farm, Map.of("wall the camp", 0)));
    }

    @Test
    void aTaskingEndedUnfinishedIsTakenOffAsItStoodAndForgotten() {
        update(0, "Carol", wall(50));

        assertEquals(List.of("TakenOff S-1 UNDER_WAY", "Given S-2 light the ground"), update(10_000, "Carol", light(9)));
        List<String> review = register.review(10_000);
        assertTrue(review.contains("  wall the camp: 0 done, 1 taken off unfinished"), review.toString());
        assertEquals(List.of("    open: Carol: light the ground UNDER_WAY for 0 s, reports Securing[], 9 left"), register.review(10_000));
    }

    @Test
    void aTaskingTakenOffBeforeItCouldGetAnywhereIsChurn() {
        TaskRegister.Assignment farm = new TaskRegister.Assignment("keep the farm", new Report.Farming(), OptionalInt.empty());
        update(0, "Dana", wall(50));
        update(5_000, "Dana", farm);             // off the wall after 5 s: churn
        update(10_000, "Dana", wall(50));        // off the farm after 5 s: churn
        update(10_000 + TaskRegister.CHURN_MILLIS, "Dana", farm); // a fair go at the wall: not
        assertEquals(2, register.takeChurned());
        assertEquals(0, register.takeChurned(), "counted afresh");
    }

    @Test
    void aCantcoIsHeldOpenOnItsTaskingAndSaidOnce() {
        TaskRegister.Assignment cantco = new TaskRegister.Assignment("wall the camp", new Report.Cantco("no route"), OptionalInt.of(50));
        update(0, "Bob", wall(50));

        assertEquals(List.of("Cantco S-1 no route"), update(1_000, "Bob", cantco));
        assertEquals(List.of(), update(2_000, "Bob", cantco));
    }

    @Test
    void workReportedThatTheWorldDoesntBearOutIsStalledThenResumed() {
        update(0, "Dana", wall(50));
        assertEquals(List.of(), update(TaskRegister.VERIFY_MILLIS - 1, "Dana", wall(50)));

        assertEquals(List.of("Stalled S-1 120000"), update(TaskRegister.VERIFY_MILLIS, "Dana", wall(50)));
        assertEquals(TaskRegister.State.STALLED, register.of("Dana").orElseThrow().state());
        assertEquals(List.of("Resumed S-1"), update(TaskRegister.VERIFY_MILLIS + 1_000, "Dana", wall(49)));
    }

    @Test
    void stalledStaysStalledUntilWhatsLeftFallsWhateverItReports() {
        update(0, "Dana", wall(50));
        update(TaskRegister.VERIFY_MILLIS, "Dana", wall(50));

        assertEquals(List.of(), update(TaskRegister.VERIFY_MILLIS + 1_000, "Dana",
                new TaskRegister.Assignment("wall the camp", new Report.Idle(), OptionalInt.of(50))));
        assertEquals(TaskRegister.State.STALLED, register.of("Dana").orElseThrow().state());
    }

    @Test
    void aTaskingTakenOffStalledOrInCantcoSaysSo() {
        update(0, "Dana", wall(50));
        update(TaskRegister.VERIFY_MILLIS, "Dana", wall(50));
        assertEquals(List.of("TakenOff S-1 STALLED", "Given S-2 light the ground"), update(TaskRegister.VERIFY_MILLIS + 1_000, "Dana", light(9)));

        update(200_000, "Dana", new TaskRegister.Assignment("light the ground", new Report.Cantco("no torches"), OptionalInt.of(9)));
        assertEquals(List.of("TakenOff S-2 CANTCO", "Given S-3 wall the camp"), update(201_000, "Dana", wall(50)));
    }

    @Test
    void anIdIsMintedForEachTaskingGivenAndNoOtherChange() {
        update(0, "Dana", wall(50));
        update(1_000, "Dana", wall(49));
        update(TaskRegister.VERIFY_MILLIS + 1_000, "Dana", wall(49));
        update(TaskRegister.VERIFY_MILLIS + 2_000, "Dana", wall(48));
        update(TaskRegister.VERIFY_MILLIS + 3_000, "Dana", wall(0));
        assertEquals(1, minted, "given once: stalled, resumed and done mint nothing");
        update(TaskRegister.VERIFY_MILLIS + 4_000, "Dana", light(3));
        assertEquals(2, minted, "one more for the next tasking given");
        assertEquals("S-2", register.of("Dana").orElseThrow().id());
        assertEquals(List.of("TakenOff S-2 UNDER_WAY"), said(register.update(TaskRegister.VERIFY_MILLIS + 5_000, Map.of(), Map.of(), ids)));
        assertEquals(2, minted, "none for a tasking taken off");
        assertTrue(register.of("Dana").isEmpty(), "off the register once off the task");
    }

    // The CANTCO register's rows (backlog/cantco-register.md, design 4a): Ivy's staircase stopped, and she's handed a
    // step of ground while her report still says the stairs' stop. Rows 4-6 hold before and after; rows 1-3, a CANTCO
    // filed against the work it was raised on (R-own), come with commit 1, and the relief rows (4b) with commit 4.

    private static final String STAIRS =
            "can't cut the staircase further: no floor under step 22, not floored: 24 blocks put under it already";

    private static TaskRegister.Assignment mine(Report report) {
        return new TaskRegister.Assignment("cut the mine", report, OptionalInt.empty());
    }

    private static TaskRegister.Assignment dig(Report report) {
        return new TaskRegister.Assignment("dig the camp's ground", report, OptionalInt.of(1));
    }

    /**
     * Row 1. Today: [TakenOff S-1 CANTCO, Given S-2 dig the camp's ground, Cantco S-2 <STAIRS>] - the mine's CANTCO
     * filed against the dig, and the dig CANTCO.
     */
    @Test
    void aCantcoRaisedOnTheTaskBeforeIsntFiledAgainstTheNewOne() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));

        List<String> changes = update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertTrue(changes.stream().noneMatch(c -> c.startsWith("Cantco S-2")), changes.toString());
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** Row 2. Today: no change, the dig CANTCO. */
    @Test
    void theTaskBeforesCantcoStillStandingLeavesTheNewTaskUnderWay() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of(), update(10_000, "Ivy", dig(new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** Row 3. Today: no change - the dig was CANTCO already, on the mine's reason. */
    @Test
    void aCantcoOfTheNewTasksOwnIsFiledAgainstIt() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        List<String> changes = update(10_000, "Ivy", dig(new Report.Cantco("3 tries in a row failed to dig")));

        assertEquals(List.of("Cantco S-2 3 tries in a row failed to dig"), changes);
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    /** A dig carrying the mine's CANTCO is judged by the world, as a working one is: what's left not falling is a stall. */
    @Test
    void aTaskingCarryingAnotherTasksCantcoIsStalledWhenWhatsLeftDoesntFall() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        List<String> changes = update(5_000 + TaskRegister.VERIFY_MILLIS, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of("Stalled S-2 " + TaskRegister.VERIFY_MILLIS), changes);
        assertEquals(TaskRegister.State.STALLED, register.of("Ivy").orElseThrow().state());
    }

    /** The same dig with what's left falling stays under way. */
    @Test
    void aTaskingCarryingAnotherTasksCantcoStaysUnderWayWhileWhatsLeftFalls() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", digLeft(5, new Report.Cantco(STAIRS)));
        update(100_000, "Ivy", digLeft(4, new Report.Cantco(STAIRS)));

        assertEquals(List.of(), update(5_000 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(4, new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    private static TaskRegister.Assignment digLeft(int left, Report report) {
        return new TaskRegister.Assignment("dig the camp's ground", report, OptionalInt.of(left));
    }

    /** Row 4. Holds before and after: back on the mine, its CANTCO is the mine's. */
    @Test
    void backOnTheTaskItCameFromTheCantcoIsFiledThere() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        List<String> changes = update(10_000, "Ivy", mine(new Report.Cantco(STAIRS)));

        assertTrue(changes.contains("Cantco S-3 " + STAIRS), changes.toString());
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    /**
     * Row 5. Holds before and after: a report that cleared between raises is held no longer, so raised again on the new
     * task it's the new task's.
     */
    @Test
    void aCantcoClearedAndRaisedAgainOnTheNewTaskIsFiledThere() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Working("dig", 1)));

        List<String> again = update(10_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of("Cantco S-2 " + STAIRS), again);
    }

    /** Row 6. Holds before and after: with no tasking before, nothing is held and the CANTCO is the dig's. */
    @Test
    void aCantcoWithNoTaskingBeforeIsFiledOnItsTasking() {
        assertEquals(List.of("Given S-1 dig the camp's ground", "Cantco S-1 " + STAIRS), update(0, "Ivy", dig(new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    // The relief rows (backlog/cantco-register.md, "Commit 4, redesigned"): what the squad takes a soldier off for now,
    // and what it forgets. Rows 1, 8 and 9 hold from 4a; 2-7, 10 and 11, a CANTCO on the STALLED clock, from 4b.

    /** Each relief as a row reads it: who, the task, and why - or done. */
    private List<String> relieve(long now) {
        return register.relieve(now).stream()
                .map(r -> r.tasking().who() + " " + r.tasking().task() + ": " + (r.done() ? "done" : r.why())).toList();
    }

    /** Relief row 1. */
    @Test
    void aStalledTaskingIsRelievedAsTheWorldShowsNoProgress() {
        update(0, "Ivy", digLeft(1, new Report.Working("dig", 1)));
        update(TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(1, new Report.Working("dig", 1)));

        assertEquals(List.of("Ivy dig the camp's ground: stalled: the world shows no progress"), relieve(TaskRegister.VERIFY_MILLIS));
    }

    /** Relief row 8: a dig carrying the mine's CANTCO is relieved only as the world shows it stalled. */
    @Test
    void aTaskingCarryingAnotherTasksCantcoIsRelievedOnlyAsStalled() {
        update(0, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));
        assertEquals(List.of(), relieve(5_000));

        update(5_000 + TaskRegister.VERIFY_MILLIS, "Ivy", dig(new Report.Cantco(STAIRS)));
        assertEquals(List.of("Ivy dig the camp's ground: stalled: the world shows no progress"), relieve(5_000 + TaskRegister.VERIFY_MILLIS));
    }

    /** Relief row 9. */
    @Test
    void aTaskingDoneIsListedDone() {
        update(0, "Alice", wall(50));
        update(1_000, "Alice", wall(0));

        assertEquals(List.of("Alice wall the camp: done"), relieve(1_000));
    }
}
