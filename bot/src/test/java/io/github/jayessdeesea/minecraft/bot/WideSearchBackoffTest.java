package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Risk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A goal no search reaches is searched wide less and less often, not every five seconds for good: commit 944's profile,
 * Eli at a cave's edge with no route to his gallery's next stand, a thirteenth of the garrison's time.
 */
class WideSearchBackoffTest {

    @Test
    void aGoalNoWideSearchReachesIsSearchedLessAndLessOften() {
        AtomicLong looks = new AtomicLong();
        // The goal 80 blocks off, sealed in the box.
        WorldView pocket = sealedBox(looks);
        DeterministicSoldier alice = new DeterministicSoldier("Alice", new Position(0.5, 64, 0.5));
        alice.receiveOrder(new Order.MoveTo(80.5, 64, 0.5, 1, 1, Risk.LOW));
        long[] perMinute = new long[5];
        for (int minute = 0; minute < perMinute.length; minute++) {
            long before = looks.get();
            for (int tick = 0; tick < 1200; tick++) {
                alice.tick(pocket);
            }
            perMinute[minute] = looks.get() - before;
        }
        System.out.println("[Backoff] world looks a minute: " + java.util.Arrays.toString(perMinute));
        // Searched wide every five seconds, a minute of it was 38 million looks at the world; backed off, 12 million.
        assertTrue(perMinute[4] < 20_000_000, "the fifth minute's planning, backed off: " + java.util.Arrays.toString(perMinute));
    }

    /**
     * A wide search that failed holds back the next for the place, not the one goal: a miner's legs down stairs into rock
     * alternate between goals a block or two apart, and each must not be searched wide afresh at each failure. Each is
     * searched once, since a goal's first wide search is never held.
     */
    @Test
    void aSoldierSentFourWaysToOneSealedPlaceWaitsLongerBetweenWideSearches() {
        AtomicLong looks = new AtomicLong();
        WorldView pocket = sealedBox(looks);
        List<Order.MoveTo> ways = List.of(new Order.MoveTo(80.5, 64, 0.5, 1, 1, Risk.LOW), new Order.MoveTo(81.5, 64, 0.5, 1, 1, Risk.LOW),
                new Order.MoveTo(79.5, 65, 1.5, 1, 1, Risk.LOW), new Order.MoveTo(80.5, 66, -0.5, 1, 1, Risk.LOW));
        DeterministicSoldier gus = new DeterministicSoldier("Gus", new Position(74.5, 64, 0.5));
        long[] perTick = new long[2400];
        for (int tick = 0; tick < perTick.length; tick++) {
            if (tick % 20 == 0) {
                gus.receiveOrder(ways.get(tick / 20 % ways.size()));
            }
            long before = looks.get();
            gus.tick(pocket);
            perTick[tick] = looks.get() - before;
        }
        // A wide search looks at the world fifteen times as often as a cheap one: a tick of more than half the most is one.
        long most = java.util.Arrays.stream(perTick).max().orElseThrow();
        List<Integer> wideAt = java.util.stream.IntStream.range(0, perTick.length).filter(t -> perTick[t] > most / 2).boxed().toList();
        Set<Integer> waysSearched = wideAt.stream().map(t -> t / 20 % ways.size()).collect(Collectors.toSet());
        System.out.println("[Backoff] four ways to one place: " + wideAt.size() + " wide searches in " + perTick.length
                + " ticks, at " + wideAt + ", the most looks a tick " + most);
        // Each way's first at once; then the place's count holds the repeats, 40 seconds and then 80.
        assertTrue(wideAt.size() >= 2 && wideAt.size() <= 5,"wide searches toward one sealed place in two minutes: " + wideAt);
        assertEquals(Set.of(0, 1, 2, 3), waysSearched, "every way searched wide once: a goal's first is never held");
    }

    /** Open ground all round - plenty to search - and a box of stone at x=80 sealing a 3-by-3-by-3 hollow; each look counted. */
    private static WorldView sealedBox(AtomicLong looks) {
        return new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                looks.incrementAndGet();
                boolean inside = Math.abs(x - 80) <= 1 && Math.abs(z) <= 1;
                return y < 64 || !inside && y <= 67 && Math.abs(x - 80) <= 2 && Math.abs(z) <= 2 || inside && y == 67;
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
    }
}
