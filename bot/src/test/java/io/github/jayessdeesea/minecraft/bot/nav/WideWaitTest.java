package io.github.jayessdeesea.minecraft.bot.nav;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wide-search wait counts failures at one place - goals within 8 blocks, height counted, of the first that failed -
 * and holds only a goal that has itself failed there: a goal's first wide search is never held.
 */
class WideWaitTest {

    private static final Goal G = new Goal(10.5, 64, 10.5, 1, 1);

    private static Goal off(double dx, double dy, double dz) {
        return new Goal(G.x() + dx, G.y() + dy, G.z() + dz, G.horizontalTolerance(), G.verticalTolerance());
    }

    /** G fails wide at tick 0. */
    private static WideWait gFailed() {
        return WideWait.NONE.failed(G, 0);
    }

    /** The ticks of the wide searches made, each failing, with the goal asked for at each tick given, up to {@code until}. */
    private static List<Integer> searches(List<Goal> goalAt, int every, int until) {
        WideWait wait = WideWait.NONE;
        List<Integer> made = new ArrayList<>();
        for (int tick = 0; tick <= until; tick += every) {
            Goal goal = goalAt.get(tick / every % goalAt.size());
            if (!wait.holds(goal, tick)) {
                made.add(tick);
                wait = wait.failed(goal, tick);
            }
        }
        return made;
    }

    private static void assertAt(WideWait wait, Goal place, int failedAt, int failures) {
        assertEquals(List.of(place, failedAt, failures), List.of(wait.place(), wait.failedAt(), wait.failures()),
                "place, failed at, failures");
    }

    @Test
    void theSameGoalAskedAgainSoonIsHeld() {
        assertTrue(gFailed().holds(G, 50));
    }

    @Test
    void theSameGoalFailingWaitsTwiceAsLongEachTimeToEightySeconds() {
        List<Integer> made = searches(List.of(G), 1, 100 + 200 + 400 + 800 + 1600 + 1600);
        List<Integer> waits = new ArrayList<>();
        for (int i = 1; i < made.size(); i++) {
            waits.add(made.get(i) - made.get(i - 1));
        }
        assertEquals(List.of(100, 200, 400, 800, 1600, 1600), waits);
    }

    @Test
    void aGoalABlockOffThatNeverFailedIsSearchedAtOnceAndCountsAtThePlace() {
        Goal beside = off(1, 0, 1);
        WideWait wait = gFailed();
        assertFalse(wait.holds(beside, 20), "its first wide search, at 20");
        assertAt(wait.failed(beside, 20), G, 20, 2);
    }

    @Test
    void aGoalThatFailedAtThePlaceIsHeldByThePlacesCount() {
        WideWait wait = gFailed().failed(off(1, 0, 1), 20);
        assertTrue(wait.holds(G, 50), "G again inside the wait");
        assertTrue(wait.holds(G, 219), "count 2: 200 from the last failure");
        assertFalse(wait.holds(G, 220));
    }

    @Test
    void fourGoalsAtOnePlaceInTurnEachSearchedOnceThenWaitLongerAtEachFailure() {
        List<Goal> ways = List.of(G, off(1, 0, 0), off(0, -1, 1), off(0, 1, 0));
        // Each its first at once, 20 apart; then count 4 holds 800, count 5 holds 1600.
        assertEquals(List.of(0, 20, 40, 60, 860, 2460), searches(ways, 20, 3200));
    }

    @Test
    void aGoalTwelveBelowIsAnotherPlace() {
        Goal below = off(0, -12, 0);
        WideWait wait = gFailed();
        assertFalse(wait.holds(below, 20), "searched at once");
        assertAt(wait.failed(below, 20), below, 20, 1);
    }

    @Test
    void aGoalNineAcrossIsAnotherPlace() {
        assertFalse(gFailed().holds(off(9, 0, 0), 20));
    }

    @Test
    void aGoalWithinEightAcrossButNotWithHeightCountedIsAnotherPlace() {
        // 7.1 across, 8.7 in three dimensions.
        Goal corner = off(5, 5, 5);
        assertFalse(gFailed().holds(corner, 20));
        assertAt(gFailed().failed(corner, 20), corner, 20, 1);
    }

    @Test
    void aWideSearchThatFindsItsWayStartsANewPlaceAtTheNextFailure() {
        WideWait wait = gFailed().failed(G, 100).failed(G, 300).found();
        assertEquals(0, wait.failures());
        assertAt(wait.failed(off(3, 0, 0), 400), off(3, 0, 0), 400, 1);
    }

    @Test
    void theAnchorIsTheFirstGoalThatFailedNotTheLast() {
        WideWait wait = gFailed();
        assertFalse(wait.holds(off(3, 0, 0), 20), "G+3 never failed");
        wait = wait.failed(off(3, 0, 0), 20).failed(off(6, 0, 0), 40);
        assertAt(wait, G, 40, 3);
        Goal nine = off(9, 0, 0);
        assertFalse(wait.holds(nine, 60), "G+9 searched at once");
        assertAt(wait.failed(nine, 60), nine, 60, 1);
    }

    @Test
    void theSamePointAtAnotherToleranceNeverFailedSoIsSearchedButCountsAtThePlace() {
        Goal fine = new Goal(G.x(), G.y(), G.z(), 0.3, 1);
        Goal loose = new Goal(G.x(), G.y(), G.z(), 1.5, 1);
        WideWait wait = WideWait.NONE.failed(fine, 0);
        assertFalse(wait.holds(loose, 20));
        assertAt(wait.failed(loose, 20), fine, 20, 2);
    }

    @Test
    void aStandBesideASealedOneIsSearchedWideAtOnce() {
        // A cell over or a tunnel's stand, reachable only wide, beside one nothing reaches: given up unsearched if held.
        WideWait sealed = WideWait.NONE.failed(G, 0).failed(G, 100).failed(G, 300);
        assertFalse(sealed.holds(off(1, 0, 0), 320));
    }

    @Test
    void aGoalReachableOnlyWideIsNotStarvedByASealedOneBesideIt() {
        Goal sealed = G;
        Goal open = off(1, 0, 0);
        WideWait wait = searchesOf(sealed, 0, 100, 300, 700, 1500);
        assertEquals(5, wait.failures());
        assertFalse(wait.holds(open, 1520), "its first wide search, with the place's wait at 1600");
        assertTrue(wait.holds(sealed, 1520));
    }

    private static WideWait searchesOf(Goal goal, int... ticks) {
        WideWait wait = WideWait.NONE;
        for (int tick : ticks) {
            wait = wait.failed(goal, tick);
        }
        return wait;
    }

    @Test
    void aGoalIsAlwaysNearItselfEvenUnmeasurable() {
        Goal nowhere = new Goal(Double.NaN, 64, 0, 1, 1);
        assertTrue(WideWait.near(nowhere, nowhere));
        assertTrue(WideWait.NONE.failed(nowhere, 0).holds(nowhere, 50));
    }

    @Test
    void goalsEightApartAreOnePlace() {
        // The retask distance's rule: further than 8 is another, 8 itself the same.
        assertTrue(WideWait.near(G, off(0, 8, 0)));
        assertFalse(WideWait.near(G, off(0, 8.01, 0)));
    }

    @Test
    void noGoalIsNearNone() {
        assertFalse(WideWait.near(null, G));
        assertFalse(WideWait.near(G, null));
        assertFalse(WideWait.near(null, null));
        assertFalse(WideWait.NONE.holds(G, 0));
    }
}
