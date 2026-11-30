package io.github.jayessdeesea.minecraft.bot.supply;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What stops the stairs, typed: only water or lava closes the shaft for the crew. */
class MineStopTest {
    private static final String WATER = "water or lava beside step 5 at (1, 2, 3)";
    private static final String ROOF = "no floor under step 12 at (1, 2, 3) - an open cave below - not floored: nothing solid within two blocks";

    private static Miner.Progress stopped(MineStop kind, int step, String why) {
        return new Miner.Progress.Stopped(kind, step, why);
    }

    @Test
    void aCrewWithNoProgressIsClosedByNothing() {
        assertEquals(Optional.empty(), MineStop.closing(List.of()));
    }

    @Test
    void aCrewStillWorkingIsClosedByNothing() {
        assertEquals(Optional.empty(), MineStop.closing(List.of(new Miner.Progress.Working(3, 58))));
    }

    @Test
    void waterOrLavaClosesTheShaftWithItsWords() {
        assertEquals(Optional.of(WATER), MineStop.closing(List.of(stopped(MineStop.FLOODED, 4, WATER))));
    }

    @Test
    void aHollowNothingBridgesDoesNotCloseTheShaft() {
        assertEquals(Optional.empty(), MineStop.closing(List.of(stopped(MineStop.HOLLOW, 11, ROOF))));
    }

    @Test
    void aCaveWithNothingToFloorItWithDoesNotCloseTheShaft() {
        assertEquals(Optional.empty(), MineStop.closing(List.of(stopped(MineStop.UNFLOORED, 11, ROOF + " - no more than 4 blocks carried"))));
    }

    @Test
    void aCutterBehindAStopThatClosesDoesNotHideIt() {
        assertEquals(Optional.of(WATER),
                MineStop.closing(List.of(new Miner.Progress.Working(1, 58), stopped(MineStop.FLOODED, 4, WATER))));
    }

    @Test
    void theFirstClosingStopInCrewOrderIsTheOneSaid() {
        assertEquals(Optional.of(WATER), MineStop.closing(List.of(stopped(MineStop.HOLLOW, 11, ROOF),
                stopped(MineStop.FLOODED, 4, WATER), stopped(MineStop.FLOODED, 6, "water or lava beside step 7 at (4, 5, 6)"))));
    }

    @Test
    void onlyFloodedCloses() {
        assertTrue(MineStop.FLOODED.closes());
        assertFalse(MineStop.HOLLOW.closes());
        assertFalse(MineStop.UNFLOORED.closes());
    }

    @Test
    void aStoppedCutterSaysWhyAfterTheStairsWords() {
        assertEquals("can't cut the staircase further: " + WATER, MineStop.said(WATER));
    }
}
