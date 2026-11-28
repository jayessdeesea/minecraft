package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tries off a lip: a second seen with no ground gained is the next. A tick out of the archer's sight adds nothing to
 * that second and clears none of it.
 */
class OffTheLipTest {

    private static final int SECOND = 20;
    private static final Position LIP = new Position(0.5, 64, 0.5);

    @Test
    void hiddenTicksNeitherSpendNorClearATry() {
        OffTheLip lip = new OffTheLip("Fran");
        assertEquals(1, lip.tick(LIP, SECOND));
        for (int i = 0; i < 3 * SECOND; i++) {
            lip.hidden(); // under an overhang: it sees the archer, the archer sees neither its eye nor its body
        }
        assertEquals(1, lip.tryNo(), "hidden three seconds: still the first try");
        for (int i = 0; i < SECOND; i++) {
            assertEquals(1, lip.tick(LIP, SECOND), "seen again, the second's count goes on: tick " + i);
        }
        assertEquals(2, lip.tick(LIP, SECOND));
        assertTrue(lip.fresh(), "the second try begins, to be said");
    }

    /** Put back into sight every third tick, a step taking it out of sight in between: it still comes to try 2, 3 and the alert. */
    @Test
    void putBackIntoSightAndSteppedOutOfItItStillGoesThroughItsTries() {
        OffTheLip lip = new OffTheLip("Fran");
        int tick = 0;
        for (; tick < 200 && lip.said().size() < 4; tick++) {
            switch (tick % 3) {
                case 0 -> lip.putBack();
                case 1 -> lip.hidden(); // the step took it out of the archer's sight
                default -> {
                    lip.tick(LIP, SECOND); // put back where it's seen
                    if (lip.fresh()) {
                        lip.say("try " + lip.tryNo());
                    }
                }
            }
        }
        List<String> said = lip.said();
        assertEquals(4, said.size(), "after " + tick + " ticks: " + said);
        assertTrue(said.get(1).startsWith("[Contact] Fran off the lip: try 2, "), said.get(1));
        assertTrue(said.get(2).startsWith("[Contact] Fran off the lip: try 3, "), said.get(2));
        assertTrue(said.get(3).startsWith("[Alert] Fran no way off the lip after 3 tries"), said.get(3));
    }

    @Test
    void groundGainedKeepsTheTry() {
        OffTheLip lip = new OffTheLip("Fran");
        for (int i = 0; i < 3 * SECOND; i++) {
            assertEquals(1, lip.tick(new Position(0.5 - 0.3 * i, 64, 0.5), SECOND), "gaining ground: tick " + i);
        }
        assertFalse(lip.fresh());
    }
}
