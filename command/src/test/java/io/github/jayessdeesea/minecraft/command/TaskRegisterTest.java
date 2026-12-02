package io.github.jayessdeesea.minecraft.command;

import io.github.jayessdeesea.minecraft.command.TaskRegister.Change;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The register's typed changes, a row each: what a cycle's assignments change of each tasking, and the id each is given. */
class TaskRegisterTest {

    private final TaskRegister register = new TaskRegister();
    /** The ids minted, counted: the squad loop's are the journal's. */
    private int minted;
    private final Supplier<String> ids = () -> "S-" + ++minted;

    private static TaskRegister.Assignment wall(int left) {
        return new TaskRegister.Assignment("wall the camp", new Report.Fortifying(), Optional.empty(), OptionalInt.of(left));
    }

    private static TaskRegister.Assignment light(int left) {
        return new TaskRegister.Assignment("light the ground", new Report.Securing(), Optional.empty(), OptionalInt.of(left));
    }

    private List<String> update(long now, String who, TaskRegister.Assignment a) {
        return update(now, who, a, Map.of());
    }

    private List<String> update(long now, String who, TaskRegister.Assignment a, Map<String, Integer> left) {
        return said(register.update(now, Map.of(who, stamped(who, a)), left, ids));
    }

    /** By member: the report its soldier last sent that wasn't passing, and the tasking it was first sent under. */
    private final Map<String, Reported.Kept> kept = new LinkedHashMap<>();

    /**
     * {@code a} stamped as the shell stamps it: its report sent under the tasking {@code who} held going into the cycle,
     * the stamp kept while the report stands ({@link Reported.Kept#next}).
     */
    private TaskRegister.Assignment stamped(String who, TaskRegister.Assignment a) {
        Reported.Kept now = kept.getOrDefault(who, Reported.Kept.NONE_SENT).next(a.report(), register.of(who).map(TaskRegister.Tasking::id));
        kept.put(who, now);
        return new TaskRegister.Assignment(a.task(), a.report(), now.under(), a.left());
    }

    /** {@code a} as it is, its stamp pinned by the row: a soldier the shell can't stamp so - a reconnect's fresh one. */
    private List<String> pinned(long now, String who, TaskRegister.Assignment a) {
        return said(register.update(now, Map.of(who, a), Map.of(), ids));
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
        TaskRegister.Assignment farm = new TaskRegister.Assignment("keep the farm", new Report.Farming(), Optional.empty(), OptionalInt.empty());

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
        TaskRegister.Assignment farm = new TaskRegister.Assignment("keep the farm", new Report.Farming(), Optional.empty(), OptionalInt.empty());
        update(0, "Dana", wall(50));
        update(5_000, "Dana", farm);             // off the wall after 5 s: churn
        update(10_000, "Dana", wall(50));        // off the farm after 5 s: churn
        update(10_000 + TaskRegister.CHURN_MILLIS, "Dana", farm); // a fair go at the wall: not
        assertEquals(2, register.takeChurned());
        assertEquals(0, register.takeChurned(), "counted afresh");
    }

