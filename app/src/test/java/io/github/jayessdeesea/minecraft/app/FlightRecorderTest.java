package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlightRecorderTest {

    @Test
    void aFallIsReportedWithTheHeightAndWhatHadTheHands() {
        FlightRecorder recorder = new FlightRecorder();
        for (int i = 0; i < 100; i++) {
            double y = i < 90 ? 80 : 80 - (i - 89) * 2.5;
            recorder.record(new FlightRecorder.Sample(i * 250L, new Position(1, y, 2), "Gathering[resource=STONE]", 20, 18,
                    Optional.of(i < 90 ? "GATHERER" : "SCAVENGER"), Optional.empty()));
        }

        FlightRecorder.Casualty casualty = recorder.casualty();

        FlightRecorder.Fall fall = casualty.fall().orElseThrow();
        assertEquals(25.0, fall.height(), 1e-9);
        assertEquals(new Position(1, 80, 2), fall.from());
        assertEquals(2_500, fall.msBefore());
        assertEquals("GATHERER", fall.hands());
        assertEquals(FlightRecorder.SHOWN, casualty.samples().size(), "the last five seconds");
        Map<String, Object> detail = casualty.detail();
        assertEquals("SCAVENGER", detail.get("hands"));
        assertEquals(Map.of("height", 25.0, "x", 1.0, "y", 80.0, "z", 2.0, "ms_before", 2_500L, "hands", "GATHERER"), detail.get("fall"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> samples = (List<Map<String, Object>>) detail.get("samples");
        assertEquals(FlightRecorder.SHOWN, samples.size());
        assertEquals(Map.of("ms_before", 0L, "x", 1.0, "y", 55.0, "z", 2.0, "report", "Gathering[resource=STONE]", "health", 20.0, "food", 18,
                "routine", "SCAVENGER", "hostile", ""), samples.getLast(), "most recent last");
        assertTrue(recorder.casualty().samples().isEmpty(), "a respawned soldier's record starts again");
    }

    @Test
    void aDeathOnLevelGroundSaysNothingOfAFall() {
        FlightRecorder recorder = new FlightRecorder();
        recorder.record(new FlightRecorder.Sample(0, new Position(0, 64, 0), "InContact[]", 3, 10, Optional.empty(),
                Optional.of("skeleton 6.0 away")));

        FlightRecorder.Casualty casualty = recorder.casualty();

        assertEquals(Optional.empty(), casualty.fall());
        assertFalse(casualty.detail().containsKey("fall"));
        assertEquals("free", casualty.detail().get("hands"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> samples = (List<Map<String, Object>>) casualty.detail().get("samples");
        assertEquals("skeleton 6.0 away", samples.getFirst().get("hostile"));
    }

    /** A fall is 3 or more blocks from the highest it stood to where it died: 2.9 isn't one. */
    @Test
    void aFallIsThreeBlocksOrMore() {
        List<FlightRecorder.Sample> kept = List.of(new FlightRecorder.Sample(0, new Position(0, 67, 0), "Moving[]", 20, 20, Optional.empty(), Optional.empty()),
                new FlightRecorder.Sample(250, new Position(0, 64, 0), "Moving[]", 20, 20, Optional.empty(), Optional.empty()));
        assertEquals(3.0, FlightRecorder.fall(kept).orElseThrow().height(), 1e-9);
        List<FlightRecorder.Sample> short3 = List.of(new FlightRecorder.Sample(0, new Position(0, 66.9, 0), "Moving[]", 20, 20, Optional.empty(), Optional.empty()),
                new FlightRecorder.Sample(250, new Position(0, 64, 0), "Moving[]", 20, 20, Optional.empty(), Optional.empty()));
        assertEquals(Optional.empty(), FlightRecorder.fall(short3));
        assertEquals(Optional.empty(), FlightRecorder.fall(List.of()), "nothing recorded");
    }

    @Test
    void aSampleIsDueEveryFewTicks() {
        FlightRecorder recorder = new FlightRecorder();
        long due = IntStream.range(0, 20).filter(i -> recorder.due()).count();
        assertEquals(20 / FlightRecorder.EVERY_TICKS, due);
    }
}
