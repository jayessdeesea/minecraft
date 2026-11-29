package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.FarmMission;
import io.github.jayessdeesea.minecraft.command.Flatten;
import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.PlatoonLeader;
import org.apache.logging.log4j.Logger;

import java.util.Collection;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * What the chain of command does with each order the operator gives (the vocabulary is {@link OperatorOrders}): hand
 * it to the platoon leader or the farm missions, bump the mission version so a decision in flight is known stale,
 * open its order trace - its issued row - and acknowledge it on the radio. Kept apart from the chain so its decisions and the
 * operator's orders change separately; everything it touches is passed in - the chain's own logger (so every line
 * stays under {@code ChainOfCommand}, the name the logs are read by), clock, wake, radio, the orders' life and the one
 * field it sets, the ground to flatten - and it holds no state of its own.
 */
final class OperatorOrdersReceived {

    private final Logger log;
    private final PlatoonLeader platoonLeader;
    private final Collection<SquadCommand> squads;
    private final IntSupplier nextMissionVersion;
    private final Consumer<String> wakeAtOnce;
    private final OperatorTraces traces;
    private final BiConsumer<String, String> traced;
    private final Consumer<String> transmit;
    private final LongSupplier clock;
    private final FarmMissions farmMissions;
    private final Consumer<Flatten> setFlatten;
    private final OrderEvents orders;

    /**
     * @param squads             the chain's squads, live: read at each order
     * @param nextMissionVersion bumps and returns the mission version
     * @param wakeAtOnce         asks the platoon leader to decide at the next SITREP, for the cause given
     * @param traced             one line of an order's trace, logged and put on the radio to the operator
     * @param transmit           a line keyed out on the radio net
     */
    OperatorOrdersReceived(Logger log, PlatoonLeader platoonLeader, Collection<SquadCommand> squads, IntSupplier nextMissionVersion,
                     Consumer<String> wakeAtOnce, OperatorTraces traces, BiConsumer<String, String> traced, Consumer<String> transmit,
                     LongSupplier clock, FarmMissions farmMissions, Consumer<Flatten> setFlatten, OrderEvents orders) {
        this.log = log;
        this.platoonLeader = platoonLeader;
        this.squads = squads;
        this.nextMissionVersion = nextMissionVersion;
        this.wakeAtOnce = wakeAtOnce;
        this.traces = traces;
        this.traced = traced;
        this.transmit = transmit;
        this.clock = clock;
        this.farmMissions = farmMissions;
        this.setFlatten = setFlatten;
        this.orders = orders;
    }

    /** A new mission: the platoon leader takes it and re-plans at the next SITREP rather than at its routine interval, every squad's escort ending. */
    void mission(String operator, String mission) {
        platoonLeader.receiveMission(mission);
        squads.forEach(squad -> {
            squad.escort(null);
            orders.released(squad.name); // an escort's squad under the operator's last order no more
        });
        int version = nextMissionVersion.getAsInt();
        wakeAtOnce.accept("the operator's mission");
        OrderTrace trace = traces.open(operator, "mission", mission, version);
        transmit.accept("[PL -> " + operator + "] WILCO (" + trace.id + "): " + mission);
    }

    /** {@code site} the ground the squads flatten by day (operator, 2026-11-15; command.Flatten), in place of the last, from the next squad cycle. */
    void flatten(String operator, Flatten site) {
        setFlatten.accept(site);
        int version = nextMissionVersion.getAsInt();
        wakeAtOnce.accept("the operator's ground to flatten");
        OrderTrace trace = traces.open(operator, "flatten", site.describe(), version);
        transmit.accept("[PL -> " + operator + "] WILCO (" + trace.id + "): flatten " + site.describe());
    }

    /** A farm at a chunk ({@code !farm}; command.FarmMission): its steps planned, the first under way. */
    void farm(String operator, FarmMission farm) {
        int version = nextMissionVersion.getAsInt();
        OrderTrace trace = traces.open(operator, "farm", farm.name(), version);
        farmMissions.give(farm, clock.getAsLong());
        transmit.accept("[PL -> " + operator + "] WILCO (" + trace.id + "): " + farm.name() + " - " + farm.steps().size() + " phases, the first " + farm.steps().getFirst().task());
    }

    /** The farm mission on chunk ({@code chunkX}, {@code chunkZ}) cancelled for {@code why}: the one cancelled, if one was open. */
    Optional<FarmMission> cancel(String operator, int chunkX, int chunkZ, String why) {
        Optional<FarmMission> cancelled = farmMissions.cancel(chunkX, chunkZ, "cancelled by " + operator + ": " + why, clock.getAsLong());
        cancelled.ifPresent(m -> transmit.accept("[PL -> " + operator + "] WILCO ("
                + traces.open(operator, "cancel", m.name() + ": " + why, nextMissionVersion.getAsInt()).id + "): " + m.name() + " cancelled - " + why));
        return cancelled;
    }

    /** An order that isn't one: answered with what the orders are. */
    void unknown(String operator, String command) {
        log.warn("[{} -> PL] {} - not an order", operator, command);
        transmit.accept("[PL -> " + operator + "] SAY AGAIN: " + command + " is not an order. Orders: " + OperatorOrders.MISSION
                + " <what to do>, " + OperatorOrders.ESCORT + " [player], " + OperatorOrders.FLATTEN
                + " <x1> <z1> <x2> <z2> <y> [north], " + OperatorOrders.FARM + " <x> <z> [y]; anything else is passed to the platoon leader as a remark");
    }

    /** Something said that isn't an order: the platoon leader hears it at its next decision, brought forward - an operator who speaks up has usually seen something. */
    void remark(String operator, String remark) {
        platoonLeader.receiveRemark(remark);
        wakeAtOnce.accept("the operator's remark");
        log.info("[{} -> PL] REMARK: {}", operator, remark);
        transmit.accept("[PL -> " + operator + "] ROGER: " + remark);
    }

    /**
     * The first squad in the {@link Roster} attached to {@code principal} as its escort (docs/military-doctrine.md §10):
     * until the next mission the platoon leader leaves it out and its objective follows the principal.
     */
    void escort(String operator, String principal) {
        SquadCommand escort = squads.iterator().next();
        escort.escort(principal);
        int version = nextMissionVersion.getAsInt(); // a platoon leader's decision in flight may have included this squad
        wakeAtOnce.accept("an escort attached: the others are re-planned without it");
        OrderTrace trace = traces.open(operator, "escort", principal, version);
        transmit.accept("[" + escort.name + " -> " + operator + "] WILCO (" + trace.id + "): escorting " + principal);
        long now = clock.getAsLong();
        orders.direct(escort.name, trace.id, now);
        trace.direct(escort.name, Optional.of(new Objective.Task.None()), now)
                .forEach(line -> traced.accept(operator, line));
    }
}
