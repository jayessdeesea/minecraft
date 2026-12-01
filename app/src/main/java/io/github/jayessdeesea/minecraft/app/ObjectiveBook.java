package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.FarmMission;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.ObjectiveRecord;
import io.github.jayessdeesea.minecraft.command.Progress;
import io.github.jayessdeesea.minecraft.command.Report;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The platoon leader's objective register kept as the chain of command runs (operator, 2026-11-21: the squad leaders push
 * updates to the platoon leader): each objective written when it's given - the squad's last relieved - or found open
 * when it's held after a restart; and each squad's SITREP pushed into its row as it comes - CANTCO with why, the task
 * done with what was measured, progress as said. What the platoon leader and the operator's chat read for "what's under
 * way", whenever it was last decided. Its rows kept in the garrison's {@link Registers}.
 */
final class ObjectiveBook {

    private static final Logger LOG = LogManager.getLogger(ObjectiveBook.class);

    private final Supplier<Registers> registers;
    /** Each squad's open row as last kept: read from the register the first time, after a restart. */
    private final Map<String, ObjectiveRecord> open = new HashMap<>();

    ObjectiveBook(Supplier<Registers> registers) {
        this.registers = registers;
    }

    /** {@code squad} given {@code objective} at {@code now}: its open row, if another, relieved; this one under way. */
    synchronized void given(String squad, Objective objective, long now) {
        ObjectiveRecord was = open(squad).orElse(null);
        if (was != null && same(was, objective)) {
            return;
        }
        if (was != null && was.squad().filter(squad::equals).isPresent()) {
            keep(was.now(ObjectiveRecord.State.RELIEVED, was.squad(), Optional.of("given " + objective.mission()), now));
        } else if (was != null) {
            // A step it joined is its first squad's row, not its own to relieve: live (field703-707), a squad given the
            // next step relieved the row it held a copy of - done that second - and the mission was open again at a restart.
            open.remove(squad);
        }
        // A mission's step, PLANNED when the mission was given: its own row under way, not a new one.
        Optional<ObjectiveRecord> planned = registers.get().objectives().stream().filter(r -> step(r, objective)
                && r.state() != ObjectiveRecord.State.DONE && r.state() != ObjectiveRecord.State.UNDER_WAY
                && r.state() != ObjectiveRecord.State.PAUSED).findFirst(); // relieved, it's taken up again; paused, only by a resume
        // A mission's step another squad has under way is joined, not written again: one row a step, its squad the first on it.
        Optional<ObjectiveRecord> joined = planned.isPresent() ? Optional.empty() : registers.get().objectives().stream()
                .filter(r -> step(r, objective) && r.state() == ObjectiveRecord.State.UNDER_WAY).findFirst();
        ObjectiveRecord row = planned.map(r -> r.now(ObjectiveRecord.State.UNDER_WAY, Optional.of(squad), Optional.empty(), now)).orElse(null);
        if (row != null) {
            registers.get().update(row);
            // Taken over from another squad - a CANTCO'd step given another: the one it was taken from no longer reports into it.
            planned.get().squad().filter(was_ -> !was_.equals(squad)).ifPresent(was_ -> open.computeIfPresent(was_, (k, o) -> o.id() == planned.get().id() ? null : o));
        } else if (joined.isPresent()) {
            row = joined.get();
        } else {
            row = registers.get().add(new ObjectiveRecord(0, objective.mission(), 0, OrderTrace.taskName(objective.task()),
                    Math.floorDiv((int) Math.floor(objective.location().x()), 16), Math.floorDiv((int) Math.floor(objective.location().z()), 16),
                    Optional.of(squad), ObjectiveRecord.State.UNDER_WAY, now, Optional.empty()));
        }
        open.put(squad, row);
        LOG.info("[Objectives] {}: {} ({}) under way in chunk ({}, {})", squad, row.mission(), row.task(), row.chunkX(), row.chunkZ());
    }

    /**
     * The squad the register has on the step said as {@code said} - its mission and task - under way or CANTCO: who goes
     * back on it after a restart, when no squad's standing order says so yet.
     */
    synchronized Optional<String> squadOn(String said) {
        return registers.get().objectives().stream().filter(r -> onIt(r) && (r.mission() + ": " + r.task()).equals(said))
                .flatMap(r -> r.squad().stream()).reduce((first, last) -> last);
    }

    /**
     * Whether {@code row}'s squad is on it: under way, or CANTCO - a squad that can't go on keeps its step, waiting where
     * it stopped, till the platoon leader gives it other work (operator, 2026-11-29).
     */
    private static boolean onIt(ObjectiveRecord row) {
        return row.state() == ObjectiveRecord.State.UNDER_WAY || row.state() == ObjectiveRecord.State.CANTCO;
    }

