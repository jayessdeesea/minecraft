package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One soldier's last seconds, kept so a death can be read afterwards (docs/military-doctrine.md
 * § 6): a sample every few ticks of where it stood, what it reported, its health, which routine had
 * its hands and the nearest hostile. The server's death message comes with the death; the recorder
 * adds what led up to it - a fall's height, the routine that walked it off the edge, what was
 * closing in. Pure: samples are handed in and the casualty comes back as values, the death incident's detail.
 */
final class FlightRecorder {

    /** Ticks between samples: four a second. */
    static final int EVERY_TICKS = 5;
    /** Samples kept: the last 15 seconds. */
    static final int KEPT = 60;
    /** Samples shown in a casualty report: the last 5 seconds, most recent last. */
    static final int SHOWN = 20;

    /**
     * What the soldier was doing at one moment.
     *
     * @param routine  which routine had the soldier's hands, empty for none - the soldier moving to its order
     * @param hostile  the nearest hostile in sight, as its kind and distance, empty for none
     */
    record Sample(long millis, Position position, String report, float health, int food, Optional<String> routine,
                  Optional<String> hostile) {
    }

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    private long ticks;

    /** Whether this tick takes a sample. */
    synchronized boolean due() {
        return ticks++ % EVERY_TICKS == 0;
    }

    synchronized void record(Sample sample) {
        samples.addLast(sample);
        while (samples.size() > KEPT) {
            samples.removeFirst();
        }
    }

    /** A fall leading up to a death: {@code height} blocks from where it stood {@code from}, {@code msBefore} it died, its hands then. */
    record Fall(double height, Position from, long msBefore, String hands) {
    }

    /** What led up to a death: its last {@link #SHOWN} samples, most recent last, and the fall before it, if it fell. */
    record Casualty(List<Sample> samples, Optional<Fall> fall) {

        Casualty {
            samples = List.copyOf(samples);
        }

        /** As a death's detail: its hands at the end ("free" with none), the fall, and each sample by how long before. */
        Map<String, Object> detail() {
            Map<String, Object> detail = new HashMap<>();
            detail.put("hands", samples.isEmpty() ? "free" : samples.getLast().routine().orElse("free"));
            fall.ifPresent(f -> detail.put("fall", Map.of("height", f.height(), "x", f.from().x(), "y", f.from().y(), "z", f.from().z(),
                    "ms_before", f.msBefore(), "hands", f.hands())));
            long end = samples.isEmpty() ? 0 : samples.getLast().millis();
            detail.put("samples", samples.stream().map(s -> Map.<String, Object>of("ms_before", end - s.millis(), "x", s.position().x(),
                    "y", s.position().y(), "z", s.position().z(), "report", s.report(), "health", (double) s.health(), "food", s.food(),
                    "routine", s.routine().orElse(""), "hostile", s.hostile().orElse(""))).toList());
            return detail;
        }
    }

    /**
     * What led up to a death, from the samples kept: the last 5 seconds, and the fall leading up to it if there was one.
     * The record starts again: a respawned soldier's next death is its own.
     */
    synchronized Casualty casualty() {
        List<Sample> kept = List.copyOf(samples);
        samples.clear();
        return new Casualty(kept.subList(Math.max(0, kept.size() - SHOWN), kept.size()), fall(kept));
    }

    /** The fall in {@code kept}: from the highest it stood, the latest such, to where it was last, if that's 3 blocks or more. */
    static Optional<Fall> fall(List<Sample> kept) {
        if (kept.isEmpty()) {
            return Optional.empty();
        }
        Sample last = kept.getLast();
        double highest = kept.stream().mapToDouble(s -> s.position().y()).max().orElseThrow();
        if (highest - last.position().y() < 3) {
            return Optional.empty();
        }
        Sample top = kept.stream().filter(s -> s.position().y() == highest).reduce((a, b) -> b).orElseThrow();
        return Optional.of(new Fall(highest - last.position().y(), top.position(), last.millis() - top.millis(), top.routine().orElse("free")));
    }
}
