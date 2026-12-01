package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Plan;
import io.github.jayessdeesea.minecraft.command.Progress;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.SquadOrder;
import io.github.jayessdeesea.minecraft.command.SquadStatus;
import io.github.jayessdeesea.minecraft.command.TaskRegister;
import io.github.jayessdeesea.minecraft.command.TerrainSurvey;
import io.github.jayessdeesea.minecraft.command.WorkArea;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent.Event;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Each order's life, a row a transition, to the force's journal (docs/architecture.md, Telemetry): the operator's
 * missions, the platoon leader's tasks, the squad leaders' FRAGOs and the soldiers' taskings - each given its id where
 * it is issued ({@link ForceJournal#nextId}), and an issued row naming the order above it - and the platoon and squad
 * leaders' decisions that issue them. One a chain of command.
 *
 * <p>What it keeps is the order each squad is under - the platoon leader's task, or the operator's mission for an
 * escort - with how its progress last stood, to name a FRAGO's and a tasking's parent and the order a squad's report is
 * about. It answers nothing else: nothing decides from it. The operator's chat, the platoon leader's thread, the squad
 * loop and each squad leader's thread write; a squad's order is swapped whole.
 */
final class OrderEvents {

    /**
     * The order a squad is under, when it was issued, the objective it gave - a task's, none for the operator's order an
     * escort is under - and how its measured progress last stood.
     */
    private record Under(String id, Level level, long issuedAt, Optional<Objective> given, Optional<Progress.State> stood) {
    }

    private final ForceJournal journal;
    private final Map<String, Under> squadUnder = new ConcurrentHashMap<>();

    OrderEvents(ForceJournal journal) {
        this.journal = journal;
    }

    /** The operator's order of {@code kind} to the platoon leader, given at {@code now}: issued, and its id. */
    String mission(String operator, String kind, String text, int version, long now) {
        String id = journal.nextId(Level.MISSION);
        journal.record(new OrderEvent(journal.stamp(now, Echelon.PLATOON, "PL", "", id), Event.ISSUED, Level.MISSION, operator, kind, "",
                "", "", 0, Map.of("text", text, "version", version)));
        return id;
    }

    /** The operator's order {@code missionId} replaced by a newer one before it was carried out. */
    void superseded(String missionId, long ageMillis, long now) {
        journal.record(new OrderEvent(journal.stamp(now, Echelon.PLATOON, "PL", "", missionId), Event.SUPERSEDED, Level.MISSION, "", "",
                "", "", "", ageMillis, Map.of()));
    }

    /** {@code squad} put straight under the operator's order {@code missionId}, no platoon leader between: an escort. */
    void direct(String squad, String missionId, long now) {
        under(squad, new Under(missionId, Level.MISSION, now, Optional.empty(), Optional.empty()), now);
    }

    /**
     * The platoon leader's task {@code given} to {@code squad} at {@code now}, under the operator's order {@code parent}
     * if one is open: the squad's last task superseded, this one issued, and its id.
     */
    String task(String squad, Objective given, Optional<String> parent, long now) {
        String id = journal.nextId(Level.TASK);
        under(squad, new Under(id, Level.TASK, now, Optional.of(given), Optional.empty()), now);
        Map<String, Object> params = new HashMap<>();
        params.put("mission", given.mission());
        params.put("x", given.location().x());
        params.put("y", given.location().y());
        params.put("z", given.location().z());
        params.put("area", given.area().map(WorkArea::line).orElse(""));
        journal.record(new OrderEvent(journal.stamp(now, Echelon.SQUAD, squad, squad, id), Event.ISSUED, Level.TASK, "PL",
                OrderTrace.taskName(given.task()), parent.orElse(""), "", given.intent(), 0, params));
        return id;
    }

    /** {@code squad} under {@code next}: the platoon leader's task it was under before superseded, unless that was done. */
    private void under(String squad, Under next, long now) {
        Under was = squadUnder.put(squad, next);
        if (was != null && was.level() == Level.TASK && !was.stood().equals(Optional.of(Progress.State.DONE))) {
            journal.record(new OrderEvent(journal.stamp(now, Echelon.SQUAD, squad, squad, was.id()), Event.SUPERSEDED, Level.TASK, "", "",
                    "", "", "", now - was.issuedAt(), Map.of()));
        }
    }

    /**
     * {@code squad}'s SITREP measured its task as {@code progress}, toward {@code measuredFor}: done, stalled or resumed, if
     * it moved ({@link OrderEvent#standing}). Only the task that gave that objective moves - not one given since the
     * measurement, nor the operator's order an escort is under.
     */
    void progressed(String squad, Optional<Objective> measuredFor, Optional<Progress> progress, long now) {
        OrderEvent[] moved = new OrderEvent[1];
        squadUnder.computeIfPresent(squad, (s, u) -> {
            if (u.level() != Level.TASK || !u.given().equals(measuredFor)) {
                return u;
            }
            Optional<Progress.State> state = progress.map(Progress::state);
            OrderEvent.standing(u.stood(), state).ifPresent(e -> moved[0] = new OrderEvent(journal.stamp(now, Echelon.SQUAD, squad, squad, u.id()),
                    e, u.level(), "", "", "", "", "", now - u.issuedAt(), Map.of("detail", progress.orElseThrow().detail())));
            return state.isPresent() ? new Under(u.id(), u.level(), u.issuedAt(), u.given(), state) : u;
        });
        if (moved[0] != null) {
            journal.record(moved[0]);
        }
    }

    /** {@code squad}'s leader gave it {@code decided} at {@code now}, under the order the squad is under: issued, and its id. */
    String frago(String squad, SquadOrder decided, long now) {
        String id = journal.nextId(Level.FRAGO);
        journal.record(new OrderEvent(journal.stamp(now, Echelon.SQUAD, squad, squad, id), Event.ISSUED, Level.FRAGO, squad, "move",
                Optional.ofNullable(squadUnder.get(squad)).map(Under::id).orElse(""), "", decided.intent(), 0, fields(decided)));
        return id;
    }

    /** What a squad leader's order says, field by field: a FRAGO's params, and what a decision chose of it. */
    private static Map<String, Object> fields(SquadOrder order) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("x", order.objective().x());
        fields.put("y", order.objective().y());
        fields.put("z", order.objective().z());
        fields.put("formation", order.formation().name());
        fields.put("interval", order.interval().name());
        fields.put("risk", order.risk().name());
        Map<String, String> soldierRisk = new HashMap<>();
        order.soldierRisk().forEach((soldier, risk) -> soldierRisk.put(soldier, risk.name()));
        fields.put("soldier_risk", soldierRisk);
        fields.put("rearm", order.rearm());
        fields.put("changes", order.changes().stream().map(Object::toString).toList());
        return fields;
    }

    /**
     * The platoon leader's decision under the operator's order {@code orderId}, if one was open, woken for {@code causes}:
     * the squads it was shown, what it drafted for each against what was given - none for a squad that holds, nothing
     * given at all when {@code discarded} - and the tasks it issued.
     */
    void platoonDecided(String orderId, Decision.Decider decider, List<String> causes, long took, List<SquadStatus> shown, boolean edge,
                        List<Objective> drafted, Map<String, Optional<Objective>> decided, List<String> issued, boolean discarded, long now) {
        Map<String, Object> squads = new HashMap<>();
        Map<String, Object> chose = new HashMap<>();
        for (int i = 0; i < shown.size(); i++) {
            SquadStatus squad = shown.get(i);
            squads.put(squad.squadName(), Map.of("report", squad.report().toString(), "soldiers", squad.soldiers().size(),
                    "standing", squad.standing().map(Objective::mission).orElse(""),
                    "progress", squad.progress().map(p -> p.state().name()).orElse("")));
            Map<String, Object> choice = new HashMap<>();
            choice.put("drafted", drafted.get(i).mission());
            Optional.ofNullable(decided.get(squad.squadName())).ifPresent(given -> choice.put("given", given.map(Objective::mission).orElse("")));
            chose.put(squad.squadName(), choice);
        }
        journal.record(new Decision(journal.stamp(now, Echelon.PLATOON, "PL", "", orderId), decider, String.join("; ", causes), took,
                Decision.outcome(discarded, issued.size()), "", Map.of("squads", squads, "edge", edge), chose, issued));
    }

    /**
     * {@code squad}'s leader's decision under the order the squad is under, for {@code trigger}: the soldiers and the ground
     * it was shown, what of {@code decided} differs from the {@code standing} order and the report it sent up, and the
     * FRAGO it issued, if it gave one.
     */
    void squadDecided(String squad, Decision.Decider decider, String trigger, long took, List<SoldierStatus> soldiers, TerrainSurvey survey,
                      Optional<SquadOrder> standing, SquadOrder decided, Report up, Optional<String> frago, long now) {
        Map<String, String> reports = new HashMap<>();
        soldiers.forEach(s -> reports.put(s.name(), s.report().toString()));
        Map<String, Object> was = standing.map(OrderEvents::fields).orElse(Map.of());
        Map<String, Object> chose = new HashMap<>();
        fields(decided).forEach((field, value) -> {
            if (!value.equals(was.get(field))) {
                chose.put(field, value);
            }
        });
        chose.put("report", up.toString());
        journal.record(new Decision(journal.stamp(now, Echelon.SQUAD, squad, squad, Optional.ofNullable(squadUnder.get(squad)).map(Under::id).orElse("")),
                decider, trigger, took, Decision.outcome(false, frago.isPresent() ? 1 : 0), "",
                Map.of("soldiers", reports, "terrain_reachable", survey.samples().stream().filter(TerrainSurvey.Sample::reachable).count(),
                        "terrain_samples", survey.samples().size()), chose, frago.map(List::of).orElse(List.of())));
    }

    /** {@code squad}'s leader reports it can't carry out the order it is under, for {@code reason}. */
    void cantco(String squad, String reason, long now) {
        Optional<Under> under = Optional.ofNullable(squadUnder.get(squad));
        journal.record(new OrderEvent(journal.stamp(now, Echelon.SQUAD, squad, squad, under.map(Under::id).orElse("")), Event.CANTCO,
                under.map(Under::level).orElse(Level.TASK), "", "", "", reason, "", under.map(u -> now - u.issuedAt()).orElse(0L), Map.of()));
    }

    /** {@code squad}'s escort ended: it is under the operator's order no more, and under no order till the platoon leader's next. */
    void released(String squad) {
        squadUnder.computeIfPresent(squad, (s, u) -> u.level() == Level.MISSION ? null : u);
    }

    /** {@code unit} stood down, nobody left in it: each tasking its register held is taken off with it. */
    void stoodDown(String unit, List<TaskRegister.Tasking> open, long now) {
        open.forEach(t -> journal.record(tasking(journal, Event.TAKEN_OFF, unit, t, "", "unit stood down", left(t), now)));
    }

    /** A new tasking's id, for a squad's register. */
    String taskingId() {
        return journal.nextId(Level.TASKING);
    }

    /**
     * What {@code unit}'s register changed of its soldiers' taskings this cycle, each a row of its squad's: a tasking given
     * names its squad's order - a detachment's too - and every row the unit that gave it.
     */
    void taskings(String unit, List<TaskRegister.Change> changes, long now) {
        for (TaskRegister.Change change : changes) {
            TaskRegister.Tasking t = change.tasking();
            journal.record(switch (change) {
                case TaskRegister.Change.Given g -> tasking(journal, Event.ISSUED, unit, t,
                        Optional.ofNullable(squadUnder.get(Plan.squadOf(unit))).map(Under::id).orElse(""), "", left(t), now);
                case TaskRegister.Change.Done d -> tasking(journal, Event.DONE, unit, t, "", "", left(t), now);
                case TaskRegister.Change.TakenOff o -> tasking(journal, Event.TAKEN_OFF, unit, t, "", t.state().name().toLowerCase(Locale.ROOT), left(t), now);
                case TaskRegister.Change.Cantco c -> tasking(journal, Event.CANTCO, unit, t, "", c.reason(), left(t), now);
                case TaskRegister.Change.Stalled s -> {
                    Map<String, Object> params = left(t);
                    params.put("not_fallen_ms", s.notFallenMillis());
                    params.put("report", t.report().toString());
                    yield tasking(journal, Event.STALLED, unit, t, "", "", params, now);
                }
                case TaskRegister.Change.Resumed r -> tasking(journal, Event.RESUMED, unit, t, "", "", left(t), now);
            });
        }
    }

    /**
     * {@code unit}'s soldier taken off its tasking for now, {@code relief}, the {@code times}-th time running: a row on the
     * tasking, its reason how it stood - stalled or cantco - with why and what's left. The leaving is the next cycle's
     * taken-off row, where the task's gate lets it go.
     */
    void relieved(String unit, TaskRegister.Relief relief, int times, long now) {
        TaskRegister.Tasking t = relief.tasking();
        Map<String, Object> params = left(t);
        params.put("times", times);
        params.put("why", relief.why());
        journal.record(tasking(journal, Event.RELIEVED, unit, t, "", t.state().name().toLowerCase(Locale.ROOT), params, now));
    }

    /** What's left of a tasking's task at its best, where that's measured. */
    private static Map<String, Object> left(TaskRegister.Tasking t) {
        Map<String, Object> params = new HashMap<>();
        t.best().ifPresent(left -> params.put("left", left));
        return params;
    }

    /**
     * {@code event} of the soldier's tasking {@code t}, at {@code now}, by its tick: the tick knows its squad, not the unit
     * whose register holds the tasking, so its rows name the squad as the giver - a detachment's tasking's too.
     */
    static OrderEvent tasking(ForceJournal journal, Event event, String squad, TaskRegister.Tasking t, String reason, Map<String, Object> params,
                              long now) {
        return tasking(journal, event, squad, t, "", reason, params, now);
    }

    /** {@code event} of the soldier's tasking {@code t} in {@code unit}'s register: a row of the unit's squad's, given by the unit. */
    private static OrderEvent tasking(ForceJournal journal, Event event, String unit, TaskRegister.Tasking t, String parentId, String reason,
                                      Map<String, Object> params, long now) {
        return new OrderEvent(journal.stamp(now, Echelon.SOLDIER, t.who(), Plan.squadOf(unit), t.id()), event, Level.TASKING, unit, t.task(),
                parentId, reason, "", now - t.given(), params);
    }
}