    /** {@code squad} holding {@code objective} at {@code now}: written if no row of it is open - the first decision after a restart. */
    synchronized void held(String squad, Objective objective, long now) {
        if (open(squad).filter(r -> same(r, objective)).isEmpty()) {
            given(squad, objective, now);
        }
    }

    /**
     * {@code squad}'s SITREP at {@code now}: its squad leader's {@code report} and the {@code progress} of its task, pushed
     * into its open row when how it stands has changed - CANTCO with why, done with what was measured, under way with
     * its progress as said.
     */
    synchronized void sitrep(String squad, Report report, Optional<Progress> progress, long now) {
        Optional<ObjectiveRecord> row = open(squad);
        if (row.isEmpty()) {
            return;
        }
        ObjectiveRecord.State state = report instanceof Report.Cantco ? ObjectiveRecord.State.CANTCO
                : progress.filter(p -> p.state() == Progress.State.DONE).isPresent() ? ObjectiveRecord.State.DONE : ObjectiveRecord.State.UNDER_WAY;
        Optional<String> why = report instanceof Report.Cantco(String reason) ? Optional.of(reason)
                : progress.map(p -> p.state() == Progress.State.STALLED ? "stalled: " + p.detail() : p.detail());
        ObjectiveRecord was = row.get();
        if (was.squad().filter(squad::equals).isEmpty()) {
            return; // a step it joined: the row is its first squad's to report into
        }
        // A mission's step is done when the mission measures it so (book.done), never by a squad's SITREP: live (field671),
        // Charlie's night mine reported its stairs cut and closed the farm mission's flatten, 640 columns still to cut.
        if (state == ObjectiveRecord.State.DONE && FarmMission.named(was.mission()).isPresent()) {
            state = ObjectiveRecord.State.UNDER_WAY;
        }
        if (was.state() == state && was.why().equals(why)) {
            return;
        }
        ObjectiveRecord now_ = was.now(state, was.squad(), why, now);
        keep(now_);
        if (was.state() != state) {
            LOG.info("[Objectives] {}: {} {}{}", squad, was.mission(), state, why.map(w -> " - " + w).orElse(""));
        }
    }

    private Optional<ObjectiveRecord> open(String squad) {
        ObjectiveRecord row = open.get(squad);
        if (row == null) {
            row = registers.get().open(squad).orElse(null);
            if (row != null) {
                open.put(squad, row);
            }
        }
        return Optional.ofNullable(row);
    }

    private void keep(ObjectiveRecord row) {
        registers.get().update(row);
        if (onIt(row)) {
            open.put(row.squad().orElseThrow(), row);
        } else {
            open.remove(row.squad().orElseThrow());
        }
    }

    private static boolean same(ObjectiveRecord row, Objective objective) {
        return row.mission().equals(objective.mission()) && row.task().equals(OrderTrace.taskName(objective.task())) || step(row, objective);
    }

    /** Whether {@code row} is the mission's step {@code objective} is given for: said as the mission and the step's task. */
    private static boolean step(ObjectiveRecord row, Objective objective) {
        return objective.mission().equals(row.mission() + ": " + row.task());
    }

    /**
     * {@code mission}'s steps written PLANNED at {@code now}, each on its chunk with no squad yet (operator, 2026-11-21: the
     * platoon leader tracks the outcomes and the subtasks) - unless it's open already.
     */
    synchronized void planned(FarmMission mission, long now) {
        if (registers.get().objectives().stream().anyMatch(r -> r.mission().equals(mission.name()) && r.state() != ObjectiveRecord.State.DONE)) {
            return;
        }
        for (FarmMission.Step step : mission.steps()) {
            registers.get().add(new ObjectiveRecord(0, mission.name(), step.index(), step.task(), mission.chunkX(), mission.chunkZ(), Optional.empty(),
                    ObjectiveRecord.State.PLANNED, now, Optional.empty()));
        }
        LOG.info("[Objectives] {}: {} step(s) PLANNED in chunk ({}, {})", mission.name(), mission.steps().size(), mission.chunkX(), mission.chunkZ());
    }

