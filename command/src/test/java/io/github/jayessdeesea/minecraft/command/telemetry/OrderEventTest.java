package io.github.jayessdeesea.minecraft.command.telemetry;

import io.github.jayessdeesea.minecraft.command.Progress;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static io.github.jayessdeesea.minecraft.command.Progress.State.DONE;
import static io.github.jayessdeesea.minecraft.command.Progress.State.STALLED;
import static io.github.jayessdeesea.minecraft.command.Progress.State.UNDER_WAY;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The transitions a squad's task makes as its SITREPs measure it (OrderEvent.standing): a row each. */
class OrderEventTest {

    private static Optional<OrderEvent.Event> standing(Progress.State was, Progress.State now) {
        return OrderEvent.standing(Optional.ofNullable(was), Optional.ofNullable(now));
    }

    @Test
    void underWayFromNothingOrUnderWayIsNoTransition() {
        assertEquals(Optional.empty(), standing(null, UNDER_WAY));
        assertEquals(Optional.empty(), standing(UNDER_WAY, UNDER_WAY));
    }

    @Test
    void doneAndStalledFromNothingOrUnderWayAreTransitions() {
        assertEquals(Optional.of(OrderEvent.Event.DONE), standing(null, DONE));
        assertEquals(Optional.of(OrderEvent.Event.DONE), standing(UNDER_WAY, DONE));
        assertEquals(Optional.of(OrderEvent.Event.STALLED), standing(null, STALLED));
        assertEquals(Optional.of(OrderEvent.Event.STALLED), standing(UNDER_WAY, STALLED));
    }

    @Test
    void underWayAgainAfterStalledOrDoneIsResumed() {
        assertEquals(Optional.of(OrderEvent.Event.RESUMED), standing(STALLED, UNDER_WAY));
        assertEquals(Optional.of(OrderEvent.Event.RESUMED), standing(DONE, UNDER_WAY));
    }

    @Test
    void doneAfterStalledAndStalledAfterDoneAreTransitions() {
        assertEquals(Optional.of(OrderEvent.Event.DONE), standing(STALLED, DONE));
        assertEquals(Optional.of(OrderEvent.Event.STALLED), standing(DONE, STALLED));
    }

    @Test
    void theSameStateAgainIsNoTransition() {
        for (Progress.State s : Progress.State.values()) {
            assertEquals(Optional.empty(), standing(s, s), s.name());
        }
    }

    @Test
    void nothingMeasuredIsNoTransitionFromAnything() {
        List<Progress.State> was = new ArrayList<>(List.of(Progress.State.values()));
        was.add(null);
        for (Progress.State s : was) {
            assertEquals(Optional.empty(), standing(s, null), String.valueOf(s));
        }
    }

    @Test
    void eachLevelsIdsHaveTheirPrefix() {
        assertEquals(List.of("OP", "T", "F", "S"), List.of(OrderEvent.Level.values()).stream().map(l -> l.prefix).toList());
    }
}
