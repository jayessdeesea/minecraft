package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdWatchTest {

    private static final Position HERE = new Position(0.5, 16, 0.5);

    /** Two in one cell half a minute, moving about in it, alert once; apart, it's said they have room. */
    @Test
    void twoInOneCellHalfAMinuteAlertOnceThenHaveRoom() {
        CrowdWatch watch = new CrowdWatch();
        Optional<Incident.Note> note = Optional.empty();
        for (long t = 0; t <= CrowdWatch.CROWD_MILLIS; t += 1_000) {
            Position jiggle = new Position(0.5 + (t % 2_000 == 0 ? 0.1 : -0.1), 16, 0.5);
            Optional<Incident.Note> said = watch.update("Alice", jiggle, t, false, Map.of("Bob", HERE), () -> "cutting");
            if (said.isPresent()) {
                assertTrue(note.isEmpty(), "once a spell");
                note = said;
            }
        }
        Incident.Note crowded = note.orElseThrow();
        assertEquals(Incident.Kind.ALERT, crowded.kind());
        assertEquals("crowded", crowded.what());
        assertEquals("Bob", crowded.cause(), "the soldier crowding it");
        assertEquals(10_000, crowded.heldMillis());
        assertEquals(Map.of("doing", "cutting"), crowded.detail());
        assertTrue(watch.update("Alice", HERE, CrowdWatch.CROWD_MILLIS + 2_000, false, Map.of("Bob", HERE), () -> "").isEmpty());
        Incident.Note room = watch.update("Alice", new Position(3.5, 16, 0.5), CrowdWatch.CROWD_MILLIS + 2_000, false, Map.of("Bob", HERE), () -> "")
                .orElseThrow();
        assertEquals("room again", room.what());
        assertEquals(12_000, room.heldMillis(), "the spell");
        assertEquals(Optional.of(new Position(3.5, 16, 0.5)), room.at());
    }

    /** A squad packed into its patrol base is resting, not crowding; nor is one a block above another's head. */
    @Test
    void restingOrAStoreyApartIsNoCrowd() {
        CrowdWatch watch = new CrowdWatch();
        for (long t = 0; t <= 2 * CrowdWatch.CROWD_MILLIS; t += 1_000) {
            assertTrue(watch.update("Alice", HERE, t, true, Map.of("Bob", HERE), () -> "").isEmpty());
            assertTrue(watch.update("Carol", HERE, t, false, Map.of("Dana", new Position(0.5, 18, 0.5)), () -> "").isEmpty());
        }
    }
}
