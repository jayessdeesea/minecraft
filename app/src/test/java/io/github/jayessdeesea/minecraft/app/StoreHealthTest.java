package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.app.StoreHealth.Again;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Failed;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Failing;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Healthy;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Idle;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Landed;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Lost;
import io.github.jayessdeesea.minecraft.app.StoreHealth.Step;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The store's health after each flush: only a send that lands ends a failing spell; losses said once a minute. */
class StoreHealthTest {

    private static final RuntimeException FAULT = new IllegalStateException("the store refused: HTTP 500");

    private static Failed failed(long lost) {
        return new Failed(lost, FAULT);
    }

    private static Step step(StoreHealth.Health next) {
        return new Step(next, Optional.empty());
    }

    private static Step step(StoreHealth.Health next, StoreHealth.Said said) {
        return new Step(next, Optional.of(said));
    }

    static Stream<Arguments> rows() {
        Failing two = new Failing(1_000, 1_000, 2);
        return Stream.of(
                Arguments.of("H1", new Healthy(), new Idle(), 500, step(new Healthy())),
                Arguments.of("H2", new Healthy(), new Landed(), 500, step(new Healthy())),
                Arguments.of("H3 the stack is Faults'", new Healthy(), failed(2), 1_000, step(new Failing(1_000, 1_000, 2))),
                Arguments.of("H4", two, new Idle(), 6_000, step(two)),
                Arguments.of("H5", two, new Idle(), 61_000, step(new Failing(1_000, 61_000, 0), new Lost(2, 60_000))),
                Arguments.of("H6 saidAt not moved", new Failing(1_000, 61_000, 0), new Idle(), 121_000, step(new Failing(1_000, 61_000, 0))),
                Arguments.of("H7", two, failed(3), 6_000, step(new Failing(1_000, 1_000, 5))),
                Arguments.of("H8", two, failed(3), 61_000, step(new Failing(1_000, 61_000, 0), new Lost(5, 60_000))),
                Arguments.of("H9", new Failing(1_000, 61_000, 1), new Landed(), 70_000, step(new Healthy(), new Again(69_000, 1))),
                Arguments.of("H10 schema fails, nothing queued", new Healthy(), failed(0), 1_000, step(new Failing(1_000, 1_000, 0))),
                Arguments.of("H11 never \"0 events lost\"", new Failing(1_000, 1_000, 0), failed(0), 61_000, step(new Failing(1_000, 1_000, 0))),
                Arguments.of("H12 schema applies, no rows", new Failing(1_000, 1_000, 0), new Landed(), 9_000, step(new Healthy(), new Again(8_000, 0))),
                Arguments.of("H13", new Failing(1_000, 61_000, 0), failed(1), 700_000, step(new Failing(1_000, 700_000, 0), new Lost(1, 639_000))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void afterAFlush(String row, StoreHealth.Health health, StoreHealth.Outcome outcome, long now, Step expected) {
        assertEquals(expected, StoreHealth.after(health, outcome, now), row);
    }
}
