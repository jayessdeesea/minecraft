package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdleWatchTest {

    private static final Position HERE = new Position(0, 64, 0);

    @Test
    void aSoldierStoodStillRaisesOneAlertThenOneWhenItMovesOn() {
        IdleWatch watch = new IdleWatch();

        assertEquals(Optional.empty(), watch.update("Alice", HERE, 0, false, () -> "Idle"));
        assertEquals(Optional.empty(), watch.update("Alice", new Position(1, 64, 1), 59_000, false, () -> "Idle"), "shuffling isn't moving");
        Incident.Note alert = watch.update("Alice", HERE, 60_000, false, () -> "order MoveTo, report InPosition").orElseThrow();
        assertEquals(Incident.Kind.ALERT, alert.kind());
        assertEquals("stationary", alert.what());
        assertEquals(60_000, alert.heldMillis());
        assertEquals(Optional.of(HERE), alert.at());
        assertEquals(Map.of("doing", "order MoveTo, report InPosition"), alert.detail());
        assertEquals(Optional.empty(), watch.update("Alice", HERE, 200_000, false, () -> "Idle"), "once a spell");
        Incident.Note moved = watch.update("Alice", new Position(5, 64, 0), 210_000, false, () -> "").orElseThrow();
        assertEquals("moving again", moved.what());
        assertEquals(210_000, moved.heldMillis(), "the spell");
        assertEquals(Optional.of(new Position(5, 64, 0)), moved.at());
    }

    @Test
    void jumpingInPlaceIsStandingStill() {
        IdleWatch watch = new IdleWatch();

        watch.update("Alice", HERE, 0, false, () -> "");
        watch.update("Alice", new Position(0, 65.2, 0), 30_000, false, () -> "");
        assertTrue(watch.update("Alice", HERE, 60_000, false, () -> "").isPresent(), "up and down a block isn't moving");
    }

    /** Holding where its squad leader sent it is the order; stood 60 blocks short of there, it isn't. */
    @Test
    void holdingWhereSentMeansAtTheGoalNotShortOfIt() {
        io.github.jayessdeesea.minecraft.command.Order.MoveTo there = new io.github.jayessdeesea.minecraft.command.Order.MoveTo(0, 78, 0, 3, 3,
                io.github.jayessdeesea.minecraft.command.Risk.LOW);
        assertTrue(IdleWatch.holdingWhereSent(there, new Position(2.5, 79, -1.5)));
        assertTrue(!IdleWatch.holdingWhereSent(there, new Position(-39.7, 31, 42.5)), "waist-deep in gravel 60 blocks off");
        assertTrue(!IdleWatch.holdingWhereSent(new io.github.jayessdeesea.minecraft.command.Order.Idle(), new Position(0.5, 78, 0.5)));
    }

    @Test
    void aSquadHidingOrSleepingInItsPatrolBaseIsNoAlert() {
        IdleWatch watch = new IdleWatch();

        watch.update("Bob", HERE, 0, true, () -> "");
        assertEquals(Optional.empty(), watch.update("Bob", HERE, 300_000, true, () -> ""));
        assertEquals(Optional.empty(), watch.update("Bob", HERE, 310_000, false, () -> ""), "the spell starts when it leaves");
        assertTrue(watch.update("Bob", HERE, 370_000, false, () -> "").isPresent());
    }

    /** Alarmed, then resting: no line for it - the spell is cleared, and the next starts when it leaves. */
    @Test
    void restingAfterTheAlertClearsTheSpellSilently() {
        IdleWatch watch = new IdleWatch();
        watch.update("Bob", HERE, 0, false, () -> "");
        assertTrue(watch.update("Bob", HERE, 60_000, false, () -> "").isPresent());
        assertEquals(Optional.empty(), watch.update("Bob", HERE, 61_000, true, () -> ""));
        assertEquals(Optional.empty(), watch.update("Bob", new Position(9, 64, 0), 62_000, false, () -> ""), "no moving again: the spell was cleared");
    }
}
