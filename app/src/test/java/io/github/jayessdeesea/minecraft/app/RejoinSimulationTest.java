package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Objective;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import io.github.jayessdeesea.minecraft.protocol.PlaySessionListeners;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.ConnectException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The server stopped under the squad and started again: each soldier's failed joins said and backed off, and all back. */
@Tag("slow")
class RejoinSimulationTest {

    @TempDir
    Path state;

    @BeforeEach
    void nameTheScenario(TestInfo test) {
        ThreadContext.put("scenario", test.getTestMethod().map(Method::getName).orElse("unnamed"));
    }

    @AfterEach
    void endTheScenario() {
        ThreadContext.remove("scenario");
    }

    /** {@code server}'s joins while it is up; while it is down, every join refused - and those joined, dropped as it stops. */
    static final class Stoppable implements SoldierRunner.Connector {
        private final SimClock clock;
        private final SoldierRunner.Connector up;
        private final Map<String, PlaySessionListeners> joined = new LinkedHashMap<>();
        /** Each refusal, as "name at millis". */
        final List<String> refused = new ArrayList<>();
        private boolean down;

        Stoppable(SimClock clock, SoldierRunner.Connector up) {
            this.clock = clock;
            this.up = up;
        }

        @Override
        public CompletableFuture<PlaySession> join(String name, PlaySessionListeners listeners) {
            if (down) {
                refused.add(name + " at " + clock.millis());
                return CompletableFuture.failedFuture(new ConnectException("Connection refused"));
            }
            joined.put(name, listeners);
            return up.join(name, listeners);
        }

        void stop() {
            down = true;
            List<PlaySessionListeners> dropped = List.copyOf(joined.values());
            joined.clear();
            dropped.forEach(l -> l.onDisconnect().accept(new IOException("server stopped")));
        }

        void start() {
            down = false;
        }
    }

    @Test
    void aSquadWhoseServerStopsAndStartsRejoinsBackingOff() {
        SimClock clock = new SimClock();
        SimServer server = new SimServer(clock, SquadSimulationTest::flat, 1000);
        Position camp = new Position(0.5, GROUND + 1, 0.5);
        Stoppable connector = new Stoppable(clock, server.connector(SimSquad.SPAWN, List.of(new int[]{38, SimServer.ITEM_BREAD, 16})));
        SimSquad sim = SimSquad.of(clock, server, new Roster("Alpha:Alice,Bob"))
                .orders(s -> new Objective("Hold the camp", camp, "A foothold", new Objective.Task.None()))
                .leaderAt(camp).home("").connector(connector).build(state);
        long start = clock.millis();
        try (LogLines lines = new LogLines(SoldierRunner.class)) {
            sim.runner.run();
            // Stopped off the whole second: SimServer sends the time to a player from its connect, before its
            // registries, so a join on the second's tick would be sent the time first, as no server does.
            clock.advance(10_500);
            assertEquals(Set.of("Alice", "Bob"), sim.runner.connected(), "joined before the server stops");

            connector.stop(); // at 10.5 s: refused at 10.5, 15.5, 25.5 and 45.5 s - waits of 5, 10, 20 and 40 s
            clock.advance(40_000);
            connector.start(); // at 50.5 s: the fifth try, at 85.5 s, joins
            clock.advance(60_000);

            for (String name : List.of("Alice", "Bob")) {
                assertEquals(List.of("in 5 s (attempt 1)", "in 10 s (attempt 2)", "in 20 s (attempt 3)", "in 40 s (attempt 4)"),
                        lines.containing(name + " failed to join").stream().map(l -> l.substring(l.indexOf("again ") + 6)).toList(),
                        name + "'s failed joins");
                assertEquals(List.of(10_500L, 15_500L, 25_500L, 45_500L), connector.refused.stream()
                        .filter(r -> r.startsWith(name + " at ")).map(r -> Long.parseLong(r.substring(r.indexOf(" at ") + 4)) - start).toList(),
                        name + "'s refusals, from the start");
            }
            assertEquals(Set.of("Alice", "Bob"), sim.runner.connected(), "every soldier back");
        }
    }
}