    /** {@code mission}'s {@code step} measured done at {@code now}, {@code why} what was measured: its row DONE, its squad's no longer open. */
    synchronized void done(FarmMission mission, FarmMission.Step step, String why, long now) {
        registers.get().objectives().stream().filter(r -> r.mission().equals(mission.name()) && r.step() == step.index()
                && r.state() != ObjectiveRecord.State.DONE).forEach(r -> {
            ObjectiveRecord row = r.now(ObjectiveRecord.State.DONE, r.squad(), Optional.of(why), now);
            registers.get().update(row);
            open.values().removeIf(o -> o.id() == r.id()); // its squad's, and each that joined it
            LOG.info("[Objectives] {}: {} DONE - {}", r.squad().orElse("no squad"), r.mission() + ": " + r.task(), why);
        });
    }

    /** {@code mission}'s steps not done relieved at {@code now}, {@code why}: given again for its chunk at another level. */
    synchronized void relieved(FarmMission mission, String why, long now) {
        registers.get().objectives().stream().filter(r -> r.mission().equals(mission.name()) && r.state() != ObjectiveRecord.State.DONE
                && r.state() != ObjectiveRecord.State.SUPERSEDED).forEach(r -> {
            registers.get().update(r.now(ObjectiveRecord.State.SUPERSEDED, r.squad(), Optional.of(why), now));
            open.values().removeIf(o -> o.id() == r.id()); // its squad's, and each that joined it
        });
        LOG.info("[Objectives] {}: relieved - {}", mission.name(), why);
    }

    /**
     * {@code mission}'s steps not done PAUSED at {@code now}, {@code why} (operator, 2026-11-25): held - open, not done and not
     * superseded - with no squad on them, until {@link #resumed}. The row is where the pause is kept, across restarts.
     */
    synchronized void paused(FarmMission mission, String why, long now) {
        registers.get().objectives().stream().filter(r -> r.mission().equals(mission.name()) && r.state() != ObjectiveRecord.State.DONE
                && r.state() != ObjectiveRecord.State.SUPERSEDED && r.state() != ObjectiveRecord.State.PAUSED).forEach(r -> {
            registers.get().update(r.now(ObjectiveRecord.State.PAUSED, Optional.empty(), Optional.of(why), now));
            open.values().removeIf(o -> o.id() == r.id()); // its squad's, and each that joined it
        });
        LOG.info("[Objectives] {}: PAUSED - {}", mission.name(), why);
    }

    /** Each mission with a step PAUSED, and why: read once, at a restart (FarmMissions' MinePauses holds them after). */
    synchronized Map<FarmMission, String> paused() {
        Map<FarmMission, String> held = new java.util.LinkedHashMap<>();
        registers.get().objectives().stream().filter(r -> r.state() == ObjectiveRecord.State.PAUSED)
                .forEach(r -> FarmMission.named(r.mission()).ifPresent(m -> held.putIfAbsent(m, r.why().orElse("no reason kept"))));
        return held;
    }

    /** {@code mission}'s paused steps taken up again at {@code now}: PLANNED, no squad yet. */
    synchronized void resumed(FarmMission mission, long now) {
        registers.get().objectives().stream().filter(r -> r.mission().equals(mission.name()) && r.state() == ObjectiveRecord.State.PAUSED)
                .forEach(r -> registers.get().update(r.now(ObjectiveRecord.State.PLANNED, Optional.empty(), Optional.of("resumed"), now)));
        LOG.info("[Objectives] {}: resumed", mission.name());
    }

    /** Each mission with a step not done - a step's squad relieved, the step stays open - and its first step not done. */
    synchronized java.util.Map<String, Integer> openMissions() {
        // Not one superseded - its order replaced, or cancelled (RegistersSaid.Operation#open).
        java.util.Map<String, Integer> missions = new java.util.LinkedHashMap<>();
        io.github.jayessdeesea.minecraft.command.RegistersSaid.operations(registers.get().objectives()).stream().filter(o -> o.farm() && o.open())
                .forEach(o -> missions.put(o.mission(), o.current().orElseThrow().step()));
        return missions;
    }

    /** {@code mission}'s steps from {@code step} on open again at {@code now}: measured not done after all - PLANNED, no squad yet. */
    synchronized void reopen(FarmMission mission, FarmMission.Step step, String why, long now) {
        registers.get().objectives().stream().filter(r -> r.mission().equals(mission.name()) && r.step() >= step.index()
                && r.state() != ObjectiveRecord.State.PLANNED && r.state() != ObjectiveRecord.State.SUPERSEDED).forEach(r -> {
            registers.get().update(r.now(ObjectiveRecord.State.PLANNED, Optional.empty(), Optional.of(why), now));
            open.values().removeIf(o -> o.id() == r.id()); // its squad's, and each that joined it
        });
        LOG.info("[Objectives] {}: from {} open again - {}", mission.name(), step.task(), why);
    }

    /** The registers it keeps its rows in. */
    Registers registers() {
        return registers.get();
    }
}
