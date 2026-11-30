package io.github.jayessdeesea.minecraft.app;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Stood still past the pause, and whose: charged to the soldier under orders and to the chain of command without (operator,
 * 2026-11-21) at dawn's tally; at work and in contact said too, for the spans of the force's telemetry.
 */
class StoodStillTest {

    private static final long NOW = 100_000;

    private record Row(boolean handsHeld, boolean inContact, long stillMs, long withoutWorkMs, Optional<StoodStill.Still> answer) {
    }

    private static Optional<StoodStill.Still> still(StoodStill.Whose whose, long since) {
        return Optional.of(new StoodStill.Still(whose, since, "Alpha"));
    }

    @Test
    void whoseStillnessItIsByTheTable() {
        List<Row> rows = List.of(
                new Row(false, false, 9_999, 0, Optional.empty()),
                new Row(false, false, 10_000, 0, still(StoodStill.Whose.UNDER_ORDERS, NOW - 10_000)),
                new Row(true, false, 60_000, 0, still(StoodStill.Whose.AT_WORK, NOW - 60_000)),
                new Row(true, false, 9_999, 0, Optional.empty()),
                new Row(false, true, 60_000, 0, still(StoodStill.Whose.IN_CONTACT, NOW - 60_000)),
                new Row(true, true, 60_000, 0, still(StoodStill.Whose.IN_CONTACT, NOW - 60_000)),
                new Row(false, false, 0, 10_000, still(StoodStill.Whose.WITHOUT_WORK, NOW - 10_000)),
                new Row(true, false, 0, 10_000, still(StoodStill.Whose.WITHOUT_WORK, NOW - 10_000)),
                new Row(false, false, 10_000, 10_000, still(StoodStill.Whose.UNDER_ORDERS, NOW - 10_000)),
                // Without work before at work and in contact: the dawn tally's squad-seconds counted as they always were.
                new Row(true, false, 60_000, 10_000, still(StoodStill.Whose.WITHOUT_WORK, NOW - 10_000)),
                new Row(false, true, 60_000, 10_000, still(StoodStill.Whose.WITHOUT_WORK, NOW - 10_000)),
                new Row(false, false, 0, 0, Optional.empty()));
        for (Row row : rows) {
            assertEquals(row.answer(), StoodStill.whose(row.handsHeld(), row.inContact(), row.stillMs(), row.withoutWorkMs(), "Alpha", NOW), row.toString());
        }
        assertEquals(List.of("under orders", "without work", "at work", "in contact"),
                java.util.Arrays.stream(StoodStill.Whose.values()).map(w -> w.label).toList());
    }

    @Test
    void eachSecondPastThePauseIsTheSoldiersOrTheChainOfCommandsAtDawn() {
        StoodStill tally = new StoodStill();
        long now = 0;
        for (int second = 0; second <= 600; second++, now += 1000) {
            long still = second * 1000L;
            // Ann stood under orders all along; Bob held without work; Cal paused 5 s at a time; Dana stood at her work,
            // Eve in contact: neither charged to anyone.
            assertEquals(StoodStill.whose(false, false, still, 0, "Alpha", now), tally.second("Ann", "Alpha", false, false, still, 0, now));
            assertEquals(StoodStill.whose(false, false, 0, still, "Bravo", now), tally.second("Bob", "Bravo", false, false, 0, still, now));
            assertEquals(Optional.empty(), tally.second("Cal", "Alpha", false, false, still % 5000, 0, now), "a pause is no one's");
            tally.second("Dana", "Alpha", true, false, still, 0, now);
            tally.second("Eve", "Alpha", false, true, still, 0, now);
        }
        assertEquals(List.of("stood doing nothing, by soldier-seconds: over the day, 591 under orders - the soldiers' (Ann 591); "
                + "591 without work - the chain of command's (Bravo 591)"), tally.review(), "the day's at dawn");
        assertEquals(List.of("stood doing nothing, by soldier-seconds: over the day, 0 under orders - the soldiers'; 0 without work - the chain of command's"),
                tally.review(), "and it starts again");
    }

    /**
     * Asked many times a second - the tick loop catching up after a stall - a soldier is still counted a second a second:
     * live (field664), soldiers were charged 1086 s stood still in ten minutes. Whose it is is said each time.
     */
    @Test
    void aSecondIsCountedOnceHoweverOftenItsAsked() {
        StoodStill tally = new StoodStill();
        long now = 0;
        for (int second = 0; second <= 600; second++, now += 1000) {
            for (int burst = 0; burst < 3; burst++) {
                assertEquals(still(StoodStill.Whose.UNDER_ORDERS, now + burst * 100 - 60_000), tally.second("Ann", "Alpha", false, false, 60_000, 0, now + burst * 100));
            }
        }
        assertEquals(List.of("stood doing nothing, by soldier-seconds: over the day, 601 under orders - the soldiers' (Ann 601); 0 without work - the chain of command's"),
                tally.review());
    }
}
