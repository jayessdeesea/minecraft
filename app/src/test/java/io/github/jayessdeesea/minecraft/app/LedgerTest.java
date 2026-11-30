package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LedgerTest {

    /** Each act is its note: what it was planned to take, what it took, and the simulation's rate for its kind. */
    @Test
    void eachActIsItsNoteBesideTheSimulationsRate() {
        Ledger ledger = new Ledger();
        assertEquals(new Prediction.Note("route", 10, 50, 4.9), ledger.route(10, 50, 0));
        assertEquals(new Prediction.Note("harvest", 10, 4000, 87.7), ledger.record("harvest", 10, 4000, 1000));
        assertEquals(new Prediction.Note("sowing", 0, 30, Ledger.BASELINES.get("sowing")), ledger.record("sowing", 0, 30, 2000),
                "one planned at nothing is a note all the same: the query leaves it out");
    }

    /**
     * A kind the simulation has no rate for can't be set against it: a fault, not a note - thrown before the spell rolls
     * over or counts it, so the spell it fell in is the one the next act rolls over.
     */
    @Test
    void aKindWithNoBaselineThrowsBeforeTheSpellRollsOrCountsIt() {
        Ledger ledger = new Ledger();
        ledger.route(100, 1000, 0);
        try (LogLines lines = new LogLines(Ledger.class)) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ledger.record("fishing", 10, 50, Ledger.SPELL_MILLIS));
            assertTrue(e.getMessage().contains("fishing"), e.getMessage());
            assertEquals(List.of(), lines.containing(""), "the throw didn't roll the spell over");
            assertEquals(Optional.of(SLOW_ROUTE), ledger.fidelity(), "the slow route is still the spell's");

            ledger.route(100, 490, Ledger.SPELL_MILLIS);
            assertEquals(List.of("[Fidelity] " + SLOW_ROUTE), lines.containing(""), "the route after rolls it over, the slow route in it");
            assertTrue(ledger.fidelity().isEmpty(), "and starts the next with itself alone: " + ledger.fidelity());
        }
    }

    /** A spell rolling over says nothing of its own: at the simulation's rate no line at all; far off it, its divergence alone. */
    @Test
    void aSpellRollingOverSaysOnlyItsDivergence() {
        try (LogLines lines = new LogLines(Ledger.class)) {
            Ledger near = new Ledger();
            near.route(100, 490, 0);
            near.route(100, 490, Ledger.SPELL_MILLIS);
            assertEquals(List.of(), lines.containing(""), "a spell at the simulation's rate says nothing");

            Ledger slow = new Ledger();
            slow.route(100, 1000, 0);
            slow.route(100, 490, Ledger.SPELL_MILLIS);
            assertEquals(List.of("[Fidelity] " + SLOW_ROUTE), lines.containing(""), "only its divergence");
        }
    }

    /** A route twice a flat walk's ticks a step, alone in its spell, as its divergence says it. */
    private static final String SLOW_ROUTE = "route: 10.00 ticks a unit over 1, the simulation's 4.90 - 2.0x off";

    /** Routes walked at the simulation's rate are no divergence; twice as slow, one - named with its figures. */
    @Test
    void aRateFarOffTheSimulationsIsADivergence() {
        Ledger near = new Ledger();
        near.route(100, 540, 0);
        assertTrue(near.fidelity().isEmpty(), "" + near.fidelity());

        Ledger slow = new Ledger();
        slow.route(100, 1000, 0);
        assertEquals("route: 10.00 ticks a unit over 1, the simulation's 4.90 - 2.0x off", slow.fidelity().orElseThrow());
        Ledger slowFarm = new Ledger();
        slowFarm.record("harvest", 10, 4000, 0);
        assertEquals("harvest: 400.00 ticks a unit over 1, the simulation's 87.70 - 4.6x off", slowFarm.fidelity().orElseThrow());
    }

    /** A spell's divergence is over the spell alone: an act ten minutes on starts the next. */
    @Test
    void aSpellIsTenMinutes() {
        Ledger ledger = new Ledger();
        ledger.route(100, 1000, 0);
        ledger.route(100, 490, Ledger.SPELL_MILLIS);
        assertTrue(ledger.fidelity().isEmpty(), "the slow route was the spell before: " + ledger.fidelity());
    }
}