    @Test
    void aCantcoIsHeldOpenOnItsTaskingAndSaidOnce() {
        TaskRegister.Assignment cantco = new TaskRegister.Assignment("wall the camp", new Report.Cantco("no route"), Optional.empty(), OptionalInt.of(50));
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
                new TaskRegister.Assignment("wall the camp", new Report.Idle(), Optional.empty(), OptionalInt.of(50))));
        assertEquals(TaskRegister.State.STALLED, register.of("Dana").orElseThrow().state());
    }

    @Test
    void aTaskingTakenOffStalledOrInCantcoSaysSo() {
        update(0, "Dana", wall(50));
        update(TaskRegister.VERIFY_MILLIS, "Dana", wall(50));
        assertEquals(List.of("TakenOff S-1 STALLED", "Given S-2 light the ground"), update(TaskRegister.VERIFY_MILLIS + 1_000, "Dana", light(9)));

        update(200_000, "Dana", new TaskRegister.Assignment("light the ground", new Report.Cantco("no torches"), Optional.empty(), OptionalInt.of(9)));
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
    // step of ground while her report still says the stairs' stop. Each report is stamped as the shell stamps it, with
    // the tasking held going into the cycle, kept while the report stands: the mine's CANTCO carried onto the dig is
    // still the mine's, S-1, for as long as it stands.

    private static final String STAIRS =
            "can't cut the staircase further: no floor under step 22, not floored: 24 blocks put under it already";

    private static TaskRegister.Assignment mine(Report report) {
        return new TaskRegister.Assignment("cut the mine", report, Optional.empty(), OptionalInt.empty());
    }

    /** The mine's CANTCO filed: the mine worked a cycle, then its CANTCO sent under the mine's tasking. */
    private void theMinesCantcoFiled() {
        update(0, "Ivy", mine(new Report.Working("mine", 1)));
        assertEquals(List.of("Cantco S-1 " + STAIRS), update(1_000, "Ivy", mine(new Report.Cantco(STAIRS))));
    }

    private static TaskRegister.Assignment dig(Report report) {
        return new TaskRegister.Assignment("dig the camp's ground", report, Optional.empty(), OptionalInt.of(1));
    }

    /**
     * Row 1. Today: [TakenOff S-1 CANTCO, Given S-2 dig the camp's ground, Cantco S-2 <STAIRS>] - the mine's CANTCO
     * filed against the dig, and the dig CANTCO.
     */
    @Test
    void aCantcoRaisedOnTheTaskBeforeIsntFiledAgainstTheNewOne() {
        theMinesCantcoFiled();

        List<String> changes = update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertTrue(changes.stream().noneMatch(c -> c.startsWith("Cantco S-2")), changes.toString());
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** Row 2. Today: no change, the dig CANTCO. */
    @Test
    void theTaskBeforesCantcoStillStandingLeavesTheNewTaskUnderWay() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of(), update(10_000, "Ivy", dig(new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** Row 3. Today: no change - the dig was CANTCO already, on the mine's reason. */
    @Test
    void aCantcoOfTheNewTasksOwnIsFiledAgainstIt() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        List<String> changes = update(10_000, "Ivy", dig(new Report.Cantco("3 tries in a row failed to dig")));

        assertEquals(List.of("Cantco S-2 3 tries in a row failed to dig"), changes);
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    /** A dig carrying the mine's CANTCO is judged by the world, as a working one is: what's left not falling is a stall. */
    @Test
    void aTaskingCarryingAnotherTasksCantcoIsStalledWhenWhatsLeftDoesntFall() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        List<String> changes = update(5_000 + TaskRegister.VERIFY_MILLIS, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of("Stalled S-2 " + TaskRegister.VERIFY_MILLIS), changes);
        assertEquals(TaskRegister.State.STALLED, register.of("Ivy").orElseThrow().state());
    }

    /** The same dig with what's left falling stays under way. */
    @Test
    void aTaskingCarryingAnotherTasksCantcoStaysUnderWayWhileWhatsLeftFalls() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", digLeft(5, new Report.Cantco(STAIRS)));
        update(100_000, "Ivy", digLeft(4, new Report.Cantco(STAIRS)));

        assertEquals(List.of(), update(5_000 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(4, new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    private static TaskRegister.Assignment digLeft(int left, Report report) {
        return new TaskRegister.Assignment("dig the camp's ground", report, Optional.empty(), OptionalInt.of(left));
    }

    /**
     * Row 4: back on the mine, its CANTCO is the mine's - said again under the mine's new tasking. On the dig the stop
     * isn't said (the stairs' gate, SoldierState.reportsFor), so the report it makes back on the mine is a new one.
     */
    @Test
    void backOnTheTaskItCameFromTheCantcoIsFiledThere() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", dig(new Report.Working("dig", 1)));
        update(10_000, "Ivy", mine(new Report.Working("dig", 1)));

        List<String> changes = update(15_000, "Ivy", mine(new Report.Cantco(STAIRS)));

        assertTrue(changes.contains("Cantco S-3 " + STAIRS), changes.toString());
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    /**
     * Row 5: a report that cleared between raises, raised again on the new task, is made under it and the new task's.
     */
    @Test
    void aCantcoClearedAndRaisedAgainOnTheNewTaskIsFiledThere() {
        theMinesCantcoFiled();
        update(5_000, "Ivy", dig(new Report.Working("dig", 1)));

        List<String> again = update(10_000, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of("Cantco S-2 " + STAIRS), again);
    }

    /**
     * T1 (row 6): a CANTCO first sent under no tasking is filed on none while it stands (decisions 17 and 28); cleared and
     * sent again, under the dig's tasking, it's the dig's.
     */
    @Test
    void aCantcoWithNoTaskingBeforeIsntFiledWhileItStands() {
        update(0, "Ivy", dig(new Report.Cantco(STAIRS)));

        assertEquals(List.of(), update(1_000, "Ivy", dig(new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
        update(2_000, "Ivy", dig(new Report.Working("dig", 1)));
        assertEquals(List.of("Cantco S-1 " + STAIRS), update(3_000, "Ivy", dig(new Report.Cantco(STAIRS))));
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
        theMinesCantcoFiled();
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

    private static final String TRIES = "3 tries in a row failed to dig";

    /** Relief row 2: its own CANTCO, what's left fell 30 s ago - the work is still going. */
    @Test
    void aCantcoWhileWhatsLeftFellLatelyIsntRelieved() {
        update(0, "Ivy", digLeft(5, new Report.Working("dig", 5)));
        update(90_000, "Ivy", digLeft(4, new Report.Cantco(TRIES)));
        update(120_000, "Ivy", digLeft(4, new Report.Cantco(TRIES)));

        assertEquals(List.of(), relieve(120_000));
    }

    /** Relief row 3: the same CANTCO with nothing fallen in {@link TaskRegister#VERIFY_MILLIS} is relieved on its reason. */
    @Test
    void aCantcoTheWorldBearsOutIsRelievedOnItsReason() {
        update(0, "Ivy", digLeft(5, new Report.Working("dig", 5)));
        update(90_000, "Ivy", digLeft(4, new Report.Cantco(TRIES)));
        update(90_000 + TaskRegister.VERIFY_MILLIS - 1, "Ivy", digLeft(4, new Report.Cantco(TRIES)));
        assertEquals(List.of(), relieve(90_000 + TaskRegister.VERIFY_MILLIS - 1));

        update(90_000 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(4, new Report.Cantco(TRIES)));
        assertEquals(List.of("Ivy dig the camp's ground: " + TRIES), relieve(90_000 + TaskRegister.VERIFY_MILLIS));
    }

    /** Relief row 4: a CANTCO on its first cycle, and a minute on - never relieved before the clock runs. */
    @Test
    void aCantcoOnItsFirstCycleIsntRelieved() {
        update(0, "Ivy", digLeft(5, new Report.Working("dig", 5)));
        update(1_000, "Ivy", digLeft(5, new Report.Cantco(TRIES)));
        assertEquals(List.of(), relieve(1_000));

        update(61_000, "Ivy", digLeft(5, new Report.Cantco(TRIES)));
        assertEquals(List.of(), relieve(61_000));
    }

    /** Relief row 5: a wall in CANTCO whose blocks still go up each cycle - squadmates working it, a retry that works. */
    @Test
    void aCantcoWhileWhatsLeftFallsEachCycleIsntRelieved() {
        for (int i = 0; i <= 3; i++) {
            Report report = i == 0 ? new Report.Fortifying() : new Report.Cantco("no route");
            update(i * 60_000L, "Bob", new TaskRegister.Assignment("wall the camp", report, Optional.empty(), OptionalInt.of(50 - i)));
        }

        assertEquals(List.of(), relieve(180_000));
    }

    /** Relief row 6: an unmeasured task - gathering - is never relieved, however long its CANTCO stands. */
    @Test
    void aCantcoOnAnUnmeasuredTaskIsntRelieved() {
        TaskRegister.Assignment gather = new TaskRegister.Assignment("gather STONE", new Report.Cantco("no stone in reach"), Optional.empty(), OptionalInt.empty());
        update(0, "Eve", new TaskRegister.Assignment("gather STONE", new Report.Working("gather STONE", 5), Optional.empty(), OptionalInt.empty()));
        update(1_000, "Eve", gather);
        update(600_000, "Eve", gather);
        assertEquals(TaskRegister.State.CANTCO, register.of("Eve").orElseThrow().state());

        assertEquals(List.of(), relieve(600_000));
    }

    /** Relief row 7: the mine's own CANTCO, ten minutes on - a stopped stair is the squad's to tell (decision 11). */
    @Test
    void theMinesOwnCantcoIsntRelieved() {
        theMinesCantcoFiled();
        update(600_000, "Ivy", mine(new Report.Cantco(STAIRS)));

        assertEquals(List.of(), relieve(600_000));
    }

    /** Relief row 10: lighting in CANTCO, nothing lit in {@link TaskRegister#VERIFY_MILLIS}. */
    @Test
    void aLightingCantcoTheWorldBearsOutIsRelieved() {
        TaskRegister.Assignment none = new TaskRegister.Assignment("light the ground", new Report.Cantco("no torches"), Optional.empty(), OptionalInt.of(9));
        update(0, "Gus", new TaskRegister.Assignment("light the ground", new Report.Securing(), Optional.empty(), OptionalInt.of(9)));
        update(1_000, "Gus", none);
        update(1_000 + TaskRegister.VERIFY_MILLIS, "Gus", none);

        assertEquals(List.of("Gus light the ground: no torches"), relieve(1_000 + TaskRegister.VERIFY_MILLIS));
    }

    /** Relief row 11: one squad's register, Ivy stalled and Kate in CANTCO - both relieved. */
    @Test
    void aStallAndACantcoInOneRegisterAreBothRelieved() {
        Map<String, TaskRegister.Assignment> on = new LinkedHashMap<>();
        on.put("Ivy", digLeft(3, new Report.Working("dig", 3)));
        on.put("Kate", new TaskRegister.Assignment("wall the camp", new Report.Cantco("no route"), Optional.empty(), OptionalInt.of(20)));
        for (long now : new long[] {0, 1_000, 1_000 + TaskRegister.VERIFY_MILLIS}) {
            Map<String, TaskRegister.Assignment> stamped = new LinkedHashMap<>();
            on.forEach((who, a) -> stamped.put(who, stamped(who, now == 0 && who.equals("Kate")
                    ? new TaskRegister.Assignment(a.task(), new Report.Fortifying(), a.under(), a.left()) : a)));
            register.update(now, stamped, Map.of(), ids);
        }

        assertEquals(Set.of("Ivy dig the camp's ground: stalled: the world shows no progress", "Kate wall the camp: no route"),
                Set.copyOf(relieve(1_000 + TaskRegister.VERIFY_MILLIS)));
    }

    // Review round 1's rows (4b): a CANTCO carried off a task done, reliefs parted by work done, and a CANTCO's own first
    // cycle.

    /** A CANTCO first raised on the cycle its task is done is that task's: carried to the next, its stamp S-1 kept, the world judges it. */
    @Test
    void aCantcoRaisedAsItsTaskIsDoneIsntTheNextTasks() {
        update(0, "Ivy", digLeft(1, new Report.Working("dig", 1)));
        update(1_000, "Ivy", digLeft(0, new Report.Cantco(TRIES)));
        TaskRegister.Assignment wall = new TaskRegister.Assignment("wall the camp", new Report.Cantco(TRIES), Optional.empty(), OptionalInt.of(20));

        List<String> changes = update(2_000, "Ivy", wall);
        assertTrue(changes.stream().noneMatch(c -> c.startsWith("Cantco")), changes.toString());
        update(2_000 + TaskRegister.VERIFY_MILLIS, "Ivy", wall);
        assertEquals(List.of("Ivy wall the camp: stalled: the world shows no progress"), relieve(2_000 + TaskRegister.VERIFY_MILLIS));
    }

    /** Relieved, then back and worked to done by moving off as the squad's measure reaches 0: that ends the dig's work. */
    @Test
    void aTaskWorkedToDoneByMovingOffEndsItsWork() {
        update(0, "Ivy", digLeft(3, new Report.Working("dig", 3)));
        update(TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(3, new Report.Working("dig", 3)));
        assertEquals(List.of("Ivy dig the camp's ground: stalled: the world shows no progress"), relieve(TaskRegister.VERIFY_MILLIS));
        update(130_000, "Ivy", wall(20));
        update(430_000, "Ivy", digLeft(3, new Report.Working("dig", 3)), Map.of(DIG, 3));
        update(440_000, "Ivy", digLeft(1, new Report.Working("dig", 1)), Map.of(DIG, 1));
        String before = register.work(DIG);

        update(450_000, "Ivy", wall(20), Map.of(DIG, 0));
        assertNotEquals(before, register.work(DIG));
    }

    /** A CANTCO first raised on a tasking long under way stands {@link TaskRegister#VERIFY_MILLIS} itself before it's relieved. */
    @Test
    void aCantcoIsRelievedOnlyOnceItHasStoodItsOwnTime() {
        update(0, "Ivy", digLeft(3, new Report.Idle()));
        update(180_000, "Ivy", digLeft(3, new Report.Idle()));
        update(180_001, "Ivy", digLeft(3, new Report.Cantco(TRIES)));
        assertEquals(List.of(), relieve(180_001));

        update(180_001 + TaskRegister.VERIFY_MILLIS - 1, "Ivy", digLeft(3, new Report.Cantco(TRIES)));
        assertEquals(List.of(), relieve(180_001 + TaskRegister.VERIFY_MILLIS - 1));
        update(180_001 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(3, new Report.Cantco(TRIES)));
        assertEquals(List.of("Ivy dig the camp's ground: " + TRIES), relieve(180_001 + TaskRegister.VERIFY_MILLIS));
    }

    // Fix 1's rows (backlog/cantco-register.md, "Rework design"): a report filed only on the tasking it was made under,
    // and a contact passing a standing CANTCO.

    /** F1: the mine's CANTCO, a contact, then the dig with the same CANTCO made under the mine - filed nowhere. */
    @Test
    void aCantcoMadeUnderTheMineAfterAContactIsntFiledOnTheDig() {
        update(0, "Ivy", mine(new Report.Working("mine", 1)));
        update(1_000, "Ivy", mine(new Report.Cantco(STAIRS)));
        update(2_000, "Ivy", mine(new Report.InContact(1)));

        List<String> changes = update(3_000, "Ivy", dig(new Report.Cantco(STAIRS)));
        assertTrue(changes.stream().noneMatch(c -> c.startsWith("Cantco S-2")), changes.toString());
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** F2: a CANTCO made under no tasking is filed on none - the dig given, under way. */
    @Test
    void aCantcoMadeUnderNoTaskingIsntFiled() {
        assertEquals(List.of("Given S-1 dig the camp's ground"), update(0, "Ivy", dig(new Report.Cantco(STAIRS))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
        assertEquals(List.of(), update(1_000, "Ivy", dig(new Report.Cantco(STAIRS))), "T2: nor the next cycle, still standing");
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Ivy").orElseThrow().state());
    }

    /** The dig's CANTCO twice, a contact, the CANTCO again: what each cycle changed, all of them. */
    private List<String> cantcoAContactAndTheCantcoAgain() {
        List<String> changes = new java.util.ArrayList<>(update(0, "Ivy", digLeft(1, new Report.Working("dig", 1))));
        changes.addAll(update(1_000, "Ivy", digLeft(1, new Report.Cantco(TRIES))));
        changes.addAll(update(2_000, "Ivy", digLeft(1, new Report.Cantco(TRIES))));
        changes.addAll(update(3_000, "Ivy", digLeft(1, new Report.InContact(1))));
        changes.addAll(update(4_000, "Ivy", digLeft(1, new Report.Cantco(TRIES))));
        return changes;
    }

    /** F3: a contact passes a standing CANTCO - filed once, and standing after it. */
    @Test
    void aContactBetweenTwoCantcosLeavesItFiledOnceAndStanding() {
        assertEquals(List.of("Given S-1 dig the camp's ground", "Cantco S-1 " + TRIES), cantcoAContactAndTheCantcoAgain());
        assertEquals(TaskRegister.State.CANTCO, register.of("Ivy").orElseThrow().state());
    }

    /** F4: as F3, its clock from the first raise - relieved {@link TaskRegister#VERIFY_MILLIS} after it. */
    @Test
    void aContactBetweenTwoCantcosKeepsItsClockFromTheFirstRaise() {
        cantcoAContactAndTheCantcoAgain();
        update(1_000 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(1, new Report.Cantco(TRIES)));

        assertEquals(List.of("Ivy dig the camp's ground: " + TRIES), relieve(1_000 + TaskRegister.VERIFY_MILLIS));
    }

    // Review round 1's rows: the stamp sticks to its report, a reconnect's unstamped report, a reason changing.

    private static final String NOTHING = "nothing left to gather";

    /** R2: an ungated CANTCO carried from S-1 into S-2, stamped as the shell stamps it, is never filed on S-2. */
    @Test
    void anUngatedCantcoCarriedIntoTheNextTaskingIsntFiledThere() {
        update(0, "Eve", new TaskRegister.Assignment("gather STONE", new Report.Working("gather STONE", 5), Optional.empty(), OptionalInt.empty()));
        assertEquals(List.of("Cantco S-1 " + NOTHING), update(1_000, "Eve",
                new TaskRegister.Assignment("gather STONE", new Report.Cantco(NOTHING), Optional.empty(), OptionalInt.empty())));
        update(2_000, "Eve", digLeft(5, new Report.Cantco(NOTHING)));

        assertEquals(List.of(), update(3_000, "Eve", digLeft(5, new Report.Cantco(NOTHING))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Eve").orElseThrow().state());
    }

    /** T3: a contact between the CANTCO carried into S-2 and the same CANTCO again leaves it S-1's: not filed on S-2. */
    @Test
    void aContactAfterACarriedCantcoDoesntMakeItTheNewTaskings() {
        update(0, "Eve", new TaskRegister.Assignment("gather STONE", new Report.Working("gather STONE", 5), Optional.empty(), OptionalInt.empty()));
        assertEquals(List.of("Cantco S-1 " + NOTHING), update(1_000, "Eve",
                new TaskRegister.Assignment("gather STONE", new Report.Cantco(NOTHING), Optional.empty(), OptionalInt.empty())));
        update(2_000, "Eve", digLeft(5, new Report.Cantco(NOTHING)));
        update(3_000, "Eve", digLeft(5, new Report.InContact(1)));

        assertEquals(List.of(), update(4_000, "Eve", digLeft(5, new Report.Cantco(NOTHING))));
        assertEquals(TaskRegister.State.UNDER_WAY, register.of("Eve").orElseThrow().state());
    }

    /**
     * T4, pinned with today's answer (decision 27): a CANTCO whose reason text varies - stuck in water, its place in it -
     * takes the tasking it's sent under at each change, so carried onto the wall it's filed there; a CANTCO typed by its
     * work (backlog/one-home.md A2) would lift it.
     */
    @Test
    void aCantcoWhoseTextVariesIsFiledOnTheTaskingItsSentUnder() {
        update(0, "Ivy", digLeft(5, new Report.Working("dig", 5)));
        assertEquals(List.of("Cantco S-1 no route from (1, 64, 1) out of the water"),
                update(1_000, "Ivy", digLeft(5, new Report.Cantco("no route from (1, 64, 1) out of the water"))));
        update(2_000, "Ivy", new TaskRegister.Assignment("wall the camp", new Report.Cantco("no route from (1, 64, 1) out of the water"),
                Optional.empty(), OptionalInt.of(20)));

        assertEquals(List.of("Cantco S-2 no route from (2, 64, 1) out of the water"), update(3_000, "Ivy", new TaskRegister.Assignment(
                "wall the camp", new Report.Cantco("no route from (2, 64, 1) out of the water"), Optional.empty(), OptionalInt.of(20))));
    }

    /**
     * R3: the same CANTCO however stamped - none, as a reconnect's fresh soldier sends it, or its own - leaves the CANTCO
     * standing on its clock: filed once, relieved on time. Both stamps are pinned, one a cycle each, to show either passes.
     */
    @Test
    void theSameCantcoUnstampedLeavesItStandingOnItsClock() {
        List<String> changes = new java.util.ArrayList<>(update(0, "Ivy", digLeft(1, new Report.Working("dig", 1))));
        changes.addAll(update(1_000, "Ivy", digLeft(1, new Report.Cantco(TRIES))));
        List<TaskRegister.State> states = new java.util.ArrayList<>();
        changes.addAll(pinned(2_000, "Ivy", new TaskRegister.Assignment(DIG, new Report.Cantco(TRIES), Optional.empty(), OptionalInt.of(1))));
        states.add(register.of("Ivy").orElseThrow().state());
        changes.addAll(pinned(3_000, "Ivy", new TaskRegister.Assignment(DIG, new Report.Cantco(TRIES), Optional.of("S-1"), OptionalInt.of(1))));
        states.add(register.of("Ivy").orElseThrow().state());
        pinned(1_000 + TaskRegister.VERIFY_MILLIS, "Ivy", new TaskRegister.Assignment(DIG, new Report.Cantco(TRIES), Optional.of("S-1"), OptionalInt.of(1)));

        assertEquals(List.of("Given S-1 " + DIG, "Cantco S-1 " + TRIES), changes);
        assertEquals(List.of(TaskRegister.State.CANTCO, TaskRegister.State.CANTCO), states);
        assertEquals(List.of("Ivy " + DIG + ": " + TRIES), relieve(1_000 + TaskRegister.VERIFY_MILLIS));
    }

    /** R1: a standing CANTCO whose reason changes keeps its clock from the first raise - relieved on its reason now. */
    @Test
    void aCantcoWhoseReasonChangesKeepsItsClockFromTheFirstRaise() {
        List<String> changes = new java.util.ArrayList<>(update(0, "Ivy", digLeft(1, new Report.Working("dig", 1))));
        changes.addAll(update(1_000, "Ivy", digLeft(1, new Report.Cantco("no route from (1, 64, 1)"))));
        changes.addAll(update(2_000, "Ivy", digLeft(1, new Report.Cantco("no route from (2, 64, 1)"))));
        changes.addAll(update(1_000 + TaskRegister.VERIFY_MILLIS, "Ivy", digLeft(1, new Report.Cantco("no route from (3, 64, 1)"))));

        assertEquals(List.of("Given S-1 " + DIG, "Cantco S-1 no route from (1, 64, 1)"), changes);
        assertEquals(List.of("Ivy " + DIG + ": no route from (3, 64, 1)"), relieve(1_000 + TaskRegister.VERIFY_MILLIS));
    }

    // The work rows (backlog/cantco-register.md, "4b's run of reliefs", decision 14): which round of a task's work the
    // squad's measure says this is - a run of reliefs ends with it.

    private static final String DIG = "dig the camp's ground";

    /** The work of each cycle's measures in turn, {@code task}'s as each left it; a cycle with no measure passes {@code null}. */
    private List<String> works(String task, Integer... measures) {
        List<String> works = new java.util.ArrayList<>();
        long now = 0;
        for (Integer m : measures) {
            update(now += 1_000, "Kate", digLeft(m == null ? 5 : m, new Report.Working("dig", 1)), m == null ? Map.of() : Map.of(DIG, m));
            works.add(register.work(task));
        }
        return works;
    }

    /** W1: Kate takes the squad's measure to 0 - whoever's it is, the dig's work ends. */
    @Test
    void theMeasureGoingTo0EndsTheWork() {
        List<String> works = works(DIG, 5, 0);

        assertNotEquals(works.get(0), works.get(1));
    }

    /** W2: 0 for three cycles is one end, on the edge. */
    @Test
    void aMeasureHeldAt0EndsTheWorkOnce() {
        List<String> works = works(DIG, 5, 0, 0, 0);

        assertNotEquals(works.get(0), works.get(1));
        assertEquals(works.get(1), works.get(2));
        assertEquals(works.get(1), works.get(3));
    }

    /** W3: a measure falling is the same work. */
    @Test
    void aMeasureFallingIsTheSameWork() {
        assertEquals(1, Set.copyOf(works(DIG, 5, 4, 3)).size());
    }

    /** W5: another task's measure going to 0 is that task's end, not the dig's. */
    @Test
    void anotherTasksEndIsntTheDigs() {
        update(0, "Kate", digLeft(5, new Report.Working("dig", 1)), Map.of(DIG, 5, "wall the camp", 5));
        String dig = register.work(DIG);
        String wall = register.work("wall the camp");

        update(1_000, "Kate", digLeft(5, new Report.Working("dig", 1)), Map.of(DIG, 5, "wall the camp", 0));
        assertEquals(dig, register.work(DIG));
        assertNotEquals(wall, register.work("wall the camp"));
    }

    /** W6: a measure absent is no end, and one that comes back above 0 is no end either. */
    @Test
    void anAbsentMeasureIsNoEnd() {
        assertEquals(1, Set.copyOf(works(DIG, null, 30)).size());
    }

    /** W7: each end is a work of its own: two ends, three works. */
    @Test
    void eachEndIsAWorkOfItsOwn() {
        List<String> works = works(DIG, 5, 0, 5, 0);

        assertEquals(3, Set.copyOf(works).size(), works.toString());
    }
}
