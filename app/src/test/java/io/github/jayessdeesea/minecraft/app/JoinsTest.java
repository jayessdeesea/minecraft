package io.github.jayessdeesea.minecraft.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How a join settles: joined once with both its session and first position, else failed once, however it fails. */
class JoinsTest {

    /** What a settle called, in order. */
    private final List<String> calls = new ArrayList<>();

    private void settle(CompletableFuture<String> joined, CompletableFuture<Integer> firstPosition, boolean onJoinedThrows) {
        Joins.settle(joined, firstPosition, (session, spawn) -> {
            calls.add("joined " + session + " at " + spawn);
            if (onJoinedThrows) {
                throw new IllegalStateException("no soldier");
            }
        }, cause -> calls.add("failed: " + cause.getMessage()));
    }

    /** Refused before Play: no first position ever comes, and the failure is still heard - once. */
    @Test
    void aJoinThatFailsBeforePlayFailsOnce() {
        CompletableFuture<String> joined = new CompletableFuture<>();
        CompletableFuture<Integer> firstPosition = new CompletableFuture<>();
        settle(joined, firstPosition, false);

        joined.completeExceptionally(new IOException("Connection refused"));
        List<String> heard = List.copyOf(calls);
        firstPosition.complete(7); // a late position on a dead join settles nothing more

        assertEquals(List.of("failed: Connection refused"), heard);
        assertEquals(heard, calls);
    }

    /** Joined and placed, but the joined hook throws: a failed join, heard once, not a stage nobody reads. */
    @Test
    void aJoinedHookThatThrowsFailsOnce() {
        CompletableFuture<String> joined = new CompletableFuture<>();
        CompletableFuture<Integer> firstPosition = new CompletableFuture<>();
        settle(joined, firstPosition, true);

        joined.complete("session");
        firstPosition.complete(7);

        assertEquals(List.of("joined session at 7", "failed: no soldier"), calls);
    }

    /** Both in, in either order: joined once, no failure. */
    @Test
    void aJoinWithItsFirstPositionJoinsOnce() {
        CompletableFuture<String> joined = new CompletableFuture<>();
        CompletableFuture<Integer> firstPosition = new CompletableFuture<>();
        settle(joined, firstPosition, false);
        firstPosition.complete(7);
        joined.complete("session");

        assertEquals(List.of("joined session at 7"), calls);
    }

    /** The wait doubles from the first to the most, and stays there. */
    @Test
    void theWaitDoublesToTheMost() {
        assertEquals(List.of(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L),
                List.of(1, 2, 3, 4, 5, 40).stream().map(Joins::backoff).toList());
    }
}
