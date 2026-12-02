package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.supply.Setbacks;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquadStateTest {

    /** Spare hands stay off a dig while it goes - a block back and dug again isn't going - and all come back when it stalls or is done. */
    @Test
    void spareHandsComeBackWhenTheDigStallsOrIsDone() {
        SquadState state = new SquadState();
        state.digSpare.add("Hal");

        assertFalse(state.spareDigTill(3, 0, List.of("Dana", "Hal")));
        assertFalse(state.spareDigTill(2, 30_000, List.of("Dana", "Hal")));
        assertFalse(state.spareDigTill(3, 80_000, List.of("Dana", "Hal")), "a block back: not fallen, but not a minute since it last fell");
        assertEquals(Set.of("Hal"), state.digSpare, "kept off");
        assertTrue(state.spareDigTill(2, 91_000, List.of("Dana", "Hal")), "a minute without a new least: stalled");
        assertEquals(Set.of(), state.digSpare, "every hand back on");
        state.digSpare.add("Hal");
        assertFalse(state.spareDigTill(0, 92_000, List.of("Dana", "Hal")));
        assertEquals(Set.of(), state.digSpare, "done: none spare");
    }

    /**
     * Work is dealt to none the recovery drill has; a ground dealt in strips, to the whole squad when the drill has every
     * one of it.
     */
    @Test
    void workIsDealtToNoneTheRecoveryDrillHas() {
        SquadState state = new SquadState();
        io.github.jayessdeesea.minecraft.command.Report stuck = new io.github.jayessdeesea.minecraft.command.Report.Cantco("no route from (7, 81, 0) to (0, 64, 0)");
        java.util.function.BiFunction<String, io.github.jayessdeesea.minecraft.command.Report, io.github.jayessdeesea.minecraft.command.SoldierStatus> at =
                (name, report) -> new io.github.jayessdeesea.minecraft.command.SoldierStatus(name, new io.github.jayessdeesea.minecraft.command.Position(7.5, 81, 0.5),
                        new io.github.jayessdeesea.minecraft.command.Order.Idle(), report, java.util.Optional.empty());
        List<io.github.jayessdeesea.minecraft.command.SoldierStatus> one = List.of(at.apply("Dana", stuck), at.apply("Hal", new io.github.jayessdeesea.minecraft.command.Report.Idle()));
        List<io.github.jayessdeesea.minecraft.command.Order> idle = java.util.Collections.nCopies(2, new io.github.jayessdeesea.minecraft.command.Order.Idle());

        assertEquals(one, state.hands(one), "nobody in the drill: every hand");
        for (int report = 0; report < SoldierRunner.STRANDED_REPORTS; report++) {
            state.recovery.orders(one, idle, s -> java.util.Optional.empty());
        }
        assertEquals(List.of("Hal"), state.hands(one).stream().map(io.github.jayessdeesea.minecraft.command.SoldierStatus::name).toList());
        assertEquals(state.hands(one), state.crew(one));

        List<io.github.jayessdeesea.minecraft.command.SoldierStatus> both = List.of(at.apply("Dana", stuck), at.apply("Hal", stuck));
        for (int report = 0; report < SoldierRunner.STRANDED_REPORTS; report++) {
            state.recovery.orders(both, idle, s -> java.util.Optional.empty());
        }
        assertEquals(List.of(), state.hands(both), "the drill has both: no hands");
        assertEquals(both, state.crew(both), "a ground in strips is still the whole squad's");
    }

    // The run of reliefs (backlog/cantco-register.md, "4b's run of reliefs", decisions 14 and 15): keyed by the round of
    // the task's work, so it ends with the work, done by anyone. The squad's relief waits are unsalted, so exact.

    private static final String DIG = "dig the camp's ground";
    private int minted;

    private static TaskRegister.Assignment dig(int left) {
        return new TaskRegister.Assignment(DIG, new Report.Working("dig", left), Optional.empty(), OptionalInt.of(left));
    }

    private static TaskRegister.Assignment wall() {
        return new TaskRegister.Assignment("wall the camp", new Report.Fortifying(), Optional.empty(), OptionalInt.of(20));
    }

    /** One squad cycle: the register told who is on what and the dig's measure, then its reliefs, as "time:times" each. */
    private List<String> cycle(SquadState state, long now, int digLeft, Object... on) {
        Map<String, TaskRegister.Assignment> assignments = new LinkedHashMap<>();
        for (int i = 0; i < on.length; i += 2) {
            assignments.put((String) on[i], (TaskRegister.Assignment) on[i + 1]);
        }
        state.register.update(now, assignments, Map.of(DIG, digLeft), () -> "S-" + ++minted);
        return state.relieve(now).stream().map(r -> r.relief().tasking().who() + "@" + now + ":" + r.times()).toList();
    }

    /** S1: Ivy relieved of the dig, Kate digs it to 0, a new ring: Ivy isn't barred from it, and her next relief is her first. */
    @Test
    void aRunOfReliefsEndsWithItsWorkDoneByAnyone() {
        SquadState state = new SquadState();
        cycle(state, 0, 12, "Ivy", dig(12));
        assertEquals(List.of("Ivy@120000:1"), cycle(state, 120_000, 12, "Ivy", dig(12)));
        cycle(state, 200_000, 0, "Ivy", wall(), "Kate", dig(0));
        cycle(state, 300_000, 12, "Ivy", wall(), "Kate", wall());

        assertFalse(state.relieved("Ivy", DIG, 300_000), "a new ring is new work");
        cycle(state, 310_000, 12, "Ivy", dig(12));
        assertEquals(List.of("Ivy@430000:1"), cycle(state, 430_000, 12, "Ivy", dig(12)));
    }

    /** S2: four reliefs on four grounds, each parted by the last done: each the first of its run, and no [Retry]. */
    @Test
    void reliefsOnGroundsPartedByTheirEndsAreEachTheFirst() {
        SquadState state = new SquadState();
        List<String> reliefs = new ArrayList<>();
        try (LogLines retries = new LogLines(Setbacks.class)) {
            for (int ground = 0; ground < 4; ground++) {
                long at = ground * 3_000_000L;
                cycle(state, at, 12, "Ivy", dig(12));
                reliefs.addAll(cycle(state, at + 120_000, 12, "Ivy", dig(12)));
                cycle(state, at + 200_000, 0, "Ivy", wall(), "Kate", dig(0));
            }
            assertEquals(List.of("Ivy@120000:1", "Ivy@3120000:1", "Ivy@6120000:1", "Ivy@9120000:1"), reliefs);
            assertEquals(List.of(), retries.containing("[Retry]"));
        }
    }

    /**
     * S3: a soldier its task's gate doesn't hold off stays on it, STALLED, the measure never 0: relieved again each time the
     * wait runs out - 5, 10 and 20 minutes - the fourth a [Retry] (decision 15).
     */
    @Test
    void aSoldierStillOnTheTaskIsRelievedAgainEachTimeTheWaitRunsOut() {
        SquadState state = new SquadState();
        List<String> reliefs = new ArrayList<>();
        try (LogLines retries = new LogLines(Setbacks.class)) {
            for (long now = 0; now <= 2_220_000; now += 60_000) {
                reliefs.addAll(cycle(state, now, 12, "Ivy", dig(12)));
            }
            assertEquals(List.of("Ivy@120000:1", "Ivy@420000:2", "Ivy@1020000:3", "Ivy@2220000:4"), reliefs);
            assertEquals(1, retries.containing("[Retry] 4 tries").size(), retries.containing("[Retry]").toString());
        }
    }

    /** S5: Ivy's own share of the dig done, the squad's not: her run ends, and her next relief is her first. */
    @Test
    void aSoldiersOwnTaskingDoneEndsItsRun() {
        SquadState state = new SquadState();
        cycle(state, 0, 12, "Ivy", dig(3));
        assertEquals(List.of("Ivy@120000:1"), cycle(state, 120_000, 12, "Ivy", dig(3)));
        cycle(state, 500_000, 12, "Ivy", dig(3));
        cycle(state, 510_000, 8, "Ivy", dig(0));
        cycle(state, 600_000, 8, "Ivy", dig(5));

        assertEquals(List.of("Ivy@720000:1"), cycle(state, 720_000, 8, "Ivy", dig(5)));
    }

    /**
     * The camp's ring dig: beyond the wall line the squad's measure reads 0 while a soldier digs its own share there, so
     * the measure ends nothing; the camp's ground growing a ring is new work (decision 14), and the relief after it is the
     * first of its run.
     */
    @Test
    void aRingDigsRunEndsAsTheCampsGroundGrows() {
        SquadState state = new SquadState();
        List<String> reliefs = new ArrayList<>();
        for (long now = 0; now <= 600_000; now += 60_000) {
            if (now == 300_000) {
                state.groundRadius++;
            }
            reliefs.addAll(cycle(state, now, 0, "Ivy", dig(6)));
        }

        assertEquals(List.of("Ivy@120000:1", "Ivy@300000:1", "Ivy@600000:2"), reliefs);
    }

    /** The same ring dig with the camp's ground not growing: the measure at 0 is no new end each cycle, and the run goes on. */
    @Test
    void aRingDigsRunGoesOnWhileTheCampsGroundHolds() {
        SquadState state = new SquadState();
        List<String> reliefs = new ArrayList<>();
        for (long now = 0; now <= 420_000; now += 60_000) {
            reliefs.addAll(cycle(state, now, 0, "Ivy", dig(6)));
        }

        assertEquals(List.of("Ivy@120000:1", "Ivy@420000:2"), reliefs);
    }

    /**
     * R1a, the recorded limitation (operator, 2026-11-30): past the wall line with the camp's ground out to its full
     * radius, the squad's measure of the dig stays 0 and the radius stays put, so only the soldier's own share done ends
     * a run: Kate's share done there doesn't end Ivy's, and Ivy back on that work later counts on. Today's answer, pinned.
     */
    @Test
    void pastTheWallLineAtFullRadiusOnlyTheSoldiersOwnShareEndsItsRun() {
        SquadState state = new SquadState();
        state.groundRadius = 24; // SoldierRunner.CAMP_RADIUS: grown no further
        cycle(state, 0, 0, "Ivy", dig(3));
        assertEquals(List.of("Ivy@120000:1"), cycle(state, 120_000, 0, "Ivy", dig(3)));
        cycle(state, 200_000, 0, "Ivy", wall(), "Kate", dig(2));
        cycle(state, 260_000, 0, "Ivy", wall(), "Kate", dig(0));
        cycle(state, 320_000, 0, "Ivy", wall(), "Kate", wall());
        cycle(state, 600_000, 0, "Ivy", dig(1), "Kate", wall());

        assertEquals(List.of("Ivy@720000:2"), cycle(state, 720_000, 0, "Ivy", dig(1), "Kate", wall()));
    }
}
